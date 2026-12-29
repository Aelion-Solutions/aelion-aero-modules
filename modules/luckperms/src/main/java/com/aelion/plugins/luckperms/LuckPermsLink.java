package com.aelion.plugins.luckperms;

import com.aelion.aero.module.ModuleContext;
import java.time.Duration;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.ContextCalculator;

/** Registers the contexts with LuckPerms and keeps them up to date. */
final class LuckPermsLink {

    private static final Duration PERIOD = Duration.ofSeconds(2);
    private static final int TRIES_BEFORE_WARNING = 15;

    private final ModuleContext context;
    private final Fleet fleet;
    private final ContextCalculator<?> contexts;
    private LuckPerms luckPerms;
    private int tries;
    private boolean stopped;

    LuckPermsLink(ModuleContext context, Fleet fleet, ContextCalculator<?> contexts) {
        this.context = context;
        this.fleet = fleet;
        this.contexts = contexts;
    }

    void start() {
        update();
        context.scheduler().runRepeating(this::update, PERIOD, PERIOD);
    }

    synchronized void stop() {
        stopped = true;
        if (luckPerms != null) {
            luckPerms.getContextManager().unregisterCalculator(contexts);
            luckPerms = null;
        }
    }

    private synchronized void update() {
        if (stopped) {
            return;
        }
        fleet.refresh();
        if (luckPerms != null) {
            return;
        }
        try {
            luckPerms = LuckPermsProvider.get();
        } catch (IllegalStateException e) {
            // BungeeCord may start LuckPerms after Aero.
            if (++tries == TRIES_BEFORE_WARNING) {
                context.logger().warn("LuckPerms has not started, so ranks for a group or server do not apply."
                        + " Its own messages in the log should say why");
            }
            return;
        }
        luckPerms.getContextManager().registerCalculator(contexts);
        context.logger().info("LuckPerms now knows " + Place.GROUP_KEY + " and " + Place.SERVER_KEY);
    }
}
