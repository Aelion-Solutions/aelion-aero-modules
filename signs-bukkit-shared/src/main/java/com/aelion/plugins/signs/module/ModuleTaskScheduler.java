package com.aelion.plugins.signs.module;

import com.aelion.aero.module.ModuleTask;
import com.aelion.aero.module.bukkit.BukkitModuleContext;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import java.time.Duration;
import org.bukkit.plugin.IllegalPluginAccessException;

/** Runs tasks through Aero, which cancels them when the module stops. */
final class ModuleTaskScheduler implements SignsTaskScheduler {

    private static final long MILLIS_PER_TICK = 50L;

    private final BukkitModuleContext context;
    private volatile boolean stopped;

    ModuleTaskScheduler(BukkitModuleContext context) {
        this.context = context;
    }

    void stop() {
        stopped = true;
    }

    @Override
    public boolean isEnabled() {
        return !stopped && context.plugin().isEnabled();
    }

    @Override
    public TaskHandle runTimer(Runnable task, long delayTicks, long periodTicks) {
        if (!isEnabled()) {
            return null;
        }
        try {
            final ModuleTask handle = context.scheduler().runRepeating(
                    task,
                    Duration.ofMillis(delayTicks * MILLIS_PER_TICK),
                    Duration.ofMillis(periodTicks * MILLIS_PER_TICK));
            return handle::cancel;
        } catch (IllegalStateException | IllegalPluginAccessException stopping) {
            return null;
        }
    }

    @Override
    public boolean runSync(Runnable task) {
        return start(task, false);
    }

    @Override
    public boolean runAsync(Runnable task) {
        return start(task, true);
    }

    private boolean start(Runnable task, boolean async) {
        if (task == null || !isEnabled()) {
            return false;
        }
        try {
            if (async) {
                context.scheduler().runAsync(task);
            } else {
                context.scheduler().run(task);
            }
            return true;
        } catch (IllegalStateException | IllegalPluginAccessException stopping) {
            return false;
        }
    }
}
