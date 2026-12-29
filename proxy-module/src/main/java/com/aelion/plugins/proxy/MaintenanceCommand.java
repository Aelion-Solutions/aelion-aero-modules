package com.aelion.plugins.proxy;

import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.module.ModuleCommand;
import com.aelion.aero.module.ModulePlayer;
import com.aelion.aero.module.ModuleSender;
import com.aelion.aero.module.ProxyModuleContext;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** {@code /maintenance}: close and open the network or a group, and edit the allow list. */
final class MaintenanceCommand {

    private static final List<String> SUBCOMMANDS = List.of("on", "off", "add", "remove", "list", "status");

    private final ProxyModuleContext context;
    private final Maintenance maintenance;
    private final Runnable disconnectOthers;
    private final Runnable rememberServers;

    MaintenanceCommand(ProxyModuleContext context, Maintenance maintenance,
            Runnable disconnectOthers, Runnable rememberServers) {
        this.context = context;
        this.maintenance = maintenance;
        this.disconnectOthers = disconnectOthers;
        this.rememberServers = rememberServers;
    }

    ModuleCommand command() {
        return ModuleCommand.named("maintenance")
                .permission(ProxyFeatures.COMMAND_PERMISSION)
                .completer(this::complete)
                .handler(this::run);
    }

    private void run(ModuleSender sender, String[] args) {
        String subcommand = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        String value = args.length < 2 ? "" : String.join(" ", Arrays.asList(args).subList(1, args.length)).strip();
        switch (subcommand) {
            case "on", "off" -> {
                boolean close = subcommand.equals("on");
                if (value.isEmpty()) {
                    switchNetwork(sender, close);
                } else {
                    switchGroup(sender, value, close);
                }
            }
            case "add", "remove" -> {
                if (value.isEmpty()) {
                    send(sender, "usage");
                } else if (!Maintenance.PLAYER_NAME.matcher(value).matches()) {
                    send(sender, "invalid-name");
                } else {
                    changeList(sender, value, subcommand.equals("add"));
                }
            }
            case "list" -> {
                List<String> names = maintenance.allowedNames();
                send(sender, "list", "count", names.size(), "players", String.join(", ", names));
            }
            case "status" -> {
                send(sender, maintenance.network() ? "status-closed" : "status-open");
                Map<String, String> groups = maintenance.groups();
                if (!groups.isEmpty()) {
                    send(sender, "status-groups", "groups", String.join(", ", groups.values()));
                }
            }
            default -> send(sender, "usage");
        }
    }

    private void switchNetwork(ModuleSender sender, boolean close) {
        change(sender, () -> maintenance.setNetwork(close), close ? "network-on" : "network-off");
        disconnectOthers.run();
    }

    private void switchGroup(ModuleSender sender, String wanted, boolean close) {
        // A closed group may be gone from the panel, so look there first when opening one.
        String[] group = close ? null : closedGroup(wanted);
        if (group == null) {
            group = panelGroup(wanted);
        }
        if (group == null) {
            send(sender, "unknown-group", "group", wanted);
            return;
        }
        String id = group[0];
        String name = group[1];
        change(sender, () -> close ? maintenance.closeGroup(id, name) : maintenance.openGroup(id),
                close ? "group-on" : "group-off", "group", name);
        rememberServers.run();
    }

    private String[] closedGroup(String wanted) {
        for (Map.Entry<String, String> group : maintenance.groups().entrySet()) {
            if (wanted.equalsIgnoreCase(group.getValue()) || wanted.equalsIgnoreCase(group.getKey())) {
                return new String[] {group.getKey(), group.getValue()};
            }
        }
        return null;
    }

    private String[] panelGroup(String wanted) {
        for (FleetGroupSnapshot group : context.fleet().listGroups()) {
            if (wanted.equalsIgnoreCase(group.name()) || wanted.equalsIgnoreCase(group.id())) {
                return new String[] {group.id(), group.name() == null ? group.id() : group.name()};
            }
        }
        return null;
    }

    private void changeList(ModuleSender sender, String wanted, boolean add) {
        if (add) {
            ModulePlayer online = context.player(wanted).orElse(null);
            UUID id = online == null ? null : online.id();
            String name = online == null ? wanted : online.name();
            change(sender, () -> maintenance.allow(id, name), "added", "player", name);
        } else {
            change(sender, () -> maintenance.disallow(wanted), "removed", "player", wanted);
            disconnectOthers.run();
        }
    }

    private interface Change {
        /** @return whether anything changed */
        boolean apply() throws IOException;
    }

    private void change(ModuleSender sender, Change change, String message, Object... values) {
        try {
            if (!change.apply()) {
                send(sender, "no-change");
                return;
            }
            send(sender, message, values);
        } catch (IOException e) {
            context.logger().warn("Could not save the maintenance settings", e);
            send(sender, message, values);
            send(sender, "not-saved");
        }
        context.logger().info(sender.name() + ": " + Texts.format(raw(message), values).replaceAll("§.", ""));
    }

    private void send(ModuleSender sender, String message, Object... values) {
        String text = Texts.format(raw(message), values);
        if (!text.isEmpty()) {
            sender.send(text);
        }
    }

    private String raw(String message) {
        return context.config().string("messages." + message, "");
    }

    private List<String> complete(ModuleSender sender, String[] args) {
        if (args.length <= 1) {
            return SUBCOMMANDS;
        }
        if (args.length > 2) {
            return List.of();
        }
        return switch (args[0].toLowerCase(Locale.ROOT)) {
            case "on" -> context.fleet().listGroups().stream().map(FleetGroupSnapshot::name).toList();
            case "off" -> List.copyOf(maintenance.groups().values());
            case "add" -> context.players().stream().map(ModuleSender::name).toList();
            case "remove" -> maintenance.allowedNames();
            default -> List.of();
        };
    }
}
