package com.aelion.plugins.luckperms;

import java.util.Objects;
import net.luckperms.api.context.Context;
import net.luckperms.api.context.ContextConsumer;

/** A server and its group, by their names in the panel. */
final class Place {

    static final String GROUP_KEY = "aelion-group";
    static final String SERVER_KEY = "aelion-server";

    private final String server;
    private final String group;

    /** @param group {@code null} or empty for a server without a group */
    Place(String server, String group) {
        this.server = server == null ? "" : server;
        this.group = group == null ? "" : group;
    }

    String server() {
        return server;
    }

    String group() {
        return group;
    }

    void submitTo(ContextConsumer consumer) {
        submit(consumer, SERVER_KEY, server);
        submit(consumer, GROUP_KEY, group);
    }

    static void submit(ContextConsumer consumer, String key, String value) {
        if (Context.isValidValue(value)) {
            consumer.accept(key, value);
        }
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Place && server.equals(((Place) other).server) && group.equals(((Place) other).group);
    }

    @Override
    public int hashCode() {
        return Objects.hash(server, group);
    }
}
