package com.aelion.plugins.signs.paper.v1_21;

import com.aelion.plugins.signs.platform.BlockDataSignsPlatform;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.util.Strings;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Paper 1.21+ sign writes: FRONT side, Adventure MiniMessage + legacy lines, waxed so clients
 * apply updates, and native {@link WallSign} behind-block safety (standing/hanging signs untouched).
 */
public final class PaperSignsPlatform extends BlockDataSignsPlatform {

    @Override
    public BlockFace getWallSignAttachedFace(Block signBlock) {
        if (signBlock == null) {
            return null;
        }
        BlockData data = signBlock.getBlockData();
        if (data instanceof WallSign wallSign) {
            return wallSign.getFacing().getOppositeFace();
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
    public boolean writeSignLines(Block signBlock, String[] lines) {
        if (signBlock == null) {
            return false;
        }
        BlockState state = signBlock.getState();
        if (!(state instanceof Sign sign)) {
            return false;
        }
        return writeSign(sign, lines);
    }

    @Override
    public boolean writeSign(Sign sign, String[] lines) {
        if (sign == null) {
            return false;
        }
        SignSide front = sign.getSide(Side.FRONT);
        for (int i = 0; i < 4; i++) {
            String raw = (lines != null && i < lines.length && lines[i] != null) ? lines[i] : "";
            front.line(i, PaperTextParser.parse(raw));
        }
        SignSide back = sign.getSide(Side.BACK);
        if (back != null) {
            for (int i = 0; i < 4; i++) {
                back.line(i, Component.empty());
            }
        }
        sign.setWaxed(true);
        return sign.update(true);
    }

    @Override
    public String escapeUntrustedText(String raw) {
        return PaperTextParser.escapeTags(raw);
    }

    @Override
    public void sendMessage(CommandSender sender, String message) {
        if (sender == null) {
            return;
        }
        sender.sendMessage(PaperTextParser.parse(message));
    }

    @Override
    public void sendActionBar(Player player, String message) {
        if (player == null) {
            return;
        }
        player.sendActionBar(PaperTextParser.parse(message));
    }

    @Override
    public void playSound(Player player, String soundName, float volume, float pitch) {
        if (player == null || Strings.isBlank(soundName) || volume <= 0.0f) {
            return;
        }
        String key = SignsPlatform.toNamespacedSoundKey(soundName);
        if (Strings.isBlank(key)) {
            return;
        }
        try {
            Location loc = player.getLocation();
            if (loc != null) {
                player.playSound(loc, key, volume, pitch);
            }
        } catch (RuntimeException ignored) {
            // Invalid sound key on this server version
        }
    }

    @Override
    public void playSound(Location location, String soundName, float volume, float pitch) {
        if (location == null || location.getWorld() == null || Strings.isBlank(soundName) || volume <= 0.0f) {
            return;
        }
        String key = SignsPlatform.toNamespacedSoundKey(soundName);
        if (Strings.isBlank(key)) {
            return;
        }
        try {
            location.getWorld().playSound(location, key, volume, pitch);
        } catch (RuntimeException ignored) {
            // Invalid sound key on this server version
        }
    }
}
