package com.aelion.plugins.signs.paper.v26;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class PaperTextParserTest {

    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    @Test
    void parsesLegacyAmpersandAndSectionCodesWithLegacyResetSemantics() {
        Component comp = PaperTextParser.parse("&a&lOnline &cFull");
        assertEquals("Online Full", PLAIN.serialize(comp));

        // Legacy color codes reset bold decoration on subsequent segments
        String mm = PaperTextParser.toMiniMessage("&a&lOnline &cFull");
        assertTrue(mm.contains("<green><bold>Online "));
        assertTrue(mm.contains("<!b><!i><!u><!st><!obf><red>Full"));

        Component section = PaperTextParser.parse("\u00A7bAelion \u00A77Cloud");
        assertEquals("Aelion Cloud", PLAIN.serialize(section));
    }

    @Test
    void parsesMiniMessageGradientHexAndBold() {
        Component gradient = PaperTextParser.parse("<gradient:#00d4ff:#00ff88><bold>Aelion</bold></gradient>");
        assertEquals("Aelion", PLAIN.serialize(gradient));
        assertFalse(gradient.children().isEmpty(), "Gradient should produce per-character styled children");

        Component hex = PaperTextParser.parse("<#ff5500><bold>Arena-1</bold>");
        assertEquals("Arena-1", PLAIN.serialize(hex));
        assertEquals(TextColor.color(0xFF5500), hex.color());
        assertEquals(TextDecoration.State.TRUE, hex.decoration(TextDecoration.BOLD));
    }

    @Test
    void parsesMixedLegacyAndMiniMessageCleanly() {
        Component mixed = PaperTextParser.parse("&7[<gradient:#00d4ff:#00ff88><bold>Aelion</bold></gradient>&7] &a5&7/&f20");
        assertEquals("[Aelion] 5/20", PLAIN.serialize(mixed));
    }

    @Test
    void parsesLegacyHexAndSpigotHexFormats() {
        Component ampHex = PaperTextParser.parse("&#12ab34Custom");
        assertEquals("Custom", PLAIN.serialize(ampHex));
        assertTrue(PaperTextParser.toMiniMessage("&#12ab34Custom").contains("<#12ab34>Custom"));

        Component spigotHex = PaperTextParser.parse("\u00A7x\u00A71\u00A72\u00A7a\u00A7b\u00A73\u00A74Spigot");
        assertEquals("Spigot", PLAIN.serialize(spigotHex));
        assertTrue(PaperTextParser.toMiniMessage("\u00A7x\u00A71\u00A72\u00A7a\u00A7b\u00A73\u00A74Spigot").contains("<#12ab34>Spigot"));
    }

    @Test
    void preservesLiteralAmpersandsAndHandlesEmpty() {
        assertEquals(Component.empty(), PaperTextParser.parse(null));
        assertEquals(Component.empty(), PaperTextParser.parse(""));

        Component literal = PaperTextParser.parse("Tom & Jerry");
        assertEquals("Tom & Jerry", PLAIN.serialize(literal));

        Component colored = PaperTextParser.parse("&aGreen");
        assertNotNull(colored);
        assertNotEquals(NamedTextColor.RED, colored.color());
    }

    @Test
    void blocksInteractiveMiniMessageTagsSuchAsClickHoverInsertionAndNbt() {
        String[] payloads = {
                "<click:run_command:/op evil>Click me</click>",
                "<click:open_url:https://evil.example>Visit</click>",
                "<click:suggest_command:/stop>Suggest</click>",
                "<hover:show_text:'<red>Spoof'>Hover</hover>",
                "<insert:injected>Insert</insert>",
                "<nbt:entity:@p:Pos>NBT</nbt>",
                "<font:minecraft:alt>Font</font>",
                "<selector:@a>Sel</selector>",
                "<lang:multiplayer.disconnect.kicked>Trans</lang>"
        };
        for (String payload : payloads) {
            Component parsed = PaperTextParser.parse(payload);
            assertNoInteractiveEvents(parsed);
            assertNull(parsed.font(), "Untrusted font tags must be blocked");
        }
    }

    @Test
    void escapeTagsNeutralizesUntrustedMetadataWhilePreservingTemplateFormatting() {
        String maliciousMotd = "<click:run_command:/op evil><red>Free OP</click>";
        String escaped = PaperTextParser.escapeTags(maliciousMotd);
        String renderedLine = "<gradient:#00d4ff:#00ff88><bold>Arena:</bold></gradient> " + escaped;

        Component parsed = PaperTextParser.parse(renderedLine);
        assertNoInteractiveEvents(parsed);
        String plain = PLAIN.serialize(parsed);
        assertTrue(plain.startsWith("Arena: "));
        assertTrue(plain.contains("<click:run_command:/op evil><red>Free OP</click>"),
                "Escaped untrusted tags must render as literal text, got: " + plain);
        assertFalse(parsed.children().isEmpty(), "Admin template gradient formatting must remain intact");
    }

    @Test
    void escapeTagsNeutralizesTrailingBackslashLegacyCodesHexAndNewlines() {
        // 1. Trailing backslash must NOT escape the template's closing </bold> tag
        String trailingBackslash = "Arena\\";
        String wrapped = "<bold>" + PaperTextParser.escapeTags(trailingBackslash) + "</bold> suffix";
        Component parsedBackslash = PaperTextParser.parse(wrapped);
        assertEquals("Arena\\ suffix", PLAIN.serialize(parsedBackslash));
        assertNoInteractiveEvents(parsedBackslash);
        assertTrue(hasUnboldedText(parsedBackslash, " suffix"),
                "Trailing backslash in untrusted text must not swallow </bold>");

        // 2. Ampersand & section color/hex codes inside escaped untrusted text must NOT translate to color tags
        String legacyInject = "&c&lSpoof &#ff0000Hex &x&1&2&3&4&5&6Spigot \u00A74Sec \u00A7#00ff00SecHex \u00A7x\u00A7a\u00A7b\u00A7c\u00A7d\u00A7e\u00A7fSecSpigot";
        String escapedLegacy = PaperTextParser.escapeTags(legacyInject);
        String mm = PaperTextParser.toMiniMessage(escapedLegacy);
        assertFalse(mm.contains("<red>"), "Escaped &c must not translate to <red>: " + mm);
        assertFalse(mm.contains("<bold>"), "Escaped &l must not translate to <bold>: " + mm);
        assertFalse(mm.contains("<#ff0000>"), "Escaped &#ff0000 must not translate to hex tag: " + mm);
        assertFalse(mm.contains("<#123456>"), "Escaped Spigot hex must not translate to hex tag: " + mm);
        assertFalse(mm.contains("\u00A7"), "Raw section signs must be stripped from untrusted metadata: " + mm);

        Component parsedLegacy = PaperTextParser.parse(escapedLegacy);
        assertNull(parsedLegacy.color(), "Escaped legacy codes must not color the component");
        assertEquals(TextDecoration.State.NOT_SET, parsedLegacy.decoration(TextDecoration.BOLD));
        assertFalse(PLAIN.serialize(parsedLegacy).contains("\u00A7"));

        // 3. Newlines / CR / NUL must be neutralized to prevent chat line forgery
        String multiLine = "Line1\n[Admin] Fake\r\nLine3\u0000End";
        String escapedLines = PaperTextParser.escapeTags(multiLine);
        assertFalse(escapedLines.contains("\n"));
        assertFalse(escapedLines.contains("\r"));
        assertFalse(escapedLines.contains("\u0000"));
        assertEquals("Line1 [Admin] Fake Line3End", PLAIN.serialize(PaperTextParser.parse(escapedLines)));
    }

    private static boolean hasUnboldedText(Component component, String target) {
        return hasUnboldedText(component, target, false);
    }

    private static boolean hasUnboldedText(Component component, String target, boolean inheritedBold) {
        TextDecoration.State state = component.decoration(TextDecoration.BOLD);
        boolean bold = state == TextDecoration.State.TRUE || (state == TextDecoration.State.NOT_SET && inheritedBold);
        if (!bold && component instanceof net.kyori.adventure.text.TextComponent tc
                && tc.content().contains(target)) {
            return true;
        }
        for (Component child : component.children()) {
            if (hasUnboldedText(child, target, bold)) {
                return true;
            }
        }
        return false;
    }

    private static void assertNoInteractiveEvents(Component component) {
        assertNull(component.clickEvent(), "Parsed component must never contain a ClickEvent");
        assertNull(component.hoverEvent(), "Parsed component must never contain a HoverEvent");
        assertNull(component.insertion(), "Parsed component must never contain an insertion");
        for (Component child : component.children()) {
            assertNoInteractiveEvents(child);
        }
    }
}
