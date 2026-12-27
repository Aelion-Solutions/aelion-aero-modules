package com.aelion.plugins.signs.config;

import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.plugins.signs.util.Strings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * One visibility rule against a fleet member.
 *
 * <p>MOTD predicates are ignored when {@link FleetServerSnapshot#motd()} is null/blank
 * (until the panel/Aero plumbs live MOTD). Remote inputs and regex execution are strictly
 * bounded so crafted MOTDs or server names cannot trigger main-thread ReDoS.
 */
public final class MemberPredicate {

    static final int MAX_RAW_INPUT_LENGTH = 512;
    static final int MAX_MATCH_INPUT_LENGTH = 256;
    static final int MAX_REGEX_LENGTH = 128;
    static final int MAX_REGEX_STEPS = 10_000;

    public enum Kind {
        NAME_CONTAINS,
        NAME_MATCHES,
        LIVE_STATUS,
        CUSTOM_STATE,
        PLAYERS_MIN,
        PLAYERS_MAX,
        JOINABLE,
        MOTD_CONTAINS,
        MOTD_MATCHES
    }

    private static final class RegexStepLimitExceeded extends RuntimeException {
        private static final long serialVersionUID = 1L;

        RegexStepLimitExceeded() {
            super(null, null, false, false);
        }
    }

    private static final class StepCounter {
        int remaining;

        StepCounter(int maxSteps) {
            this.remaining = maxSteps;
        }

        void tick() {
            if (--remaining < 0) {
                throw new RegexStepLimitExceeded();
            }
        }
    }

    private static final class BoundedCharSequence implements CharSequence {
        private final CharSequence delegate;
        private final int start;
        private final int end;
        private final StepCounter counter;

        BoundedCharSequence(CharSequence delegate, int maxSteps) {
            this(delegate, 0, delegate.length(), new StepCounter(maxSteps));
        }

        private BoundedCharSequence(CharSequence delegate, int start, int end, StepCounter counter) {
            this.delegate = delegate;
            this.start = start;
            this.end = end;
            this.counter = counter;
        }

        @Override
        public int length() {
            return end - start;
        }

        @Override
        public char charAt(int index) {
            counter.tick();
            if (index < 0 || index >= length()) {
                throw new IndexOutOfBoundsException("Index " + index + " out of bounds for length " + length());
            }
            return delegate.charAt(start + index);
        }

        @Override
        public CharSequence subSequence(int subStart, int subEnd) {
            if (subStart < 0 || subEnd > length() || subStart > subEnd) {
                throw new IndexOutOfBoundsException("Invalid subsequence [" + subStart + ", " + subEnd + ")");
            }
            return new BoundedCharSequence(delegate, start + subStart, start + subEnd, counter);
        }

        @Override
        public String toString() {
            return delegate.subSequence(start, end).toString();
        }
    }

    private final Kind kind;
    private final String stringValue;
    private final List<String> stringList;
    private final int intValue;
    private final boolean boolValue;
    private final Pattern pattern;

    private MemberPredicate(
            Kind kind,
            String stringValue,
            List<String> stringList,
            int intValue,
            boolean boolValue,
            Pattern pattern
    ) {
        this.kind = kind;
        this.stringValue = stringValue;
        this.stringList = stringList;
        this.intValue = intValue;
        this.boolValue = boolValue;
        this.pattern = pattern;
    }

    public Kind kind() {
        return kind;
    }

    /**
     * @return {@code true} if the member matches this predicate; MOTD rules with no MOTD
     *         always return {@code true} (ignored)
     */
    public boolean matches(FleetServerSnapshot member) {
        if (member == null) {
            return false;
        }
        switch (kind) {
            case NAME_CONTAINS:
                return containsIgnoreCase(truncate(member.name(), MAX_MATCH_INPUT_LENGTH), stringValue);
            case NAME_MATCHES:
                return safeRegexFind(pattern, truncate(member.name(), MAX_MATCH_INPUT_LENGTH));
            case LIVE_STATUS: {
                String live = member.liveStatus() == null ? "" : member.liveStatus().toLowerCase(Locale.ROOT);
                for (String allowed : stringList) {
                    if (live.equals(allowed)) {
                        return true;
                    }
                }
                return false;
            }
            case CUSTOM_STATE: {
                String state = member.customState() == null ? "" : member.customState().trim().toLowerCase(Locale.ROOT);
                for (String allowed : stringList) {
                    if (state.equals(allowed)) {
                        return true;
                    }
                }
                return false;
            }
            case PLAYERS_MIN:
                return member.currentPlayers() >= intValue;
            case PLAYERS_MAX:
                return member.currentPlayers() <= intValue;
            case JOINABLE:
                return member.joinable() == boolValue;
            case MOTD_CONTAINS: {
                String raw = member.motd();
                if (raw == null) {
                    return true; // not reported yet — ignored
                }
                return containsIgnoreCase(stripColors(raw), stringValue);
            }
            case MOTD_MATCHES: {
                String raw = member.motd();
                if (raw == null) {
                    return true; // not reported yet — ignored
                }
                String motd = stripColors(raw);
                return safeRegexFind(pattern, motd);
            }
            default:
                return false;
        }
    }

    /**
     * Human-readable reason used by {@code /aesign debug}.
     */
    public String describe() {
        switch (kind) {
            case NAME_CONTAINS:
                return "name-contains=" + stringValue;
            case NAME_MATCHES:
                return "name-matches=" + stringValue;
            case LIVE_STATUS:
                return "live-status=" + stringList;
            case CUSTOM_STATE:
                return "custom-state=" + stringList;
            case PLAYERS_MIN:
                return "players-min=" + intValue;
            case PLAYERS_MAX:
                return "players-max=" + intValue;
            case JOINABLE:
                return "joinable=" + boolValue;
            case MOTD_CONTAINS:
                return "motd-contains=" + stringValue;
            case MOTD_MATCHES:
                return "motd-matches=" + stringValue;
            default:
                return kind.name();
        }
    }

    public static MemberPredicate nameContains(String value) {
        return new MemberPredicate(Kind.NAME_CONTAINS, value, null, 0, false, null);
    }

    public static MemberPredicate nameMatches(String regex) {
        return new MemberPredicate(Kind.NAME_MATCHES, regex, null, 0, false, compile(regex));
    }

    public static MemberPredicate liveStatus(List<String> statuses) {
        return listPredicate(Kind.LIVE_STATUS, statuses);
    }

    public static MemberPredicate customState(List<String> states) {
        return listPredicate(Kind.CUSTOM_STATE, states);
    }

    private static MemberPredicate listPredicate(Kind kind, List<String> items) {
        List<String> normalized = new ArrayList<String>();
        if (items != null) {
            for (String s : items) {
                if (!Strings.isBlank(s)) {
                    normalized.add(s.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return new MemberPredicate(
                kind,
                null,
                Collections.unmodifiableList(normalized),
                0,
                false,
                null
        );
    }

    public static MemberPredicate playersMin(int min) {
        return new MemberPredicate(Kind.PLAYERS_MIN, null, null, min, false, null);
    }

    public static MemberPredicate playersMax(int max) {
        return new MemberPredicate(Kind.PLAYERS_MAX, null, null, max, false, null);
    }

    public static MemberPredicate joinable(boolean value) {
        return new MemberPredicate(Kind.JOINABLE, null, null, 0, value, null);
    }

    public static MemberPredicate motdContains(String value) {
        return new MemberPredicate(Kind.MOTD_CONTAINS, value, null, 0, false, null);
    }

    public static MemberPredicate motdMatches(String regex) {
        return new MemberPredicate(Kind.MOTD_MATCHES, regex, null, 0, false, compile(regex));
    }

    /**
     * Parse one map entry from YAML list item, e.g. {@code {name-contains: "bw-"}}.
     *
     * @return predicate, or {@code null} if the map is empty/unknown
     */
    @SuppressWarnings("unchecked")
    public static MemberPredicate fromMap(Object raw) {
        if (!(raw instanceof java.util.Map)) {
            return null;
        }
        java.util.Map<String, Object> map = (java.util.Map<String, Object>) raw;
        if (map.containsKey("name-contains")) {
            return nameContains(String.valueOf(map.get("name-contains")));
        }
        if (map.containsKey("name-matches")) {
            return nameMatches(String.valueOf(map.get("name-matches")));
        }
        if (map.containsKey("live-status")) {
            return liveStatus(readStringList(map.get("live-status")));
        }
        if (map.containsKey("custom-state")) {
            return customState(readStringList(map.get("custom-state")));
        }
        if (map.containsKey("players-min")) {
            return playersMin(toInt(map.get("players-min"), 0));
        }
        if (map.containsKey("players-max")) {
            return playersMax(toInt(map.get("players-max"), Integer.MAX_VALUE));
        }
        if (map.containsKey("joinable")) {
            return joinable(toBoolean(map.get("joinable")));
        }
        if (map.containsKey("motd-contains")) {
            return motdContains(String.valueOf(map.get("motd-contains")));
        }
        if (map.containsKey("motd-matches")) {
            return motdMatches(String.valueOf(map.get("motd-matches")));
        }
        return null;
    }

    private static List<String> readStringList(Object v) {
        List<String> list = new ArrayList<String>();
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                list.add(String.valueOf(o));
            }
        } else if (v != null) {
            list.add(String.valueOf(v));
        }
        return list;
    }

    private static Pattern compile(String regex) {
        if (Strings.isBlank(regex) || regex.length() > MAX_REGEX_LENGTH) {
            return null;
        }
        try {
            return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
        } catch (PatternSyntaxException ex) {
            return null;
        }
    }

    private static boolean safeRegexFind(Pattern pattern, String input) {
        if (pattern == null || input == null) {
            return false;
        }
        try {
            return pattern.matcher(new BoundedCharSequence(input, MAX_REGEX_STEPS)).find();
        } catch (RegexStepLimitExceeded ex) {
            return false;
        }
    }

    private static String truncate(String raw, int maxLength) {
        if (raw == null || raw.length() <= maxLength) {
            return raw;
        }
        return raw.substring(0, maxLength);
    }

    private static boolean containsIgnoreCase(String haystack, String needle) {
        if (haystack == null || needle == null) {
            return false;
        }
        return haystack.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    /**
     * Strips legacy {@code §X}/{@code &X} codes, {@code &#RRGGBB}/{@code §#RRGGBB} hex codes,
     * Spigot {@code §x§R§R§G§G§B§B}/{@code &x&R&R&G&G&B&B} hex sequences, and MiniMessage tags
     * in linear time over a bounded input prefix.
     */
    static String stripColors(String input) {
        if (input == null) {
            return null;
        }
        String bounded = truncate(input, MAX_RAW_INPUT_LENGTH);
        int len = bounded.length();
        StringBuilder out = new StringBuilder(Math.min(len, MAX_MATCH_INPUT_LENGTH));
        int i = 0;
        while (i < len && out.length() < MAX_MATCH_INPUT_LENGTH) {
            char c = bounded.charAt(i);
            if ((c == '\u00A7' || c == '&') && i + 1 < len) {
                char next = bounded.charAt(i + 1);
                if (next == '#' && i + 7 < len && isHexSequence(bounded, i + 2, 6)) {
                    i += 8;
                    continue;
                }
                if ((next == 'x' || next == 'X') && i + 13 < len && isSpigotHexSequence(bounded, i)) {
                    i += 14;
                    continue;
                }
                if (isLegacyFormatCode(Character.toLowerCase(next))) {
                    i += 2;
                    continue;
                }
            }
            if (c == '<') {
                int tagEnd = findMiniMessageTagEnd(bounded, i);
                if (tagEnd > i) {
                    i = tagEnd + 1;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static int findMiniMessageTagEnd(String input, int start) {
        int len = input.length();
        if (start + 2 >= len) {
            return -1;
        }
        char first = input.charAt(start + 1);
        if (first != '/' && first != '!' && first != '#' && !isAsciiLetter(first)) {
            return -1;
        }
        int limit = Math.min(len, start + 129);
        char quote = 0;
        for (int j = start + 1; j < limit; j++) {
            char ch = input.charAt(j);
            if (quote != 0) {
                if (ch == '\\' && j + 1 < limit) {
                    j++;
                } else if (ch == quote) {
                    quote = 0;
                }
                continue;
            }
            if (ch == '\'' || ch == '"') {
                quote = ch;
            } else if (ch == '<') {
                return -1;
            } else if (ch == '>') {
                return j;
            }
        }
        return -1;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isLegacyFormatCode(char c) {
        return (c >= '0' && c <= '9')
                || (c >= 'a' && c <= 'f')
                || (c >= 'k' && c <= 'o')
                || c == 'r';
    }

    private static boolean isHexSequence(String s, int start, int length) {
        for (int idx = start; idx < start + length; idx++) {
            if (!isHexDigit(s.charAt(idx))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSpigotHexSequence(String s, int start) {
        for (int n = 0; n < 6; n++) {
            int pIdx = start + 2 + (n * 2);
            char p = s.charAt(pIdx);
            char d = s.charAt(pIdx + 1);
            if ((p != '\u00A7' && p != '&') || !isHexDigit(d)) {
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

    private static int toInt(Object raw, int fallback) {
        if (raw instanceof Number) {
            return ((Number) raw).intValue();
        }
        if (raw == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static boolean toBoolean(Object raw) {
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        return "true".equalsIgnoreCase(String.valueOf(raw));
    }
}
