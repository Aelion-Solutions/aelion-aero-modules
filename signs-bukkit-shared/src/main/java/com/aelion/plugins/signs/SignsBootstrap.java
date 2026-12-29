package com.aelion.plugins.signs;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.plugins.common.PluginsVersion;
import com.aelion.plugins.signs.command.SignsCommand;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.host.PluginHost;
import com.aelion.plugins.signs.host.SignsHost;
import com.aelion.plugins.signs.listener.AeroEventBridge;
import com.aelion.plugins.signs.listener.SignInteractListener;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.runtime.SignWallService;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import com.aelion.plugins.signs.store.SignStore;
import com.aelion.plugins.signs.wizard.SignWallWizard;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Shared enable/disable/reload for every Signs version band.
 */
public final class SignsBootstrap {

    private final SignsHost host;
    private final SignsPlatform platform;
    private SignStore store;
    private SignWallService wall;
    private SignWallWizard wizard;
    private AeroEventBridge aeroEvents;
    private SignInteractListener interact;
    private AeroFleetService fleet;
    private boolean running;

    public SignsBootstrap(JavaPlugin plugin, SignsPlatform platform) {
        this(new PluginHost(plugin), platform);
    }

    public SignsBootstrap(SignsHost host, SignsPlatform platform) {
        this.host = host;
        this.platform = platform;
    }

    /** Whether {@link #enable()} got to the end, even if a reload has switched Signs off since. */
    public boolean isRunning() {
        return running;
    }

    public void enable() {
        SignsConfig config = SignsConfig.from(host.loadConfig());
        store = new SignStore(host.dataFolder(), host.logger());
        store.load();
        SignsTaskScheduler scheduler = host.scheduler();
        wall = new SignWallService(host.logger(), store, platform, scheduler);
        wizard = new SignWallWizard(store, wall, platform, scheduler);

        fleet = host.fleet();
        if (fleet == null) {
            host.logger().severe("AelionAero fleet bridge not found. Install/enable Aelion Aero on this server.");
            host.giveUp();
            return;
        }
        if (!fleet.isConfigured()) {
            host.logger().warning("Aero panel is not configured yet; signs will show searching until it is.");
        }

        if (!config.enabled()) {
            host.logger().info("Aelion Signs is disabled in config.yml");
            host.giveUp();
            return;
        }

        aeroEvents = new AeroEventBridge(wall, host.logger());
        aeroEvents.register(host.plugin());

        wall.start(config, fleet, aeroEvents.isFleetEventRegistered());
        interact = new SignInteractListener(store, wall, platform, wizard);
        host.registerListener(interact);
        interact.registerOpenSignGuard(host.plugin());

        SignsCommand command = new SignsCommand(store, wall, platform, wizard, new Runnable() {
            @Override
            public void run() {
                reload();
            }
        });
        host.registerCommand(command);
        running = true;

        if (store.isEmpty()) {
            host.logger().info("Aelion Signs enabled in zero-sign inert mode (v" + PluginsVersion.VERSION + ")");
        } else {
            host.logger().info("Aelion Signs enabled with " + store.size() + " signs (v" + PluginsVersion.VERSION + ")");
        }
    }

    public void disable() {
        running = false;
        if (interact != null) {
            HandlerList.unregisterAll(interact);
            interact = null;
        }
        if (aeroEvents != null) {
            aeroEvents.unregister();
            aeroEvents = null;
        }
        if (wizard != null) {
            wizard.shutdown();
        }
        if (wall != null) {
            wall.shutdown();
        }
        if (store != null) {
            // Never create or overwrite an empty signs.yml on zero-sign game servers.
            store.saveIfDirty();
        }
        host.logger().info("Aelion Signs disabled");
    }

    public void reload() {
        SignsConfig config = SignsConfig.from(host.loadConfig());
        store.load();
        if (wizard != null) {
            wizard.shutdown();
        }
        wall.shutdown();
        if (!config.enabled()) {
            host.logger().info("Aelion Signs is disabled in config.yml; tasks stopped.");
            return;
        }
        boolean bukkitFleetEvents = aeroEvents != null && aeroEvents.isFleetEventRegistered();
        wall.start(config, fleet, bukkitFleetEvents);
        if (!store.isEmpty()) {
            wall.reassignAndRender();
        }
    }
}
