package com.aelion.plugins.signs.platform;

import com.aelion.plugins.signs.util.ColorMessages;
import com.aelion.plugins.signs.util.Strings;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;

/**
 * 1.13+ BlockData WallSign facing + getTargetBlockExact / Material set targeting.
 * Implemented via cached reflection so signs-bukkit-shared can stay on Spigot 1.8.8 compile.
 *
 * <p>When 1.20+ {@code Sign#getSide}/{@code setWaxed} exist they are used so clients
 * actually receive tile updates. Older 1.13-1.19 builds fall back to {@code setLine}.
 */
public class BlockDataSignsPlatform implements SignsPlatform {

    private static final Method GET_SIDE;
    private static final Method SIDE_SET_LINE;
    private static final Method SET_WAXED;
    private static final Method UPDATE_FORCE;
    private static final Object SIDE_FRONT;
    private static final Object SIDE_BACK;

    private static final Method BLOCK_GET_BLOCK_DATA;
    private static final Class<?> WALL_SIGN_CLASS;
    private static final Class<?> WALL_HANGING_SIGN_CLASS;
    private static final Class<?> DIRECTIONAL_CLASS;
    private static final Method DIRECTIONAL_GET_FACING;

    private static final Method PLAYER_TARGET_BLOCK_EXACT;
    private static final Method PLAYER_TARGET_BLOCK_SET;

    private static final Class<?> PARTICLE_CLASS;
    private static final Method WORLD_SPAWN_PARTICLE;

    private static final Method PLAYER_SPIGOT;
    private static final Object CHAT_MESSAGE_TYPE_ACTION_BAR;
    private static final Method TEXT_COMPONENT_FROM_LEGACY;
    private static final Method SPIGOT_SEND_ACTIONBAR;

    private static final Method PLAYER_PLAY_SOUND_STRING;
    private static final Method WORLD_PLAY_SOUND_STRING;

    static {
        Method getSide = null;
        Method sideSetLine = null;
        Method setWaxed = null;
        Method updateForce = null;
        Object sideFront = null;
        Object sideBack = null;
        try {
            Class<?> signClass = Class.forName("org.bukkit.block.Sign");
            updateForce = signClass.getMethod("update", boolean.class);
            Class<?> sideClass = Class.forName("org.bukkit.block.sign.Side");
            sideFront = Enum.valueOf(sideClass.asSubclass(Enum.class), "FRONT");
            sideBack = Enum.valueOf(sideClass.asSubclass(Enum.class), "BACK");
            getSide = signClass.getMethod("getSide", sideClass);
            Class<?> signSideClass = Class.forName("org.bukkit.block.sign.SignSide");
            sideSetLine = signSideClass.getMethod("setLine", int.class, String.class);
            setWaxed = signClass.getMethod("setWaxed", boolean.class);
        } catch (ReflectiveOperationException ignored) {
            // 1.13-1.19: Side / setWaxed absent; legacy setLine path below.
        }
        GET_SIDE = getSide;
        SIDE_SET_LINE = sideSetLine;
        SET_WAXED = setWaxed;
        UPDATE_FORCE = updateForce;
        SIDE_FRONT = sideFront;
        SIDE_BACK = sideBack;

        Method getBlockData = null;
        Class<?> wallSign = null;
        Class<?> wallHangingSign = null;
        Class<?> directional = null;
        Method getFacing = null;
        try {
            getBlockData = Block.class.getMethod("getBlockData");
        } catch (ReflectiveOperationException ignored) {
            // Pre-1.13 API
        }
        try {
            wallSign = Class.forName("org.bukkit.block.data.type.WallSign");
        } catch (ClassNotFoundException ignored) {
            // Pre-1.13 API
        }
        try {
            wallHangingSign = Class.forName("org.bukkit.block.data.type.WallHangingSign");
        } catch (ClassNotFoundException ignored) {
            // Pre-1.20 API
        }
        try {
            directional = Class.forName("org.bukkit.block.data.Directional");
            getFacing = directional.getMethod("getFacing");
        } catch (ReflectiveOperationException ignored) {
            // Pre-1.13 API
        }
        BLOCK_GET_BLOCK_DATA = getBlockData;
        WALL_SIGN_CLASS = wallSign;
        WALL_HANGING_SIGN_CLASS = wallHangingSign;
        DIRECTIONAL_CLASS = directional;
        DIRECTIONAL_GET_FACING = getFacing;

        Method targetExact = null;
        Method targetSet = null;
        try {
            targetExact = Player.class.getMethod("getTargetBlockExact", int.class);
        } catch (ReflectiveOperationException ignored) {
            // Pre-1.13.2
        }
        try {
            targetSet = Player.class.getMethod("getTargetBlock", Set.class, int.class);
        } catch (ReflectiveOperationException ignored) {
            // Unavailable
        }
        PLAYER_TARGET_BLOCK_EXACT = targetExact;
        PLAYER_TARGET_BLOCK_SET = targetSet;

        Class<?> particleClass = null;
        Method spawnParticle = null;
        try {
            particleClass = Class.forName("org.bukkit.Particle");
            spawnParticle = World.class.getMethod(
                    "spawnParticle",
                    particleClass,
                    Location.class,
                    int.class,
                    double.class,
                    double.class,
                    double.class,
                    double.class
            );
        } catch (ReflectiveOperationException ignored) {
            // Particle API unavailable
        }
        PARTICLE_CLASS = particleClass;
        WORLD_SPAWN_PARTICLE = spawnParticle;

        Method playerSpigot = null;
        Object actionBarType = null;
        Method fromLegacy = null;
        Method sendActionBar = null;
        try {
            playerSpigot = Player.class.getMethod("spigot");
            Class<?> chatMessageType = Class.forName("net.md_5.bungee.api.ChatMessageType");
            actionBarType = Enum.valueOf(chatMessageType.asSubclass(Enum.class), "ACTION_BAR");
            Class<?> textComponent = Class.forName("net.md_5.bungee.api.chat.TextComponent");
            Class<?> baseComponentArray = Class.forName("[Lnet.md_5.bungee.api.chat.BaseComponent;");
            fromLegacy = textComponent.getMethod("fromLegacyText", String.class);
            sendActionBar = playerSpigot.getReturnType().getMethod("sendMessage", chatMessageType, baseComponentArray);
        } catch (ReflectiveOperationException ignored) {
            // ActionBar fallback to chat
        }
        PLAYER_SPIGOT = playerSpigot;
        CHAT_MESSAGE_TYPE_ACTION_BAR = actionBarType;
        TEXT_COMPONENT_FROM_LEGACY = fromLegacy;
        SPIGOT_SEND_ACTIONBAR = sendActionBar;

        Method playerPlaySoundStr = null;
        Method worldPlaySoundStr = null;
        try {
            playerPlaySoundStr = Player.class.getMethod("playSound", Location.class, String.class, float.class, float.class);
        } catch (ReflectiveOperationException ignored) {
            // Unavailable on pre-1.9 API
        }
        try {
            worldPlaySoundStr = World.class.getMethod("playSound", Location.class, String.class, float.class, float.class);
        } catch (ReflectiveOperationException ignored) {
            // Unavailable on pre-1.9 API
        }
        PLAYER_PLAY_SOUND_STRING = playerPlaySoundStr;
        WORLD_PLAY_SOUND_STRING = worldPlaySoundStr;
    }

    @Override
    public BlockFace getWallSignAttachedFace(Block signBlock) {
        if (signBlock == null || BLOCK_GET_BLOCK_DATA == null) {
            return null;
        }
        try {
            Object blockData = BLOCK_GET_BLOCK_DATA.invoke(signBlock);
            return resolveWallSignAttachedFace(
                    blockData,
                    WALL_SIGN_CLASS,
                    WALL_HANGING_SIGN_CLASS,
                    DIRECTIONAL_CLASS,
                    DIRECTIONAL_GET_FACING
            );
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Pure helper extracted for unit testing wall-sign vs standing/hanging-sign detection.
     * NEVER returns a fallback face for non-wall signs.
     */
    static BlockFace resolveWallSignAttachedFace(
            Object blockData,
            Class<?> wallSignClass,
            Class<?> wallHangingSignClass,
            Class<?> directionalClass,
            Method directionalGetFacing
    ) {
        if (blockData == null || directionalClass == null || directionalGetFacing == null) {
            return null;
        }
        // Wall hanging signs implement Directional (post orientation), NOT wall-mounted behind-blocks.
        if (wallHangingSignClass != null && wallHangingSignClass.isInstance(blockData)) {
            return null;
        }
        if (wallSignClass != null) {
            if (!wallSignClass.isInstance(blockData)) {
                return null;
            }
        } else if (!directionalClass.isInstance(blockData)) {
            return null;
        }
        if (!directionalClass.isInstance(blockData)) {
            return null;
        }
        try {
            Object face = directionalGetFacing.invoke(blockData);
            if (face instanceof BlockFace) {
                return ((BlockFace) face).getOppositeFace();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
        return null;
    }

    @Override
    public void setBehindBlock(Block signBlock, Material material) {
        if (signBlock == null || material == null || material == Material.AIR || !material.isBlock()) {
            return;
        }
        BlockFace attachedFace = getWallSignAttachedFace(signBlock);
        if (attachedFace == null) {
            // Standing signs, hanging signs, and unknown blocks must NEVER have adjacent blocks overwritten.
            return;
        }
        World world = signBlock.getWorld();
        if (world != null) {
            int sx = signBlock.getX() + attachedFace.getModX();
            int sz = signBlock.getZ() + attachedFace.getModZ();
            if (!world.isChunkLoaded(sx >> 4, sz >> 4)) {
                return;
            }
        }
        Block support = signBlock.getRelative(attachedFace);
        if (support.getType() != material) {
            support.setType(material);
        }
    }

    @Override
    public Block getTargetBlock(Player player, int maxDistance) {
        if (PLAYER_TARGET_BLOCK_EXACT != null) {
            try {
                Object result = PLAYER_TARGET_BLOCK_EXACT.invoke(player, Integer.valueOf(maxDistance));
                if (result instanceof Block) {
                    return (Block) result;
                }
            } catch (ReflectiveOperationException ignored) {
                // try Set<Material> overload
            }
        }
        if (PLAYER_TARGET_BLOCK_SET != null) {
            try {
                Object result = PLAYER_TARGET_BLOCK_SET.invoke(player, null, Integer.valueOf(maxDistance));
                if (result instanceof Block) {
                    return (Block) result;
                }
            } catch (ReflectiveOperationException ignored) {
                // fall through
            }
        }
        return new LegacySignsPlatform().getTargetBlock(player, maxDistance);
    }

    @Override
    public boolean writeSignLines(Block signBlock, String[] lines) {
        if (signBlock == null) {
            return false;
        }
        BlockState state = signBlock.getState();
        if (!(state instanceof Sign)) {
            return false;
        }
        return writeSign((Sign) state, lines);
    }

    @Override
    public boolean writeSign(Sign sign, String[] lines) {
        if (sign == null) {
            return false;
        }
        String[] colored = new String[4];
        for (int i = 0; i < 4; i++) {
            colored[i] = ColorMessages.color(SignWrites.lineAt(lines, i));
        }
        try {
            if (GET_SIDE != null && SIDE_SET_LINE != null && SIDE_FRONT != null) {
                return writeSignWithSides(
                        sign,
                        colored,
                        GET_SIDE,
                        SIDE_SET_LINE,
                        SET_WAXED,
                        UPDATE_FORCE,
                        SIDE_FRONT,
                        SIDE_BACK
                );
            }
            return SignWrites.writeLegacy(sign, colored);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Pure reflective helper for MC 1.20+ signs: writes FRONT lines, clears BACK lines to
     * scrub any stale/untrusted sign NBT, waxes the sign, and forces a client update.
     */
    static boolean writeSignWithSides(
            Object sign,
            String[] colored,
            Method getSide,
            Method sideSetLine,
            Method setWaxed,
            Method updateForce,
            Object sideFront,
            Object sideBack
    ) throws ReflectiveOperationException {
        Object front = getSide.invoke(sign, sideFront);
        if (front != null) {
            for (int i = 0; i < 4; i++) {
                sideSetLine.invoke(front, Integer.valueOf(i), colored[i]);
            }
        }
        if (sideBack != null) {
            Object back = getSide.invoke(sign, sideBack);
            if (back != null) {
                for (int i = 0; i < 4; i++) {
                    sideSetLine.invoke(back, Integer.valueOf(i), "");
                }
            }
        }
        if (setWaxed != null) {
            setWaxed.invoke(sign, Boolean.TRUE);
        }
        if (updateForce != null) {
            Object updated = updateForce.invoke(sign, Boolean.TRUE);
            return Boolean.TRUE.equals(updated);
        }
        return sign instanceof Sign && ((Sign) sign).update(true);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void spawnForcefieldParticles(Location location, String particleType, int count) {
        if (location == null || location.getWorld() == null
                || PARTICLE_CLASS == null || WORLD_SPAWN_PARTICLE == null
                || Strings.isBlank(particleType)) {
            return;
        }
        try {
            Object particle = Enum.valueOf((Class<? extends Enum>) PARTICLE_CLASS, particleType.toUpperCase(Locale.ROOT));
            WORLD_SPAWN_PARTICLE.invoke(
                    location.getWorld(),
                    particle,
                    location,
                    Integer.valueOf(Math.max(1, count)),
                    Double.valueOf(0.2),
                    Double.valueOf(0.2),
                    Double.valueOf(0.2),
                    Double.valueOf(0.01)
            );
        } catch (ReflectiveOperationException | IllegalArgumentException ignored) {
            // Particle enum unavailable on this band.
        }
    }

    @Override
    public void sendActionBar(Player player, String message) {
        if (player == null) {
            return;
        }
        if (PLAYER_SPIGOT != null && CHAT_MESSAGE_TYPE_ACTION_BAR != null
                && TEXT_COMPONENT_FROM_LEGACY != null && SPIGOT_SEND_ACTIONBAR != null) {
            try {
                Object spigot = PLAYER_SPIGOT.invoke(player);
                Object components = TEXT_COMPONENT_FROM_LEGACY.invoke(null, ColorMessages.color(message));
                SPIGOT_SEND_ACTIONBAR.invoke(spigot, CHAT_MESSAGE_TYPE_ACTION_BAR, components);
                return;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall back to chat below.
            }
        }
        ColorMessages.send(player, message);
    }

    @Override
    public void playSound(Player player, String soundName, float volume, float pitch) {
        if (player == null || Strings.isBlank(soundName) || volume <= 0.0f) {
            return;
        }
        org.bukkit.Sound resolved = SignsPlatform.resolveLegacySoundEnum(soundName);
        if (resolved != null) {
            try {
                player.playSound(player.getLocation(), resolved, volume, pitch);
                return;
            } catch (RuntimeException | LinkageError ignored) {
                // Fall through to namespaced string key
            }
        }
        if (PLAYER_PLAY_SOUND_STRING != null) {
            String key = SignsPlatform.toNamespacedSoundKey(soundName);
            if (!Strings.isBlank(key)) {
                try {
                    PLAYER_PLAY_SOUND_STRING.invoke(
                            player,
                            player.getLocation(),
                            key,
                            Float.valueOf(volume),
                            Float.valueOf(pitch)
                    );
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Sound unavailable on this server band
                }
            }
        }
    }

    @Override
    public void playSound(Location location, String soundName, float volume, float pitch) {
        if (location == null || location.getWorld() == null || Strings.isBlank(soundName) || volume <= 0.0f) {
            return;
        }
        org.bukkit.Sound resolved = SignsPlatform.resolveLegacySoundEnum(soundName);
        if (resolved != null) {
            try {
                location.getWorld().playSound(location, resolved, volume, pitch);
                return;
            } catch (RuntimeException | LinkageError ignored) {
                // Fall through to namespaced string key
            }
        }
        if (WORLD_PLAY_SOUND_STRING != null) {
            String key = SignsPlatform.toNamespacedSoundKey(soundName);
            if (!Strings.isBlank(key)) {
                try {
                    WORLD_PLAY_SOUND_STRING.invoke(
                            location.getWorld(),
                            location,
                            key,
                            Float.valueOf(volume),
                            Float.valueOf(pitch)
                    );
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Sound unavailable on this server band
                }
            }
        }
    }
}
