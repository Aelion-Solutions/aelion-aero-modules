package com.aelion.plugins.proxy;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.aero.api.FleetSnapshot;
import com.aelion.aero.api.ServerRole;
import com.aelion.aero.module.ModuleCommand;
import com.aelion.aero.module.ModuleConfig;
import com.aelion.aero.module.ModuleLogger;
import com.aelion.aero.module.ModulePlayer;
import com.aelion.aero.module.ModuleScheduler;
import com.aelion.aero.module.ModuleSender;
import com.aelion.aero.module.ModuleTask;
import com.aelion.aero.module.ModuleText;
import com.aelion.aero.module.ProxyModuleContext;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/** A proxy with one group {@code Sky Wars} and one server without a group. */
final class FakeProxy implements ProxyFeatures.Platform {

    static final class Sender implements ModulePlayer {
        final UUID id = UUID.randomUUID();
        final Set<String> permissions = new HashSet<>();
        final List<String> received = new ArrayList<>();
        String name;
        String server = "lobby";
        String header;
        String footer;

        Sender(String name) {
            this.name = name;
        }

        @Override
        public UUID id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public boolean hasPermission(String permission) {
            return permissions.contains(permission);
        }

        @Override
        public void send(ModuleText text) {
            received.add(text.legacyText());
        }
    }

    final Map<UUID, Sender> players = new LinkedHashMap<>();
    final Map<UUID, String> disconnected = new HashMap<>();
    final Map<String, Object> settings = new HashMap<>();
    final List<FleetServerSnapshot> servers = new ArrayList<>();
    final List<String> warnings = new ArrayList<>();
    final Sender console = new Sender("CONSOLE");
    final ProxyFeatures features;
    private final Path folder;
    final List<String> registered = new ArrayList<>(List.of("lobby", "sky1"));
    private Consumer<FleetSnapshot> onFleet;
    private Runnable refresh;
    private ModuleCommand command;

    FakeProxy(Path folder) throws IOException {
        this.folder = folder;
        settings.put("maintenance.kick-text", List.of("&cClosed", "Come back later"));
        settings.put("server-list.maintenance-text", List.of("&cClosed"));
        settings.put("server-list.maintenance-version", "&cMaintenance");
        settings.put("tab-list.header", List.of("{server}", "{group}"));
        settings.put("tab-list.footer", List.of("{online}/{max}"));
        addServer("Lobby", "lobby", null, null);
        addServer("Sky 1", "sky1", "g1", "Sky Wars");
        features = new ProxyFeatures(context(), this);
        features.enable();
    }

    void addServer(String name, String proxyName, String groupId, String groupName) {
        servers.add(new FleetServerSnapshot("id-" + proxyName, name, "RUNNING", "PAPER", "online", 0, 20,
                groupId, groupName, true, proxyName, null, null, null, null));
    }

    Sender join(String name) {
        Sender player = new Sender(name);
        players.put(player.id, player);
        return player;
    }

    String login(Sender player) {
        return features.refuseLogin(player.id, player.name, player::hasPermission);
    }

    String connect(Sender player, String server) {
        return features.refuseServer(player.id, player.name, player::hasPermission, server);
    }

    /** @return the first message the sender gets */
    String run(Sender sender, String line) throws Exception {
        sender.received.clear();
        command.handler().run(sender, line.isEmpty() ? new String[0] : line.split(" "));
        return sender.received.isEmpty() ? null : sender.received.get(0);
    }

    List<String> complete(String... args) throws Exception {
        return command.completer().complete(console, args);
    }

    void refreshTabList() {
        refresh.run();
    }

    @Override
    public void disconnect(UUID player, String text) {
        players.remove(player);
        disconnected.put(player, text);
    }

    @Override
    public void showTabList(UUID player, String header, String footer) {
        players.get(player).header = header;
        players.get(player).footer = footer;
    }

    @Override
    public int ownPlayerLimit() {
        return 500;
    }

    @Override
    public Collection<String> servers() {
        return registered;
    }

    /** The panel answers. */
    void updateFleet() {
        onFleet.accept(snapshot());
    }

    private FleetSnapshot snapshot() {
        return new FleetSnapshot(servers, List.of(), servers.isEmpty() ? 0 : 1);
    }

    @SuppressWarnings("unchecked")
    private static Consumer<FleetSnapshot> listener(Object listener) {
        return (Consumer<FleetSnapshot>) listener;
    }

    /** Implements only the methods given here; every other call fails the test. */
    private static <T> T fake(Class<T> type, Map<String, Function<Object[], Object>> methods) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (self, method, args) -> {
            Function<Object[], Object> found = methods.get(method.getName());
            if (found == null) {
                throw new UnsupportedOperationException(method.toString());
            }
            return found.apply(args);
        }));
    }

    private ProxyModuleContext context() {
        AeroFleetService fleet = fake(AeroFleetService.class, Map.of(
                "listServers", args -> servers,
                "snapshot", args -> snapshot(),
                "serverRole", args -> args[0].toString().startsWith("lobby") ? ServerRole.LOBBY : ServerRole.BACKEND,
                "addFleetListener", args -> {
                    onFleet = listener(args[0]);
                    return null;
                },
                "listGroups", args -> List.of(new FleetGroupSnapshot(
                        "g1", "Sky Wars", "ACTIVE", 0, 0, 1, "online", List.of()))));
        ModuleConfig config = fake(ModuleConfig.class, Map.of(
                "string", args -> settings.get(args[0]) instanceof String text ? text
                        : args[0].toString().startsWith("messages.") ? args[0].toString().substring(9) : args[1],
                "strings", args -> settings.get(args[0]) instanceof List<?> list ? list : List.of(),
                "integer", args -> settings.getOrDefault(args[0], args[1]),
                "bool", args -> settings.getOrDefault(args[0], args[1])));
        ModuleScheduler scheduler = fake(ModuleScheduler.class, Map.of("runRepeating", args -> {
            refresh = (Runnable) args[0];
            return fake(ModuleTask.class, Map.of("cancel", none -> refresh = null));
        }));
        ModuleLogger logger = fake(ModuleLogger.class, Map.of(
                "info", args -> null,
                "warn", args -> warnings.add(args[0].toString())));
        Map<String, Function<Object[], Object>> methods = new HashMap<>();
        methods.put("fleet", args -> fleet);
        methods.put("config", args -> config);
        methods.put("scheduler", args -> scheduler);
        methods.put("logger", args -> logger);
        methods.put("dataFolder", args -> folder);
        methods.put("players", args -> (Collection<ModulePlayer>) List.<ModulePlayer>copyOf(players.values()));
        methods.put("player", args -> players.values().stream()
                .filter(player -> player.id.equals(args[0]) || player.name.equalsIgnoreCase(args[0].toString()))
                .findFirst());
        methods.put("serverOf", args -> Optional.ofNullable(players.get(args[0]).server));
        methods.put("registerCommand", args -> command = (ModuleCommand) args[0]);
        return fake(ProxyModuleContext.class, methods);
    }
}
