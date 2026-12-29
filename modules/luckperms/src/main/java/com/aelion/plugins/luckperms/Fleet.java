package com.aelion.plugins.luckperms;

import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.aero.api.FleetSnapshot;
import com.aelion.aero.module.ModuleContext;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.ImmutableContextSet;

/**
 * Which server is in which group, from Aero's fleet data. LuckPerms asks for contexts many times a
 * second, so answers come from a copy that {@link #refresh} replaces.
 */
final class Fleet {

    private static final String FILE_NAME = "last-known.properties";

    private final ModuleContext context;
    private final Path file;
    private volatile Place here;
    private volatile Map<String, Place> byProxyName = Collections.emptyMap();
    private volatile FleetSnapshot last = FleetSnapshot.empty();
    private boolean refused;

    Fleet(ModuleContext context) {
        this.context = context;
        this.file = context.dataFolder().resolve(FILE_NAME);
        this.here = load();
    }

    /** @return this server, or {@code null} while it is not known */
    Place here() {
        return here;
    }

    /** @return the server with this name on the proxy, or {@code null} if there is none or more than one */
    Place byProxyName(String name) {
        return byProxyName.get(registryName(name));
    }

    /** @return all contexts there are right now, for suggestions in commands and in the web editor */
    ContextSet allContexts() {
        ImmutableContextSet.Builder all = ImmutableContextSet.builder();
        FleetSnapshot fleet = last;
        for (FleetServerSnapshot server : fleet.servers()) {
            Place.submit(all::add, Place.SERVER_KEY, server.name());
        }
        for (FleetGroupSnapshot group : fleet.groups()) {
            Place.submit(all::add, Place.GROUP_KEY, group.name());
        }
        return all.build();
    }

    /** Take over what Aero knows now. An empty answer changes nothing: the panel may be unreachable. */
    void refresh() {
        FleetSnapshot next;
        try {
            next = context.fleet().snapshot();
        } catch (SecurityException e) {
            if (!refused) {
                refused = true;
                context.logger().warn("Aero does not let this module read the server list, so ranks for a group"
                        + " or server do not apply: " + e.getMessage());
            }
            here = null;
            byProxyName = Collections.emptyMap();
            last = FleetSnapshot.empty();
            return;
        }
        List<FleetServerSnapshot> servers = next.servers();
        if (servers.isEmpty()) {
            return;
        }
        last = next;
        Map<String, Place> places = new HashMap<String, Place>();
        Set<String> ambiguous = new HashSet<String>();
        for (FleetServerSnapshot server : servers) {
            Place place = new Place(server.name(), server.groupName());
            String proxyName = registryName(server.proxyName());
            Place other = places.put(proxyName, place);
            if (other != null && !other.equals(place)) {
                ambiguous.add(proxyName);
            }
            if (server.id() != null && server.id().equals(context.serverId()) && !place.equals(here)) {
                here = place;
                save(place);
            }
        }
        // Rather no rank than the one of another server.
        places.keySet().removeAll(ambiguous);
        byProxyName = places;
    }

    /** What this server was the last time, so that ranks also apply while the panel is unreachable. */
    private Place load() {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        Properties saved = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            saved.load(in);
        } catch (IOException | IllegalArgumentException e) {
            context.logger().warn("Could not read " + FILE_NAME, e);
            return null;
        }
        // The file may have come from another server, for example through a template.
        boolean ours = !context.serverId().isEmpty() && context.serverId().equals(saved.getProperty("id"));
        return ours ? new Place(saved.getProperty("server"), saved.getProperty("group")) : null;
    }

    private void save(Place place) {
        Properties saved = new Properties();
        saved.setProperty("id", context.serverId());
        saved.setProperty("server", place.server());
        saved.setProperty("group", place.group());
        try (OutputStream out = Files.newOutputStream(file)) {
            saved.store(out, null);
        } catch (IOException e) {
            context.logger().warn("Could not write " + FILE_NAME, e);
        }
    }

    /** The name the panel registers a server under on the proxy. */
    private static String registryName(String name) {
        String cleaned = name == null ? "" : name.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "_").replaceAll("^_+|_+$", "");
        return cleaned.isEmpty() ? "server" : cleaned;
    }
}
