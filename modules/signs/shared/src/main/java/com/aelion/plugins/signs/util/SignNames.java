package com.aelion.plugins.signs.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shortens server names that are wider than a sign line but keeps the end that tells the servers
 * of a group apart. Without this the client drops exactly that part.
 */
public final class SignNames {

    /** Width in pixels that the client draws of one sign line. */
    public static final int LINE_WIDTH = 90;
    public static final int HANGING_LINE_WIDTH = 60;

    private static final String GAP = "..";
    /** Below this a shortened name says nothing, so the line stays as configured. */
    private static final int MIN_NAME_WIDTH = 30;

    /**
     * Names from the panel's scaler: group, creation time in base 36 (starts with l to r until 2039),
     * then a number or a reason. The last digits of the time are enough to tell servers apart.
     */
    private static final Pattern GENERATED =
            Pattern.compile("^(.+)-[l-r][0-9a-z]{4}([0-9a-z]{3})(?:(-[0-9]{1,3})|-heal|-rollout)?$");
    private static final Pattern NUMBERED = Pattern.compile("^(.*[^0-9])([0-9]{1,4})$");

    private static final Pattern FORMATTING = Pattern.compile(
            "[&\u00A7]#[0-9a-fA-F]{6}"
                    + "|[&\u00A7][xX](?:[&\u00A7][0-9a-fA-F]){6}"
                    + "|[&\u00A7][0-9a-fA-Fk-oK-OrR]"
                    + "|(?<!\\\\)<[/!#a-zA-Z][^<>]*>");
    private static final Pattern BOLD = Pattern.compile("[&\u00A7][lL]|<b>|<bold>", Pattern.CASE_INSENSITIVE);

    private SignNames() {
    }

    /**
     * @param name server name without formatting
     * @param line the sign line it goes into, with every other placeholder filled in and the name left out
     * @param uses how often the line contains the name
     * @param lineWidth {@link #LINE_WIDTH} or {@link #HANGING_LINE_WIDTH}
     * @return the name, shortened if the line would be too wide
     */
    public static String fit(String name, String line, int uses, int lineWidth) {
        if (name == null || name.isEmpty() || uses <= 0) {
            return name;
        }
        boolean bold = BOLD.matcher(line).find();
        int budget = (lineWidth - width(FORMATTING.matcher(line).replaceAll(""), bold)) / uses;
        if (width(name, bold) <= budget || budget < MIN_NAME_WIDTH) {
            return name;
        }

        String head;
        String tail;
        Matcher generated = GENERATED.matcher(name);
        Matcher numbered = NUMBERED.matcher(name);
        if (generated.matches()) {
            head = generated.group(1);
            tail = generated.group(2) + (generated.group(3) == null ? "" : generated.group(3));
        } else if (numbered.matches()) {
            head = numbered.group(1);
            tail = numbered.group(2);
        } else {
            // Nothing says which part matters, so let the client cut the end as it always did.
            return name;
        }
        int room = budget - width(GAP, bold) - width(tail, bold);
        return room < 0 ? name : start(head, room, bold) + GAP + tail;
    }

    private static String start(String text, int maxWidth, boolean bold) {
        int used = 0;
        int i = 0;
        while (i < text.length() && used + charWidth(text.charAt(i), bold) <= maxWidth) {
            used += charWidth(text.charAt(i), bold);
            i++;
        }
        if (i > 0 && Character.isHighSurrogate(text.charAt(i - 1))) {
            i--;
        }
        return text.substring(0, i);
    }

    static int width(String text, boolean bold) {
        int sum = 0;
        for (int i = 0; i < text.length(); i++) {
            sum += charWidth(text.charAt(i), bold);
        }
        return sum;
    }

    /** Glyph widths of the default font, including the gap to the next character. */
    private static int charWidth(char c, boolean bold) {
        int width;
        if ("!,.:;i|".indexOf(c) >= 0) {
            width = 2;
        } else if ("'`l".indexOf(c) >= 0) {
            width = 3;
        } else if (" I[]t".indexOf(c) >= 0) {
            width = 4;
        } else if ("\"()*<>fk{}".indexOf(c) >= 0) {
            width = 5;
        } else if (c == '@' || c == '~') {
            width = 7;
        } else {
            width = c < 0x530 ? 6 : 9;
        }
        return bold ? width + 1 : width;
    }
}
