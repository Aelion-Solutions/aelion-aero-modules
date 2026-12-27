package com.aelion.plugins.signs.paper.v26;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;

/**
 * Parses sign lines and messages via Adventure {@link MiniMessage}, seamlessly supporting
 * legacy {@code &} / {@code §} codes (including {@code &#RRGGBB} and Spigot {@code §x§R§R§G§G§B§B} hex)
 * alongside visual MiniMessage tags ({@code <gradient>}, {@code <#hex>}, {@code <bold>}, etc.).
 * Interactive/executable tags ({@code <click>}, {@code <hover>}, {@code <insertion>}, {@code <nbt>}, etc.)
 * are intentionally excluded so untrusted fleet metadata can never inject clickable commands.
 */
public final class PaperTextParser {

    private static final String RESET_DECORATIONS = "<!b><!i><!u><!st><!obf>";
    private static final MiniMessage MINI_MESSAGE = MiniMessage.builder()
            .tags(TagResolver.builder()
                    .resolvers(
                            StandardTags.color(),
                            StandardTags.decorations(),
                            StandardTags.gradient(),
                            StandardTags.rainbow(),
                            StandardTags.transition(),
                            StandardTags.reset(),
                            StandardTags.newline()
                    )
                    .build())
            .build();

    private PaperTextParser() {
    }

    public static Component parse(String raw) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        return MINI_MESSAGE.deserialize(toMiniMessage(raw));
    }

    /**
     * Escapes untrusted remote or user-supplied text (such as server MOTD, display name,
     * group name, custom state, layout, or filter) before placeholder substitution:
     * <ul>
     *   <li>Strips raw {@code §} formatting/hex sequences so legacy codes cannot reach clients.</li>
     *   <li>Neutralizes line breaks ({@code \r}, {@code \n}) and control characters.</li>
     *   <li>Escapes {@code \}, {@code <}, and {@code &} so trailing backslashes cannot swallow
     *       closing template tags, MiniMessage tags stay literal, and {@link #toMiniMessage}
     *       never re-translates {@code &} color/hex codes inside untrusted values.</li>
     * </ul>
     */
    public static String escapeTags(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        int len = raw.length();
        StringBuilder out = new StringBuilder(len + 16);
        int i = 0;
        while (i < len) {
            char c = raw.charAt(i);
            if (c == '\r') {
                if (i + 1 < len && raw.charAt(i + 1) == '\n') {
                    i++;
                }
                out.append(' ');
                i++;
                continue;
            }
            if (c == '\n' || c == '\t') {
                out.append(' ');
                i++;
                continue;
            }
            if (c < 0x20 || c == 0x7F) {
                i++;
                continue;
            }
            if (c == '\u00A7') {
                i += sectionCodeLength(raw, i);
                continue;
            }
            if (c == '\\') {
                out.append("\\\\");
            } else if (c == '<') {
                out.append("\\<");
            } else if (c == '&') {
                out.append("\\&");
            } else {
                out.append(c);
            }
            i++;
        }
        return out.toString();
    }

    private static int sectionCodeLength(String input, int start) {
        int len = input.length();
        if (start + 1 >= len) {
            return 1;
        }
        char next = input.charAt(start + 1);
        if (next == '#' && start + 7 < len && isHexSequence(input, start + 2, 6)) {
            return 8;
        }
        if ((next == 'x' || next == 'X') && start + 13 < len && extractSpigotHex(input, start) != null) {
            return 14;
        }
        if (legacyCodeToTag(Character.toLowerCase(next)) != null) {
            return 2;
        }
        return 1;
    }

    /**
     * Translates legacy {@code &}/{@code §} color and format codes into MiniMessage tags while
     * leaving native MiniMessage tags intact and honoring {@link #escapeTags(String)} escapes.
     */
    public static String toMiniMessage(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        int len = input.length();
        StringBuilder out = new StringBuilder(len + 16);
        int i = 0;
        while (i < len) {
            char c = input.charAt(i);
            if (c == '\\' && i + 1 < len) {
                char next = input.charAt(i + 1);
                if (next == '\\') {
                    out.append("\\\\");
                    i += 2;
                    continue;
                }
                if (next == '<') {
                    out.append("\\<");
                    i += 2;
                    continue;
                }
                if (next == '&') {
                    out.append('&');
                    i += 2;
                    continue;
                }
            }
            if ((c == '&' || c == '\u00A7') && i + 1 < len) {
                char next = input.charAt(i + 1);

                // &#RRGGBB or §#RRGGBB
                if (next == '#' && i + 7 < len && isHexSequence(input, i + 2, 6)) {
                    out.append(RESET_DECORATIONS)
                            .append("<#")
                            .append(input.substring(i + 2, i + 8).toLowerCase(Locale.ROOT))
                            .append('>');
                    i += 8;
                    continue;
                }

                // §x§R§R§G§G§B§B or &x&R&R&G&G&B&B
                if ((next == 'x' || next == 'X') && i + 13 < len) {
                    String hex = extractSpigotHex(input, i);
                    if (hex != null) {
                        out.append(RESET_DECORATIONS).append("<#").append(hex).append('>');
                        i += 14;
                        continue;
                    }
                }

                String tag = legacyCodeToTag(Character.toLowerCase(next));
                if (tag != null) {
                    out.append(tag);
                    i += 2;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static boolean isHexSequence(String s, int start, int length) {
        for (int idx = start; idx < start + length; idx++) {
            if (!isHexDigit(s.charAt(idx))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isHexDigit(char c) {
        return (c >= '0' && c <= '9')
                || (c >= 'a' && c <= 'f')
                || (c >= 'A' && c <= 'F');
    }

    private static String extractSpigotHex(String input, int start) {
        char[] hex = new char[6];
        for (int n = 0; n < 6; n++) {
            int prefixIdx = start + 2 + (n * 2);
            char p = input.charAt(prefixIdx);
            char digit = input.charAt(prefixIdx + 1);
            if ((p != '&' && p != '\u00A7') || !isHexDigit(digit)) {
                return null;
            }
            hex[n] = Character.toLowerCase(digit);
        }
        return new String(hex);
    }

    private static String legacyCodeToTag(char code) {
        return switch (code) {
            case '0' -> RESET_DECORATIONS + "<black>";
            case '1' -> RESET_DECORATIONS + "<dark_blue>";
            case '2' -> RESET_DECORATIONS + "<dark_green>";
            case '3' -> RESET_DECORATIONS + "<dark_aqua>";
            case '4' -> RESET_DECORATIONS + "<dark_red>";
            case '5' -> RESET_DECORATIONS + "<dark_purple>";
            case '6' -> RESET_DECORATIONS + "<gold>";
            case '7' -> RESET_DECORATIONS + "<gray>";
            case '8' -> RESET_DECORATIONS + "<dark_gray>";
            case '9' -> RESET_DECORATIONS + "<blue>";
            case 'a' -> RESET_DECORATIONS + "<green>";
            case 'b' -> RESET_DECORATIONS + "<aqua>";
            case 'c' -> RESET_DECORATIONS + "<red>";
            case 'd' -> RESET_DECORATIONS + "<light_purple>";
            case 'e' -> RESET_DECORATIONS + "<yellow>";
            case 'f' -> RESET_DECORATIONS + "<white>";
            case 'k' -> "<obfuscated>";
            case 'l' -> "<bold>";
            case 'm' -> "<strikethrough>";
            case 'n' -> "<underlined>";
            case 'o' -> "<italic>";
            case 'r' -> "<reset>";
            default -> null;
        };
    }
}
