package com.aelion.plugins.luckperms;

import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.StaticContextCalculator;

/** On a game server, the contexts are the same for everyone, also for the console. */
final class ServerContexts implements StaticContextCalculator {

    private final Fleet fleet;

    ServerContexts(Fleet fleet) {
        this.fleet = fleet;
    }

    @Override
    public void calculate(ContextConsumer consumer) {
        Place here = fleet.here();
        if (here != null) {
            here.submitTo(consumer);
        }
    }

    @Override
    public ContextSet estimatePotentialContexts() {
        return fleet.allContexts();
    }
}
