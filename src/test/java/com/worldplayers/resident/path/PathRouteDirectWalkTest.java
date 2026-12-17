package com.worldplayers.resident.path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/** 0.3.4alpha13 回归：跨楼层的近目标不交给原版直接走（ari 上二楼床卡一楼）。 */
class PathRouteDirectWalkTest {
    @Test
    void sameFloorNearTargetCanDirectWalk() {
        BlockPos from = new BlockPos(5, -59, -544);
        BlockPos to = new BlockPos(9, -59, -544);
        assertTrue(PathRoute.directWalkAllowed(from, to));
    }

    @Test
    void crossFloorNearTargetMustUseNetwork() {
        BlockPos from = new BlockPos(5, -59, -544);
        BlockPos to = new BlockPos(5, -55, -544); // 正上方的二楼床：直线只有 4 格也不算「近」
        assertFalse(PathRoute.directWalkAllowed(from, to));
    }

    @Test
    void farTargetIsNotDirectWalk() {
        BlockPos from = new BlockPos(5, -59, -544);
        BlockPos to = new BlockPos(40, -59, -544);
        assertFalse(PathRoute.directWalkAllowed(from, to));
    }
}
