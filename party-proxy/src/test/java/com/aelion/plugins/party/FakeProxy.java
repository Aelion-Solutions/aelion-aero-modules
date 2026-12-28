package com.aelion.plugins.party;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.aero.api.GroupTransferResult;
import com.aelion.aero.api.GroupTransferResult.PlayerOutcome;
import com.aelion.aero.api.GroupTransferResult.Status;
import com.aelion.aero.api.ServerRole;
import com.aelion.aero.module.ModuleCommand;
import com.aelion.aero.module.ModuleConfig;
import com.aelion.aero.module.ModuleLogger;
import com.aelion.aero.module.ModulePlayer;
import com.aelion.aero.module.ModuleScheduler;
import com.aelion.aero.module.ModuleTask;
import com.aelion.aero.module.ModuleText;
import com.aelion.aero.module.ProxyModuleContext;
import com.aelion.aero.module.ServerSwitch;
import java.lang.reflect.Proxy;
import java.time.Duration;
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
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * A proxy with lobbies named {@code lobby-*} and rounds of the group {@code skywars} named
 * {@code sky-*}. Transfers work like Aero's and also call the switch handler. Messages are the
 * message keys followed by their values.
 */
final class FakeProxy {

    record Task(long dueMs, Runnable run) {
    }

    /** Online, but no longer on the old server and not yet on the new one. */
    static final String BETWEEN = "(between)";

    final Map<String, FakePlayer> players = new LinkedHashMap<>();
    final Map<String, Integer> freeSlots = new HashMap<>();
    final Map<String, Integer> settings = new HashMap<>();
    final Set<String> failing = new HashSet<>();
    final List<List<String>> queued = new ArrayList<>();
    final List<String> warnings = new ArrayList<>();
    /** Players whose connection to the new server takes until {@link #finishConnecting}. */
    final Set<String> slow = new HashSet<>();
    final List<String> leftQueue = new ArrayList<>();
    boolean transfersBroken;
    private Runnable finishConnecting;

    private final Map<String, ModuleCommand> commands = new HashMap<>();
    private final List<Task> tasks = new ArrayList<>();
    private long nowMs;
    private Consumer<ServerSwitch> onSwitch;
    private Consumer<UUID> onDisconnect;

    FakeProxy() {
        new PartyModule(() -> nowMs).enable(context());
    }

    FakePlayer join(String name, String server) {
        FakePlayer player = players.computeIfAbsent(name, FakePlayer::new);
        player.server = server;
        return player;
    }

    void leave(FakePlayer player) {
        player.server = null;
        onDisconnect.accept(player.id);
    }

    /** The player asks for a server by themselves, for example with a sign. */
    void click(FakePlayer player, String server) {
        change(player, server, false);
        advance(0);
    }

    /** Aero moves the player, for example from the queue. */
    void moveByAero(FakePlayer player, String server) {
        change(player, server, true);
    }

    void finishConnecting() {
        finishConnecting.run();
    }

    void advance(int seconds) {
        long end = nowMs + seconds * 1000L;
        for (Task next = nextTask(end); next != null; next = nextTask(end)) {
            tasks.remove(next);
            nowMs = Math.max(nowMs, next.dueMs);
            next.run.run();
        }
        nowMs = end;
    }

    private Task nextTask(long end) {
        return tasks.stream().filter(task -> task.dueMs <= end)
                .min(java.util.Comparator.comparingLong(Task::dueMs)).orElse(null);
    }

    private void change(FakePlayer player, String server, boolean byAero) {
        boolean[] cancelled = new boolean[1];
        String from = player.server;
        onSwitch.accept(new ServerSwitch() {
            @Override
            public UUID player() {
                return player.id;
            }

            @Override
            public String from() {
                return from;
            }

            @Override
            public String to() {
                return server;
            }

            @Override
            public boolean startedByAero() {
                return byAero;
            }

            @Override
            public void cancel() {
                cancelled[0] = true;
            }

            @Override
            public boolean cancelled() {
                return cancelled[0];
            }
        });
        if (!cancelled[0] && !slow.contains(player.name)) {
            player.server = server;
        }
    }

    private CompletableFuture<GroupTransferResult> connect(Collection<UUID> ids, String server) {
        if (transfersBroken) {
            throw new IllegalStateException("not allowed");
        }
        if (freeSlots.getOrDefault(server, 0) < ids.size()) {
            return done(Status.NO_CAPACITY, null, ids, PlayerOutcome.NOT_MOVED);
        }
        Map<UUID, PlayerOutcome> outcomes = new LinkedHashMap<>();
        for (UUID id : ids) {
            FakePlayer player = byId(id);
            boolean fails = failing.contains(player.name);
            if (!fails) {
                change(player, server, true);
            }
            outcomes.put(id, fails ? PlayerOutcome.FAILED : PlayerOutcome.CONNECTED);
        }
        Status status = outcomes.containsValue(PlayerOutcome.FAILED) ? Status.PARTIAL : Status.CONNECTED;
        CompletableFuture<GroupTransferResult> result = new CompletableFuture<>();
        finishConnecting = () -> result.complete(new GroupTransferResult(status, server, outcomes));
        if (ids.stream().noneMatch(id -> slow.contains(byId(id).name))) {
            finishConnecting();
        }
        return result;
    }

    private CompletableFuture<GroupTransferResult> transfer(Collection<UUID> ids) {
        for (String server : freeSlots.keySet().stream().sorted().toList()) {
            if (server.startsWith("sky-") && freeSlots.get(server) >= ids.size()) {
                return connect(ids, server);
            }
        }
        queued.add(ids.stream().map(id -> byId(id).name).toList());
        return done(Status.QUEUED, null, ids, PlayerOutcome.QUEUED);
    }

    private static CompletableFuture<GroupTransferResult> done(
            Status status, String server, Collection<UUID> ids, PlayerOutcome outcome) {
        Map<UUID, PlayerOutcome> outcomes = new LinkedHashMap<>();
        ids.forEach(id -> outcomes.put(id, outcome));
        return CompletableFuture.completedFuture(new GroupTransferResult(status, server, outcomes));
    }

    private FakePlayer byId(UUID id) {
        return players.values().stream().filter(player -> player.id.equals(id)).findFirst().orElse(null);
    }

    private Optional<ModulePlayer> online(FakePlayer player) {
        return Optional.<ModulePlayer>ofNullable(player).filter(found -> ((FakePlayer) found).server != null);
    }

    @SuppressWarnings("unchecked")
    private ProxyModuleContext context() {
        return stub(ProxyModuleContext.class, (method, args) -> switch (method) {
            case "registerCommand" -> {
                ModuleCommand command = (ModuleCommand) args[0];
                yield commands.put(command.name(), command);
            }
            case "onServerSwitch" -> {
                onSwitch = (Consumer<ServerSwitch>) args[0];
                yield null;
            }
            case "onDisconnect" -> {
                onDisconnect = (Consumer<UUID>) args[0];
                yield null;
            }
            case "player" -> online(args[0] instanceof UUID id ? byId(id) : players.get((String) args[0]));
            case "players" -> new ArrayList<ModulePlayer>(players.values());
            case "serverOf" -> Optional.ofNullable(byId((UUID) args[0]))
                    .map(player -> player.server).filter(server -> !server.equals(BETWEEN));
            case "config" -> stub(ModuleConfig.class, (name, values) -> name.equals("integer")
                    ? settings.getOrDefault((String) values[0], (Integer) values[1])
                    : text((String) values[0]));
            case "logger" -> stub(ModuleLogger.class, (name, values) -> warnings.add((String) values[0]));
            case "scheduler" -> stub(ModuleScheduler.class, (name, values) -> {
                long delay = values.length > 1 ? ((Duration) values[1]).toMillis() : 0;
                tasks.add(new Task(nowMs + delay, (Runnable) values[0]));
                return stub(ModuleTask.class, (ignored, none) -> null);
            });
            case "fleet" -> stub(AeroFleetService.class, (name, values) -> switch (name) {
                case "serverRole" -> ((String) values[0]).startsWith("lobby") ? ServerRole.LOBBY : ServerRole.BACKEND;
                case "connectTogether" -> connect((Collection<UUID>) values[0], (String) values[1]);
                case "transferTogether" -> transfer((Collection<UUID>) values[0]);
                case "leaveJoinQueue" -> leftQueue.add(byId((UUID) values[0]).name);
                case "listGroups" -> List.of(new FleetGroupSnapshot("g1", "skywars", "running", 0, 0, 2, "running",
                        List.of(server("sky-1"), server("sky-2"))));
                default -> throw new UnsupportedOperationException(name);
            });
            default -> throw new UnsupportedOperationException(method);
        });
    }

    /** Uses the real texts where the tests look at buttons, otherwise the key with all placeholders. */
    private static String text(String path) {
        String key = path.substring("messages.".length());
        return switch (key) {
            case "prefix" -> "";
            case "chat" -> "{player}: {text}";
            case "joined", "left", "kicked", "promoted", "not-online", "invite-received", "invite-declined",
                    "disconnected" -> key + " {player}";
            case "leader-elsewhere" -> key + " {player} {server} ";
            case "move-left-behind" -> key + " {players}";
            case "party-full" -> key + " {max}";
            case "list" -> "{size}/{max}: {members}";
            default -> key;
        };
    }

    private static FleetServerSnapshot server(String name) {
        return new FleetServerSnapshot(
                name, name, null, null, "running", 0, 8, "g1", "skywars", true, name, null);
    }

    private interface Calls {
        Object call(String method, Object[] args) throws Throwable;
    }

    private static <T> T stub(Class<T> type, Calls calls) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> calls.call(method.getName(), args == null ? new Object[0] : args)));
    }

    final class FakePlayer implements ModulePlayer {
        final UUID id = UUID.randomUUID();
        final String name;
        final List<String> received = new ArrayList<>();
        final List<String> buttons = new ArrayList<>();
        final Set<String> permissions = new HashSet<>();
        String server;

        FakePlayer(String name) {
            this.name = name;
        }

        void run(String line) throws Exception {
            String[] words = line.split(" ");
            commands.get(words[0]).handler().run(this, java.util.Arrays.copyOfRange(words, 1, words.length));
        }

        /** Messages since the last call. */
        List<String> read() {
            List<String> read = List.copyOf(received);
            received.clear();
            return read;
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
            StringBuilder plain = new StringBuilder();
            for (ModuleText.Part part : text.parts()) {
                plain.append(part.text());
                if (part.clickValue() != null) {
                    buttons.add(part.clickValue());
                }
            }
            received.add(plain.toString());
        }
    }
}
