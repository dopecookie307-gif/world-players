package com.worldplayers.resident.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/** 0.3.4alpha13 回归：路网节点落在台阶方块里时，要改成走向真正能站的那一格（宗子工业铁楼梯）。 */
class PathNodeWalkTargetsTest {
    @Test
    void clearNodeIsUsedAsIs() {
        BlockPos node = new BlockPos(10, 5, 10);
        BlockPos target = PathNodeWalkTargets.resolve(node, pos -> true);
        assertEquals(node, target);
    }

    @Test
    void stairNodeSnapsToCellAbove() {
        BlockPos node = new BlockPos(10, 5, 10);
        Set<BlockPos> clear = new HashSet<>();
        clear.add(node.above()); // 台阶方块本身站不了，顶面那一格能站
        BlockPos target = PathNodeWalkTargets.resolve(node, clear::contains);
        assertEquals(node.above(), target, "节点在台阶方块里 → 先站到它上方一格");
    }

    @Test
    void blockedNodePicksNearbyClearCell() {
        BlockPos node = new BlockPos(10, 5, 10);
        Set<BlockPos> clear = new HashSet<>();
        clear.add(node.east());
        BlockPos target = PathNodeWalkTargets.resolve(node, clear::contains);
        assertEquals(node.east(), target, "节点与上方都站不了 → 找同层最近能站的邻格");
    }

    @Test
    void nothingClearKeepsOriginalNode() {
        BlockPos node = new BlockPos(10, 5, 10);
        BlockPos target = PathNodeWalkTargets.resolve(node, pos -> false);
        assertEquals(node, target, "全都不行就保留原坐标，交给卡住 / 放弃兜底");
    }

    @Test
    void fullSolidNodeKeepsOriginalForLegacyRelaxedArrival() {
        BlockPos node = new BlockPos(10, 5, 10);
        Set<BlockPos> clear = new HashSet<>();
        clear.add(node.above());
        BlockPos target = PathNodeWalkTargets.resolve(node, clear::contains, node::equals);
        assertEquals(node, target, "画进实心墙里的节点不往上挪，保留旧的 2.5 格放行兜底");
    }
}
