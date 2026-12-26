package com.aelion.plugins.signs.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.aero.api.FleetSnapshot;
import com.aelion.plugins.signs.config.AnimationConfig;
import com.aelion.plugins.signs.config.AnimationSyncMode;
import com.aelion.plugins.signs.config.ForcefieldConfig;
import com.aelion.plugins.signs.config.ForcefieldShape;
import com.aelion.plugins.signs.config.MemberFilterSpec;
import com.aelion.plugins.signs.config.SignLayoutState;
import com.aelion.plugins.signs.config.SignLayoutsHolder;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.runtime.SignWallService;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import com.aelion.plugins.signs.store.SignStore;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AeroEventBridgeTest {

    @TempDir
    Path tempDir;

    /** Synthetic Bukkit event matching com.aelion.aero.bukkit.event.AeroFleetUpdateEvent. */
    public static final class FakeAeroFleetUpdateEvent extends Event {
        private static final HandlerList HANDLERS = new HandlerList();
        private final FleetSnapshot snapshot;

        public FakeAeroFleetUpdateEvent(FleetSnapshot snapshot) {
            super(false);
            this.snapshot = snapshot;
        }

        public FleetSnapshot getSnapshot() {
            return snapshot;
        }

        @Override
        public HandlerList getHandlers() {
            return HANDLERS;
        }

        public static HandlerList getHandlerList() {
            return HANDLERS;
        }
    }

    /** Synthetic Bukkit event matching com.aelion.aero.bukkit.event.AeroDrainEvent. */
    public static final class FakeAeroDrainEvent extends Event {
        private static final HandlerList HANDLERS = new HandlerList();
        private final boolean draining;

        public FakeAeroDrainEvent(boolean draining) {
            super(false);
            this.draining = draining;
        }

        public boolean isDraining() {
            return draining;
        }

        @Override
        public HandlerList getHandlers() {
            return HANDLERS;
        }

        public static HandlerList getHandlerList() {
            return HANDLERS;
        }
    }

    @Test
    void registersAndDispatchesAeroFleetUpdateAndDrainEventsImmediately() throws Exception {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        ManagedSign sign = new ManagedSign("world", 10, 64, 10, "bedwars", null);
        store.put(sign);

        StubFleet fleet = new StubFleet();
        SignWallService wall = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                new ImmediateScheduler()
        );
        AeroEventBridge bridge = new AeroEventBridge(wall, Logger.getAnonymousLogger());

        final Map<Class<?>, EventExecutor> registered = new HashMap<Class<?>, EventExecutor>();
        PluginManager pm = (PluginManager) Proxy.newProxyInstance(
                PluginManager.class.getClassLoader(),
                new Class<?>[]{PluginManager.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if ("registerEvent".equals(method.getName()) && args != null && args.length >= 4) {
                            registered.put((Class<?>) args[0], (EventExecutor) args[3]);
                        }
                        return null;
                    }
                }
        );
        Plugin plugin = (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        return null;
                    }
                }
        );

        bridge.register(pm, plugin, FakeAeroFleetUpdateEvent.class, FakeAeroDrainEvent.class);
        assertTrue(bridge.isFleetEventRegistered());
        assertTrue(bridge.isDrainEventRegistered());

        wall.start(defaultConfig(), fleet, bridge.isFleetEventRegistered());
        assertTrue(wall.isEventDriven());

        // Push a changed snapshot through AeroFleetUpdateEvent -> sign immediately reflects INGAME customState
        FleetServerSnapshot ingameServer = new FleetServerSnapshot(
                "s1", "bw-1", "running", "paper", "running", 8, 16,
                "g1", "bedwars", false, "bw-1", null, "INGAME"
        );
        FleetGroupSnapshot group = new FleetGroupSnapshot(
                "g1", "bedwars", "ACTIVE", 8, 16, 1, "online",
                Collections.singletonList(ingameServer)
        );
        FleetSnapshot snap = new FleetSnapshot(
                Collections.singletonList(ingameServer),
                Collections.singletonList(group),
                123456L
        );

        EventExecutor fleetExec = registered.get(FakeAeroFleetUpdateEvent.class);
        fleetExec.execute(bridge, new FakeAeroFleetUpdateEvent(snap));

        assertEquals("s1", sign.assignedServerId());
        assertEquals("ingame", sign.wallState());
        assertEquals("INGAME", sign.assignedCustomState());

        // Now fire AeroDrainEvent(true) -> wall records localDraining and immediately re-evaluates from fleet cache
        FleetServerSnapshot drainingServer = new FleetServerSnapshot(
                "s1", "bw-1", "draining", "paper", "running", 3, 16,
                "g1", "bedwars", false, "bw-1", null, "DRAINING"
        );
        fleet.groups = Collections.singletonList(new FleetGroupSnapshot(
                "g1", "bedwars", "ACTIVE", 3, 16, 1, "draining",
                Collections.singletonList(drainingServer)
        ));

        EventExecutor drainExec = registered.get(FakeAeroDrainEvent.class);
        drainExec.execute(bridge, new FakeAeroDrainEvent(true));

        assertTrue(wall.isLocalDraining());
        assertEquals("draining", sign.wallState());

        drainExec.execute(bridge, new FakeAeroDrainEvent(false));
        assertFalse(wall.isLocalDraining());
    }

    @Test
    void fleetUpdateEventIsNoOpInZeroSignInertMode() throws Exception {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        StubFleet fleet = new StubFleet();
        SignWallService wall = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                new ImmediateScheduler()
        );
        wall.start(defaultConfig(), fleet, true);

        AeroEventBridge bridge = new AeroEventBridge(wall, Logger.getAnonymousLogger());
        EventExecutor exec = bridge.createFleetEventExecutor(
                FakeAeroFleetUpdateEvent.class,
                AeroEventBridge.findNoArgMethod(FakeAeroFleetUpdateEvent.class, "getSnapshot")
        );

        exec.execute(bridge, new FakeAeroFleetUpdateEvent(FleetSnapshot.empty()));
        assertFalse(wall.isTasksRunning(), "Zero-sign inert mode must remain idle on fleet events");
        assertEquals(0, fleet.listGroupsCalls);
    }

    private static SignsConfig defaultConfig() {
        AnimationConfig anim = new AnimationConfig(50L, AnimationSyncMode.GLOBAL, false, 32.0);
        ForcefieldConfig ff = new ForcefieldConfig(
                false, ForcefieldShape.SPHERE, 1.0, 2.0, 0.0, 0.8, 0.25, 5L, 250L,
                "aelion.signs.forcefield.bypass", EnumSet.allOf(SignLayoutState.class),
                false, "CRIT", 3, false, "ENTITY_PLAYER_ATTACK_KNOCKBACK", 0.4f, 1.2f
        );
        return new SignsConfig(
                true, SignsConfig.DEFAULT_FLEET_FALLBACK_POLL_MS, false, anim, ff,
                new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class),
                new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>(),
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

    private static final class ImmediateScheduler implements SignsTaskScheduler {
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
            task.run();
            return true;
        }
    }

    private static final class StubFleet implements AeroFleetService {
        List<FleetGroupSnapshot> groups = Collections.emptyList();
        int listGroupsCalls;

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public void refresh() {
        }

        @Override
        public List<FleetServerSnapshot> listServers() {
            return Collections.emptyList();
        }

        @Override
        public List<FleetGroupSnapshot> listGroups() {
            listGroupsCalls++;
            return groups;
        }

        @Override
        public boolean connectPlayer(UUID playerId, String proxyServerName) {
            return false;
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
