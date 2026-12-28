package com.aelion.plugins.party;

import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.aero.api.GroupTransferResult;
import com.aelion.aero.api.GroupTransferResult.PlayerOutcome;
import com.aelion.aero.api.GroupTransferResult.Status;
import com.aelion.aero.api.ServerRole;
import com.aelion.aero.module.ModuleText;
import com.aelion.aero.module.ProxyModuleContext;
import com.aelion.aero.module.ServerSwitch;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Keeps a party together. When the leader enters a game, members who are in a lobby or on the
 * leader's server come along. Members in another round stay there and get a button to join.
 */
final class PartyTransfers {

    /** Time for everyone to arrive before members elsewhere are told where the leader is. */
    static final Duration ARRIVAL_TIME = Duration.ofSeconds(5);
    private static final Duration LEADER_ARRIVAL_TIME = Duration.ofSeconds(1);

    private final ProxyModuleContext context;
    private final Parties parties;
    private final Messages messages;
    /** Leaders whose party is being moved right now. */
    private final Set<UUID> moving = ConcurrentHashMap.newKeySet();
    /** Group whose join queue the party waits in, by leader. The queue moves everyone itself. */
    private final Map<UUID, String> queuedFor = new ConcurrentHashMap<>();

    PartyTransfers(ProxyModuleContext context, Parties parties, Messages messages) {
        this.context = context;
        this.parties = parties;
        this.messages = messages;
    }

    void onSwitch(ServerSwitch change) {
        UUID leader = change.player();
        Party party = parties.of(leader);
        if (change.cancelled() || party == null || !party.isLedBy(leader)) {
            return;
        }
        if (moving.contains(leader)) {
            if (!change.startedByAero()) {
                change.cancel();
                messages.send(leader, "move-running");
            } else {
                queuedFor.remove(leader);
            }
            return;
        }
        String queuedGroup = queuedFor.remove(leader);
        if (context.fleet().serverRole(change.to()) != ServerRole.BACKEND) {
            return;
        }
        FleetGroupSnapshot group = groupOf(change.to());
        if (change.startedByAero()) {
            // Never cancelled: Aero already holds a slot for the leader.
            if (group == null || !group.id().equals(queuedGroup)) {
                followLater(leader, change.from(), change.to());
            }
            tellOthersLater(leader, change.to());
            return;
        }
        List<UUID> together = new ArrayList<>();
        together.add(leader);
        together.addAll(followers(party, change.from()));
        if (together.size() == 1) {
            tellOthersLater(leader, change.to());
            return;
        }
        if (moving.add(leader)) {
            change.cancel();
            context.scheduler().run(() -> moveToServer(leader, together, change.to(), group));
        }
    }

    /** Bring members from the lobbies to the leader. Members in a round only get the button. */
    void warp(UUID leader) throws PartyException {
        Party party = parties.requireLedBy(leader);
        String server = context.serverOf(leader).orElse(null);
        if (server == null) {
            return;
        }
        List<UUID> lobby = new ArrayList<>();
        for (UUID member : elsewhere(party, server)) {
            if (inLobby(member)) {
                lobby.add(member);
            } else {
                offerJoin(party, member, server);
            }
        }
        if (lobby.isEmpty()) {
            throw new PartyException("warp-nobody");
        }
        bring(leader, lobby, server);
    }

    /** Move a member to the leader. */
    void join(UUID member) throws PartyException {
        Party party = parties.require(member);
        String server = context.serverOf(party.leader()).orElse(null);
        if (server == null) {
            throw new PartyException("not-online", "player", party.nameOf(party.leader()));
        }
        if (server.equals(context.serverOf(member).orElse(null))) {
            throw new PartyException("already-there");
        }
        bring(member, List.of(member), server);
    }

    private void moveToServer(UUID leader, List<UUID> together, String server, FleetGroupSnapshot group) {
        call(leader, () -> context.fleet().connectTogether(together, server), result -> {
            boolean noRoom = result.status() == Status.NO_CAPACITY || result.status() == Status.TOO_LARGE;
            if (noRoom && group != null) {
                together.forEach(player -> messages.send(
                        player, "move-other-round", "server", server, "size", together.size()));
                moveToGroup(leader, together, group);
                return;
            }
            moving.remove(leader);
            report(leader, together, server, result);
        });
    }

    private void moveToGroup(UUID leader, List<UUID> together, FleetGroupSnapshot group) {
        queuedFor.put(leader, group.id());
        call(leader, () -> context.fleet().transferTogether(together, group.id()), result -> {
            if (result.status() != Status.QUEUED) {
                queuedFor.remove(leader);
            }
            moving.remove(leader);
            report(leader, together, group.name(), result);
        });
    }

    /** Run a transfer. If it cannot start, the leader is told and can try again. */
    private void call(
            UUID leader,
            Supplier<CompletableFuture<GroupTransferResult>> transfer,
            Consumer<GroupTransferResult> then
    ) {
        CompletableFuture<GroupTransferResult> started;
        try {
            started = transfer.get();
        } catch (RuntimeException e) {
            started = CompletableFuture.failedFuture(e);
        }
        started.whenComplete((result, error) -> {
            if (error == null) {
                then.accept(result);
                return;
            }
            moving.remove(leader);
            queuedFor.remove(leader);
            context.logger().warn("Could not move a party", error);
            messages.send(leader, "move-failed");
        });
    }

    private void report(UUID asking, List<UUID> together, String target, GroupTransferResult result) {
        switch (result.status()) {
            case CONNECTED, PARTIAL -> {
                tellFailed(together, result);
                tellOthersLater(asking, result.server());
            }
            case QUEUED -> {
                // Aero's join queue tells every player itself.
            }
            case NO_CAPACITY -> messages.send(asking, "move-no-room", "server", target, "size", together.size());
            case TOO_LARGE -> messages.send(asking, "move-too-large");
            default -> messages.send(asking, "move-failed");
        }
    }

    private void tellFailed(List<UUID> together, GroupTransferResult result) {
        Party party = parties.of(together.get(0));
        if (party == null) {
            return;
        }
        String failed = together.stream()
                .filter(player -> result.players().get(player) == PlayerOutcome.FAILED)
                .map(party::nameOf)
                .filter(name -> name != null)
                .collect(Collectors.joining(", "));
        if (!failed.isEmpty()) {
            messages.sendAll(party, "move-left-behind", "players", failed);
        }
    }

    /** The leader was moved by Aero alone, for example from the join queue: bring the others after. */
    private void followLater(UUID leader, String from, String to) {
        context.scheduler().runLater(() -> {
            Party party = parties.of(leader);
            if (party == null || !party.isLedBy(leader) || !isOn(leader, to)) {
                return;
            }
            List<UUID> followers = followers(party, from);
            if (!followers.isEmpty()) {
                bring(leader, followers, to);
            }
        }, LEADER_ARRIVAL_TIME);
    }

    private void bring(UUID asking, List<UUID> players, String server) {
        call(asking, () -> context.fleet().connectTogether(players, server),
                result -> report(asking, players, server, result));
    }

    private void tellOthersLater(UUID leader, String server) {
        context.scheduler().runLater(() -> {
            Party party = parties.of(leader);
            if (party != null && party.isLedBy(leader) && isOn(leader, server)) {
                elsewhere(party, server).forEach(member -> offerJoin(party, member, server));
            }
        }, ARRIVAL_TIME);
    }

    private void offerJoin(Party party, UUID member, String server) {
        String text = messages.plain(
                "leader-elsewhere", "player", party.nameOf(party.leader()), "server", server);
        context.player(member).ifPresent(player -> player.send(ModuleText.of(messages.plain("prefix") + text)
                .append(messages.button("leader-elsewhere-join", "/party join"))));
    }

    /** Members who come along: those in a lobby and those on the server the leader leaves. */
    private List<UUID> followers(Party party, String leaderServer) {
        List<UUID> followers = new ArrayList<>();
        for (UUID member : party.ids()) {
            if (!party.isLedBy(member) && (isOn(member, leaderServer) || inLobby(member))) {
                followers.add(member);
            }
        }
        return followers;
    }

    private List<UUID> elsewhere(Party party, String server) {
        List<UUID> elsewhere = new ArrayList<>();
        for (UUID member : party.ids()) {
            if (!party.isLedBy(member) && context.serverOf(member).isPresent() && !isOn(member, server)) {
                elsewhere.add(member);
            }
        }
        return elsewhere;
    }

    private boolean isOn(UUID player, String server) {
        return context.serverOf(player).filter(server::equals).isPresent();
    }

    private boolean inLobby(UUID player) {
        ServerRole role = context.serverOf(player).map(context.fleet()::serverRole).orElse(ServerRole.UNKNOWN);
        return role == ServerRole.LOBBY || role == ServerRole.TRY;
    }

    /** Group of a server, or {@code null} if it has none. */
    private FleetGroupSnapshot groupOf(String server) {
        for (FleetGroupSnapshot group : context.fleet().listGroups()) {
            for (FleetServerSnapshot member : group.members()) {
                if (server.equalsIgnoreCase(member.proxyName()) || server.equalsIgnoreCase(member.name())) {
                    return group;
                }
            }
        }
        return null;
    }
}
