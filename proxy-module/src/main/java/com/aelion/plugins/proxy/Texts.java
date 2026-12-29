package com.aelion.plugins.proxy;

import com.aelion.aero.module.ModuleConfig;
import java.util.List;
import java.util.regex.Pattern;

/** Reads texts from {@code config.yml} and fills in colours and placeholders. */
final class Texts {

    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])([0-9a-fA-F])"
            + "([0-9a-fA-F])([0-9a-fA-F])");
    private static final Pattern CODE = Pattern.compile("&(?=[0-9a-fk-orA-FK-OR])");

    private Texts() {
    }

    /** Lines of a list, or a single text. */
    static List<String> lines(ModuleConfig config, String path) {
        List<String> lines = config.strings(path);
        String single = config.string(path, "");
        return lines.isEmpty() && !single.isEmpty() ? single.lines().toList() : lines;
    }

    /**
     * @param values placeholder names and their values in turn
     * @return text with {@code §} codes
     */
    static String format(String raw, Object... values) {
        String text = HEX.matcher(raw).replaceAll("§x§$1§$2§$3§$4§$5§$6");
        text = CODE.matcher(text).replaceAll("§");
        // One pass, so a value that looks like a placeholder stays as it is.
        StringBuilder filled = new StringBuilder();
        int at = 0;
        while (at < text.length()) {
            int length = 0;
            for (int i = 0; i < values.length && length == 0; i += 2) {
                String placeholder = "{" + values[i] + "}";
                if (text.startsWith(placeholder, at)) {
                    filled.append(String.valueOf(values[i + 1]).replaceAll("§.?", ""));
                    length = placeholder.length();
                }
            }
            if (length == 0) {
                filled.append(text.charAt(at));
                length = 1;
            }
            at += length;
        }
        return filled.toString();
    }
}
