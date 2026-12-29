package com.aelion.plugins.signs.runtime;

/**
 * Outcome of a player clicking a managed wall sign.
 */
public enum SignClickOutcome {
    CONNECTING,
    CONNECTING_VIP,
    COOLDOWN,
    FULL,
    DRAINING,
    INGAME,
    DENIED;

    public boolean isConnected() {
        return this == CONNECTING || this == CONNECTING_VIP;
    }
}
