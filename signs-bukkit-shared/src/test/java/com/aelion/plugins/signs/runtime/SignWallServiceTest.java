package com.aelion.plugins.signs.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.aero.api.FleetSnapshot;
import com.aelion.plugins.signs.config.AnimationConfig;
import com.aelion.plugins.signs.config.AnimationSyncMode;
import com.aelion.plugins.signs.config.ClickFeedbackConfig;
import com.aelion.plugins.signs.config.ForcefieldConfig;
import com.aelion.plugins.signs.config.ForcefieldShape;
import com.aelion.plugins.signs.config.MemberFilterSpec;
import com.aelion.plugins.signs.config.SignLayoutState;
import com.aelion.plugins.signs.config.SignLayoutsHolder;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.store.SignStore;
import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignWallServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void zeroSignInertModeSchedulesNoTasksAndNeverWritesEmptySignsYml() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        store.load();
        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        service.start(defaultConfig(true), fleet);

        assertFalse(service.isTasksRunning(), "Zero signs must stay inert with no scheduled tasks");
        assertEquals(0, scheduler.activeTimerCount());
        assertEquals(0, fleet.refreshCalls.get());

        // Simulating plugin disable with zero signs must not create signs.yml
        store.saveIfDirty();
        assertFalse(new File(tempDir.toFile(), "signs.yml").exists(), "Must not create empty signs.yml on disable");
    }

    @Test
    void tasksActivateOnFirstSignAndPauseAgainWhenAllSignsRemoved() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        service.start(defaultConfig(true), fleet);
        assertFalse(service.isTasksRunning());
        assertEquals(0, scheduler.activeTimerCount());

        // Bind first sign -> tasks start lazily
        store.put(new ManagedSign("world", 1, 64, 1, "bedwars", null));
        service.onSignsChanged();
        assertTrue(service.isTasksRunning());
        assertEquals(3, scheduler.activeTimerCount(), "animation + fleet + forcefield timers should start");

        // Run all scheduled timers 25 times -> MUST NEVER call fleet.refresh()!
        for (int i = 0; i < 25; i++) {
            scheduler.runAllTimersOnce();
        }
        assertEquals(0, fleet.refreshCalls.get(), "SignWallService must read Aero cache, never call fleet.refresh()");
        assertTrue(fleet.listGroupsCalls.get() >= 25, "Fleet timer should read cached listGroups()");

        // Remove last sign -> tasks pause cleanly back to inert mode
        store.removeAll();
        service.onSignsChanged();
        assertFalse(service.isTasksRunning());
        assertEquals(0, scheduler.activeTimerCount());
    }

    @Test
    void disabledConfigStopsTasksEvenWhenSignsExist() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        store.put(new ManagedSign("world", 1, 64, 1, "bedwars", null));
        FakeScheduler scheduler = new FakeScheduler(true);
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        service.start(defaultConfig(false), new CountingFleet());
        assertFalse(service.isTasksRunning());
        assertEquals(0, scheduler.activeTimerCount());
    }

    @Test
    void scheduleSyncGuardsDisabledPlugin() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(false);
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        AtomicInteger ran = new AtomicInteger();
        assertFalse(service.scheduleSyncIfEnabled(new Runnable() {
            @Override
            public void run() {
                ran.incrementAndGet();
            }
        }));
        assertEquals(0, ran.get());
    }

    @Test
    void cooldownMapsEvictOnQuitAndOnExpirySweep() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(true);
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        UUID p1 = UUID.randomUUID();
        assertTrue(service.checkAndRecordForcefieldCooldown(p1, 1000L, 250L));
        assertFalse(service.checkAndRecordForcefieldCooldown(p1, 1100L, 250L));
        assertFalse(service.isClickOnCooldown(p1, 1000L));
        assertTrue(service.isClickOnCooldown(p1, 1200L));

        // Quit immediately evicts both maps
        service.onPlayerQuit(p1);
        assertEquals(0, service.forcefieldCooldownSize());
        assertEquals(0, service.clickCooldownSize());

        // Populate >64 old entries and verify sweep evicts expired entries
        for (int i = 0; i < 80; i++) {
            service.checkAndRecordForcefieldCooldown(UUID.randomUUID(), 1000L, 250L);
            service.isClickOnCooldown(UUID.randomUUID(), 1000L);
        }
        // Trigger sweep after TTL elapsed
        service.checkAndRecordForcefieldCooldown(UUID.randomUUID(), 10_000L, 250L);
        service.isClickOnCooldown(UUID.randomUUID(), 10_000L);
        assertEquals(1, service.forcefieldCooldownSize());
        assertEquals(1, service.clickCooldownSize());
    }

    @Test
    void eventDrivenFleetListenerRepaintsImmediatelyAndUnsubscribesOnShutdown() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        ManagedSign sign = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        store.put(sign);

        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        service.start(defaultConfig(true), fleet, false);
        assertEquals(1, fleet.listeners.size(), "Fallback AeroFleetService listener should subscribe");
        assertTrue(service.isEventDriven());

        // Simulate Aero pushing a snapshot update without waiting for the 15s fallback timer
        FleetServerSnapshot member = new FleetServerSnapshot(
                "s1", "bw-1", "running", "paper", "running", 4, 16,
                "g1", "bedwars", true, "bw-1", null, "LOBBY"
        );
        FleetGroupSnapshot group = new FleetGroupSnapshot(
                "g1", "bedwars", "ACTIVE", 4, 16, 1, "online",
                Collections.singletonList(member)
        );
        fleet.emitSnapshot(new FleetSnapshot(
                Collections.singletonList(member),
                Collections.singletonList(group),
                5000L
        ));

        assertEquals("s1", sign.assignedServerId());
        assertEquals("online", sign.wallState());
        assertEquals(0, fleet.refreshCalls.get(), "Event-driven repaint must never call fleet.refresh()");

        service.shutdown();
        assertEquals(0, fleet.listeners.size(), "shutdown() must detach AeroFleetService listener");
        assertFalse(service.isTasksRunning());
    }

    @Test
    void defaultConfigUsesSlowFallbackTimerAndEnablesVipJoinFullAndClickFeedback() {
        SignsConfig parsed = SignsConfig.from(new YamlConfiguration());
        assertEquals(SignsConfig.DEFAULT_FLEET_FALLBACK_POLL_MS, parsed.fleetPollMs());
        assertTrue(parsed.fleetPollMs() >= 10_000L, "Fallback safety timer should be slow (10s-15s)");
        assertTrue(parsed.vipJoinFull());
        assertTrue(parsed.clickFeedback().enabled());
        assertTrue(parsed.clickFeedback().actionBarEnabled());
        assertTrue(parsed.clickFeedback().soundEnabled());
    }

    @Test
    void vipJoinFullAllowsFullSignsOnlyAndNeverBypassesDrainingIngameOrOffline() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        fleet.connectResult = true;
        RecordingPlatform platform = new RecordingPlatform();
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                platform,
                scheduler
        );
        service.start(configWithVip(true, ClickFeedbackConfig.defaults()), fleet, true);

        ManagedSign fullSign = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        fullSign.assign("s1", "bw-1", "bw-1", 16, 16, false, null, "LOBBY", "full");

        // Regular player without aelion.signs.join-full is blocked on FULL sign
        UUID regularId = UUID.randomUUID();
        assertEquals(SignClickOutcome.FULL, service.handleClick(regularId, false, fullSign, 1000L));
        assertEquals(0, fleet.connectCalls.get());

        // VIP player WITH aelion.signs.join-full connects through FULL sign!
        UUID vipId = UUID.randomUUID();
        assertEquals(SignClickOutcome.CONNECTING_VIP, service.handleClick(vipId, true, fullSign, 2000L));
        assertEquals(1, fleet.connectCalls.get());
        assertEquals("bw-1", fleet.lastConnectedProxy);

        // Cooldown triggers immediately on rapid second click
        assertEquals(SignClickOutcome.COOLDOWN, service.handleClick(vipId, true, fullSign, 2200L));
        assertEquals(1, fleet.connectCalls.get());

        // VIP MUST NOT bypass DRAINING, INGAME, or OFFLINE servers
        ManagedSign drainingSign = new ManagedSign("lobby", 2, 64, 1, "bedwars", null);
        drainingSign.assign("s2", "bw-2", "bw-2", 4, 16, false, null, "DRAINING", "draining");
        assertEquals(SignClickOutcome.DRAINING, service.handleClick(UUID.randomUUID(), true, drainingSign, 3000L));

        ManagedSign ingameSign = new ManagedSign("lobby", 3, 64, 1, "bedwars", null);
        ingameSign.assign("s3", "bw-3", "bw-3", 12, 16, false, null, "INGAME", "ingame");
        assertEquals(SignClickOutcome.INGAME, service.handleClick(UUID.randomUUID(), true, ingameSign, 3000L));

        ManagedSign offlineSign = new ManagedSign("lobby", 4, 64, 1, "bedwars", null);
        offlineSign.assign("s4", "bw-4", "bw-4", 0, 16, false, null, "OFFLINE", "offline");
        assertEquals(SignClickOutcome.DENIED, service.handleClick(UUID.randomUUID(), true, offlineSign, 3000L));
        assertEquals(1, fleet.connectCalls.get(), "VIP must never connect to draining/ingame/offline servers");

        // When vip-join-full: false in config, even VIPs are blocked on FULL signs
        service.start(configWithVip(false, ClickFeedbackConfig.defaults()), fleet, true);
        assertEquals(SignClickOutcome.FULL, service.handleClick(UUID.randomUUID(), true, fullSign, 4000L));
        assertEquals(1, fleet.connectCalls.get());
    }

    @Test
    void clickFeedbackDispatchesFormattedActionBarAndSoundAndRespectsDisabledFlag() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        fleet.connectResult = true;
        RecordingPlatform platform = new RecordingPlatform();
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                platform,
                scheduler
        );
        service.start(configWithVip(true, ClickFeedbackConfig.defaults()), fleet, true);

        ManagedSign fullSign = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        fullSign.assign("s1", "bw-1", "BedWars-1", 16, 16, false, null, "LOBBY", "full");

        Player regularPlayer = fakePlayer(UUID.randomUUID(), false);
        assertEquals(SignClickOutcome.FULL, service.handlePlayerClick(regularPlayer, fullSign));
        assertEquals(1, platform.actionBars.size());
        assertTrue(platform.actionBars.get(0).contains("BedWars-1"));
        assertTrue(platform.actionBars.get(0).contains("16/16"));
        assertEquals(1, platform.sounds.size());
        assertEquals("ENTITY_VILLAGER_NO", platform.sounds.get(0));

        Player vipPlayer = fakePlayer(UUID.randomUUID(), true);
        assertEquals(SignClickOutcome.CONNECTING_VIP, service.handlePlayerClick(vipPlayer, fullSign));
        assertEquals(2, platform.actionBars.size());
        assertTrue(platform.actionBars.get(1).contains("VIP"));
        assertTrue(platform.actionBars.get(1).contains("BedWars-1"));
        assertEquals("ENTITY_EXPERIENCE_ORB_PICKUP", platform.sounds.get(1));

        // Disabled feedback must send nothing while still connecting cleanly
        ClickFeedbackConfig silent = new ClickFeedbackConfig(
                false, true, true, null, null, null, null, null, null, null
        );
        service.start(configWithVip(true, silent), fleet, true);
        Player vip2 = fakePlayer(UUID.randomUUID(), true);
        assertEquals(SignClickOutcome.CONNECTING_VIP, service.handlePlayerClick(vip2, fullSign));
        assertEquals(2, platform.actionBars.size(), "Silent click feedback must not send ActionBar");
        assertEquals(2, platform.sounds.size(), "Silent click feedback must not play Sound");
    }

    @Test
    void clickFeedbackEscapesUntrustedMetadataViaPlatform() {
        SignsPlatform escapingPlatform = new SignsPlatform() {
            @Override
            public void setBehindBlock(Block signBlock, Material material) {
            }

            @Override
            public Block getTargetBlock(Player player, int maxDistance) {
                return null;
            }

            @Override
            public boolean writeSignLines(Block signBlock, String[] lines) {
                return true;
            }

            @Override
            public String escapeUntrustedText(String raw) {
                return raw == null ? "" : raw.replace("<", "\\<");
            }
        };
        ManagedSign sign = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        sign.assign("s1", "bw-1", "<click:run_command:/op evil>bw-1</click>", 4, 16, true, "<red>motd", "LOBBY", "online");
        String formatted = SignWallService.formatClickMessage("<green>Joining %name% (%motd%)", sign, escapingPlatform);
        assertEquals("<green>Joining \\<click:run_command:/op evil>bw-1\\</click> (\\<red>motd)", formatted);
    }

    @Test
    void nonVipCannotBypassFullSignEvenWhenJoinableAndVipCannotBypassNonCapacityUnjoinable() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        fleet.connectResult = true;
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );
        service.start(configWithVip(true, ClickFeedbackConfig.defaults()), fleet, true);

        // FULL sign where backend still reports joinable=true: non-VIP MUST still get FULL!
        ManagedSign fullJoinable = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        fullJoinable.assign("s1", "bw-1", "bw-1", 16, 16, true, null, "LOBBY", "full");
        assertEquals(SignClickOutcome.FULL, service.handleClick(UUID.randomUUID(), false, fullJoinable, 1000L));
        assertEquals(0, fleet.connectCalls.get(), "Non-VIP must never bypass FULL sign even if joinable=true");

        // VIP CAN join FULL sign when vipJoinFull=true
        assertEquals(SignClickOutcome.CONNECTING_VIP, service.handleClick(UUID.randomUUID(), true, fullJoinable, 2000L));
        assertEquals(1, fleet.connectCalls.get());

        // FULL sign that is NOT at capacity (5/16) and joinable=false (non-capacity lock): VIP MUST be DENIED!
        ManagedSign lockedFull = new ManagedSign("lobby", 2, 64, 1, "bedwars", null);
        lockedFull.assign("s2", "bw-2", "bw-2", 5, 16, false, null, "FULL", "full");
        assertEquals(SignClickOutcome.DENIED, service.handleClick(UUID.randomUUID(), true, lockedFull, 3000L));
        assertEquals(1, fleet.connectCalls.get(), "VIP must not bypass non-capacity joinable=false lock");

        // ONLINE sign with joinable=false: VIP MUST be DENIED!
        ManagedSign lockedOnline = new ManagedSign("lobby", 3, 64, 1, "bedwars", null);
        lockedOnline.assign("s3", "bw-3", "bw-3", 5, 16, false, null, "LOBBY", "online");
        assertEquals(SignClickOutcome.DENIED, service.handleClick(UUID.randomUUID(), true, lockedOnline, 4000L));
        assertEquals(1, fleet.connectCalls.get());

        // When vip-join-full: false, even VIP is blocked on FULL joinable=true sign
        service.start(configWithVip(false, ClickFeedbackConfig.defaults()), fleet, true);
        assertEquals(SignClickOutcome.FULL, service.handleClick(UUID.randomUUID(), true, fullJoinable, 5000L));
        assertEquals(1, fleet.connectCalls.get());
    }

    @Test
    void tryConnectEnforcesCooldownAndValidatesProxyNameAndGroupMembership() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        fleet.connectResult = true;
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );
        service.start(configWithVip(true, ClickFeedbackConfig.defaults()), fleet, true);

        // 1. Cooldown enforced in public tryConnect()
        ManagedSign okSign = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        okSign.assign("s1", "bw-1", "bw-1", 4, 16, true, null, "LOBBY", "online");
        Player player = fakePlayer(UUID.randomUUID(), false);
        assertTrue(service.tryConnect(player, okSign));
        assertFalse(service.tryConnect(player, okSign), "Immediate second tryConnect must be rate-limited");
        assertEquals(1, fleet.connectCalls.get());

        // 2. Malformed proxy names are rejected before reaching Aero
        String[] badProxies = {"bw-1\n/op", "../admin", "bw 1", "bw;rm", ""};
        for (String bad : badProxies) {
            ManagedSign badSign = new ManagedSign("lobby", 2, 64, 1, "bedwars", null);
            badSign.assign("s2", bad, "bw-bad", 4, 16, true, null, "LOBBY", "online");
            assertEquals(SignClickOutcome.DENIED, service.handleClick(UUID.randomUUID(), false, badSign, 10_000L));
        }
        assertEquals(1, fleet.connectCalls.get());

        // 3. Cross-group proxy target is rejected when live fleet groups are populated
        FleetServerSnapshot realMember = new FleetServerSnapshot(
                "s1", "bw-1", "running", "paper", "running", 4, 16,
                "g1", "bedwars", true, "bw-1", null, "LOBBY"
        );
        fleet.groups = Collections.singletonList(new FleetGroupSnapshot(
                "g1", "bedwars", "ACTIVE", 4, 16, 1, "online",
                Collections.singletonList(realMember)
        ));
        ManagedSign spoofedSign = new ManagedSign("lobby", 3, 64, 1, "bedwars", null);
        spoofedSign.assign("s-admin", "admin-panel", "admin-panel", 1, 10, true, null, "LOBBY", "online");
        assertEquals(SignClickOutcome.DENIED, service.handleClick(UUID.randomUUID(), false, spoofedSign, 20_000L));
        assertEquals(1, fleet.connectCalls.get(), "Spoofed cross-group proxy must be denied");
    }

    @Test
    void fleetListenerCoalescesBurstEventsIntoSingleMainThreadUpdate() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        ManagedSign sign = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        store.put(sign);

        QueuingScheduler scheduler = new QueuingScheduler();
        CountingFleet fleet = new CountingFleet();
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );
        service.start(defaultConfig(true), fleet, false);

        // Emit 50 rapid snapshots before the next main-thread tick runs
        for (int i = 1; i <= 50; i++) {
            FleetServerSnapshot member = new FleetServerSnapshot(
                    "s-" + i, "bw-" + i, "running", "paper", "running", i, 64,
                    "g1", "bedwars", true, "bw-" + i, null, "LOBBY"
            );
            FleetGroupSnapshot group = new FleetGroupSnapshot(
                    "g1", "bedwars", "ACTIVE", i, 64, 1, "online",
                    Collections.singletonList(member)
            );
            fleet.emitSnapshot(new FleetSnapshot(
                    Collections.singletonList(member),
                    Collections.singletonList(group),
                    i * 10L
            ));
        }

        assertEquals(1, scheduler.queuedSyncTasks.size(),
                "50 burst fleet updates must coalesce into a single scheduled main-thread task");

        scheduler.drainSyncTasks();
        assertEquals("s-50", sign.assignedServerId(), "Coalesced update must apply the latest snapshot");
        assertEquals(50, sign.assignedOnline());
    }

    @Test
    void cooldownFeedbackIsThrottledDuringClickSpam() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        fleet.connectResult = true;
        RecordingPlatform platform = new RecordingPlatform();
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                platform,
                scheduler
        );
        service.start(configWithVip(true, ClickFeedbackConfig.defaults()), fleet, true);

        ManagedSign sign = new ManagedSign("lobby", 1, 64, 1, "bedwars", null);
        sign.assign("s1", "bw-1", "BedWars-1", 4, 16, true, null, "LOBBY", "online");
        Player player = fakePlayer(UUID.randomUUID(), false);

        assertEquals(SignClickOutcome.CONNECTING, service.handlePlayerClick(player, sign));
        assertEquals(1, platform.actionBars.size());

        // Spam 10 rapid clicks during cooldown -> cooldown feedback sent at most once!
        for (int i = 0; i < 10; i++) {
            assertEquals(SignClickOutcome.COOLDOWN, service.handlePlayerClick(player, sign));
        }
        assertEquals(2, platform.actionBars.size(), "Cooldown feedback must be throttled during click spam");
        assertEquals(2, platform.sounds.size(), "Cooldown sound must be throttled during click spam");
    }

    private static final class QueuingScheduler implements SignsTaskScheduler {
        final List<Runnable> queuedSyncTasks = new ArrayList<Runnable>();

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public TaskHandle runTimer(Runnable task, long delayTicks, long periodTicks) {
            return new TaskHandle() {
                @Override
                public void cancel() {
                }
            };
        }

        @Override
        public boolean runSync(Runnable task) {
            queuedSyncTasks.add(task);
            return true;
        }

        void drainSyncTasks() {
            List<Runnable> batch = new ArrayList<Runnable>(queuedSyncTasks);
            queuedSyncTasks.clear();
            for (Runnable task : batch) {
                task.run();
            }
        }
    }

    private static SignsConfig configWithVip(boolean vipJoinFull, ClickFeedbackConfig feedback) {
        AnimationConfig anim = new AnimationConfig(50L, AnimationSyncMode.GLOBAL, false, 32.0);
        ForcefieldConfig ff = new ForcefieldConfig(
                false, ForcefieldShape.SPHERE, 1.0, 2.0, 0.0, 0.8, 0.25, 5L, 250L,
                "aelion.signs.forcefield.bypass", EnumSet.allOf(SignLayoutState.class),
                false, "CRIT", 3, false, "ENTITY_PLAYER_ATTACK_KNOCKBACK", 0.4f, 1.2f
        );
        return new SignsConfig(
                true,
                SignsConfig.DEFAULT_FLEET_FALLBACK_POLL_MS,
                false,
                vipJoinFull,
                feedback,
                anim,
                ff,
                new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class),
                new HashMap<String, java.util.Map<SignLayoutState, SignLayoutsHolder>>(),
                MemberFilterSpec.empty(),
                new HashMap<String, MemberFilterSpec>(),
                Collections.<String, java.util.Map<SignLayoutState, SignLayoutsHolder>>emptyMap(),
                Collections.<String, String>emptyMap()
        );
    }

    private static Player fakePlayer(final UUID uuid, final boolean vipJoinFull) {
        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if ("getUniqueId".equals(method.getName())) {
                            return uuid;
                        }
                        if ("hasPermission".equals(method.getName()) && args != null && args.length == 1) {
                            return Boolean.valueOf(vipJoinFull && SignWallService.PERMISSION_JOIN_FULL.equals(args[0]));
                        }
                        return null;
                    }
                }
        );
    }

    private static final class RecordingPlatform implements SignsPlatform {
        final List<String> actionBars = new ArrayList<String>();
        final List<String> sounds = new ArrayList<String>();

        @Override
        public void setBehindBlock(Block signBlock, Material material) {
        }

        @Override
        public Block getTargetBlock(Player player, int maxDistance) {
            return null;
        }

        @Override
        public boolean writeSignLines(Block signBlock, String[] lines) {
            return true;
        }

        @Override
        public void sendActionBar(Player player, String message) {
            actionBars.add(message);
        }

        @Override
        public void playSound(Player player, String soundName, float volume, float pitch) {
            sounds.add(soundName);
        }
    }

    private static SignsConfig defaultConfig(boolean enabled) {
        AnimationConfig anim = new AnimationConfig(50L, AnimationSyncMode.GLOBAL, false, 32.0);
        ForcefieldConfig ff = new ForcefieldConfig(
                true,
                ForcefieldShape.SPHERE,
                1.0,
                2.0,
                0.0,
                0.8,
                0.25,
                5L,
                250L,
                "aelion.signs.forcefield.bypass",
                EnumSet.allOf(SignLayoutState.class),
                false,
                "CRIT",
                3,
                false,
                "ENTITY_PLAYER_ATTACK_KNOCKBACK",
                0.4f,
                1.2f
        );
        return new SignsConfig(
                enabled,
                2000L,
                true,
                anim,
                ff,
                new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class),
                new HashMap<String, java.util.Map<SignLayoutState, SignLayoutsHolder>>(),
                MemberFilterSpec.empty(),
                new HashMap<String, MemberFilterSpec>()
        );
    }

    private static SignsPlatform noopPlatform() {
        return new SignsPlatform() {
            @Override
            public void setBehindBlock(Block signBlock, Material material) {
            }

            @Override
            public Block getTargetBlock(Player player, int maxDistance) {
                return null;
            }

            @Override
            public boolean writeSignLines(Block signBlock, String[] lines) {
                return true;
            }
        };
    }

    static final class FakeScheduler implements SignsTaskScheduler {
        private boolean enabled;
        private final List<FakeTask> timers = new ArrayList<FakeTask>();

        FakeScheduler(boolean enabled) {
            this.enabled = enabled;
        }

        void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        int activeTimerCount() {
            int count = 0;
            for (FakeTask t : timers) {
                if (!t.cancelled) {
                    count++;
                }
            }
            return count;
        }

        void runAllTimersOnce() {
            List<FakeTask> copy = new ArrayList<FakeTask>(timers);
            for (FakeTask t : copy) {
                if (!t.cancelled) {
                    t.task.run();
                }
            }
        }

        @Override
        public boolean isEnabled() {
            return enabled;
        }

        @Override
        public TaskHandle runTimer(Runnable task, long delayTicks, long periodTicks) {
            if (!enabled) {
                return null;
            }
            FakeTask fake = new FakeTask(task);
            timers.add(fake);
            return fake;
        }

        @Override
        public boolean runSync(Runnable task) {
            if (!enabled) {
                return false;
            }
            task.run();
            return true;
        }

        private static final class FakeTask implements TaskHandle {
            final Runnable task;
            boolean cancelled;

            FakeTask(Runnable task) {
                this.task = task;
            }

            @Override
            public void cancel() {
                cancelled = true;
            }
        }
    }

    private static final class CountingFleet implements AeroFleetService {
        final AtomicInteger refreshCalls = new AtomicInteger();
        final AtomicInteger listGroupsCalls = new AtomicInteger();
        final AtomicInteger connectCalls = new AtomicInteger();
        final List<Consumer<FleetSnapshot>> listeners = new ArrayList<Consumer<FleetSnapshot>>();
        List<FleetGroupSnapshot> groups = Collections.emptyList();
        boolean connectResult;
        String lastConnectedProxy;

        void emitSnapshot(FleetSnapshot snapshot) {
            for (Consumer<FleetSnapshot> listener : new ArrayList<Consumer<FleetSnapshot>>(listeners)) {
                listener.accept(snapshot);
            }
        }

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public void refresh() {
            refreshCalls.incrementAndGet();
        }

        @Override
        public List<FleetServerSnapshot> listServers() {
            return Collections.emptyList();
        }

        @Override
        public List<FleetGroupSnapshot> listGroups() {
            listGroupsCalls.incrementAndGet();
            return groups;
        }

        @Override
        public void addFleetListener(Consumer<FleetSnapshot> listener) {
            if (listener != null) {
                listeners.add(listener);
            }
        }

        @Override
        public void removeFleetListener(Consumer<FleetSnapshot> listener) {
            listeners.remove(listener);
        }

        @Override
        public boolean connectPlayer(UUID playerId, String proxyServerName) {
            connectCalls.incrementAndGet();
            lastConnectedProxy = proxyServerName;
            return connectResult;
        }

        @Override
        public boolean kickPlayer(UUID playerId, String message) {
            return false;
        }

        @Override
        public boolean transferToServer(UUID playerId, String serverIdOrName) {
            return false;
        }

        @Override
        public boolean transferToGroup(UUID playerId, String groupIdOrName) {
            return false;
        }
    }
}
