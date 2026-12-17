package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * 路网节点的「实际站位」解析（0.3.4alpha13）。
 *
 * <p>主人现场：宗子在 `createdeco:industrial_iron_catwalk_stairs` 楼梯上抽搐旋转。
 * 这条楼梯不是原版 {@code StairBlock}（自定义 {@code Block} + 带栏杆的碰撞箱），玩家落下的
 * 路网节点有时落在台阶方块里面 / 偏离顶面；直接往节点坐标寻路或直推会顶着台阶原地转。</p>
 *
 * <p>规则：节点本身是「居民身体实际站得下」的格子就原样用；否则优先站到它上方一格
 * （台阶 / 薄平台 / 被方块占住的点 → 顶面），再不行在半径 1 的邻格里挑一个能站的
 * （同层优先、上下层按 3 倍距离折算）。找不到任何能站的格子时仍返回节点原坐标
 * （保持旧行为，由调用方的卡住 / 放弃兜底处理）。</p>
 */
final class PathNodeWalkTargets {
    /** 最近一次解析的节点与结果（节点不变且结果仍能站就复用，避免每 tick 扫邻格）。 */
    @Nullable
    private BlockPos cachedNode;
    @Nullable
    private BlockPos cachedTarget;
    private int cachedAtTick = Integer.MIN_VALUE;
    /** 同一节点 / 结果的复用与复验间隔（tick）：别每 tick 都做碰撞查询。 */
    private static final int CACHE_TICKS = 20;

    BlockPos targetFor(ServerLevel level, ResidentEntity resident, BlockPos nodePos) {
        if (nodePos.equals(this.cachedNode) && this.cachedTarget != null
                && (resident.tickCount - this.cachedAtTick < CACHE_TICKS
                    || resident.isClearStand(level, this.cachedTarget))) {
            return this.cachedTarget;
        }
        BlockPos target = resolve(nodePos, pos -> resident.isClearStand(level, pos),
            pos -> level.getBlockState(pos).isCollisionShapeFullBlock(level, pos));
        this.cachedNode = nodePos.immutable();
        this.cachedTarget = target;
        this.cachedAtTick = resident.tickCount;
        return target;
    }

    /** 纯逻辑版（测试用）：给定「这个格子能不能站」的判定，解析节点应该走向的格子。 */
    static BlockPos resolve(BlockPos nodePos, Predicate<BlockPos> clearStand) {
        return resolve(nodePos, clearStand, pos -> false);
    }

    /**
     * 同上，多一个「这一格是不是完整实心方块」的判定。
     *
     * <p>完整实心方块里的节点（画进墙里的坏点）保持旧行为：不往上挪——旧的到点判定会放宽到 2.5 格
     * 「路过也算到」；而台阶 / 薄平台这类**非完整方块**才需要挪到顶面（工业铁楼梯就是这一类）。</p>
     */
    static BlockPos resolve(BlockPos nodePos, Predicate<BlockPos> clearStand,
                            Predicate<BlockPos> fullSolid) {
        if (clearStand.test(nodePos)) {
            return nodePos;
        }
        if (fullSolid.test(nodePos)) {
            return nodePos;
        }
        BlockPos above = nodePos.above();
        if (clearStand.test(above)) {
            return above;
        }
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (dx == 0 && dz == 0 && dy == 0) {
                        continue;
                    }
                    BlockPos candidate = nodePos.offset(dx, dy, dz);
                    if (!clearStand.test(candidate)) {
                        continue;
                    }
                    // 同层优先；上下层按 3 倍距离折算，别为了一个站位把人带到另一层
                    double score = Math.sqrt(dx * dx + dz * dz) + Math.abs(dy) * 3.0D
                        + (dy < 0 ? 1.0D : 0.0D);
                    if (score < bestScore) {
                        bestScore = score;
                        best = candidate;
                    }
                }
            }
        }
        return best == null ? nodePos : best.immutable();
    }
}
