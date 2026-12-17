package com.worldplayers.resident.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/** 基地阶段 3 实测反馈 1.1 / 1.2 的纯逻辑回归（0.3.4alpha6）。 */
class ContainerOpenStateTest {
    private static final BlockPos CHEST_A = new BlockPos(0, 64, 0);
    private static final BlockPos CHEST_B = new BlockPos(8, 64, 0);

    @Test
    void sameContainerStaysOpen() {
        ContainerOpenState state = new ContainerOpenState();
        assertEquals(ContainerOpenState.Change.OPENED, state.touch(CHEST_A));
        assertEquals(CHEST_A, state.openPos());
        // 同一个容器再取放：保持开盖，不产生关 / 开动作
        assertEquals(ContainerOpenState.Change.NONE, state.touch(CHEST_A));
        assertEquals(ContainerOpenState.Change.NONE, state.touch(CHEST_A));
        assertTrue(state.isOpen());
    }

    @Test
    void switchingContainerClosesOldOne() {
        ContainerOpenState state = new ContainerOpenState();
        state.touch(CHEST_A);
        assertEquals(ContainerOpenState.Change.SWITCHED, state.touch(CHEST_B));
        assertEquals(CHEST_B, state.openPos());
    }

    @Test
    void closeOnlyReportsOnce() {
        ContainerOpenState state = new ContainerOpenState();
        assertEquals(ContainerOpenState.Change.NONE, state.close(), "没开箱时关盖不该播音效");
        state.touch(CHEST_A);
        assertEquals(ContainerOpenState.Change.CLOSED, state.close());
        assertEquals(ContainerOpenState.Change.NONE, state.close());
        assertFalse(state.isOpen());
    }

    /** 保持原来的操作节奏：每次取放后歇 8 tick（第 8 tick 结束时可以继续操作）。 */
    @Test
    void handPauseKeepsOriginalRhythm() {
        ContainerOpenState state = new ContainerOpenState();
        state.touch(CHEST_A);
        for (int i = 0; i < ContainerOpenState.HAND_TICKS - 1; i++) {
            assertTrue(state.tickHand(), "第 " + (i + 1) + " tick 还要歇着");
        }
        assertFalse(state.tickHand(), "第 8 tick 结束时可以继续下一次取放");
        assertFalse(state.tickHand(), "没有操作间隔时直接放行");
    }

    @Test
    void closeClearsHandPause() {
        ContainerOpenState state = new ContainerOpenState();
        state.touch(CHEST_A);
        state.close();
        assertFalse(state.tickHand(), "关箱后操作间隔一并清掉");
    }

    /** 1.2：非空容器优先于更近的空容器；同为非空 / 同为空的才比距离。 */
    @Test
    void storePrefersNonEmptyContainerThenDistance() {
        assertTrue(BaseAccessOps.betterStoreTarget(true, 100.0D, false, 1.0D),
            "更远的非空容器优先于更近的空容器");
        assertFalse(BaseAccessOps.betterStoreTarget(false, 1.0D, true, 100.0D));
        assertTrue(BaseAccessOps.betterStoreTarget(true, 2.0D, true, 3.0D));
        assertFalse(BaseAccessOps.betterStoreTarget(true, 3.0D, true, 2.0D));
        assertTrue(BaseAccessOps.betterStoreTarget(false, 2.0D, false, 3.0D));
        assertFalse(BaseAccessOps.betterStoreTarget(false, 3.0D, false, 2.0D));
    }
}
