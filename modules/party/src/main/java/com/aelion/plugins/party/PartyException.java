package com.aelion.plugins.party;

/** Something a player asked for is not possible. Carries the message to show. */
final class PartyException extends Exception {

    private static final long serialVersionUID = 1L;

    private final String key;
    private final transient Object[] values;

    PartyException(String key, Object... values) {
        super(key, null, false, false);
        this.key = key;
        this.values = values;
    }

    String key() {
        return key;
    }

    Object[] values() {
        return values;
    }
}
