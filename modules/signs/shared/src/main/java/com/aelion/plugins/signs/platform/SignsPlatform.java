package com.aelion.plugins.signs.platform;

import com.aelion.plugins.signs.util.ColorMessages;
import com.aelion.plugins.signs.util.Strings;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Era-specific Bukkit helpers injected by each version band.
 */
public interface SignsPlatform {

    /**
     * Set the block behind an actual wall-mounted sign (facing opposite the text).
     * Implementations MUST NOT modify adjacent blocks for standing or hanging signs.
     */
    void setBehindBlock(Block signBlock, Material material);

    /**
     * Return the {@link BlockFace} pointing to the supporting block behind a wall-mounted sign,
     * or {@code null} if {@code signBlock} is not a wall-mounted sign (e.g. standing or hanging sign).
     */
    default BlockFace getWallSignAttachedFace(Block signBlock) {
        return null;
    }

    /**
     * Ray-trace to a target block for admin create/remove.
     */
    Block getTargetBlock(Player player, int maxDistance);

    /**
     * Write four lines onto a sign tile and push the update to clients.
     *
     * @return {@code true} if the tile was a sign and {@code update} reported success
     */
    boolean writeSignLines(Block signBlock, String[] lines);

    /**
     * Write four lines directly onto an already-fetched {@link Sign} state, avoiding redundant
     * {@code Block#getState()} tile-entity snapshot copies.
     */
    default boolean writeSign(Sign sign, String[] lines) {
        return sign != null && writeSignLines(sign.getBlock(), lines);
    }

    /**
     * Spawn forcefield push particles using platform-appropriate APIs (cached reflection or native).
     */
    default void spawnForcefieldParticles(Location location, String particleType, int count) {
        // Default no-op on 1.8 where org.bukkit.Particle does not exist.
    }

    /**
     * Send a formatted chat message (MiniMessage + legacy on Paper 1.21+/26.x, legacy otherwise).
     */
    default void sendMessage(CommandSender sender, String message) {
        ColorMessages.send(sender, message);
    }

    /**
     * Send live actionbar guidance to a player (falls back to chat on legacy bands).
     */
    default void sendActionBar(Player player, String message) {
        sendMessage(player, message);
    }

    /**
     * Escape untrusted remote fleet metadata or user-supplied arguments (e.g. server MOTD,
     * display name, group name, custom state, layout, filter) before substituting placeholders
     * into templates or admin chat lines.
     *
     * <p>Paper implementations escape MiniMessage and legacy formatting codes; legacy Bukkit
     * bands neutralize line breaks, control characters, and raw {@code §} sequences.
     */
    default String escapeUntrustedText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        int len = raw.length();
        StringBuilder out = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            char c = raw.charAt(i);
            if (c == '\r') {
                if (i + 1 < len && raw.charAt(i + 1) == '\n') {
                    i++;
                }
                out.append(' ');
            } else if (c == '\n' || c == '\t') {
                out.append(' ');
            } else if (c < 0x20 || c == 0x7F) {
                // Drop control chars
            } else if (c == '\u00A7') {
                if (i + 1 < len) {
                    char next = Character.toLowerCase(raw.charAt(i + 1));
                    if ((next >= '0' && next <= '9')
                            || (next >= 'a' && next <= 'f')
                            || (next >= 'k' && next <= 'o')
                            || next == 'r'
                            || next == 'x') {
                        i++;
                    }
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * Play a sound safely for a single player across Bukkit/Paper 1.8–26.x without crashing on
     * missing or renamed sound keys.
     */
    default void playSound(Player player, String soundName, float volume, float pitch) {
        if (player == null || Strings.isBlank(soundName) || volume <= 0.0f) {
            return;
        }
        Sound resolved = resolveLegacySoundEnum(soundName);
        if (resolved != null) {
            try {
                player.playSound(player.getLocation(), resolved, volume, pitch);
            } catch (RuntimeException | LinkageError ignored) {
                // Ignore version mismatch
            }
        }
    }

    /**
     * Play a sound safely at a world location across Bukkit/Paper 1.8–26.x.
     */
    default void playSound(Location location, String soundName, float volume, float pitch) {
        if (location == null || location.getWorld() == null || Strings.isBlank(soundName) || volume <= 0.0f) {
            return;
        }
        Sound resolved = resolveLegacySoundEnum(soundName);
        if (resolved != null) {
            try {
                location.getWorld().playSound(location, resolved, volume, pitch);
            } catch (RuntimeException | LinkageError ignored) {
                // Ignore version mismatch
            }
        }
    }

    /**
     * Best-effort lookup of {@link Sound} enum values for 1.8–1.20 bands, including common
     * modern-to-1.8 legacy enum aliases.
     */
    static Sound resolveLegacySoundEnum(String rawName) {
        if (Strings.isBlank(rawName)) {
            return null;
        }
        String upper = rawName.trim().toUpperCase(Locale.ROOT).replace('.', '_');
        if (upper.startsWith("MINECRAFT:")) {
            upper = upper.substring("MINECRAFT:".length());
        }
        Sound direct = trySoundValueOf(upper);
        if (direct != null) {
            return direct;
        }
        String alias = modernToLegacySoundAlias(upper);
        return alias == null ? null : trySoundValueOf(alias);
    }

    static Sound trySoundValueOf(String name) {
        if (Strings.isBlank(name)) {
            return null;
        }
        try {
            return Sound.valueOf(name);
        } catch (IllegalArgumentException | LinkageError | SecurityException ignored) {
            return null;
        }
    }

    static String modernToLegacySoundAlias(String upper) {
        if ("ENTITY_EXPERIENCE_ORB_PICKUP".equals(upper)) {
            return "ORB_PICKUP";
        }
        if ("ENTITY_VILLAGER_NO".equals(upper)) {
            return "VILLAGER_NO";
        }
        if ("UI_BUTTON_CLICK".equals(upper)) {
            return "CLICK";
        }
        if ("ENTITY_PLAYER_ATTACK_KNOCKBACK".equals(upper)) {
            return "HURT_FLESH";
        }
        if ("BLOCK_NOTE_BLOCK_PLING".equals(upper)) {
            return "NOTE_PLING";
        }
        if ("BLOCK_NOTE_BLOCK_BASS".equals(upper)) {
            return "NOTE_BASS";
        }
        return null;
    }

    static String toNamespacedSoundKey(String rawName) {
        if (Strings.isBlank(rawName)) {
            return null;
        }
        String trimmed = rawName.trim().toLowerCase(Locale.ROOT);
        if (trimmed.contains(":") || trimmed.contains(".")) {
            return trimmed;
        }
        // Convert modern Bukkit enum style (ENTITY_EXPERIENCE_ORB_PICKUP -> entity.experience_orb.pickup)
        if ("entity_experience_orb_pickup".equals(trimmed)) {
            return "minecraft:entity.experience_orb.pickup";
        }
        if ("entity_villager_no".equals(trimmed)) {
            return "minecraft:entity.villager.no";
        }
        if ("ui_button_click".equals(trimmed)) {
            return "minecraft:ui.button.click";
        }
        if ("entity_player_attack_knockback".equals(trimmed)) {
            return "minecraft:entity.player.attack.knockback";
        }
        if ("block_note_block_pling".equals(trimmed)) {
            return "minecraft:block.note_block.pling";
        }
        if ("block_note_block_bass".equals(trimmed)) {
            return "minecraft:block.note_block.bass";
        }
        return "minecraft:" + trimmed.replace('_', '.');
    }
}
