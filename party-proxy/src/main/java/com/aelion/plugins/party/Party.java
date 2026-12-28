package com.aelion.plugins.party;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable state of a party.
 *
 * @param leader  leader, always one of the members
 * @param members names by player id, in the order they joined
 */
record Party(UUID leader, Map<UUID, String> members) {

    Party {
        members = Collections.unmodifiableMap(new LinkedHashMap<>(members));
    }

    boolean isLedBy(UUID player) {
        return leader.equals(player);
    }

    int size() {
        return members.size();
    }

    Collection<UUID> ids() {
        return members.keySet();
    }

    String nameOf(UUID player) {
        return members.get(player);
    }

    /** Member with this name, ignoring case, or {@code null}. */
    UUID find(String name) {
        for (Map.Entry<UUID, String> member : members.entrySet()) {
            if (member.getValue().equalsIgnoreCase(name)) {
                return member.getKey();
            }
        }
        return null;
    }

    Party with(UUID player, String name) {
        Map<UUID, String> changed = new LinkedHashMap<>(members);
        changed.put(player, name);
        return new Party(leader, changed);
    }

    Party without(UUID player, UUID newLeader) {
        Map<UUID, String> changed = new LinkedHashMap<>(members);
        changed.remove(player);
        return new Party(newLeader, changed);
    }

    Party ledBy(UUID newLeader) {
        return new Party(newLeader, members);
    }
}
