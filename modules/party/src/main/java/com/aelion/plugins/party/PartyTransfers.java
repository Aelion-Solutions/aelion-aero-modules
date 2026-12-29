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
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Keeps a party together. When the leader enters a game, members who are in a lobby or on the
 * leader's server come along. Members in another round stay there and get a button to join.
 */
final class PartyTransfers {

    /** Time for everyone to arrive before members elsewhere are told where the leader is. */
    private static final Duration ARRIVAL_TIME = Duration.ofSeconds(5);
    private static final Duration CHECK_INTERVAL = Duration.ofSeconds(1);
    private static final int ARRIVAL_CHECKS = 30;
    /** After this the leader can move again, even if a member is still connecting. */
    private static final long MOVE_LOCK_MS = 20_000L;
    private static final long AERO_MOVE_MS = 40_000L;

    /** A running move of a whole party. */
    private static final class Move {
        final long startedAt;
        final List<UUID> players;
        /** Server the leader is sent to, known once Aero picked it. */
        volatile String target;

        Move(long startedAt, List<UUID> players) {
            this.startedAt = startedAt;
            this.players = players;
        }
    }

    /** Aero is sending a player to a server. */
    private record AeroMove(String to, long startedAt) {
    }

    private final ProxyModuleContext context;
    private final Parties parties;
    private final Messages messages;
    private final LongSupplier clockMs;
    /** Moves by leader, so a second click does not start another one. */
    private final Map<UUID, Move> moves = new ConcurrentHashMap<>();
    /** Members Aero is sending somewhere itself, for example a party that waited in the queue. */
    private final Map<UUID, AeroMove> aeroMoves = new ConcurrentHashMap<>();

    PartyTransfers(ProxyModuleContext context, Parties parties, Messages messages, LongSupplier clockMs) {
        this.clockMs = clockMs;
        this.context = context;
        this.parties = parties;
        this.messages = messages;
    }

    void onSwitch(ServerSwitch change) {
        UUID leader = change.player();
        Party party = parties.of(leader);
        if (change.cancelled() || party == null) {
            return;
        }
        long now = clockMs.getAsLong();
        if (change.startedByAero()) {
            aeroMoves.put(leader, new AeroMove(change.to(), now));
        } else {
            aeroMoves.remove(leader);
        }
        if (!party.isLedBy(leader)) {
            return;
        }
        Move running = moves.get(leader);
        if (running != null && !change.startedByAero()
                && now - running.startedAt < MOVE_LOCK_MS && !change.from().equals(running.target)) {
            change.cancel();
            messages.send(leader, "move-running");
            return;
        }
        List<UUID> moving = List.of();
        if (running != null && change.startedByAero()) {
            if (running.target == null || running.target.equals(change.to())) {
                // The move takes care of its own players and reports who was left behind.
                moving = running.players;
            }
            running.target = change.to();
        }
        if (context.fleet().serverRole(change.to()) != ServerRole.BACKEND) {
            return;
        }
        if (change.startedByAero()) {
            // Never cancelled: Aero already holds a slot for the leader.
            afterArrival(leader, change.from(), change.to(), moving, ARRIVAL_CHECKS);
            return;
        }
        List<UUID> together = new ArrayList<>();
        together.add(leader);
        together.addAll(followers(party, change.from()));
        if (together.size() == 1) {
            afterArrival(leader, change.from(), change.to(), List.of(), ARRIVAL_CHECKS);
            return;
        }
        Move move = new Move(now, together);
        change.cancel();
        boolean first = running == null
                ? moves.putIfAbsent(leader, move) == null
                : moves.replace(leader, running, move);
        if (!first) {
            return;
        }
        context.scheduler().run(() -> moveToServer(leader, move, together, change.to()));
    }

    /** Forget a player who left the proxy. */
    void onDisconnect(UUID player) {
        moves.remove(player);
        aeroMoves.remove(player);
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

    private void moveToServer(UUID leader, Move move, List<UUID> together, String server) {
        call(leader, move, () -> context.fleet().connectTogether(together, server), result -> {
            boolean noRoom = result.status() == Status.NO_CAPACITY || result.status() == Status.TOO_LARGE;
            FleetGroupSnapshot group = noRoom ? groupOf(server) : null;
            if (group != null) {
                together.forEach(player -> messages.send(
                        player, "move-other-round", "server", server, "size", together.size()));
                moveToGroup(leader, move, together, group);
                return;
            }
            moves.remove(leader, move);
            report(leader, together, server, result);
        });
    }

    private void moveToGroup(UUID leader, Move move, List<UUID> together, FleetGroupSnapshot group) {
        call(leader, move, () -> context.fleet().transferTogether(together, group.id()), result -> {
            moves.remove(leader, move);
            report(leader, together, group.name(), result);
        });
    }

    /** Run a transfer. If it cannot start, the player who asked is told and can try again. */
    private void call(
            UUID asking,
            Move move,
            Supplier<CompletableFuture<GroupTransferResult>> transfer,
            Consumer<GroupTransferResult> then
    ) {
        CompletableFuture<GroupTransferResult> started;
        try {
            started = transfer.get();
        } catch (RuntimeException e) {
            started = CompletableFuture.failedFuture(e);
        }
        started.thenAccept(then).exceptionally(error -> {
            if (move != null) {
                moves.remove(asking, move);
            }
            context.logger().warn("Could not move a party", error);
            messages.send(asking, "move-failed");
            return null;
        });
    }

    private void report(UUID asking, List<UUID> together, String target, GroupTransferResult result) {
        switch (result.status()) {
            case CONNECTED, PARTIAL -> tellFailed(together, result);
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
                .filter(player -> !party.isLedBy(player) && result.players().get(player) == PlayerOutcome.FAILED)
                .map(party::nameOf)
                .filter(name -> name != null)
                .collect(Collectors.joining(", "));
        if (result.players().get(party.leader()) == PlayerOutcome.FAILED) {
            messages.sendAll(party, "move-leader-failed", "player", party.nameOf(party.leader()));
        }
        if (!failed.isEmpty()) {
            messages.sendAll(party, "move-left-behind", "players", failed);
        }
    }

    /**
     * Once the leader has arrived, bring members Aero is not moving already. Whoever is still
     * elsewhere a little later gets the button.
     *
     * @param moving players in the move that brought the leader here
     */
    private void afterArrival(UUID leader, String from, String to, List<UUID> moving, int checksLeft) {
        context.scheduler().runLater(() -> {
            Party party = parties.of(leader);
            if (party == null || !party.isLedBy(leader)) {
                return;
            }
            Optional<String> server = context.serverOf(leader);
            if (server.filter(to::equals).isEmpty()) {
                // Between two servers the player is online but on neither.
                boolean onTheWay = context.player(leader).isPresent()
                        && (server.isEmpty() || server.get().equals(from));
                if (checksLeft > 1 && onTheWay) {
                    afterArrival(leader, from, to, moving, checksLeft - 1);
                }
                return;
            }
            List<UUID> followers = followers(party, from);
            followers.removeIf(member -> moving.contains(member) || isOnItsWay(member, to));
            if (!followers.isEmpty()) {
                bring(leader, followers, to);
            }
            tellOthersLater(leader, to);
        }, CHECK_INTERVAL);
    }

    private boolean isOnItsWay(UUID member, String server) {
        AeroMove move = aeroMoves.get(member);
        return isOn(member, server) || move != null
                && move.to.equals(server) && clockMs.getAsLong() - move.startedAt < AERO_MOVE_MS;
    }

    private void bring(UUID asking, List<UUID> players, String server) {
        call(asking, null, () -> context.fleet().connectTogether(players, server),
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
