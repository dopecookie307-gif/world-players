package com.worldplayers.resident.ai;

import com.worldplayers.resident.ColonyAnchors;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.ZoneType;
import com.worldplayers.resident.path.PathNetworkData;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/**
 * 闲逛：只有「闲逛」模式才会自己遛弯；跟随/站立时完全不动。
 *
 * <p>范围（主人 2026-11-20）：**任意工作区域 / 道路区域 / 已绑定床的 16 格之内**
 * —— 定义在 {@link ColonyAnchors}，按整个区域包围盒算，不再只在区域中心点量 16 格。</p>
 *
 * <p>世界里一个殖民地要素都没有时（野外召唤的居民），用居民自己的**持久闲逛锚点**
 * （{@link ResidentEntity#strollAnchor()}，第一次需要时记在脚下）当中心，半径同样是 16 格
 * —— 也就是「（流浪）居民也配上闲逛锚点」，不会出现「没有锚点就不限范围」。</p>
 *
 * <p>已经走出范围时这里**不自己往回走**：无业 / 流浪居民由
 * {@link ResidentReturnHomeGoal} 负责送回边境（打完架也走这条路），这里只是不去下一步。</p>
 *
 * <p><b>道路优先（2026-12-13，0.3.2）</b>：自由活动时的游荡先找**最近的道路区域**（32 格内），
 * 找到就走到道路区域里、**只在道路区域内换点游荡**；32 格内没有道路区域才照旧在原地随机漫步。
 * 这是主人对「居民该像人一样沿街走」的落地：道路是玩家划出来的「街」，居民在上面晃比在草地里乱转自然。</p>
 */
public class ResidentStrollGoal extends WaterAvoidingRandomStrollGoal {
    /** 挑点的最大次数：全落在范围外就不走了（下次再说）。 */
    private static final int TARGET_TRIES = 12;
    /** 道路区域搜索半径（格，主人 2026-12-13 定）。 */
    private static final double ROAD_SEARCH_RANGE = 32.0D;
    /** 道路区域内挑点次数。 */
    private static final int ROAD_SPOT_TRIES = 16;
    /** 道路区域内验证「原版走得到」的次数（createPath 很贵，别每次全试）。 */
    private static final int ROAD_PATH_CHECKS = 4;

    private final ResidentEntity resident;
    /** 这次游荡认准的道路区域（null = 附近没有道路，照旧自由漫步）。 */
    @Nullable
    private WorkZone roadZone;

    public ResidentStrollGoal(ResidentEntity resident) {
        super(resident, 0.6D);
        this.resident = resident;
    }

    @Override
    public boolean canUse() {
        if (!ResidentJobs.IDLE.equals(this.resident.jobKey())) {
            return false;
        }
        // 日程不在自由时间（例如刚被指派工作）→ 别占着 MOVE 让工作 goal（同优先级）启动不了
        if (!this.resident.schedule().isFree()) {
            return false;
        }
        // 日程已经排好了娱乐计划（游荡满 1 分钟挑中的娱乐区）：这一趟让给娱乐 goal。
        // 0.3.3alpha1 A：游荡已注册在娱乐之前，不让路就会把娱乐计划一直顶到日程 3 分钟兜底超时；
        // 抵达娱乐区 / 放弃 / 结束的时候日程会清掉计划，之后自然恢复游荡。
        if (this.resident.schedule().entertainmentTarget() != null) {
            return false;
        }
        // 体力见底又有床：回床待着，别在床边晃来晃去（没床的照旧闲逛；已放弃睡觉的也照旧）
        if (this.resident.stamina() <= ResidentEntity.EXHAUSTED_STAMINA_THRESHOLD
                && this.resident.bedPos() != null && !this.resident.bedReturnGivenUp()) {
            return false;
        }
        if (this.resident.level() instanceof ServerLevel level && !withinRange(level)) {
            return false;
        }
        // 路网第三轮（2026-11-24）：**不在路段上逗留**。站在窄楼梯 / 走廊中间闲逛，
        // 会把正在赶路的居民挡在段口（主人要的「一楼十户同时下楼不推挤」）。
        // 2026-12-13 起道路区域例外：道路就是给居民晃的街（见类注释「道路优先」）。
        if (this.resident.level() instanceof ServerLevel level && onTravelLane(level) && !onRoad(level)) {
            return false;
        }
        return super.canUse();
    }

    @Override
    public boolean canContinueToUse() {
        if (!ResidentJobs.IDLE.equals(this.resident.jobKey())) {
            return false;
        }
        if (!this.resident.schedule().isFree()) {
            return false;
        }
        if (this.resident.stamina() <= ResidentEntity.EXHAUSTED_STAMINA_THRESHOLD
                && this.resident.bedPos() != null && !this.resident.bedReturnGivenUp()) {
            return false;
        }
        if (this.resident.level() instanceof ServerLevel level
                && this.roadZone != null
                && WorkZoneData.get(level).findByKey(this.roadZone.key()) == null) {
            // 道路区域被删了：这次游荡收工，下一轮重新找
            this.roadZone = null;
            return false;
        }
        if (this.resident.level() instanceof ServerLevel level && !withinRange(level)) {
            return false;
        }
        if (this.resident.level() instanceof ServerLevel level && onTravelLane(level) && !onRoad(level)) {
            return false;
        }
        return super.canContinueToUse();
    }

    @Override
    public void stop() {
        this.roadZone = null;
        super.stop();
    }

    /** 目标准星点也只能挑在范围之内（原版随机漫步会挑 10 格外的点，可能一步跨出边境）。 */
    @Override
    protected Vec3 getPosition() {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return super.getPosition();
        }
        // 2026-12-13（0.3.2）：自由游荡先找 32 格内最近的道路区域，到道路上再换点游荡。
        // 32 格内没有道路区域 → this.roadZone 清空，往下走原版随机漫步（旧行为）。
        WorkZone road = this.nearestRoad(level);
        if (road != null) {
            BlockPos spot = this.pickRoadSpot(level, road);
            // 0.3.3alpha1 A：一次性判读日志（debug，默认不输出）——一开 log4j 就知道有没有走进去
            com.worldplayers.WorldPlayers.LOGGER.debug(
                "[stroll] {} 游荡：找到道路区「{}」{}，挑点={}",
                this.resident.getName().getString(), road.name(), road.key(),
                spot == null ? "无（回落到自由漫步）" : spot.toShortString());
            if (spot != null) {
                this.roadZone = road;
                return Vec3.atBottomCenterOf(spot);
            }
        } else {
            com.worldplayers.WorldPlayers.LOGGER.debug(
                "[stroll] {} 游荡：32 格内没有道路区，走原地自由漫步",
                this.resident.getName().getString());
        }
        this.roadZone = null;
        boolean colony = ColonyAnchors.hasColony(level);
        BlockPos personal = colony ? null : ColonyAnchors.personalAnchor(this.resident);
        PathNetworkData pathData = PathNetworkData.get(level);
        for (int i = 0; i < TARGET_TRIES; i++) {
            Vec3 candidate = super.getPosition();
            if (candidate == null) {
                return null;
            }
            boolean inBounds = colony
                ? ColonyAnchors.inside(level, candidate)
                : candidate.distanceToSqr(Vec3.atCenterOf(personal))
                    <= ColonyAnchors.PERSONAL_RANGE * ColonyAnchors.PERSONAL_RANGE;
            if (!inBounds) {
                continue;
            }
            // 第三轮：目的地点也避开路段（离段中心线 3 格内算「在路上」），别把人引到路中间去
            if (pathData.isTravelLane(BlockPos.containing(candidate),
                level.dimension().location())) {
                continue;
            }
            return candidate;
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 道路区域（2026-12-13）
    // ------------------------------------------------------------------

    /** 32 格内最近的道路区域；没有返回 null。 */
    @Nullable
    private WorkZone nearestRoad(ServerLevel level) {
        WorkZone best = null;
        double bestDistance = ROAD_SEARCH_RANGE * ROAD_SEARCH_RANGE;
        for (WorkZone zone : WorkZoneData.get(level).zones()) {
            if (!ZoneType.ROAD.equals(ZoneType.of(zone.type()))) {
                continue;
            }
            double distance = zone.box().distanceToSqr(this.resident.position());
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = zone;
            }
        }
        return best;
    }

    /**
     * 在道路区域里挑一个**能站、走得到**的点。
     *
     * <p>优先避开路径网段中间（别挡赶路的居民）；整条路都压在段上时退回「路上也能站」
     * —— 主人要的就是在道路里游荡，不能因为路网重叠就哪都不去。找不到返回 null。</p>
     */
    @Nullable
    private BlockPos pickRoadSpot(ServerLevel level, WorkZone zone) {
        BlockPos min = zone.min();
        BlockPos max = zone.max();
        int width = max.getX() - min.getX() + 1;
        int height = max.getY() - min.getY() + 1;
        int depth = max.getZ() - min.getZ() + 1;
        if (width <= 0 || height <= 0 || depth <= 0) {
            return null;
        }
        WorkZoneData zoneData = WorkZoneData.get(level);
        PathNetworkData pathData = PathNetworkData.get(level);
        int checks = 0;
        BlockPos laneFallback = null;
        for (int i = 0; i < ROAD_SPOT_TRIES; i++) {
            BlockPos pos = new BlockPos(
                min.getX() + this.resident.getRandom().nextInt(width),
                min.getY() + this.resident.getRandom().nextInt(height),
                min.getZ() + this.resident.getRandom().nextInt(depth));
            // 道路区域一般只框住路面方块本身：能站就站，否则站它上面一格
            BlockPos stand = ResidentEntity.isSafeStand(level, pos) ? pos
                : ResidentEntity.isSafeStand(level, pos.above()) ? pos.above() : null;
            if (stand == null) {
                continue;
            }
            // 只站在道路区域里（脚 / 脚下一格在区域内，和 containsBody 同一口径）
            if (!zone.containsBlock(stand) && !zone.containsBlock(stand.below())) {
                continue;
            }
            if (zoneData.isForbidden(stand) || zoneData.isProjectArea(stand)) {
                continue;
            }
            // 目标是「离段中心线 3 格内」→ 先记下来，全部避不开时再用（道路窄的时候会这样）
            if (pathData.isTravelLane(stand, level.dimension().location())) {
                if (laneFallback == null) {
                    laneFallback = stand.immutable();
                }
                continue;
            }
            if (checks++ >= ROAD_PATH_CHECKS) {
                break;
            }
            Path path = this.resident.getNavigation().createPath(stand, 1);
            if (path != null && path.canReach()) {
                return stand.immutable();
            }
        }
        if (laneFallback != null
                && this.resident.getNavigation().createPath(laneFallback, 1) != null) {
            return laneFallback;
        }
        return null;
    }

    /** 现在是不是正站在路网的路段中间（停靠点不算）。 */
    private boolean onTravelLane(ServerLevel level) {
        PathNetworkData data = PathNetworkData.get(level);
        if (data.segments().isEmpty()) {
            return false;
        }
        return data.isTravelLane(this.resident.blockPosition(),
            level.dimension().location());
    }

    /** 现在站的地方是不是在**道路区域**里（道路区域里允许停下来游荡）。 */
    private boolean onRoad(ServerLevel level) {
        return WorkZoneData.get(level).isOnRoad(this.resident.blockPosition());
    }

    /** 现在还在不在「可以闲逛的范围」里。 */
    private boolean withinRange(ServerLevel level) {
        // 已经认准一个 32 格内的道路区域：从边境走过去途中不判 16 格边界
        // （道路区域本身是殖民地要素，目的地一定在边境定义之内）。
        if (this.roadZone != null) {
            return true;
        }
        if (ColonyAnchors.hasColony(level)) {
            return ColonyAnchors.inside(level, this.resident.position());
        }
        BlockPos anchor = ColonyAnchors.personalAnchor(this.resident);
        return this.resident.blockPosition().distSqr(anchor)
            <= ColonyAnchors.PERSONAL_RANGE * ColonyAnchors.PERSONAL_RANGE;
    }
}
