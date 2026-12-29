package com.aelion.plugins.signs.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SignNamesTest {

    @Test
    void keepsNamesThatFit() {
        assertEquals("bedwars-1", SignNames.fit("bedwars-1", "&a", 1, SignNames.LINE_WIDTH));
        assertEquals("iiiiiiiiiiiiiiiiiiiiiiiiiiiiii", SignNames.fit("iiiiiiiiiiiiiiiiiiiiiiiiiiiiii", "", 1, SignNames.LINE_WIDTH));
    }

    @Test
    void serversOfOneGroupStayDifferent() {
        String first = SignNames.fit("bedwars-mjq8x0ab-1", "&a", 1, SignNames.LINE_WIDTH);
        assertEquals("bedwars..0ab-1", first);
        assertNotEquals(first, SignNames.fit("bedwars-mjq8x0ab-2", "&a", 1, SignNames.LINE_WIDTH));
        assertNotEquals(first, SignNames.fit("bedwars-mjq8x1cd-1", "&a", 1, SignNames.LINE_WIDTH));
    }

    @Test
    void healAndRolloutServersKeepTheirTimeInsteadOfTheWord() {
        assertEquals("bedwars..0ab", SignNames.fit("bedwars-mjq8x0ab-rollout", "&a", 1, SignNames.LINE_WIDTH));
        assertEquals("bedwars..1cd", SignNames.fit("bedwars-mjq8x1cd-heal", "&a", 1, SignNames.LINE_WIDTH));
    }

    @Test
    void gamesWithTheSameStartStayDifferent() {
        assertNotEquals(
                SignNames.fit("bedwars-solo-mjq8x0ab-1", "&a", 1, SignNames.LINE_WIDTH),
                SignNames.fit("bedwars-duos-mjq8x0ab-1", "&a", 1, SignNames.LINE_WIDTH));
    }

    @Test
    void numbersAtTheEndStayVisible() {
        String name = SignNames.fit("Survival World Europe 12", "", 1, SignNames.LINE_WIDTH);
        assertTrue(name.startsWith("Survival World"), name);
        assertTrue(name.endsWith("..12"), name);
        assertTrue(SignNames.width(name, false) <= SignNames.LINE_WIDTH, name);
    }

    @Test
    void otherLongNamesStayAsTheyAre() {
        for (String name : new String[] {"survival-nether-server", "bedwars-solo-ranked", "minigames-of-survival"}) {
            assertEquals(name, SignNames.fit(name, "&a", 1, SignNames.LINE_WIDTH));
        }
    }

    @Test
    void neverSplitsAnEmoji() {
        String name = "\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00";
        for (String prefix : new String[] {"", "a", "ii"}) {
            String fitted = SignNames.fit(prefix + name + "1", "", 1, SignNames.LINE_WIDTH);
            assertEquals(0, fitted.codePoints().filter(c -> c >= 0xD800 && c <= 0xDFFF).count(), fitted);
        }
    }

    @Test
    void leavesRoomForTheRestOfTheLineAndBoldText() {
        String server = "bedwars-mjq8x0ab-1";
        String brackets = SignNames.fit(server, "&8[&b&8]", 1, SignNames.LINE_WIDTH);
        assertTrue(SignNames.width("[" + brackets + "]", false) <= SignNames.LINE_WIDTH, brackets);
        String bold = SignNames.fit(server, "<gradient:#00d4ff:#00ff88><bold></bold></gradient>", 1, SignNames.LINE_WIDTH);
        assertTrue(SignNames.width(bold, true) <= SignNames.LINE_WIDTH, bold);
        assertTrue(bold.endsWith("0ab-1"), bold);
    }

    @Test
    void hangingSignsAreNarrower() {
        assertEquals("bedw..0ab-1", SignNames.fit("bedwars-mjq8x0ab-1", "&a", 1, SignNames.HANGING_LINE_WIDTH));
    }

    @Test
    void leavesTheNameAloneWhenTheLineIsAlreadyFull() {
        assertEquals("bedwars-mjq8x0ab-1", SignNames.fit("bedwars-mjq8x0ab-1", "Welcome to our server", 1, SignNames.LINE_WIDTH));
    }
}
