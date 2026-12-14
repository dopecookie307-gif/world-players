package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.WorkZone;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/**
 * 通勤进区：走到区域内的安全落脚点 + 卡在区域外时的两档兜底。
 *
 * <p>2026-12-09（主人报「单格自订工作区域：员工站在区域外一直通勤，
 * 要推挤 / 被击退进入区域后才开始工作」）：原版地面寻路对**只剩一格**的落脚点很挑食——
 * 目标格贴着墙、宽度正好一个方块时，{@code createPath} 常常给不出能到达的路，
 * 员工永远「通勤」在原地。现在落脚点缓存 40 tick、寻路失败有节流，
 * 卡住 4 秒后先直推一步、再不行就近挪进落脚点。</p>
 */
final class ZoneEnter {
    /**
     * 已经贴在区域边上、却一直没进区，多少 tick 后启动「进区兜底」（4 秒）。
     */
    private static final int ZONE_ENTRY_STUCK_TICKS = 80;
    /** 进区兜底允许的最大距离（格）：只对「就站在门口」的人生效，不把远处的人瞬移过来。 */
    private static final double ZONE_ENTRY_RESCUE_RANGE = 3.0D;

    private final ResidentWorkGoal goal;
    private final ResidentEntity resident;

    /** 通勤进区时缓存的落脚点（找不到点时不每 tick 全扫区域）。 */
    @Nullable
    private BlockPos commuteSpot;
    /** 落脚点缓存刷新倒计时（40 tick 重挑一次，避免死盯一个走不到的点）。 */
    private int commuteSpotAge;
    /** 通勤寻路重试节流。 */
    private int commuteRetryCd;
    /** 「就在区域边上却进不去」的累计 tick + 上次位置。 */
    private int entryStuckTicks;
    @Nullable
    private BlockPos entryStuckPos;
    /** 已经试过「MoveControl 直推」的落脚点（同一格只推一次，再不动就直接挪进去）。 */
    private boolean entryNudged;
    @Nullable
    private BlockPos entryNudgePos;

    ZoneEnter(ResidentWorkGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
    }

    void reset() {
        this.commuteSpot = null;
        this.commuteSpotAge = 0;
        this.commuteRetryCd = 0;
        this.entryStuckTicks = 0;
        this.entryStuckPos = null;
        this.entryNudged = false;
        this.entryNudgePos = null;
    }

    /** 已经进区：清掉进区兜底的计时。 */
    void onInside() {
        this.entryStuckTicks = 0;
        this.entryStuckPos = null;
        this.entryNudged = false;
        this.entryNudgePos = null;
    }

    void clearCommuteSpot() {
        this.commuteSpot = null;
    }

    /** 诊断用值。 */
    @Nullable
    BlockPos commuteSpot() {
        return this.commuteSpot;
    }

    int commuteSpotAge() {
        return this.commuteSpotAge;
    }

    int commuteRetryCd() {
        return this.commuteRetryCd;
    }

    int entryStuckTicks() {
        return this.entryStuckTicks;
    }

    boolean entryNudged() {
        return this.entryNudged;
    }

    /**
     * 通勤：走进区域内的一个安全落脚点。
     *
     * <ul>
     *   <li>落脚点缓存 40 tick，只在不安全时才重挑；</li>
     *   <li>挑点从区域中心向外扩到**整个区域**（不再只看中心 3 格）；</li>
     *   <li>寻路失败也有节流（每 5 tick 重试一次），不会每 tick 全扫区域。</li>
     * </ul>
     */
    void walkIntoZone(ServerLevel level) {
        if (this.commuteRetryCd > 0) {
            this.commuteRetryCd--;
            return;
        }
        this.commuteRetryCd = 5;
        if (++this.commuteSpotAge > 40
                || this.commuteSpot == null
                || !this.isStandInZone(level, this.commuteSpot)) {
            this.commuteSpot = this.findStandSpot(level, this.goal.zone);
            this.commuteSpotAge = 0;
        }
        if (this.commuteSpot != null) {
            // 通勤速度走心情 / 体力档（2026-11-24 主人定稿，方案 A；和路网赶路、调试棒通勤同一套）
            this.resident.applyTravelSpeed();
            BlockPos spot = this.commuteSpot;
            boolean moved = this.goal.moveTo(
                spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D, 1.0D);
            if (!moved) {
                // 2026-12-09：原版寻路给不出路（单格落脚点 / 贴着墙的 1 格宽门口）→ 直接朝点迈步。
                // `MoveControl` 不吃寻路，能挤进 1 格宽的缝；还不行由 tickZoneEntryStuck 兜底。
                this.resident.getMoveControl().setWantedPosition(
                    spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D, 1.0D);
            }
        }
    }

    /**
     * 进区兜底：按「原地不动 4 秒 + 落脚点就在 3 格内」触发两档兜底：
     * ① 先 {@code MoveControl} 直推一步（看得见它自己走进去）；
     * ② 再 4 秒还不动就**就近挪进落脚点**（只在落脚点本身是安全站格时才挪）。
     */
    void tickStuck(ServerLevel level) {
        BlockPos now = this.resident.blockPosition();
        if (this.entryStuckPos == null || !this.entryStuckPos.equals(now)) {
            this.entryStuckPos = now;
            this.entryStuckTicks = 0;
            return;
        }
        if (++this.entryStuckTicks < ZONE_ENTRY_STUCK_TICKS) {
            return;
        }
        this.entryStuckTicks = 0;
        BlockPos spot = this.entrySpot(level);
        if (spot == null) {
            return;
        }
        double distanceSq = this.resident.distanceToSqr(
            spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D);
        if (distanceSq > ZONE_ENTRY_RESCUE_RANGE * ZONE_ENTRY_RESCUE_RANGE) {
            return; // 还离得远：继续正常走，不硬拽
        }
        if (!this.entryNudged || !spot.equals(this.entryNudgePos)) {
            // 第一档：直推一步，再给 4 秒
            this.entryNudged = true;
            this.entryNudgePos = spot;
            this.resident.getMoveControl().setWantedPosition(
                spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D, 1.0D);
            return;
        }
        // 第二档：直推也不动 —— 就近挪进落脚点（位置安全才挪，不做任何「传送进墙里」的事）
        if (!ResidentEntity.isSafeStand(level, spot)) {
            return;
        }
        this.resident.teleportTo(spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D);
        this.resident.getNavigation().stop();
        this.commuteSpot = spot;
        this.commuteSpotAge = 0;
        this.entryNudged = false;
        this.entryNudgePos = null;
    }

    /** 通勤落脚点（缓存；目标格不再安全 / 站着时重算）：给 {@link #walkIntoZone} 与进区兜底共用。 */
    @Nullable
    private BlockPos entrySpot(ServerLevel level) {
        if (this.goal.zone == null) {
            return null;
        }
        if (this.commuteSpot == null || !this.isStandInZone(level, this.commuteSpot)) {
            this.commuteSpot = this.findStandSpot(level, this.goal.zone);
            this.commuteSpotAge = 0;
        }
        return this.commuteSpot;
    }

    /** 落脚点还站在区域里、而且脚下的格子没被堵住（区域只有一层时允许站区域方块的上面一格）。 */
    private boolean isStandInZone(ServerLevel level, BlockPos spot) {
        return this.goal.zone != null
            && (this.goal.zone.inWorkRange(spot) || this.goal.zone.inWorkRange(spot.below()))
            && ResidentEntity.isSafeStand(level, spot);
    }

    /** 区域中心附近找一个能站的格子（区域方块本身或它上方一格）。 */
    @Nullable
    private BlockPos findStandSpot(ServerLevel level, WorkZone work) {
        return findStandSpotNear(level, work, BlockPos.containing(work.box().getCenter()));
    }

    /**
     * 上班 / 娱乐路的「抵达格」：区域中心附近**能站**的那一格（区域只框地面一层时就是上方一格）。
     *
     * <p>2026-12-09：路网以前直接把 {@code zone.box()} 的中心当目的地 —— 单格区域算出来是
     * **地面方块本身**（不可站），{@code canReach} 永远 false，于是员工被丢在锚点上，
     * 工作 goal 又因为「路网还没放弃」拿不到控制权。现在路网和工作 goal 共用同一套站格计算。</p>
     */
    static BlockPos zoneArrivalTarget(ServerLevel level, WorkZone work) {
        BlockPos center = BlockPos.containing(work.box().getCenter());
        BlockPos spot = findStandSpotNear(level, work, center);
        return spot != null ? spot : center;
    }

    /**
     * 区域内**离 {@code near} 最近**的能站格子：{@code near} 被 clamp 回区域范围后向外扩，
     * 最多扩 8 圈 / 到区域边缘为止。找不到返回 null。
     *
     * <p>树场的「工作范围」允许外扩 {@link WorkZone#workMargin()} 格
     * （树叶 / 树苗把区域内占满时，员工可以站到区域外几格继续干活），其它类型 margin = 0。</p>
     */
    @Nullable
    static BlockPos findStandSpotNear(ServerLevel level, WorkZone work, BlockPos near) {
        int margin = work.workMargin();
        int minX = work.min().getX() - margin;
        int maxX = work.max().getX() + margin;
        int minZ = work.min().getZ() - margin;
        int maxZ = work.max().getZ() + margin;
        BlockPos center = new BlockPos(
            Mth.clamp(near.getX(), minX, maxX),
            Mth.clamp(near.getY(), work.min().getY(), work.max().getY()),
            Mth.clamp(near.getZ(), minZ, maxZ));
        int maxRadius = Math.min(8 + margin, Math.max(maxX - minX, maxZ - minZ) + 1);
        for (int radius = 0; radius <= maxRadius; radius++) {
            BlockPos best = null;
            double bestDistance = Double.MAX_VALUE;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    // 只看这一圈的外框（半径 0 就一个点）
                    if (radius > 0 && Math.abs(dx) != radius && Math.abs(dz) != radius) {
                        continue;
                    }
                    int x = Mth.clamp(center.getX() + dx, minX, maxX);
                    int z = Mth.clamp(center.getZ() + dz, minZ, maxZ);
                    for (int y = work.max().getY() + 1; y >= work.min().getY(); y--) {
                        BlockPos pos = new BlockPos(x, y, z);
                        BlockPos stand = ResidentEntity.isSafeStand(level, pos) ? pos
                            : ResidentEntity.isSafeStand(level, pos.above()) ? pos.above() : null;
                        // 允许站「区域方块的上面一格」（区域只有一层地面方块时就是这种情况），
                        // 但不许跑出工作范围（树场外扩几格）
                        if (stand == null
                                || !(work.inWorkRange(stand) || work.inWorkRange(stand.below()))) {
                            continue;
                        }
                        double distance = stand.distSqr(center);
                        if (distance < bestDistance) {
                            bestDistance = distance;
                            best = stand;
                        }
                    }
                }
            }
            if (best != null) {
                return best.immutable();
            }
        }
        return null;
    }
}
