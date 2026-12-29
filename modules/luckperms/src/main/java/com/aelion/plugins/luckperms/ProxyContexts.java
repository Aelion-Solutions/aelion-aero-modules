package com.aelion.plugins.luckperms;

import java.util.Optional;
import java.util.function.Function;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextSet;

/**
 * On a proxy, a player has the contexts of the server they are on, so a rank means the same here
 * as there.
 *
 * @param <P> the proxy's player type
 */
final class ProxyContexts<P> implements ContextCalculator<P> {

    private final Fleet fleet;
    private final Function<P, Optional<String>> serverOf;

    ProxyContexts(Fleet fleet, Function<P, Optional<String>> serverOf) {
        this.fleet = fleet;
        this.serverOf = serverOf;
    }

    @Override
    public void calculate(P player, ContextConsumer consumer) {
        Place place = serverOf.apply(player).map(fleet::byProxyName).orElse(null);
        if (place != null) {
            place.submitTo(consumer);
        }
    }

    @Override
    public ContextSet estimatePotentialContexts() {
        return fleet.allContexts();
    }
}
