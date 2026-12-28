package com.aelion.plugins.party;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** All parties and invitations of this proxy, in memory only. */
final class Parties {

    /** What is left after a member is gone. */
    record Departure(Party before, Party after) {

        /** The party ended because only one player was left. */
        boolean disbanded() {
            return after == null;
        }

        boolean leaderChanged() {
            return after != null && !after.isLedBy(before.leader());
        }
    }

    private static final class Invite {
        final String inviterName;
        final long expiresAt;
        boolean declined;

        Invite(String inviterName, long expiresAt) {
            this.inviterName = inviterName;
            this.expiresAt = expiresAt;
        }
    }

    private final Predicate<UUID> online;
    private final LongSupplier clockMs;
    private final Map<UUID, Party> byMember = new HashMap<>();
    /** Invitations by invited player, then by inviter. */
    private final Map<UUID, Map<UUID, Invite>> invites = new HashMap<>();

    Parties(Predicate<UUID> online, LongSupplier clockMs) {
        this.online = online;
        this.clockMs = clockMs;
    }

    /** Party of the player, or {@code null}. */
    synchronized Party of(UUID player) {
        return byMember.get(player);
    }

    synchronized Party require(UUID player) throws PartyException {
        Party party = byMember.get(player);
        if (party == null) {
            throw new PartyException("no-party");
        }
        return party;
    }

    synchronized Party requireLedBy(UUID player) throws PartyException {
        Party party = require(player);
        if (!party.isLedBy(player)) {
            throw new PartyException("not-leader");
        }
        return party;
    }

    synchronized void invite(UUID inviter, String inviterName, UUID invited, String invitedName, int limit, long ttlMs)
            throws PartyException {
        dropExpiredInvites();
        if (inviter.equals(invited)) {
            throw new PartyException("invite-self");
        }
        Party party = byMember.get(inviter);
        if (party != null && !party.isLedBy(inviter)) {
            throw new PartyException("not-leader");
        }
        if (byMember.containsKey(invited)) {
            throw new PartyException("already-in-party", "player", invitedName);
        }
        if ((party == null ? 1 : party.size()) >= limit) {
            throw new PartyException("party-full", "max", limit);
        }
        long unanswered = invites.values().stream()
                .map(open -> open.get(inviter))
                .filter(invite -> invite != null && !invite.declined)
                .count();
        if (unanswered >= limit) {
            throw new PartyException("too-many-invites");
        }
        Map<UUID, Invite> open = invites.computeIfAbsent(invited, id -> new HashMap<>());
        // A declined invitation stays until it expires, so nobody can be flooded with new ones.
        if (open.containsKey(inviter)) {
            throw new PartyException("invite-pending", "player", invitedName);
        }
        open.put(inviter, new Invite(inviterName, clockMs.getAsLong() + ttlMs));
    }

    /**
     * Accept an invitation.
     *
     * @param inviterName inviter, or {@code null} if there is only one invitation
     * @param limitOf     largest party a leader may have
     */
    synchronized Party accept(UUID player, String name, String inviterName, ToIntFunction<UUID> limitOf)
            throws PartyException {
        UUID inviter = findInvite(player, inviterName);
        if (byMember.containsKey(player)) {
            throw new PartyException("leave-first");
        }
        String storedName = invites.get(player).get(inviter).inviterName;
        Party party = byMember.get(inviter);
        if (party == null ? !online.test(inviter) : !party.isLedBy(inviter)) {
            throw new PartyException("no-invite", "player", storedName);
        }
        if (party == null) {
            party = new Party(inviter, Map.of(inviter, storedName));
        }
        int limit = limitOf.applyAsInt(inviter);
        if (party.size() >= limit) {
            throw new PartyException("party-full", "max", limit);
        }
        invites.get(player).remove(inviter);
        Party joined = party.with(player, name);
        store(joined);
        return joined;
    }

    /** @return the inviter */
    synchronized UUID decline(UUID player, String inviterName) throws PartyException {
        UUID inviter = findInvite(player, inviterName);
        invites.get(player).get(inviter).declined = true;
        return inviter;
    }

    /** Remove a member. The next online member leads if the leader is gone. */
    synchronized Departure remove(UUID player) {
        Party before = byMember.remove(player);
        if (before == null) {
            return null;
        }
        if (before.size() <= 2) {
            before.ids().forEach(byMember::remove);
            return new Departure(before, null);
        }
        UUID leader = before.leader();
        if (leader.equals(player)) {
            leader = nextLeader(before, player);
        }
        Party after = before.without(player, leader);
        store(after);
        return new Departure(before, after);
    }

    synchronized Party promote(UUID leader, UUID member) throws PartyException {
        Party changed = requireLedBy(leader).ledBy(member);
        if (!changed.members().containsKey(member) || !online.test(member)) {
            throw new PartyException("not-online", "player", changed.members().getOrDefault(member, "?"));
        }
        store(changed);
        return changed;
    }

    synchronized Party disband(UUID leader) throws PartyException {
        Party party = requireLedBy(leader);
        party.ids().forEach(byMember::remove);
        return party;
    }

    private UUID nextLeader(Party party, UUID leaving) {
        UUID first = null;
        for (UUID member : party.ids()) {
            if (member.equals(leaving)) {
                continue;
            }
            if (online.test(member)) {
                return member;
            }
            first = first == null ? member : first;
        }
        return first;
    }

    private void store(Party party) {
        party.ids().forEach(member -> byMember.put(member, party));
    }

    private UUID findInvite(UUID player, String inviterName) throws PartyException {
        dropExpiredInvites();
        UUID found = null;
        for (Map.Entry<UUID, Invite> invite : invites.getOrDefault(player, Map.of()).entrySet()) {
            boolean wanted = inviterName == null || invite.getValue().inviterName.equalsIgnoreCase(inviterName);
            if (!wanted || invite.getValue().declined) {
                continue;
            }
            if (found != null) {
                throw new PartyException("which-invite");
            }
            found = invite.getKey();
        }
        if (found == null) {
            throw new PartyException("no-invite", "player", inviterName == null ? "anyone" : inviterName);
        }
        return found;
    }

    private void dropExpiredInvites() {
        long now = clockMs.getAsLong();
        for (Iterator<Map<UUID, Invite>> it = invites.values().iterator(); it.hasNext(); ) {
            Map<UUID, Invite> open = it.next();
            open.values().removeIf(invite -> now >= invite.expiresAt);
            if (open.isEmpty()) {
                it.remove();
            }
        }
    }
}
