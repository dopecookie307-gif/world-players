package com.worldplayers.resident.craft;

import com.worldplayers.resident.ResidentEntity;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 「工作台」判定与查找（基地阶段 0）。
 *
 * <p>口径（25 号任务单定稿）：居民做 3×3 时必须**站在工作台 3 格内 + 直线视野**；
 * 工作台不限制同时使用人数（不加占用标记）。</p>
 *
 * <p>现在只认**合成台**：熔炉 / 高炉 / 烟熏炉 / 切石机 / 堆肥桶 / 点燃的营火属于「工作方块」，
 * 但它们不参与合成台这一步（阶段 2 的 {@code BaseService} 才统一扫白名单）。</p>
 */
public final class CraftStation {
    /** 使用距离：3 格（和任务单一致）。 */
    public static final int REACH_BLOCKS = 3;
    /** 找台子时的搜索半径（走过去的范围）。 */
    public static final int SEARCH_RADIUS = 16;

    public static boolean isStation(BlockState state) {
        return state.is(Blocks.CRAFTING_TABLE);
    }

    /**
     * 找离居民最近的合成台（{@link #SEARCH_RADIUS} 内，按眼睛到方块中心的距离）。
     *
     * @return 找不到时返回 {@code null}
     */
    @Nullable
    public static BlockPos find(ServerLevel level, ResidentEntity resident, int radius) {
        BlockPos origin = resident.blockPosition();
        Vec3 eye = resident.getEyePosition();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-radius, -radius, -radius),
                origin.offset(radius, radius, radius))) {
            if (!isStation(level.getBlockState(pos))) {
                continue;
            }
            double distance = eye.distanceToSqr(Vec3.atCenterOf(pos));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.immutable();
            }
        }
        return best;
    }

    /** 这个工作台现在能不能用：3 格内 + 直线视野（中间被实心方块挡住就不行）。 */
    public static boolean inReach(ServerLevel level, ResidentEntity resident, BlockPos pos) {
        if (pos == null || !isStation(level.getBlockState(pos))) {
            return false;
        }
        if (!hasLineOfSight(level, resident, pos)) {
            return false;
        }
        return eyeDistanceSqr(resident, pos) <= (double) REACH_BLOCKS * REACH_BLOCKS;
    }

    /** 眼睛到方块中心的距离（诊断用）。 */
    public static double eyeDistance(ResidentEntity resident, BlockPos pos) {
        return Math.sqrt(eyeDistanceSqr(resident, pos));
    }

    /** 直线视野能不能看到这个方块（诊断用；工作台自身不算遮挡）。 */
    public static boolean hasLineOfSight(ServerLevel level, ResidentEntity resident, BlockPos pos) {
        Vec3 eye = resident.getEyePosition();
        Vec3 center = Vec3.atCenterOf(pos);
        BlockHitResult hit = level.clip(new ClipContext(eye, center,
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, resident));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
    }

    /**
     * 站在 {@code stand} 这一格时，眼睛能不能直视 {@code target}（存取找「有视线的一侧」站位用，0.3.4alpha12）。
     */
    public static boolean hasLineOfSightFrom(ServerLevel level, ResidentEntity resident,
                                             BlockPos stand, BlockPos target) {
        Vec3 eye = new Vec3(stand.getX() + 0.5D, stand.getY() + resident.getEyeHeight(),
            stand.getZ() + 0.5D);
        BlockHitResult hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(target),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, resident));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(target);
    }

    /**
     * 台子旁边能站的一格（走过去用）。
     *
     * <p>0.3.4alpha3：以前直接 {@code moveTo(台子中心)}，而台子方块是实心的、寻路根本走不进去，
     * 居民会在旁边反复「走两步就停」。现在改成走到相邻的安全格，站到 3 格内自然就能用。</p>
     */
    @Nullable
    public static BlockPos standSpot(ServerLevel level, ResidentEntity resident, BlockPos pos) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.values()) {
            if (direction.getAxis().isVertical() && direction.getStepY() < 0) {
                continue;
            }
            BlockPos candidate = pos.relative(direction);
            if (!ResidentEntity.isSafeStand(level, candidate)) {
                continue;
            }
            double distance = resident.blockPosition().distSqr(candidate);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        if (best != null) {
            return best;
        }
        // 上下也行：站在台子上 / 台子底下那个空位
        for (net.minecraft.core.Direction direction : new net.minecraft.core.Direction[] {
            net.minecraft.core.Direction.UP, net.minecraft.core.Direction.DOWN}) {
            BlockPos candidate = pos.relative(direction);
            if (ResidentEntity.isSafeStand(level, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static double eyeDistanceSqr(ResidentEntity resident, BlockPos pos) {
        return resident.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos));
    }

    private CraftStation() {
    }
}
