package com.aelion.plugins.signs.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Method;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

class BlockDataSignsPlatformTest {

    interface FakeDirectional {
        BlockFace getFacing();
    }

    interface FakeWallSign extends FakeDirectional {
    }

    interface FakeWallHangingSign extends FakeDirectional {
    }

    interface FakeStandingSign {
        BlockFace getRotation();
    }

    @Test
    void wallSignReturnsOppositeFace() throws Exception {
        Method getFacing = FakeDirectional.class.getMethod("getFacing");
        FakeWallSign wallSignFacingSouth = new FakeWallSign() {
            @Override
            public BlockFace getFacing() {
                return BlockFace.SOUTH;
            }
        };
        FakeWallSign wallSignFacingEast = new FakeWallSign() {
            @Override
            public BlockFace getFacing() {
                return BlockFace.EAST;
            }
        };

        assertEquals(
                BlockFace.NORTH,
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        wallSignFacingSouth,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                )
        );
        assertEquals(
                BlockFace.WEST,
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        wallSignFacingEast,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                )
        );
    }

    @Test
    void standingSignNeverDefaultsToNorth() throws Exception {
        Method getFacing = FakeDirectional.class.getMethod("getFacing");
        FakeStandingSign standing = new FakeStandingSign() {
            @Override
            public BlockFace getRotation() {
                return BlockFace.SOUTH;
            }
        };

        assertNull(
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        standing,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                ),
                "Standing signs must return null so adjacent blocks north of them are never overwritten"
        );
    }

    @Test
    void wallHangingSignNeverModifiesAdjacentBlock() throws Exception {
        Method getFacing = FakeDirectional.class.getMethod("getFacing");
        FakeWallHangingSign wallHanging = new FakeWallHangingSign() {
            @Override
            public BlockFace getFacing() {
                return BlockFace.SOUTH;
            }
        };

        assertNull(
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        wallHanging,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                ),
                "Wall hanging signs hang from a post and must not overwrite behind-blocks"
        );
    }

    @Test
    void nullBlockDataReturnsNull() throws Exception {
        Method getFacing = FakeDirectional.class.getMethod("getFacing");
        assertNull(
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        null,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                )
        );
    }

    enum FakeSide {
        FRONT,
        BACK
    }

    public static final class FakeSignSide {
        final String[] lines = new String[4];

        public void setLine(int index, String line) {
            lines[index] = line;
        }
    }

    public static final class FakeModernSign {
        final FakeSignSide front = new FakeSignSide();
        final FakeSignSide back = new FakeSignSide();
        boolean waxed;
        boolean waxedAfterBackCleared;
        boolean updated;

        FakeModernSign() {
            for (int i = 0; i < 4; i++) {
                back.lines[i] = "stale-back-" + i;
            }
        }

        public FakeSignSide getSide(FakeSide side) {
            return side == FakeSide.FRONT ? front : back;
        }

        public void setWaxed(boolean value) {
            boolean allBackBlank = true;
            for (int i = 0; i < 4; i++) {
                if (!"".equals(back.lines[i])) {
                    allBackBlank = false;
                }
            }
            this.waxedAfterBackCleared = allBackBlank;
            this.waxed = value;
        }

        public boolean update(boolean force) {
            this.updated = force;
            return true;
        }
    }

    @Test
    void writeSignWithSidesClearsBackSideBeforeWaxing() throws Exception {
        FakeModernSign sign = new FakeModernSign();
        Method getSide = FakeModernSign.class.getMethod("getSide", FakeSide.class);
        Method setLine = FakeSignSide.class.getMethod("setLine", int.class, String.class);
        Method setWaxed = FakeModernSign.class.getMethod("setWaxed", boolean.class);
        Method update = FakeModernSign.class.getMethod("update", boolean.class);

        boolean ok = BlockDataSignsPlatform.writeSignWithSides(
                sign,
                new String[]{"L1", "L2", "L3", "L4"},
                getSide,
                setLine,
                setWaxed,
                update,
                FakeSide.FRONT,
                FakeSide.BACK
        );

        assertEquals(true, ok);
        assertEquals(true, sign.waxed);
        assertEquals(true, sign.waxedAfterBackCleared, "Side.BACK must be cleared before waxing the sign");
        assertEquals(true, sign.updated);
        assertEquals("L1", sign.front.lines[0]);
        for (int i = 0; i < 4; i++) {
            assertEquals("", sign.back.lines[i], "Back line " + i + " must be cleared");
        }
    }
}
