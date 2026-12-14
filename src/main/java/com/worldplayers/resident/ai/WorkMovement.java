package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.WorkZone;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.pathfinder.Path;

/**
 * 工作 goal 的走位：区域内的踱步、自己发起的寻路（带「这是工作 goal 走的」标记）、
 * 出区保护。从 {@code ResidentWorkGoal} 原样拆出。
 */
final class WorkMovement {
    private final ResidentWorkGoal goal;
    private final ResidentEntity resident;

    /** 下一次重新选点的倒计时（踱步用）。 */
    private int cooldown;
    /** 「这一脚是工作 goal 自己走的」还剩多少 tick（社交 / 拾取等别的 goal 用同一套导航时别误伤）。 */
    private int ownMoveTicks;

    WorkMovement(ResidentWorkGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
    }

    void reset() {
        this.cooldown = 0;
        this.ownMoveTicks = 0;
    }

    /** 每 tick 衰减「自己走的」标记。 */
    void decayOwnMove() {
        if (this.ownMoveTicks > 0) {
            this.ownMoveTicks--;
        }
    }

    /**
     * 工作 goal 自己的寻路入口：顺手打上「这是工作 goal 发起的移动」标记，
     * {@link #guardInside} 只检查这种路径，不会误伤社交 / 拾取 goal 自己的导航。
     */
    boolean moveTo(double x, double y, double z, double speed) {
        this.ownMoveTicks = 20;
        return this.resident.getNavigation().moveTo(x, y, z, speed);
    }

    /**
     * 停住一切移动：寻路 + MoveControl 直推残留。
     *
     * <p>2026-12-13：工程员工找不到站位时只 `navigation.stop()`，之前直推（{@code walkIntoZone} /
     * 进区兜底）留下的 {@code MoveControl} 目标还在，实体就会朝旧目标「龟速小步」。</p>
     */
    void hardStop() {
        this.resident.getNavigation().stop();
        this.resident.getMoveControl().setWantedPosition(
            this.resident.getX(), this.resident.getY(), this.resident.getZ(), 0.0D);
    }

    void wander(ServerLevel level) {
        if (--this.cooldown > 0) {
            return;
        }
        this.cooldown = 40 + this.resident.getRandom().nextInt(40);
        if (!this.resident.getNavigation().isDone()) {
            return;
        }
        WorkZone work = this.goal.zone;
        if (work == null) {
            return;
        }
        // 树场允许在区域外几格里踱步（树叶 / 树苗占满时区域内没地方站）
        int margin = work.workMargin();
        for (int tries = 0; tries < 12; tries++) {
            int x = Mth.nextInt(this.resident.getRandom(),
                work.min().getX() - margin, work.max().getX() + margin);
            int z = Mth.nextInt(this.resident.getRandom(),
                work.min().getZ() - margin, work.max().getZ() + margin);
            for (int y = work.max().getY(); y >= work.min().getY(); y--) {
                BlockPos pos = new BlockPos(x, y, z);
                // 区域方块本身能站就站；否则试它上面一格（区域只有一层地面方块时就是这种情况）
                BlockPos spot = ResidentEntity.isSafeStand(level, pos) ? pos
                    : ResidentEntity.isSafeStand(level, pos.above()) ? pos.above() : null;
                if (spot != null) {
                    this.moveTo(spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D, 0.9D);
                    return;
                }
            }
        }
    }

    /**
     * 员工在工作区里时：寻路终点跑到区域外 → 取消这一脚（工作期间不出工作区）。
     *
     * @return true = 本 tick 已经取消移动，调用方应当直接 return
     */
    boolean guardInside(ServerLevel level) {
        if (this.goal.zone == null || this.ownMoveTicks <= 0) {
            return false;
        }
        Path path = this.resident.getNavigation().getPath();
        if (path == null || this.resident.getNavigation().isDone()
                || path.getEndNode() == null) {
            return false;
        }
        BlockPos end = path.getEndNode().asBlockPos();
        if (this.goal.zone.inWorkRange(end) || this.goal.zone.inWorkRange(end.below())) {
            return false;
        }
        this.resident.getNavigation().stop();
        if (this.goal.farming.target() != null) {
            this.goal.unreachable.add(this.goal.farming.target());
            this.goal.farming.clearTarget();
        }
        this.goal.lumber.clearPending();
        this.goal.zoneEnter.clearCommuteSpot();
        this.goal.ranch.reset();
        this.goal.fishery.reset();
        return true;
    }
}
