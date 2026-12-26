package com.aelion.plugins.signs.listener;

import com.aelion.aero.api.FleetSnapshot;
import com.aelion.plugins.signs.runtime.SignWallService;
import java.lang.reflect.Method;
import java.util.logging.Logger;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Registers dynamic Bukkit listeners for Aero v0.6.69+ runtime events
 * ({@code com.aelion.aero.bukkit.event.AeroFleetUpdateEvent} and
 * {@code com.aelion.aero.bukkit.event.AeroDrainEvent}) without hard-linking
 * against Aero's internal plugin JAR.
 *
 * <p>When {@code AeroFleetUpdateEvent} or {@code AeroDrainEvent} fires on the
 * primary thread, {@link SignWallService} immediately reassigns and repaints
 * managed wall signs (remaining a no-op when zero signs are registered).
 */
public final class AeroEventBridge implements Listener {

    public static final String FLEET_UPDATE_EVENT_CLASS =
            "com.aelion.aero.bukkit.event.AeroFleetUpdateEvent";
    public static final String DRAIN_EVENT_CLASS =
            "com.aelion.aero.bukkit.event.AeroDrainEvent";

    private final SignWallService wall;
    private final Logger logger;
    private boolean fleetEventRegistered;
    private boolean drainEventRegistered;

    public AeroEventBridge(SignWallService wall, Logger logger) {
        this.wall = wall;
        this.logger = logger == null ? Logger.getLogger(AeroEventBridge.class.getName()) : logger;
    }

    /**
     * Attempts to register Bukkit event listeners for {@code AeroFleetUpdateEvent} and
     * {@code AeroDrainEvent} if present on the runtime classpath.
     */
    public void register(JavaPlugin plugin) {
        if (plugin == null) {
            return;
        }
        register(
                plugin.getServer().getPluginManager(),
                plugin,
                findEventClass(FLEET_UPDATE_EVENT_CLASS),
                findEventClass(DRAIN_EVENT_CLASS)
        );
    }

    /**
     * Package-visible registration entry point for unit tests with synthetic event classes.
     */
    void register(
            PluginManager pluginManager,
            Plugin plugin,
            Class<? extends Event> fleetEventClass,
            Class<? extends Event> drainEventClass
    ) {
        if (pluginManager == null || plugin == null) {
            return;
        }
        if (fleetEventClass != null) {
            final Method getSnapshot = findNoArgMethod(fleetEventClass, "getSnapshot");
            EventExecutor executor = createFleetEventExecutor(fleetEventClass, getSnapshot);
            pluginManager.registerEvent(
                    fleetEventClass,
                    this,
                    EventPriority.MONITOR,
                    executor,
                    plugin,
                    false
            );
            fleetEventRegistered = true;
            logger.fine("Subscribed to " + fleetEventClass.getName() + " for event-driven sign updates");
        }
        if (drainEventClass != null) {
            final Method isDraining = findNoArgMethod(drainEventClass, "isDraining");
            EventExecutor executor = createDrainEventExecutor(drainEventClass, isDraining);
            pluginManager.registerEvent(
                    drainEventClass,
                    this,
                    EventPriority.MONITOR,
                    executor,
                    plugin,
                    false
            );
            drainEventRegistered = true;
            logger.fine("Subscribed to " + drainEventClass.getName() + " for drain-driven sign updates");
        }
    }

    EventExecutor createFleetEventExecutor(
            final Class<? extends Event> fleetEventClass,
            final Method getSnapshot
    ) {
        return new EventExecutor() {
            @Override
            public void execute(Listener listener, Event event) {
                if (fleetEventClass == null || !fleetEventClass.isInstance(event)) {
                    return;
                }
                FleetSnapshot snapshot = extractSnapshot(event, getSnapshot);
                wall.onFleetUpdate(snapshot);
            }
        };
    }

    EventExecutor createDrainEventExecutor(
            final Class<? extends Event> drainEventClass,
            final Method isDraining
    ) {
        return new EventExecutor() {
            @Override
            public void execute(Listener listener, Event event) {
                if (drainEventClass == null || !drainEventClass.isInstance(event)) {
                    return;
                }
                boolean draining = extractDraining(event, isDraining);
                wall.onDrainEvent(draining);
            }
        };
    }

    public boolean isFleetEventRegistered() {
        return fleetEventRegistered;
    }

    public boolean isDrainEventRegistered() {
        return drainEventRegistered;
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
        fleetEventRegistered = false;
        drainEventRegistered = false;
    }

    static FleetSnapshot extractSnapshot(Event event, Method getSnapshot) {
        if (event == null || getSnapshot == null) {
            return null;
        }
        try {
            Object raw = getSnapshot.invoke(event);
            if (raw instanceof FleetSnapshot) {
                return (FleetSnapshot) raw;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Fall back to reading AeroFleetService directly
        }
        return null;
    }

    static boolean extractDraining(Event event, Method isDraining) {
        if (event == null || isDraining == null) {
            return true;
        }
        try {
            Object raw = isDraining.invoke(event);
            return Boolean.TRUE.equals(raw);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return true;
        }
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Event> findEventClass(String className) {
        try {
            Class<?> raw = Class.forName(className);
            if (Event.class.isAssignableFrom(raw)) {
                return (Class<? extends Event>) raw;
            }
        } catch (ClassNotFoundException ignored) {
            // Older Aero build without Bukkit event classes; fallback listener handles updates.
        }
        return null;
    }

    static Method findNoArgMethod(Class<?> type, String name) {
        if (type == null || name == null) {
            return null;
        }
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }
}
