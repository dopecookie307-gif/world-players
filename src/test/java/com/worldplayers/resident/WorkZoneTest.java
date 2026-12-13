package com.worldplayers.resident;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/**
 * E5：区域几何 / 槽位 / 外扩（不依赖 Level / Player，只构造 BlockPos）。
 */
class WorkZoneTest {
    private static WorkZone zone(String type, BlockPos min, BlockPos max) {
        return WorkZone.of("t", type, min, max, min);
    }

    @Test
    void treeFarmMarginExpandsWorkRange() {
        WorkZone tree = zone("tree_farm", new BlockPos(0, 0, 0), new BlockPos(2, 2, 2));
        assertEquals(3, tree.workMargin());
        assertTrue(tree.inWorkRange(new BlockPos(-3, 0, 0)));
        assertFalse(tree.inWorkRange(new BlockPos(-4, 0, 0)));
        WorkZone farm = zone("farm", new BlockPos(0, 0, 0), new BlockPos(2, 2, 2));
        assertEquals(0, farm.workMargin());
        assertFalse(farm.inWorkRange(new BlockPos(-1, 0, 0)));
    }

    @Test
    void fisherySingleSlotAndWorkAreaFlags() {
        BlockPos min = new BlockPos(0, 0, 0);
        BlockPos max = new BlockPos(2, 2, 2);
        assertEquals(1, zone("fishery", min, max).employeeSlots());
        assertEquals(5, zone("farm", min, max).employeeSlots());
        assertFalse(zone("road", min, max).hasEmployeeSlots());
        assertFalse(zone("forbidden", min, max).hasEmployeeSlots());
        assertFalse(zone("entertainment", min, max).hasEmployeeSlots());
        assertTrue(zone("custom", min, max).hasEmployeeSlots());
        assertTrue(zone("mine", min, max).hasEmployeeSlots());
    }

    @Test
    void containsBlockIsInclusiveAndVolumeMatches() {
        WorkZone z = zone("farm", new BlockPos(0, 0, 0), new BlockPos(2, 2, 2));
        assertTrue(z.containsBlock(new BlockPos(0, 0, 0)));
        assertTrue(z.containsBlock(new BlockPos(2, 2, 2)));
        assertFalse(z.containsBlock(new BlockPos(3, 0, 0)));
        assertFalse(z.containsBlock(new BlockPos(0, -1, 0)));
        assertEquals(27L, z.volume());
    }

    /** 工程区「站在区域顶面」判定用的几何口径：顶面那一格不属于区域本体。 */
    @Test
    void topLayerIsOutsideZoneBody() {
        WorkZone z = zone("mine", new BlockPos(0, 0, 0), new BlockPos(2, 2, 2));
        assertTrue(z.containsBlock(new BlockPos(1, 2, 1)));
        assertFalse(z.containsBlock(new BlockPos(1, 3, 1)));
    }
}
