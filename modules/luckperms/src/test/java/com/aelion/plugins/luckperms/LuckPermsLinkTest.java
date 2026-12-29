package com.aelion.plugins.luckperms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.aero.api.FleetSnapshot;
import com.aelion.aero.module.ModuleContext;
import com.aelion.aero.module.ModuleLogger;
import com.aelion.aero.module.ModuleScheduler;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LuckPermsLinkTest {

    private final List<FleetServerSnapshot> servers = new ArrayList<>(List.of(
            server("s1", "Lobby-1", "Lobby"), server("s2", "Bed Wars 1", "Bed Wars"), server("s3", "Build", null)));
    private final List<ContextCalculator<Object>> registered = new ArrayList<>();
    private final List<String> log = new ArrayList<>();
    private String serverId = "s1";
    private boolean fleetForbidden;
    private Runnable update;

    @TempDir
    Path folder;

    @AfterEach
    void stopLuckPerms() throws Exception {
        provide(null);
    }

    @Test
    void aServerHasItsOwnNameAndGroup() throws Exception {
        provide(luckPerms());
        LuckPermsLink link = startOnServer();

        assertEquals("[aelion-group=Lobby, aelion-server=Lobby-1]", contextsOf("anyone"));

        link.stop();
        update.run();
        assertTrue(registered.isEmpty());
    }

    @Test
    void aServerWithoutAGroupHasOnlyItsName() throws Exception {
        provide(luckPerms());
        serverId = "s3";
        startOnServer();

        assertEquals("[aelion-server=Build]", contextsOf("anyone"));
    }

    @Test
    void followsAServerThatMovesToAnotherGroup() throws Exception {
        provide(luckPerms());
        startOnServer();

        servers.set(0, server("s1", "Lobby-1", "Hub"));
        update.run();

        assertEquals("[aelion-group=Hub, aelion-server=Lobby-1]", contextsOf("anyone"));
    }

    @Test
    void remembersTheServerWhileThePanelIsUnreachable() throws Exception {
        provide(luckPerms());
        startOnServer().stop();
        servers.clear();

        startOnServer();
        update.run();

        assertEquals("[aelion-group=Lobby, aelion-server=Lobby-1]", contextsOf("anyone"));
    }

    @Test
    void ignoresWhatAnotherServerRemembered() throws Exception {
        provide(luckPerms());
        startOnServer().stop();
        servers.clear();
        serverId = "s2";

        startOnServer();

        assertEquals("[]", contextsOf("anyone"));
    }

    @Test
    void startsWithADamagedFile() throws Exception {
        provide(luckPerms());
        Files.writeString(folder.resolve("last-known.properties"), "id=\\u00zz");

        startOnServer();

        assertEquals("[aelion-group=Lobby, aelion-server=Lobby-1]", contextsOf("anyone"));
    }

    @Test
    void onAProxyAPlayerHasTheContextsOfTheirServer() throws Exception {
        provide(luckPerms());
        Map<String, String> players = new HashMap<>(Map.of("Ann", "lobby-1", "Bob", "bed_wars_1", "Cem", "custom"));
        Fleet fleet = new Fleet(context());
        new LuckPermsLink(context(), fleet,
                new ProxyContexts<String>(fleet, player -> Optional.ofNullable(players.get(player)))).start();

        assertEquals("[aelion-group=Lobby, aelion-server=Lobby-1]", contextsOf("Ann"));
        assertEquals("[aelion-group=Bed Wars, aelion-server=Bed Wars 1]", contextsOf("Bob"));
        assertEquals("[]", contextsOf("Cem"));
        assertEquals("[]", contextsOf("not on a server yet"));

        players.put("Ann", "bed_wars_1");
        assertEquals("[aelion-group=Bed Wars, aelion-server=Bed Wars 1]", contextsOf("Ann"));
    }

    @Test
    void onAProxyACustomNameCounts() throws Exception {
        provide(luckPerms());
        servers.add(server("s4", "Survival", "Survival", "hub"));
        servers.add(server("s5", "Hub", "Staff", "old-hub"));
        startOnProxy("hub");

        assertEquals("[aelion-group=Survival, aelion-server=Survival]", contextsOf("anyone"));
    }

    @Test
    void onAProxyANameOfTwoServersGivesNothing() throws Exception {
        provide(luckPerms());
        servers.add(server("s4", "Lobby 2", "Lobby"));
        servers.add(server("s5", "Lobby_2", "Staff"));
        startOnProxy("lobby_2");

        assertEquals("[]", contextsOf("anyone"));
    }

    @Test
    void waitsForLuckPerms() throws Exception {
        startOnServer();
        assertTrue(registered.isEmpty());

        provide(luckPerms());
        update.run();
        update.run();

        assertEquals(1, registered.size());
    }

    @Test
    void saysOnceThatLuckPermsDidNotStart() {
        startOnServer();
        for (int i = 0; i < 40; i++) {
            update.run();
        }

        assertEquals(1, log.stream().filter(line -> line.contains("LuckPerms has not started")).count());
    }

    @Test
    void saysOnceThatAeroRefusesTheServerList() throws Exception {
        provide(luckPerms());
        fleetForbidden = true;
        startOnServer();
        update.run();

        assertEquals("[]", contextsOf("anyone"));
        assertEquals(1, log.stream().filter(line -> line.contains("does not let this module")).count());
        assertFalse(Files.exists(folder.resolve("last-known.properties")));
    }

    @Test
    void forgetsTheServerWhenAeroRefusesTheServerList() throws Exception {
        provide(luckPerms());
        startOnServer().stop();
        fleetForbidden = true;
        startOnServer();

        assertEquals("[]", contextsOf("anyone"));
    }

    private void startOnProxy(String serverOfPlayers) {
        Fleet fleet = new Fleet(context());
        new LuckPermsLink(context(), fleet,
                new ProxyContexts<String>(fleet, player -> Optional.of(serverOfPlayers))).start();
    }

    private LuckPermsLink startOnServer() {
        Fleet fleet = new Fleet(context());
        LuckPermsLink link = new LuckPermsLink(context(), fleet, new ServerContexts(fleet));
        link.start();
        return link;
    }

    private String contextsOf(String player) {
        TreeSet<String> contexts = new TreeSet<>();
        registered.get(0).calculate(player, (key, value) -> contexts.add(key + "=" + value));
        return contexts.toString();
    }

    private static FleetServerSnapshot server(String id, String name, String group) {
        return server(id, name, group, name);
    }

    private static FleetServerSnapshot server(String id, String name, String group, String proxyName) {
        return new FleetServerSnapshot(id, name, "RUNNING", "PAPER", "online", 0, 20, group, group, true, proxyName);
    }

    private ModuleContext context() {
        AeroFleetService fleet = stub(AeroFleetService.class, (proxy, method, args) -> {
            if (fleetForbidden) {
                throw new SecurityException("module:luckperms is not in api.whitelist");
            }
            return new FleetSnapshot(servers, List.<FleetGroupSnapshot>of(), 1L);
        });
        ModuleLogger logger = stub(ModuleLogger.class, (proxy, method, args) -> log.add((String) args[0]) ? null : null);
        ModuleScheduler scheduler = stub(ModuleScheduler.class, (proxy, method, args) -> {
            update = (Runnable) args[0];
            return null;
        });
        return stub(ModuleContext.class, (proxy, method, args) -> switch (method.getName()) {
            case "serverId" -> serverId;
            case "dataFolder" -> folder;
            case "fleet" -> fleet;
            case "logger" -> logger;
            case "scheduler" -> scheduler;
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    @SuppressWarnings("unchecked")
    private LuckPerms luckPerms() {
        ContextManager contexts = stub(ContextManager.class, (proxy, method, args) -> {
            if (method.getName().equals("registerCalculator")) {
                registered.add((ContextCalculator<Object>) args[0]);
            } else {
                registered.remove(args[0]);
            }
            return null;
        });
        return stub(LuckPerms.class, (proxy, method, args) -> contexts);
    }

    /** LuckPerms itself sets the provider this way. */
    private static void provide(LuckPerms luckPerms) throws Exception {
        var set = LuckPermsProvider.class.getDeclaredField("instance");
        set.setAccessible(true);
        set.set(null, luckPerms);
    }

    private static <T> T stub(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }
}
