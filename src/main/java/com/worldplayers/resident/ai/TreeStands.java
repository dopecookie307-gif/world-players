package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.pathfinder.Path;

/**
 * 树干 / 树苗 / 种植槽位旁边的「能站、也走得到」的格子。
 *
 * <p>第 9 轮（主人报「树场全是树时伐木工只围着外围走」）：以前只找紧邻 8 格，
 * 树叶 / 树干 / 树苗把这些格子占满时一个候选都没有 → 每棵树都被判不可达 → 员工只能踱步。
 * 砍树本身是无限触及（规则 22），站位只要在区域内、脚下能站、寻路能到就行。</p>
 */
final class TreeStands {
    /** 砍树时站位的搜索半径：树干周围最多外扩 4 格（树叶 / 树苗把紧邻格盖住时也能开工）。 */
    private static final int TREE_STAND_RADIUS = 4;
    /** 站位候选里最多验几格寻路（每格一次 A*，别把整个环全跑一遍）。 */
    private static final int TREE_STAND_TRIES = 6;

    private final ResidentWorkGoal goal;
    private final ResidentEntity resident;

    TreeStands(ResidentWorkGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
    }

    /**
     * 树干 / 树苗旁边**能站过去、也走得到**的格子：紧邻优先，最多外扩 {@link #TREE_STAND_RADIUS} 格
     * （只挑工作范围里的格子，别贴着区域边界往外跑）。
     *
     * @return 找不到返回 {@code null}（调用方把目标记进黑名单）
     */
    @Nullable
    BlockPos spot(BlockPos pos) {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return null;
        }
        List<BlockPos> candidates = new java.util.ArrayList<>();
        for (int radius = 1; radius <= TREE_STAND_RADIUS; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    // 只看这一圈的外框（半径 1 就是原来的 8 邻格）
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    BlockPos beside = pos.offset(dx, 0, dz);
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos spot = beside.above(dy);
                        if (this.goal.zone != null
                                && !(this.goal.zone.inWorkRange(spot)
                                    || this.goal.zone.inWorkRange(spot.below()))) {
                            continue;
                        }
                        if (!ResidentEntity.isSafeStand(level, spot)) {
                            continue;
                        }
                        candidates.add(spot.immutable());
                    }
                }
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        BlockPos self = this.resident.blockPosition();
        candidates.sort(Comparator.comparingDouble(self::distSqr));
        int checked = 0;
        for (BlockPos spot : candidates) {
            if (++checked > TREE_STAND_TRIES) {
                return null;
            }
            Path path = this.resident.getNavigation().createPath(spot, 1);
            if (path != null && path.canReach()) {
                return spot;
            }
        }
        return null;
    }

    /**
     * 「能走到这个方块**旁边**」：树干 / 树苗本身都不可站（规则 33 树苗 = 障碍），
     * 直接拿它们当寻路目标会永远判成不可达。所以改为找 {@link #spot} 给的站位格。
     */
    boolean reachableNear(BlockPos pos) {
        if (this.goal.unreachable.contains(pos)) {
            return false;
        }
        if (this.spot(pos) != null) {
            return true;
        }
        this.goal.unreachable.add(pos.immutable());
        return false;
    }
}
