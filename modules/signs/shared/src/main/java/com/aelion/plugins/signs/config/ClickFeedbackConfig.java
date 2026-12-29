package com.aelion.plugins.signs.config;

import org.bukkit.configuration.ConfigurationSection;

/**
 * Configurable Sound + ActionBar feedback shown when a player clicks a managed sign.
 */
public final class ClickFeedbackConfig {

    public static final class Entry {
        private final String message;
        private final String sound;
        private final float volume;
        private final float pitch;

        public Entry(String message, String sound, float volume, float pitch) {
            this.message = message == null ? "" : message;
            this.sound = sound == null ? "" : sound.trim();
            this.volume = Math.max(0.0f, volume);
            this.pitch = Math.max(0.1f, Math.min(2.0f, pitch));
        }

        public String message() {
            return message;
        }

        public String sound() {
            return sound;
        }

        public float volume() {
            return volume;
        }

        public float pitch() {
            return pitch;
        }
    }

    private final boolean enabled;
    private final boolean actionBarEnabled;
    private final boolean soundEnabled;
    private final Entry connecting;
    private final Entry connectingVip;
    private final Entry full;
    private final Entry draining;
    private final Entry ingame;
    private final Entry cooldown;
    private final Entry denied;

    public ClickFeedbackConfig(
            boolean enabled,
            boolean actionBarEnabled,
            boolean soundEnabled,
            Entry connecting,
            Entry connectingVip,
            Entry full,
            Entry draining,
            Entry ingame,
            Entry cooldown,
            Entry denied
    ) {
        this.enabled = enabled;
        this.actionBarEnabled = actionBarEnabled;
        this.soundEnabled = soundEnabled;
        this.connecting = connecting != null ? connecting : defaults().connecting;
        this.connectingVip = connectingVip != null ? connectingVip : defaults().connectingVip;
        this.full = full != null ? full : defaults().full;
        this.draining = draining != null ? draining : defaults().draining;
        this.ingame = ingame != null ? ingame : defaults().ingame;
        this.cooldown = cooldown != null ? cooldown : defaults().cooldown;
        this.denied = denied != null ? denied : defaults().denied;
    }

    public static ClickFeedbackConfig defaults() {
        return new ClickFeedbackConfig(
                true,
                true,
                true,
                new Entry("&aConnecting to &f%name%&a...", "ENTITY_EXPERIENCE_ORB_PICKUP", 0.7f, 1.2f),
                new Entry("&6VIP Join &8» &aConnecting to full server &f%name%&a...", "ENTITY_EXPERIENCE_ORB_PICKUP", 0.7f, 1.5f),
                new Entry("&cServer &f%name% &cis full &7(%online%/%max%)", "ENTITY_VILLAGER_NO", 0.7f, 1.0f),
                new Entry("&6Server &f%name% &6is draining for maintenance.", "ENTITY_VILLAGER_NO", 0.7f, 0.9f),
                new Entry("&6Server &f%name% &6is already in-game.", "ENTITY_VILLAGER_NO", 0.7f, 0.9f),
                new Entry("&ePlease wait a moment before clicking again.", "UI_BUTTON_CLICK", 0.5f, 0.8f),
                new Entry("&cNo joinable server for &e%group%&c.", "ENTITY_VILLAGER_NO", 0.7f, 1.0f)
        );
    }

    public static ClickFeedbackConfig from(ConfigurationSection section) {
        ClickFeedbackConfig def = defaults();
        if (section == null) {
            return def;
        }
        boolean enabled = section.getBoolean("enabled", def.enabled);
        boolean actionbar = section.getBoolean("actionbar", def.actionBarEnabled);
        boolean sound = section.getBoolean("sound", def.soundEnabled);
        return new ClickFeedbackConfig(
                enabled,
                actionbar,
                sound,
                readEntry(section.getConfigurationSection("connecting"), def.connecting),
                readEntry(section.getConfigurationSection("connecting-vip"), def.connectingVip),
                readEntry(section.getConfigurationSection("full"), def.full),
                readEntry(section.getConfigurationSection("draining"), def.draining),
                readEntry(section.getConfigurationSection("ingame"), def.ingame),
                readEntry(section.getConfigurationSection("cooldown"), def.cooldown),
                readEntry(section.getConfigurationSection("denied"), def.denied)
        );
    }

    private static Entry readEntry(ConfigurationSection sec, Entry fallback) {
        if (sec == null) {
            return fallback;
        }
        String message = sec.getString("message", fallback.message);
        String sound = sec.getString("sound", fallback.sound);
        float volume = (float) sec.getDouble("volume", fallback.volume);
        float pitch = (float) sec.getDouble("pitch", fallback.pitch);
        return new Entry(message, sound, volume, pitch);
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean actionBarEnabled() {
        return actionBarEnabled;
    }

    public boolean soundEnabled() {
        return soundEnabled;
    }

    public Entry connecting() {
        return connecting;
    }

    public Entry connectingVip() {
        return connectingVip;
    }

    public Entry full() {
        return full;
    }

    public Entry draining() {
        return draining;
    }

    public Entry ingame() {
        return ingame;
    }

    public Entry cooldown() {
        return cooldown;
    }

    public Entry denied() {
        return denied;
    }
}
