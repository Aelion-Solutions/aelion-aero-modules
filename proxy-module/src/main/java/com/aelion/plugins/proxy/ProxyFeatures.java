package com.aelion.plugins.proxy;

import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.aero.module.ModulePlayer;
import com.aelion.aero.module.ModuleTask;
import com.aelion.aero.module.ProxyModuleContext;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Everything that works the same on every proxy type. */
final class ProxyFeatures {

    static final String COMMAND_PERMISSION = "aelion.proxy.maintenance";
    private static final String JOIN_FULL_PERMISSION = "aelion.proxy.join-full";
    /** Aero's own nodes for its drain and maintenance checks. */
    private static final List<String> BYPASS_PERMISSIONS = List.of(
            COMMAND_PERMISSION, "aelion.aero.maintenance.bypass", "aelion.aero.admin");

    /** What only the proxy itself can do. Texts have {@code §} codes. */
    interface Platform {

        void disconnect(UUID player, String text);

        void showTabList(UUID player, String header, String footer);

        /** @return player limit from the proxy's own settings */
        int ownPlayerLimit();
    }

    /**
     * @param text    text to show, or {@code null} for the proxy's own
     * @param version text in place of the player numbers, or {@code null} to show them
     * @param max     player limit to show
     */
    record ServerList(String text, String version, int max) {
    }

    private final ProxyModuleContext context;
    private final Platform platform;
    private final Maintenance maintenance;
    private ModuleTask tabListTask;

    ProxyFeatures(ProxyModuleContext context, Platform platform) {
        this.context = context;
        this.platform = platform;
        this.maintenance = new Maintenance(
                context.dataFolder().resolve("maintenance.txt"), message -> context.logger().warn(message));
    }

    void enable() throws IOException {
        maintenance.load();
        context.registerCommand(new MaintenanceCommand(context, maintenance, this::disconnectOthers).command());
        startTabList();
        if (maintenance.network()) {
            context.logger().info("The network is in maintenance");
        }
    }

    void reload() throws IOException {
        maintenance.load();
        startTabList();
        disconnectOthers();
    }

    void disable() {
        clearTabList();
    }

    ServerList serverList(int online, int ownMax) {
        int max = limitOr(ownMax);
        boolean closed = maintenance.network();
        String version = closed ? text("server-list.maintenance-version", "online", online, "max", max) : "";
        String text = text(closed ? "server-list.maintenance-text" : "server-list.text", "online", online, "max", max);
        return new ServerList(text.isEmpty() ? null : text, version.isEmpty() ? null : version, max);
    }

    /** @return why the player may not join the proxy, or {@code null} if they may */
    String refuseLogin(UUID id, String name, Predicate<String> hasPermission) {
        if (maintenance.network() && !mayPass(id, name, hasPermission)) {
            return kickText();
        }
        int limit = limitOr(0);
        if (limit > 0) {
            long others = context.players().stream().filter(player -> !player.id().equals(id)).count();
            if (others >= limit && !hasPermission.test(JOIN_FULL_PERMISSION)) {
                return text("messages.full");
            }
        }
        return null;
    }

    /** @return why the player may not go to the server, or {@code null} if they may */
    String refuseServer(UUID id, String name, Predicate<String> hasPermission, String server) {
        Map<String, String> closed = maintenance.groups();
        if (closed.isEmpty()) {
            return null;
        }
        FleetServerSnapshot target = findServer(server);
        if (target == null || !closed.containsKey(target.groupId()) || mayPass(id, name, hasPermission)) {
            return null;
        }
        return text("messages.group-closed", "group", closed.get(target.groupId()));
    }

    private boolean mayPass(UUID id, String name, Predicate<String> hasPermission) {
        return maintenance.isAllowed(id, name) || BYPASS_PERMISSIONS.stream().anyMatch(hasPermission);
    }

    /** Disconnect everyone who may not be here while the network is closed. */
    private void disconnectOthers() {
        if (!maintenance.network() || !context.config().bool("maintenance.disconnect-players", true)) {
            return;
        }
        String text = kickText();
        for (ModulePlayer player : context.players()) {
            if (!mayPass(player.id(), player.name(), player::hasPermission)) {
                platform.disconnect(player.id(), text);
            }
        }
    }

    private String kickText() {
        return text("maintenance.kick-text");
    }

    private int limitOr(int fallback) {
        int limit = context.config().integer("server-list.player-limit", 0);
        return limit > 0 ? limit : fallback;
    }

    private String text(String path, Object... values) {
        return Texts.format(String.join("\n", Texts.lines(context.config(), path)), values);
    }

    private synchronized void startTabList() {
        if (tabListTask != null) {
            tabListTask.cancel();
            tabListTask = null;
        }
        if (!tabListEnabled()) {
            clearTabList();
            return;
        }
        Duration period = Duration.ofSeconds(Math.max(1, context.config().integer("tab-list.refresh-seconds", 5)));
        tabListTask = context.scheduler().runRepeating(
                () -> context.players().forEach(player -> showTabList(player.id(), player.name())),
                Duration.ZERO, period);
    }

    private boolean tabListEnabled() {
        return context.config().bool("tab-list.enabled", true);
    }

    private void clearTabList() {
        context.players().forEach(player -> platform.showTabList(player.id(), "", ""));
    }

    void showTabList(UUID id, String name) {
        if (!tabListEnabled()) {
            return;
        }
        context.serverOf(id).ifPresent(server -> {
            FleetServerSnapshot known = findServer(server);
            String group = known == null || known.groupName() == null ? "" : known.groupName();
            Object[] values = {
                "player", name,
                "server", known == null || known.name() == null ? server : known.name(),
                "group", group,
                "online", context.players().size(),
                "max", limitOr(platform.ownPlayerLimit())
            };
            platform.showTabList(id, tabListText("header", group, values), tabListText("footer", group, values));
        });
    }

    private String tabListText(String part, String group, Object... values) {
        List<String> lines = new ArrayList<>(Texts.lines(context.config(), "tab-list." + part));
        if (group.isEmpty()) {
            lines.removeIf(line -> line.contains("{group}"));
        }
        return Texts.format(String.join("\n", lines), values);
    }

    private FleetServerSnapshot findServer(String proxyName) {
        String wanted = plainName(proxyName);
        for (FleetServerSnapshot server : context.fleet().listServers()) {
            if (wanted.equals(plainName(server.proxyName()))) {
                return server;
            }
        }
        return null;
    }

    /** Name as Aero registers it on the proxy. */
    private static String plainName(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
    }
}
