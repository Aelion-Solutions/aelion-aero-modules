package com.aelion.plugins.party;

import com.aelion.aero.module.AeroModule;
import com.aelion.aero.module.ModuleCommand;
import com.aelion.aero.module.ModulePlayer;
import com.aelion.aero.module.ModuleSender;
import com.aelion.aero.module.ModuleText;
import com.aelion.aero.module.ProxyModuleContext;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

/** {@code /party}: invite players, chat with them and enter games together. */
public final class PartyModule implements AeroModule<ProxyModuleContext> {

    private static final int LARGEST_PARTY = 100;
    private static final List<String> SUBCOMMANDS = List.of(
            "invite", "accept", "deny", "join", "warp", "list", "chat", "leave", "kick", "promote", "disband");

    /** Marks the latest disconnect of a member, so an older timer does not remove them. */
    private final Map<UUID, Object> disconnects = new ConcurrentHashMap<>();
    private ProxyModuleContext context;
    private Messages messages;
    private Parties parties;
    private PartyTransfers transfers;

    private final LongSupplier clockMs;

    /** Used by Aero. */
    public PartyModule() {
        this(System::currentTimeMillis);
    }

    PartyModule(LongSupplier clockMs) {
        this.clockMs = clockMs;
    }

    @Override
    public void enable(ProxyModuleContext context) {
        this.context = context;
        this.messages = new Messages(context);
        this.parties = new Parties(id -> context.player(id).isPresent(), clockMs);
        this.transfers = new PartyTransfers(context, parties, messages, clockMs);

        context.registerCommand(ModuleCommand.named("party")
                .completer(this::complete)
                .handler(this::run));
        try {
            context.registerCommand(ModuleCommand.named("p")
                    .handler((sender, args) -> run(sender, prepend("chat", args))));
        } catch (IllegalStateException e) {
            context.logger().warn("/p is already taken, party chat is only available as /party chat");
        }
        context.onServerSwitch(transfers::onSwitch);
        context.onDisconnect(this::onDisconnect);
    }

    private void run(ModuleSender sender, String[] args) {
        if (!(sender instanceof ModulePlayer player)) {
            messages.send(sender, "players-only");
            return;
        }
        try {
            dispatch(player, args);
        } catch (PartyException e) {
            messages.send(player, e.key(), e.values());
        }
    }

    private void dispatch(ModulePlayer player, String[] args) throws PartyException {
        String subcommand = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String name = args.length > 1 ? args[1] : null;
        switch (subcommand) {
            case "accept" -> accept(player, name);
            case "deny" -> deny(player, name);
            case "join" -> transfers.join(player.id());
            case "warp" -> transfers.warp(player.id());
            case "list" -> list(player);
            case "leave" -> {
                parties.require(player.id());
                remove(player.id(), "left");
            }
            case "disband" -> {
                Party party = parties.disband(player.id());
                messages.sendAll(party, "disbanded");
                party.ids().forEach(this::leaveQueue);
            }
            case "chat" -> chat(player, String.join(" ", Arrays.asList(args).subList(1, args.length)));
            case "invite", "kick", "promote" -> {
                if (name == null) {
                    messages.send(player, "usage");
                } else if (subcommand.equals("invite")) {
                    invite(player, name);
                } else {
                    changeMember(player, name, subcommand.equals("kick"));
                }
            }
            default -> messages.send(player, "usage");
        }
    }

    private void invite(ModulePlayer player, String name) throws PartyException {
        ModulePlayer invited = context.player(name)
                .orElseThrow(() -> new PartyException("not-online", "player", clean(name)));
        long ttlMs = 1000L * Math.max(5, context.config().integer("invite-seconds", 60));
        parties.invite(player.id(), player.name(), invited.id(), invited.name(), limitOf(player.id()), ttlMs);
        messages.send(player, "invite-sent", "player", invited.name());
        invited.send(ModuleText.of(
                        messages.plain("prefix") + messages.plain("invite-received", "player", player.name()))
                .append(messages.button("invite-accept", "/party accept " + player.name()))
                .append(" ")
                .append(messages.button("invite-deny", "/party deny " + player.name())));
    }

    private void accept(ModulePlayer player, String inviter) throws PartyException {
        Party party = parties.accept(player.id(), player.name(), inviter, this::limitOf);
        messages.sendAll(party, "joined", "player", player.name());
    }

    private void deny(ModulePlayer player, String inviterName) throws PartyException {
        UUID inviter = parties.decline(player.id(), inviterName);
        messages.send(player, "invite-declined-self");
        messages.send(inviter, "invite-declined", "player", player.name());
    }

    private void changeMember(ModulePlayer leader, String name, boolean kick) throws PartyException {
        Party party = parties.requireLedBy(leader.id());
        UUID member = party.find(name);
        if (member == null) {
            throw new PartyException("not-member", "player", clean(name));
        }
        if (member.equals(leader.id())) {
            throw new PartyException("invite-self");
        }
        if (kick) {
            remove(member, "kicked");
            messages.send(member, "kicked-self");
        } else {
            messages.sendAll(parties.promote(leader.id(), member), "promoted", "player", party.nameOf(member));
        }
    }

    /** Remove a member and tell the others why. */
    private void remove(UUID member, String reason) {
        Parties.Departure departure = parties.remove(member);
        if (departure == null) {
            return;
        }
        leaveQueue(member);
        String name = departure.before().nameOf(member);
        if (reason.equals("left")) {
            messages.send(member, reason, "player", name);
        }
        for (UUID other : departure.before().ids()) {
            if (!other.equals(member)) {
                messages.send(other, reason, "player", name);
                if (departure.disbanded()) {
                    messages.send(other, "disbanded");
                }
            }
        }
        if (departure.leaderChanged()) {
            Party after = departure.after();
            messages.sendAll(after, "promoted", "player", after.nameOf(after.leader()));
        }
    }

    /** Someone who is not in the party any more must not be moved along from the queue. */
    private void leaveQueue(UUID player) {
        try {
            context.fleet().leaveJoinQueue(player);
        } catch (RuntimeException e) {
            context.logger().warn("Could not take a player out of the join queue", e);
        }
    }

    private void list(ModulePlayer player) throws PartyException {
        Party party = parties.require(player.id());
        String members = party.ids().stream()
                .map(id -> (context.player(id).isPresent() ? "§a" : "§8")
                        + party.nameOf(id) + (party.isLedBy(id) ? " §6★" : ""))
                .collect(Collectors.joining("§7, "));
        messages.send(player, "list",
                "size", party.size(), "max", limitOf(party.leader()), "members", members);
    }

    private void chat(ModulePlayer player, String text) throws PartyException {
        Party party = parties.require(player.id());
        if (text.isBlank()) {
            messages.send(player, "usage");
            return;
        }
        String line = messages.plain("chat", "player", player.name(), "text", clean(text));
        party.ids().forEach(id -> context.player(id).ifPresent(member -> member.send(line)));
    }

    private void onDisconnect(UUID player) {
        if (context.player(player).isPresent()) {
            // An older connection of a player who is still here.
            return;
        }
        transfers.onDisconnect(player);
        Party party = parties.of(player);
        if (party == null) {
            return;
        }
        int seconds = context.config().integer("reconnect-seconds", 120);
        if (seconds <= 0) {
            remove(player, "left");
            return;
        }
        messages.sendAll(party, "disconnected", "player", party.nameOf(player));
        Object disconnect = new Object();
        disconnects.put(player, disconnect);
        context.scheduler().runLater(() -> {
            if (disconnects.remove(player, disconnect) && context.player(player).isEmpty()) {
                remove(player, "left");
            }
        }, Duration.ofSeconds(seconds));
    }

    private int limitOf(UUID leader) {
        int normal = Math.max(2, context.config().integer("max-size", 8));
        return context.player(leader)
                .map(player -> Math.max(normal, player.permissionLimit("aelion.party.size", normal, LARGEST_PARTY)))
                .orElse(normal);
    }

    private List<String> complete(ModuleSender sender, String[] args) {
        if (args.length <= 1) {
            return SUBCOMMANDS;
        }
        if (args.length > 2 || !(sender instanceof ModulePlayer player)) {
            return List.of();
        }
        return switch (args[0].toLowerCase(Locale.ROOT)) {
            case "invite" -> context.players().stream().map(ModuleSender::name).toList();
            case "kick", "promote" -> {
                Party party = parties.of(player.id());
                yield party == null ? List.of() : new ArrayList<>(party.members().values());
            }
            default -> List.of();
        };
    }

    /** Players must not colour text that others see. */
    private static String clean(String text) {
        return text.replace("§", "");
    }

    private static String[] prepend(String first, String[] args) {
        List<String> all = new ArrayList<>(List.of(first));
        all.addAll(Arrays.asList(args));
        return all.toArray(new String[0]);
    }
}
