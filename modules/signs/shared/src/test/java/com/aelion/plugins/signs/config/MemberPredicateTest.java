package com.aelion.plugins.signs.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.aero.api.FleetServerSnapshot;
import org.junit.jupiter.api.Test;

class MemberPredicateTest {

    @Test
    void boundsLongMotdAndGuardsAgainstCatastrophicRegexReDoS() {
        // Adversarial ReDoS regex + backtracking input (40 'a's + '!' would take 2^40 steps unbounded)
        MemberPredicate evilMotdRegex = MemberPredicate.motdMatches("(a+)+$");
        MemberPredicate evilNameRegex = MemberPredicate.nameMatches("(a+)+$");

        StringBuilder payload = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            payload.append('a');
        }
        payload.append('!');

        FleetServerSnapshot member = new FleetServerSnapshot(
                "s1",
                payload.toString(),
                "running",
                "paper",
                "running",
                1,
                16,
                "g1",
                "bedwars",
                true,
                "bw-1",
                payload.toString(),
                "LOBBY"
        );

        long startMs = System.currentTimeMillis();
        assertFalse(evilMotdRegex.matches(member), "Backtracking ReDoS on MOTD must terminate cleanly as false");
        assertFalse(evilNameRegex.matches(member), "Backtracking ReDoS on name must terminate cleanly as false");
        long elapsedMs = System.currentTimeMillis() - startMs;
        assertTrue(elapsedMs < 1000L, "Bounded regex evaluation must complete quickly, took " + elapsedMs + "ms");

        // Long MOTD (>512 chars) with match past the bounded prefix is safely truncated
        StringBuilder padded = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            padded.append('x');
        }
        padded.append("WAITING");
        FleetServerSnapshot longMotd = new FleetServerSnapshot(
                "s2", "bw-2", "running", "paper", "running", 1, 16,
                "g1", "bedwars", true, "bw-2", padded.toString(), "LOBBY"
        );
        assertFalse(MemberPredicate.motdContains("WAITING").matches(longMotd));
    }

    @Test
    void stripColorsRemovesLegacyHexSpigotHexAndMiniMessageTagsAccurately() {
        assertEquals("Waiting", MemberPredicate.stripColors("\u00A7aWaiting"));
        assertEquals("Waiting", MemberPredicate.stripColors("&a&lWaiting"));
        assertEquals("In-Game", MemberPredicate.stripColors("&#ff5500In-Game"));
        assertEquals("In-Game", MemberPredicate.stripColors("\u00A7#ff5500In-Game"));
        assertEquals(
                "In-Game",
                MemberPredicate.stripColors("\u00A7x\u00A7f\u00A7f\u00A75\u00A75\u00A70\u00A70In-Game")
        );
        assertEquals(
                "In-Game",
                MemberPredicate.stripColors("&x&f&f&5&5&0&0In-Game")
        );
        assertEquals(
                "In-Game",
                MemberPredicate.stripColors("<gradient:#ff0000:#00ff00><bold>In-Game</bold></gradient>")
        );
        assertEquals(
                "In-Game",
                MemberPredicate.stripColors("<#ff5500>In-<red>Game</red>")
        );
        // Literal '<' comparisons without tag syntax must remain intact
        assertEquals("1 < 2 players", MemberPredicate.stripColors("<green>1 < 2 players</green>"));

        // Verify filter reject-any cannot be bypassed by hex or MiniMessage formatting in MOTD
        FleetServerSnapshot hexIngame = new FleetServerSnapshot(
                "s1", "bw-1", "running", "paper", "running", 8, 16,
                "g1", "bedwars", true, "bw-1",
                "<gradient:#ff0000:#ffaa00>In-Game</gradient>",
                "LOBBY"
        );
        assertTrue(MemberPredicate.motdContains("In-Game").matches(hexIngame));
        assertTrue(MemberPredicate.motdMatches("^in-game$").matches(hexIngame));
    }
}
