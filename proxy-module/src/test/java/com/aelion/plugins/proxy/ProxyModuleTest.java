package com.aelion.plugins.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.plugins.proxy.FakeProxy.Sender;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProxyModuleTest {

    @TempDir
    Path folder;
    private FakeProxy proxy;

    @BeforeEach
    void start() throws Exception {
        proxy = new FakeProxy(folder);
    }

    /** The same proxy after a restart: only the files are left. */
    private void restart() throws Exception {
        proxy = new FakeProxy(folder);
    }

    @Test
    void closingTheNetworkDisconnectsAndLocksOutPlayers() throws Exception {
        Sender alex = proxy.join("Alex");
        Sender sam = proxy.join("Sam");
        proxy.run(proxy.console, "add Sam");

        assertEquals("network-on", proxy.run(proxy.console, "on"));

        assertEquals("§cClosed\nCome back later", proxy.disconnected.get(alex.id));
        assertTrue(proxy.players.containsKey(sam.id));
        assertNotNull(proxy.login(alex));
        assertNull(proxy.login(sam));
        assertEquals("no-change", proxy.run(proxy.console, "on"));

        assertEquals("network-off", proxy.run(proxy.console, "off"));
        assertNull(proxy.login(alex));
    }

    @Test
    void playersCanStayIfConfigured() throws Exception {
        proxy.settings.put("maintenance.disconnect-players", false);
        Sender alex = proxy.join("Alex");
        proxy.run(proxy.console, "on");
        assertTrue(proxy.disconnected.isEmpty());
        assertNotNull(proxy.login(alex));
    }

    @Test
    void staffIsNeverLockedOut() throws Exception {
        for (String permission : Set.of(
                "aelion.proxy.maintenance", "aelion.aero.maintenance.bypass", "aelion.aero.admin")) {
            Sender staff = proxy.join("Staff");
            staff.permissions.add(permission);
            proxy.run(staff, "on");
            assertTrue(proxy.players.containsKey(staff.id), permission);
            assertNull(proxy.login(staff), permission);
            proxy.run(staff, "off");
        }
    }

    @Test
    void maintenanceSurvivesRestart() throws Exception {
        proxy.run(proxy.console, "on");
        proxy.run(proxy.console, "on Sky Wars");
        proxy.run(proxy.console, "add Sam");
        restart();

        Sender sam = proxy.join("sam");
        Sender alex = proxy.join("Alex");
        assertNull(proxy.login(sam));
        assertNotNull(proxy.login(alex));
        assertNull(proxy.connect(sam, "sky1"));
        assertNotNull(proxy.connect(alex, "sky1"));
        proxy.run(proxy.console, "");
        assertEquals(List.of("status-closed", "status-groups"), proxy.console.received);
    }

    @Test
    void closedGroupIncludesServersThatStartLater() throws Exception {
        Sender alex = proxy.join("Alex");
        assertEquals("group-on", proxy.run(proxy.console, "on sky wars"));
        proxy.addServer("Sky 2", "sky2", "g1", "Sky Wars");

        assertEquals("group-closed", proxy.connect(alex, "sky1"));
        assertEquals("group-closed", proxy.connect(alex, "SKY2"));
        assertNull(proxy.connect(alex, "lobby"));
        assertNull(proxy.connect(alex, "unknown"));
        assertNull(proxy.login(alex));
        assertTrue(proxy.disconnected.isEmpty());

        assertEquals("group-off", proxy.run(proxy.console, "off Sky Wars"));
        assertNull(proxy.connect(alex, "sky1"));
        assertEquals("unknown-group", proxy.run(proxy.console, "on bedwars"));
    }

    @Test
    void closedGroupIncludesServersRegisteredUnderAnotherName() throws Exception {
        Sender alex = proxy.join("Alex");
        proxy.run(proxy.console, "on Sky Wars");
        proxy.addServer("Sky Wars-1.a", "Sky Wars-1.a", "g1", "Sky Wars");
        assertEquals("group-closed", proxy.connect(alex, "sky_wars-1_a"));
    }

    @Test
    void closedGroupStaysClosedAfterRestartWithoutPanel() throws Exception {
        proxy.run(proxy.console, "on Sky Wars");
        proxy.addServer("Sky Wars-2", "Sky Wars-2", "g1", "Sky Wars");
        proxy.updateFleet();
        restart();
        proxy.servers.clear();
        proxy.updateFleet();

        Sender alex = proxy.join("Alex");
        assertEquals("group-closed", proxy.connect(alex, "sky1"));
        assertEquals("group-closed", proxy.connect(alex, "sky_wars-2"));
        assertNull(proxy.connect(alex, "lobby"));
        proxy.run(proxy.console, "off Sky Wars");
        assertNull(proxy.connect(alex, "sky1"));
    }

    @Test
    void playersWithoutServerGoToAnOpenLobby() throws Exception {
        assertEquals("lobby", proxy.features.openLobby());
        proxy.servers.clear();
        proxy.addServer("Lobby", "lobby", "g1", "Sky Wars");
        proxy.run(proxy.console, "on Sky Wars");
        assertNull(proxy.features.openLobby());
        proxy.addServer("Lobby 2", "lobby_2", "g2", "Lobby");
        assertNull(proxy.features.openLobby());
        proxy.registered.add("lobby_2");
        assertEquals("lobby_2", proxy.features.openLobby());
    }

    @Test
    void groupThatIsGoneCanStillBeOpened() throws Exception {
        Files.write(folder.resolve("maintenance.txt"), List.of("network open", "group old Old Games"));
        restart();
        assertEquals(List.of("Old Games"), proxy.complete("off", ""));
        assertEquals("group-off", proxy.run(proxy.console, "off old games"));
        assertEquals(List.of(), proxy.complete("off", ""));
    }

    @Test
    void listedNameBelongsToTheFirstPlayerWhoUsesIt() throws Exception {
        proxy.run(proxy.console, "add Sam");
        proxy.run(proxy.console, "on");
        Sender sam = new Sender("Sam");
        assertNull(proxy.login(sam));

        assertNotNull(proxy.login(new Sender("Sam")));
        restart();
        assertNotNull(proxy.login(new Sender("Sam")));
        sam.name = "Samantha";
        assertNull(proxy.login(sam));
        assertEquals(List.of("Samantha"), proxy.complete("remove", ""));
    }

    @Test
    void newOwnerOfAListedNameCanBeAdded() throws Exception {
        Sender first = proxy.join("Sam");
        proxy.run(proxy.console, "add Sam");
        proxy.players.remove(first.id);
        Sender second = proxy.join("Sam");
        assertEquals("added", proxy.run(proxy.console, "add Sam"));
        proxy.run(proxy.console, "on");
        assertNull(proxy.login(second));
        assertNull(proxy.login(first));
    }

    @Test
    void removedPlayerIsDisconnectedDuringMaintenance() throws Exception {
        Sender sam = proxy.join("Sam");
        proxy.run(proxy.console, "add sam");
        assertEquals("no-change", proxy.run(proxy.console, "add Sam"));
        proxy.run(proxy.console, "on");
        assertEquals("removed", proxy.run(proxy.console, "remove SAM"));
        assertTrue(proxy.disconnected.containsKey(sam.id));
        assertEquals("no-change", proxy.run(proxy.console, "remove Sam"));
    }

    @Test
    void listFileCannotGetExtraLines() throws Exception {
        for (String name : List.of("two words", "§cSam", "a".repeat(33))) {
            assertEquals("invalid-name", proxy.run(proxy.console, "add " + name));
        }
        assertEquals("usage", proxy.run(proxy.console, "add"));
        assertFalse(Files.exists(folder.resolve("maintenance.txt")));
    }

    @Test
    void brokenLinesAreSkippedWithAWarning() throws Exception {
        Files.write(folder.resolve("maintenance.txt"),
                List.of("# note", "", "nonsense", "player Sam not-an-id", "network closed"));
        restart();
        assertEquals(2, proxy.warnings.size());
        assertNull(proxy.login(new Sender("Sam")));
        assertNotNull(proxy.login(new Sender("Alex")));
    }

    @Test
    void failedSaveStillAppliesAndIsReported() throws Exception {
        Files.createDirectory(folder.resolve("maintenance.txt.tmp"));
        proxy.run(proxy.console, "on");
        assertEquals(List.of("network-on", "not-saved"), proxy.console.received);
        assertNotNull(proxy.login(new Sender("Alex")));
        assertEquals(1, proxy.warnings.size());
    }

    @Test
    void reloadReadsTheFileAgain() throws Exception {
        Sender alex = proxy.join("Alex");
        Files.write(folder.resolve("maintenance.txt"), List.of("network closed"));
        proxy.features.reload();
        assertTrue(proxy.disconnected.containsKey(alex.id));
    }

    @Test
    void playerLimit() {
        assertNull(proxy.login(proxy.join("Alex")));
        proxy.settings.put("server-list.player-limit", 2);
        // Some proxies count a player who is just joining, some do not.
        assertNull(proxy.login(proxy.join("Sam")));
        Sender kim = new Sender("Kim");
        assertEquals("full", proxy.login(kim));
        kim.permissions.add("aelion.proxy.join-full");
        assertNull(proxy.login(kim));
    }

    @Test
    void serverList() throws Exception {
        assertEquals(new ProxyFeatures.ServerList(null, null, 500), proxy.features.serverList(3, 500));

        proxy.settings.put("server-list.text", List.of("&#A98FFF&lNet", "{online}/{max} {other}"));
        proxy.settings.put("server-list.player-limit", 80);
        assertEquals("§x§A§9§8§F§F§F§lNet\n3/80 {other}", proxy.features.serverList(3, 500).text());

        proxy.run(proxy.console, "on");
        assertEquals(new ProxyFeatures.ServerList("§cClosed", "§cMaintenance", 80), proxy.features.serverList(3, 500));
    }

    @Test
    void tabListShowsServerAndGroup() {
        Sender alex = proxy.join("Alex");
        proxy.refreshTabList();
        assertEquals("Lobby", alex.header);
        assertEquals("1/500", alex.footer);

        alex.server = "sky1";
        proxy.features.showTabList(alex.id, alex.name);
        assertEquals("Sky 1\nSky Wars", alex.header);

        alex.server = "static";
        proxy.refreshTabList();
        assertEquals("static", alex.header);
    }

    @Test
    void tabListIsClearedWhenTurnedOff() throws Exception {
        Sender alex = proxy.join("Alex");
        proxy.refreshTabList();
        proxy.settings.put("tab-list.enabled", false);
        proxy.features.reload();
        assertEquals("", alex.header);
        proxy.features.showTabList(alex.id, alex.name);
        assertEquals("", alex.header);

        // From now on it belongs to someone else.
        alex.header = "other plugin";
        proxy.features.reload();
        assertEquals("other plugin", alex.header);
    }

    @Test
    void placeholderValuesStayPlain() {
        assertEquals("§a{b} cx", Texts.format("&a{a} {b}x", "a", "§k{b}", "b", "c"));
    }
}
