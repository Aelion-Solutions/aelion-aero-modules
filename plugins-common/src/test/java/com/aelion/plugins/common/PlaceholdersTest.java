package com.aelion.plugins.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PlaceholdersTest {

    @Test
    void replacesTokens() {
        Map<String, String> values = new HashMap<String, String>();
        values.put("name", "Lobby");
        values.put("online", "3");
        values.put("max", "20");
        String out = Placeholders.apply("Hello %name% (%online%/%max%)", values);
        assertEquals("Hello Lobby (3/20)", out);
    }

    @Test
    void singlePassNeverPerformsSecondOrderPlaceholderExpansion() {
        // Regardless of map insertion order, %motd% containing %name% must NEVER expand %name%.
        Map<String, String> forward = new LinkedHashMap<String, String>();
        forward.put("motd", "Try %name% now");
        forward.put("name", "SecretServer");
        assertEquals("MOTD: Try %name% now | SecretServer",
                Placeholders.apply("MOTD: %motd% | %name%", forward));

        Map<String, String> reverse = new LinkedHashMap<String, String>();
        reverse.put("name", "SecretServer");
        reverse.put("motd", "Try %name% now");
        assertEquals("MOTD: Try %name% now | SecretServer",
                Placeholders.apply("MOTD: %motd% | %name%", reverse));
    }

    @Test
    void boundsOutputSizeAndHandlesEdgeCasePercents() {
        Map<String, String> values = new HashMap<String, String>();
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            huge.append("ABCDEFGH");
        }
        values.put("motd", huge.toString());
        values.put("%name%", "Arena");

        String bounded = Placeholders.apply("%motd%%motd%", values);
        assertEquals(Placeholders.MAX_OUTPUT_LENGTH, bounded.length());

        String customBounded = Placeholders.apply("Header %motd%", values, 32);
        assertEquals(32, customBounded.length());
        assertTrue(customBounded.startsWith("Header ABC"));

        // Literal % and double %% before valid token must be handled cleanly
        assertEquals("100% %Arena %unknown%",
                Placeholders.apply("100% %%name% %unknown%", values));
    }
}
