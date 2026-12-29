package com.aelion.plugins.proxy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * What is closed and who may still join. Every change is written to {@code maintenance.txt}, so it
 * survives a restart. If writing fails, the change still applies and the caller gets the error.
 */
final class Maintenance {

    static final Pattern PLAYER_NAME = Pattern.compile("[^\\s§]{1,32}");
    private static final String HEADER = "# Written by /maintenance. After a change by hand, reload the module.";

    /**
     * @param id player id, or {@code null} until the player joins for the first time
     */
    private record Allowed(UUID id, String name) {
    }

    private final Path file;
    private final Consumer<String> warn;
    private boolean network;
    /** Names by group id. */
    private Map<String, String> groups = new LinkedHashMap<>();
    /** Group ids by server name for the closed groups, for the time before the panel answers. */
    private Map<String, String> servers = new LinkedHashMap<>();
    private List<Allowed> allowed = new ArrayList<>();

    Maintenance(Path file, Consumer<String> warn) {
        this.file = file;
        this.warn = warn;
    }

    synchronized void load() throws IOException {
        boolean readNetwork = false;
        Map<String, String> readGroups = new LinkedHashMap<>();
        Map<String, String> readServers = new LinkedHashMap<>();
        List<Allowed> readAllowed = new ArrayList<>();
        List<String> lines = Files.exists(file) ? Files.readAllLines(file, StandardCharsets.UTF_8) : List.of();
        for (String line : lines) {
            String[] words = line.strip().split("\\s+", 3);
            if (words[0].isEmpty() || words[0].startsWith("#")) {
                continue;
            }
            if (words[0].equals("network") && words.length == 2) {
                readNetwork = words[1].equals("closed");
            } else if (words[0].equals("group") && words.length > 1) {
                readGroups.put(words[1], words.length > 2 ? words[2] : words[1]);
            } else if (words[0].equals("server") && words.length == 3) {
                readServers.put(words[1], words[2]);
            } else if (words[0].equals("player") && words.length > 1) {
                readAllowed.add(words.length > 2 ? new Allowed(uuid(words[2]), words[1]) : new Allowed(null, words[1]));
            } else {
                warn.accept("Ignoring this line in " + file.getFileName() + ": " + line);
            }
        }
        network = readNetwork;
        groups = readGroups;
        servers = readServers;
        allowed = readAllowed;
    }

    private UUID uuid(String text) {
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            warn.accept("Not a player id in " + file.getFileName() + ": " + text);
            return null;
        }
    }

    private void save() throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        lines.add("network " + (network ? "closed" : "open"));
        groups.forEach((id, name) -> lines.add("group " + id + " " + name));
        servers.forEach((name, group) -> lines.add("server " + name + " " + group));
        allowed.forEach(player -> lines.add("player " + player.name + (player.id == null ? "" : " " + player.id)));
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(temporary, lines, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    synchronized boolean network() {
        return network;
    }

    /** @return whether anything changed */
    synchronized boolean setNetwork(boolean closed) throws IOException {
        if (network == closed) {
            return false;
        }
        network = closed;
        save();
        return true;
    }

    /** @return names of the closed groups by id */
    synchronized Map<String, String> groups() {
        return new LinkedHashMap<>(groups);
    }

    /** @return whether anything changed */
    synchronized boolean closeGroup(String id, String name) throws IOException {
        if (groups.containsKey(id)) {
            return false;
        }
        groups.put(id, name);
        save();
        return true;
    }

    /** @return whether anything changed */
    synchronized boolean openGroup(String id) throws IOException {
        if (groups.remove(id) == null) {
            return false;
        }
        servers.values().removeIf(id::equals);
        save();
        return true;
    }

    /** Remember which servers belong to the closed groups. */
    synchronized void rememberServers(Map<String, String> groupIds) {
        Map<String, String> closed = new LinkedHashMap<>(groupIds);
        closed.values().removeIf(id -> !groups.containsKey(id));
        if (closed.equals(servers)) {
            return;
        }
        servers = closed;
        try {
            save();
        } catch (IOException e) {
            warn.accept("Could not write " + file.getFileName() + ": " + e);
        }
    }

    /** @return id of the server's group as last remembered, or {@code null} */
    synchronized String rememberedGroup(String server) {
        return servers.get(server);
    }

    synchronized List<String> allowedNames() {
        return allowed.stream().map(Allowed::name).toList();
    }

    /**
     * @param id player id if known
     * @return whether anything changed
     */
    synchronized boolean allow(UUID id, String name) throws IOException {
        for (Allowed player : allowed) {
            // With both ids known, the name says nothing: the listed player may have been renamed.
            if (id != null && player.id != null ? id.equals(player.id) : player.name.equalsIgnoreCase(name)) {
                return false;
            }
        }
        allowed.add(new Allowed(id, name));
        save();
        return true;
    }

    /** @return whether anything changed */
    synchronized boolean disallow(String name) throws IOException {
        if (!allowed.removeIf(player -> player.name.equalsIgnoreCase(name))) {
            return false;
        }
        save();
        return true;
    }

    /**
     * Whether the player is on the list. An entry without an id belongs to the first player who joins
     * with its name; from then on the id counts, so a renamed player keeps their place and nobody
     * else can take over the name.
     */
    synchronized boolean isAllowed(UUID id, String name) {
        for (int i = 0; i < allowed.size(); i++) {
            Allowed player = allowed.get(i);
            boolean matches = player.id == null ? player.name.equalsIgnoreCase(name) : player.id.equals(id);
            if (!matches) {
                continue;
            }
            if (player.id == null || !player.name.equals(name)) {
                allowed.set(i, new Allowed(id, name));
                try {
                    save();
                } catch (IOException e) {
                    warn.accept("Could not write " + file.getFileName() + ": " + e);
                }
            }
            return true;
        }
        return false;
    }
}
