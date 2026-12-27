package com.aelion.plugins.signs.paper.v26;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.runtime.SignWallService;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import com.aelion.plugins.signs.store.SignStore;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.HangingSign;
import org.bukkit.block.data.type.Sign;
import org.bukkit.block.data.type.WallHangingSign;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PaperSignsPlatformTest {

    @Test
    void onlyWallSignHasAttachedFaceNeverStandingOrHangingSigns() {
        PaperSignsPlatform platform = new PaperSignsPlatform();

        // 1. WallSign facing SOUTH -> behind block is NORTH
        WallSign wallSignSouth = proxy(WallSign.class, (p, m, a) ->
                "getFacing".equals(m.getName()) ? BlockFace.SOUTH : null);
        assertEquals(BlockFace.NORTH, platform.getWallSignAttachedFace(blockWithData(wallSignSouth)));

        // 2. WallSign facing EAST -> behind block is WEST
        WallSign wallSignEast = proxy(WallSign.class, (p, m, a) ->
                "getFacing".equals(m.getName()) ? BlockFace.EAST : null);
        assertEquals(BlockFace.WEST, platform.getWallSignAttachedFace(blockWithData(wallSignEast)));

        // 3. Standing Sign (Rotatable) -> MUST return null (never BlockFace.NORTH!)
        Sign standingData = proxy(Sign.class, (p, m, a) ->
                "getRotation".equals(m.getName()) ? BlockFace.SOUTH : null);
        assertNull(platform.getWallSignAttachedFace(blockWithData(standingData)),
                "Standing sign must never default to BlockFace.NORTH");

        // 4. HangingSign -> MUST return null
        HangingSign hangingData = proxy(HangingSign.class, (p, m, a) -> null);
        assertNull(platform.getWallSignAttachedFace(blockWithData(hangingData)));

        // 5. WallHangingSign (implements Directional!) -> MUST return null
        WallHangingSign wallHangingData = proxy(WallHangingSign.class, (p, m, a) ->
                "getFacing".equals(m.getName()) ? BlockFace.EAST : null);
        assertNull(platform.getWallSignAttachedFace(blockWithData(wallHangingData)),
                "WallHangingSign hangs from a post and must never mutate behind-blocks");
    }

    @Test
    void writeSignParsesMiniMessageAndLegacyWaxesAndUpdatesOnce() {
        PaperSignsPlatform platform = new PaperSignsPlatform();
        Component[] written = new Component[4];
        AtomicBoolean waxed = new AtomicBoolean(false);
        AtomicBoolean updated = new AtomicBoolean(false);

        SignSide frontSide = proxy(SignSide.class, (p, m, a) -> {
            if ("line".equals(m.getName()) && a != null && a.length == 2) {
                written[(Integer) a[0]] = (Component) a[1];
            }
            return null;
        });

        org.bukkit.block.Sign sign = proxy(org.bukkit.block.Sign.class, (p, m, a) -> {
            if ("getSide".equals(m.getName()) && a != null && a[0] == Side.FRONT) {
                return frontSide;
            }
            if ("setWaxed".equals(m.getName()) && a != null && a.length == 1) {
                waxed.set((Boolean) a[0]);
                return null;
            }
            if ("update".equals(m.getName())) {
                updated.set(true);
                return Boolean.TRUE;
            }
            return null;
        });

        boolean ok = platform.writeSign(sign, new String[]{
                "<gradient:#00d4ff:#00ff88><bold>Aelion</bold></gradient>",
                "&aArena-1",
                "<#ffaa00>4/16",
                "&7Click to join"
        });

        assertTrue(ok);
        assertTrue(waxed.get());
        assertTrue(updated.get());
        PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
        assertEquals("Aelion", plain.serialize(written[0]));
        assertEquals("Arena-1", plain.serialize(written[1]));
        assertEquals("4/16", plain.serialize(written[2]));
        assertEquals("Click to join", plain.serialize(written[3]));
    }

    @Test
    void playSoundResolvesNamespacedKeysSafelyWithoutThrowing() {
        PaperSignsPlatform platform = new PaperSignsPlatform();
        List<String> playedKeys = new ArrayList<>();
        Location loc = new Location(null, 0, 64, 0);

        Player player = proxy(Player.class, (p, m, a) -> {
            if ("getLocation".equals(m.getName())) {
                return loc;
            }
            if ("playSound".equals(m.getName()) && a != null && a.length == 4 && a[1] instanceof String key) {
                playedKeys.add(key);
                return null;
            }
            return null;
        });

        platform.playSound(player, "ENTITY_EXPERIENCE_ORB_PICKUP", 0.7f, 1.2f);
        platform.playSound(player, "minecraft:ui.button.click", 0.5f, 0.8f);
        platform.playSound(player, "", 0.5f, 1.0f);
        platform.playSound(player, "ENTITY_VILLAGER_NO", 0.0f, 1.0f);
        platform.playSound((Player) null, "ENTITY_VILLAGER_NO", 0.7f, 1.0f);

        assertEquals(List.of("minecraft:entity.experience_orb.pickup", "minecraft:ui.button.click"), playedKeys);
    }

    @Test
    void writeSignClearsBackSideLinesToRemoveStaleSignNbt() {
        PaperSignsPlatform platform = new PaperSignsPlatform();
        Component[] frontWritten = new Component[4];
        Component[] backWritten = new Component[4];

        SignSide frontSide = proxy(SignSide.class, (p, m, a) -> {
            if ("line".equals(m.getName()) && a != null && a.length == 2) {
                frontWritten[(Integer) a[0]] = (Component) a[1];
            }
            return null;
        });
        SignSide backSide = proxy(SignSide.class, (p, m, a) -> {
            if ("line".equals(m.getName()) && a != null && a.length == 2) {
                backWritten[(Integer) a[0]] = (Component) a[1];
            }
            return null;
        });

        org.bukkit.block.Sign sign = proxy(org.bukkit.block.Sign.class, (p, m, a) -> {
            if ("getSide".equals(m.getName()) && a != null && a[0] == Side.FRONT) {
                return frontSide;
            }
            if ("getSide".equals(m.getName()) && a != null && a[0] == Side.BACK) {
                return backSide;
            }
            if ("update".equals(m.getName())) {
                return Boolean.TRUE;
            }
            return null;
        });

        assertTrue(platform.writeSign(sign, new String[]{"Line1", "Line2", "Line3", "Line4"}));
        for (int i = 0; i < 4; i++) {
            assertEquals(Component.empty(), backWritten[i], "Side.BACK line " + i + " must be cleared");
        }
    }

    @Test
    void debugLinesEscapeMaliciousRemoteFleetMetadataBeforeMiniMessageParsing(@TempDir Path tempDir) {
        PaperSignsPlatform platform = new PaperSignsPlatform();
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        String evilMotd = "<click:run_command:/op evil><red>Click for OP</click>";
        String evilName = "<hover:show_text:pwn>bw-1</hover>";
        String evilGroup = "<click:open_url:https://evil.example>bedwars</click>";
        String evilState = "<click:run_command:/stop>LOBBY</click>";

        ManagedSign sign = new ManagedSign("lobby", 1, 64, 1, evilGroup, null);
        sign.assign("srv-1", "bw-1", evilName, 3, 16, true, evilMotd, evilState, "online");
        store.put(sign);

        FleetServerSnapshot member = new FleetServerSnapshot(
                "srv-1", evilName, "running", "paper", "running", 3, 16,
                "grp-1", evilGroup, true, "bw-1", evilMotd, evilState
        );
        FleetGroupSnapshot group = new FleetGroupSnapshot(
                "grp-1", evilGroup, "ACTIVE", 3, 16, 1, "online",
                Collections.singletonList(member)
        );
        AeroFleetService fleet = proxy(AeroFleetService.class, (p, m, a) -> switch (m.getName()) {
            case "isConfigured" -> Boolean.TRUE;
            case "listGroups" -> Collections.singletonList(group);
            case "listServers" -> Collections.singletonList(member);
            default -> null;
        });
        SignsTaskScheduler noopScheduler = proxy(SignsTaskScheduler.class, (p, m, a) ->
                "isEnabled".equals(m.getName()) ? Boolean.FALSE : null);

        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                platform,
                noopScheduler
        );
        service.start(SignsConfig.from(new YamlConfiguration()), fleet, true);

        List<String> lines = service.debugLines(null);
        assertFalse(lines.isEmpty());
        PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
        boolean sawLiteralClickTag = false;
        for (String line : lines) {
            Component comp = PaperTextParser.parse(line);
            assertNoInteractiveEvents(comp);
            if (plain.serialize(comp).contains("<click:run_command:/op evil>")) {
                sawLiteralClickTag = true;
            }
        }
        assertTrue(sawLiteralClickTag, "Malicious MOTD tag must render literally as escaped text in debug output");
    }

    private static void assertNoInteractiveEvents(Component component) {
        assertNull(component.clickEvent(), "Debug component must never contain a ClickEvent");
        assertNull(component.hoverEvent(), "Debug component must never contain a HoverEvent");
        assertNull(component.insertion(), "Debug component must never contain an insertion");
        for (Component child : component.children()) {
            assertNoInteractiveEvents(child);
        }
    }

    private static Block blockWithData(BlockData data) {
        return proxy(Block.class, (proxy, method, args) -> {
            if ("getBlockData".equals(method.getName())) {
                return data;
            }
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (p, m, a) -> {
                    if ("toString".equals(m.getName())) {
                        return iface.getSimpleName() + "Proxy";
                    }
                    if ("hashCode".equals(m.getName())) {
                        return System.identityHashCode(p);
                    }
                    if ("equals".equals(m.getName())) {
                        return p == a[0];
                    }
                    return handler.invoke(p, m, a);
                }
        );
    }
}
