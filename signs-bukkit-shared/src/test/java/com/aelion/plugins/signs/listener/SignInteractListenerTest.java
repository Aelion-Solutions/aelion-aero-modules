package com.aelion.plugins.signs.listener;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.runtime.SignWallService;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import com.aelion.plugins.signs.store.SignStore;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignInteractListenerTest {

    @TempDir
    Path tempDir;

    @Test
    void protectsStandingSignSupportBlockFirePistonsAndSignChangeTampering() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        // Standing sign at (10, 65, 10) supported by block at (10, 64, 10)
        store.put(new ManagedSign("lobby", 10, 65, 10, "bedwars", null));
        // Wall sign at (20, 65, 10) attached to NORTH block (20, 65, 9)
        store.put(new ManagedSign("lobby", 20, 65, 10, "bedwars", null));

        final Map<String, Material> types = new HashMap<String, Material>();
        types.put("10:65:10", Material.SIGN_POST);
        types.put("10:64:10", Material.STONE);
        types.put("20:65:10", Material.WALL_SIGN);
        types.put("20:65:9", Material.STONE);
        types.put("30:64:30", Material.STONE);

        World world = fakeWorld("lobby");
        Block standingSign = fakeBlock(world, 10, 65, 10, types);
        Block standingSupport = fakeBlock(world, 10, 64, 10, types);
        Block wallSign = fakeBlock(world, 20, 65, 10, types);
        Block wallSupport = fakeBlock(world, 20, 65, 9, types);
        Block unrelated = fakeBlock(world, 30, 64, 30, types);

        SignsPlatform platform = new SignsPlatform() {
            @Override
            public void setBehindBlock(Block signBlock, Material material) {
            }

            @Override
            public BlockFace getWallSignAttachedFace(Block signBlock) {
                if (signBlock != null && signBlock.getX() == 20 && signBlock.getY() == 65 && signBlock.getZ() == 10) {
                    return BlockFace.NORTH;
                }
                return null;
            }

            @Override
            public Block getTargetBlock(Player player, int maxDistance) {
                return null;
            }

            @Override
            public boolean writeSignLines(Block signBlock, String[] lines) {
                return true;
            }
        };

        SignsTaskScheduler noopScheduler = new SignsTaskScheduler() {
            @Override
            public boolean isEnabled() {
                return false;
            }

            @Override
            public TaskHandle runTimer(Runnable task, long delayTicks, long periodTicks) {
                return null;
            }

            @Override
            public boolean runSync(Runnable task) {
                return false;
            }
        };
        SignWallService wall = new SignWallService(Logger.getAnonymousLogger(), store, platform, noopScheduler);
        SignInteractListener listener = new SignInteractListener(store, wall, platform, null);

        // 1. Breaking the block under a standing managed sign must be cancelled
        BlockBreakEvent breakStandingSupport = new BlockBreakEvent(standingSupport, null);
        listener.onBlockBreak(breakStandingSupport);
        assertTrue(breakStandingSupport.isCancelled(), "Standing sign support block break must be cancelled");

        // 2. Breaking the block behind a wall managed sign must be cancelled
        BlockBreakEvent breakWallSupport = new BlockBreakEvent(wallSupport, null);
        listener.onBlockBreak(breakWallSupport);
        assertTrue(breakWallSupport.isCancelled(), "Wall sign support block break must be cancelled");

        // 3. Unrelated block break is allowed
        BlockBreakEvent breakUnrelated = new BlockBreakEvent(unrelated, null);
        listener.onBlockBreak(breakUnrelated);
        assertFalse(breakUnrelated.isCancelled());

        // 4. SignChangeEvent on a managed sign must be cancelled
        SignChangeEvent signEdit = new SignChangeEvent(standingSign, null, new String[]{"hacked", "", "", ""});
        listener.onSignChange(signEdit);
        assertTrue(signEdit.isCancelled(), "SignChangeEvent on managed sign must be cancelled");

        // 5. BlockBurnEvent on a managed sign or its support must be cancelled
        BlockBurnEvent burnSupport = new BlockBurnEvent(standingSupport);
        listener.onBlockBurn(burnSupport);
        assertTrue(burnSupport.isCancelled(), "Fire burning a managed sign support block must be cancelled");

        BlockBurnEvent burnSign = new BlockBurnEvent(wallSign);
        listener.onBlockBurn(burnSign);
        assertTrue(burnSign.isCancelled(), "Fire burning a managed sign must be cancelled");

        // 6. Piston moving a managed sign support block must be cancelled
        BlockPistonExtendEvent pistonExtend = new BlockPistonExtendEvent(
                unrelated,
                Collections.singletonList(standingSupport),
                BlockFace.EAST
        );
        listener.onBlockPistonExtend(pistonExtend);
        assertTrue(pistonExtend.isCancelled(), "Piston moving a managed sign support block must be cancelled");
    }

    private static World fakeWorld(final String name) {
        return (World) Proxy.newProxyInstance(
                World.class.getClassLoader(),
                new Class<?>[]{World.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if ("getName".equals(method.getName())) {
                            return name;
                        }
                        if ("isChunkLoaded".equals(method.getName())) {
                            return Boolean.TRUE;
                        }
                        return null;
                    }
                }
        );
    }

    private static Block fakeBlock(
            final World world,
            final int x,
            final int y,
            final int z,
            final Map<String, Material> types
    ) {
        return (Block) Proxy.newProxyInstance(
                Block.class.getClassLoader(),
                new Class<?>[]{Block.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        String m = method.getName();
                        if ("getWorld".equals(m)) {
                            return world;
                        }
                        if ("getX".equals(m)) {
                            return Integer.valueOf(x);
                        }
                        if ("getY".equals(m)) {
                            return Integer.valueOf(y);
                        }
                        if ("getZ".equals(m)) {
                            return Integer.valueOf(z);
                        }
                        if ("getType".equals(m)) {
                            Material mat = types.get(x + ":" + y + ":" + z);
                            return mat == null ? Material.AIR : mat;
                        }
                        if ("getRelative".equals(m) && args != null && args.length == 1 && args[0] instanceof BlockFace) {
                            BlockFace face = (BlockFace) args[0];
                            return fakeBlock(world, x + face.getModX(), y + face.getModY(), z + face.getModZ(), types);
                        }
                        return null;
                    }
                }
        );
    }
}
