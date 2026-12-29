package com.aelion.plugins.common;

import java.util.HashMap;
import java.util.Map;

/**
 * Single-pass {@code %placeholder%} replacement for sign lines and messages.
 *
 * <p>Performs a single left-to-right scan so substituted values are never re-scanned
 * for nested placeholders (preventing second-order expansion and amplification DoS),
 * and caps output length to a safe upper bound.
 */
public final class Placeholders {

    /** Maximum rendered output length to prevent string/packet amplification DoS. */
    public static final int MAX_OUTPUT_LENGTH = 4096;

    private Placeholders() {
    }

    public static String apply(String template, Map<String, String> values) {
        return apply(template, values, MAX_OUTPUT_LENGTH);
    }

    public static String apply(String template, Map<String, String> values, int maxOutputLength) {
        if (template == null) {
            return "";
        }
        int limit = maxOutputLength <= 0 ? MAX_OUTPUT_LENGTH : maxOutputLength;
        if (values == null || values.isEmpty()) {
            return template.length() <= limit ? template : template.substring(0, limit);
        }

        Map<String, String> normalized = new HashMap<String, String>(values.size() * 2);
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey();
            if (key == null || key.isEmpty()) {
                continue;
            }
            String tokenName;
            if (key.length() >= 2 && key.startsWith("%") && key.endsWith("%")) {
                tokenName = key.substring(1, key.length() - 1);
            } else if (!key.startsWith("%")) {
                tokenName = key;
            } else {
                continue;
            }
            if (!tokenName.isEmpty()) {
                normalized.put(tokenName, entry.getValue() == null ? "" : entry.getValue());
            }
        }
        if (normalized.isEmpty()) {
            return template.length() <= limit ? template : template.substring(0, limit);
        }

        int len = template.length();
        StringBuilder out = new StringBuilder(Math.min(len + 32, limit));
        int i = 0;
        while (i < len && out.length() < limit) {
            char c = template.charAt(i);
            if (c == '%') {
                int end = template.indexOf('%', i + 1);
                if (end > i + 1) {
                    String key = template.substring(i + 1, end);
                    String replacement = normalized.get(key);
                    if (replacement != null) {
                        appendBounded(out, replacement, limit);
                        i = end + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static void appendBounded(StringBuilder out, String text, int limit) {
        int remaining = limit - out.length();
        if (remaining <= 0 || text.isEmpty()) {
            return;
        }
        if (text.length() <= remaining) {
            out.append(text);
        } else {
            out.append(text, 0, remaining);
        }
    }
}
