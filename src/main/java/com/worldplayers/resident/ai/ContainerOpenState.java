package com.worldplayers.resident.ai;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;

/**
 * 基地存取时「当前开着的容器」状态（基地阶段 3 实测反馈 1.1，2026-12-15）。
 *
 * <p>同一个容器连续取放时保持开盖，不重复播放开关音效 / 开盖动画；只有换容器、
 * 本轮存取结束、或被战斗 / 跟随 / 玩家界面打断时才关。每次取放后仍然歇
 * {@link #HAND_TICKS} tick（保留原来的操作节奏，只是中间不再关箱）。</p>
 *
 * <p>纯状态机：音效与方块事件由 {@link BaseAccessOps} 按返回的 {@link Change} 播放，
 * 方便单测（{@code ContainerOpenStateTest}）。</p>
 */
final class ContainerOpenState {
    /** 每次取放后的操作间隔（原来的开箱等待节奏，现在不关箱）。 */
    static final int HAND_TICKS = 8;

    enum Change {
        /** 同一容器，保持原样。 */
        NONE,
        /** 原本没开 → 打开。 */
        OPENED,
        /** 换容器：先关旧的，再开新的。 */
        SWITCHED,
        /** 主动关盖。 */
        CLOSED
    }

    @Nullable
    private BlockPos openPos;
    private int handTicks;

    boolean isOpen() {
        return this.openPos != null;
    }

    @Nullable
    BlockPos openPos() {
        return this.openPos;
    }

    /** 一次取放完成：同一容器保持开盖（NONE），换容器 SWITCHED，原本没开 OPENED。 */
    Change touch(BlockPos pos) {
        return this.touch(pos, HAND_TICKS);
    }

    /** 同上，但操作间隔由调用方给（0.3.4alpha9：基地存取按工作速度倍率缩放）。 */
    Change touch(BlockPos pos, int ticks) {
        Change change;
        if (pos.equals(this.openPos)) {
            change = Change.NONE;
        } else {
            change = this.openPos == null ? Change.OPENED : Change.SWITCHED;
            this.openPos = pos.immutable();
        }
        this.handTicks = Math.max(1, ticks);
        return change;
    }

    /** 主动关盖；没有开着的容器时返回 NONE。 */
    Change close() {
        if (this.openPos == null) {
            return Change.NONE;
        }
        this.openPos = null;
        this.handTicks = 0;
        return Change.CLOSED;
    }

    /** 操作间隔每 tick 调一次；返回 true = 这一 tick 先歇着。 */
    boolean tickHand() {
        if (this.handTicks > 0) {
            this.handTicks--;
            return this.handTicks > 0;
        }
        return false;
    }

    void clearHand() {
        this.handTicks = 0;
    }
}
