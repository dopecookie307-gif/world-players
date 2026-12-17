package com.worldplayers.domain.service;

import com.worldplayers.WorldPlayers;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.ai.ResidentPathNetGoal;
import com.worldplayers.resident.ai.ResidentWorkGoal;
import com.worldplayers.resident.path.PathNode;
import com.worldplayers.item.ResidentWandItem;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * 万能救援兜底（U0，2026-12-12 主人提的方案）。
 *
 * <p><b>目的：不解释原因，先让主人「玩得下去」。</b>卡墙 / 卡在路网节点上 / 门框旋转超过 8 秒
 * 没走出 5 格，就朝目的地方向传送约 5 格（落点必须能站）。它同时兜住回床、进工作区、
 * 楼梯卡住这些现场，给 T2'/T4/T5 争取时间。</p>
 *
 * <p><b>边界（主人 2026-12-12 定）</b>：</p>
 * <ul>
 *   <li>跟随 / 站立 / 睡觉 / 战斗 / 玩家正看着（HUD 或背包打开）→ 一律不救；</li>
 *   <li>只救「有明确目的地」的：回床（不是调试棒）、路网当前节点、上班路上的工作区、娱乐区；</li>
 *   <li>每次救援之间至少间隔 10 秒（2026-12-15 主人要求：去掉「同一趟最多 2 次」的上限，
 *       否则居民被传到没法移动的位置后这一趟再也救不出来）；</li>
 *   <li>不跨维度（只在当前 ServerLevel 里找格）、不传进未加载区块、不传进禁行区域；</li>
 *   <li>每次救援写一行 {@code [rescue]} 日志，方便和 {@code /worldplayers diag} 对上。</li>
 * </ul>
 *
 * <p>计时本身很便宜（每 10 tick 比一次坐标），「找目的地 / 找落点」只在判定卡住之后才做。</p>
 */
public final class PathRescue {
    /** 观察窗口：8 秒内累计位移 &lt; 5 格 = 卡住（主人原话）。 */
    private static final int WINDOW_TICKS = 20 * 8;
    /** 窗口内必须走出这么多格才算「有进展」。 */
    private static final double MIN_TRAVEL = 5.0D;
    /** 每 10 tick 采样一次位置（比较坐标很便宜）。 */
    private static final int SAMPLE_TICKS = 10;
    /** 两次救援之间至少 10 秒（不再限制每一趟的次数）。 */
    private static final int COOLDOWN_TICKS = 20 * 10;
    /** 离目的地太近就不救（已经快到了，传送会跳过目标）。 */
    private static final double MIN_TARGET_DISTANCE = 2.5D;
    /** 传送半径候选：先按主人说的 5 格，不行 6 格，再试 4 格。 */
    private static final double[] RADII = {5.0D, 6.0D, 4.0D};
    /** 8 个水平方位：0 = 正对目的地，然后左右 45° / 90° / 135° / 正后方。 */
    private static final double[] ANGLES = {0.0D, 45.0D, -45.0D, 90.0D, -90.0D, 135.0D, -135.0D, 180.0D};

    /** 每居民一份观察状态（弱键：实体卸载后自动回收）。 */
    private static final Map<ResidentEntity, State> STATES = new WeakHashMap<>();

    private static final class State {
        boolean initialized;
        long windowStartTick;
        double windowX;
        double windowY;
        double windowZ;
        long lastSampleTick;
        /** 这一趟救援了几次。 */
        int rescues;
        /** 这一趟的目的地 key（换了目的地就重新计数）。 */
        String tripKey = "";
        long lastRescueTick = Long.MIN_VALUE;
    }

    private PathRescue() {
    }

    /**
     * 每 tick 调一次（由 {@code ResidentEntity#tick} 在服务端调用）。
     *
     * <p>不满足条件时只做「窗口重置」，不做任何寻路 / 扫描。</p>
     */
    public static void tick(ServerLevel level, ResidentEntity resident) {
        if (!eligible(resident)) {
            forget(resident);
            return;
        }
        long now = level.getGameTime();
        State state = STATES.computeIfAbsent(resident, key -> new State());
        if (!state.initialized) {
            state.initialized = true;
            resetWindow(state, resident, now);
            return;
        }
        if (now - state.lastSampleTick < SAMPLE_TICKS) {
            return;
        }
        state.lastSampleTick = now;
        double moved = Math.sqrt(sq(resident.getX() - state.windowX)
            + sq(resident.getY() - state.windowY)
            + sq(resident.getZ() - state.windowZ));
        if (moved >= MIN_TRAVEL) {
            // 这 8 秒之内确实走开了：窗口从当前位置重新计时
            resetWindow(state, resident, now);
            return;
        }
        if (now - state.windowStartTick < WINDOW_TICKS) {
            return;
        }
        // 8 秒没走出 5 格：现在才去找目的地 / 落点
        Destination destination = destination(level, resident);
        if (destination == null) {
            resetWindow(state, resident, now);
            return;
        }
        if (!destination.key().equals(state.tripKey)) {
            state.tripKey = destination.key();
            state.rescues = 0;
            state.lastRescueTick = Long.MIN_VALUE;
        }
        boolean coolingDown = state.lastRescueTick != Long.MIN_VALUE
            && now - state.lastRescueTick < COOLDOWN_TICKS;
        if (!coolingDown
                && teleportToward(level, resident, destination, now - state.windowStartTick)) {
            state.rescues++;
            state.lastRescueTick = now;
        }
        // 无论有没有传成，都把窗口重置一次，避免每 8 秒反复判定
        resetWindow(state, resident, now);
    }

    /** 诊断用：这一趟救过几次 / 已经卡了多久（没状态 = 空串）。 */
    public static String describe(ResidentEntity resident) {
        State state = STATES.get(resident);
        if (state == null || state.rescues <= 0) {
            return "";
        }
        long idle = Math.max(0L, resident.level().getGameTime() - state.lastRescueTick) / 20L;
        return "rescue=" + state.rescues + " since=" + idle + "s";
    }

    /** 清掉这个居民的观察状态（死亡 / 睡觉 / 被玩家接管时）。 */
    public static void forget(ResidentEntity resident) {
        STATES.remove(resident);
    }

    /** 哪些状态下完全不该管。 */
    private static boolean eligible(ResidentEntity resident) {
        if (resident.isDeadOrDying() || resident.isSleeping()) {
            return false;
        }
        // 跟随 / 站立是主人直接指挥的，不许被传送抢走；玩家正看着（HUD / 背包）也不许瞬移
        if (ResidentJobs.FOLLOW.equals(resident.jobKey()) || ResidentJobs.STAND.equals(resident.jobKey())) {
            return false;
        }
        if (!resident.canLookAround() || resident.isInCombat()) {
            return false;
        }
        // 基地存取（含通勤 / 存 / 取 / 合成）期间不许救援传送：站在容器旁不算迷路
        // （基地阶段 3 实测反馈 1.3，0.3.4alpha6）
        if (resident.activityKey() != null) {
            String activity = resident.activityKey();
            if (ResidentJobs.SUPPLY.equals(activity) || ResidentJobs.STOCK.equals(activity)
                    || ResidentJobs.HANDLING_BAG.equals(activity)
                    || ResidentJobs.CRAFTING.equals(activity)) {
                return false;
            }
        }
        com.worldplayers.resident.ai.ResidentBaseAccessGoal access =
            com.worldplayers.resident.ai.ResidentBaseAccessGoal.find(resident);
        if (access != null && access.isRunning()) {
            return false;
        }
        return resident.level() instanceof ServerLevel;
    }

    private static void resetWindow(State state, ResidentEntity resident, long now) {
        state.windowStartTick = now;
        state.windowX = resident.getX();
        state.windowY = resident.getY();
        state.windowZ = resident.getZ();
    }

    /** 这一趟要去哪（有明确目的地才救）。 */
    @Nullable
    private static Destination destination(ServerLevel level, ResidentEntity resident) {
        // 1）回床：commuteTarget 是床；调试棒指定的通勤是主人在指挥，不救（§7.3）
        BlockPos commute = resident.commuteTarget();
        if (commute != null && !ResidentWandItem.DEBUG_DESTINATION.equals(resident.destinationKey())) {
            return new Destination(commute, "bed:" + commute.toShortString());
        }
        // 2）路网正在走：目的地 = 当前节点（楼梯上最常卡的就是这里）
        ResidentPathNetGoal pathGoal = resident.pathNetGoal();
        if (pathGoal != null && pathGoal.running()) {
            PathNode node = pathGoal.currentNode();
            if (node != null) {
                return new Destination(node.pos(), "path:" + node.id());
            }
        }
        // 3）上班路上（还没进工作范围）：目的地 = 区域抵达格。
        // 工程区是例外：员工本来就站在区域**外面**干活，不能用 inWorkRangeBody 判断；
        // 只要已经在区域外圈附近（站位最多外扩 3 格）就算到岗，否则会把「正在干活」误判成「迷路」，
        // 每隔 8 秒把员工往区域里传送一次（2026-12-12 主人实测：填充工干到一半往外跑 / 被送进施工区）。
        WorkZone work = WorkZoneData.get(level).findByEmployee(resident.getUUID().toString());
        if (work != null) {
            boolean arrived = work.isProject()
                ? nearProjectZone(resident, work)
                : work.inWorkRangeBody(resident);
            if (!arrived) {
                // 工程区：目的地必须是**外圈站位**，不能是 zoneArrivalTarget（区域里面的格），
                // 否则救援会把员工直接传进施工区（2026-12-13 主人实测）。
                BlockPos target = work.isProject()
                    ? com.worldplayers.resident.project.ProjectStance.find(
                        level, work, resident, java.util.Set.of())
                    : ResidentWorkGoal.zoneArrivalTarget(level, work);
                if (target == null) {
                    return null;
                }
                return new Destination(target, "work:" + work.key());
            }
        }
        // 4）自由时间外出的路上（0.3.4alpha9：自订 / 娱乐 / 基地）
        WorkZone fun = resident.schedule().outingTarget();
        if (fun != null && !fun.inWorkRangeBody(resident)) {
            BlockPos target = ResidentWorkGoal.zoneArrivalTarget(level, fun);
            if (target != null) {
                return new Destination(target, "fun:" + fun.key());
            }
        }
        return null;
    }

    /**
     * 朝目的地传 5 格：先正前方，再左右偏一点。
     *
     * @return true = 已经传送
     */
    private static boolean teleportToward(ServerLevel level, ResidentEntity resident,
                                          Destination destination, long stuckTicks) {
        double dx = destination.pos().getX() + 0.5D - resident.getX();
        double dz = destination.pos().getZ() + 0.5D - resident.getZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < MIN_TARGET_DISTANCE) {
            return false;
        }
        WorkZoneData zones = WorkZoneData.get(level);
        BlockPos from = resident.blockPosition();
        for (double radius : RADII) {
            if (radius > length) {
                continue;
            }
            for (double angle : ANGLES) {
                double radians = Math.toRadians(angle);
                double cos = Math.cos(radians);
                double sin = Math.sin(radians);
                // 单位方向绕 y 轴旋转：正前方优先，偏一点试左右
                double unitX = (dx / length) * cos - (dz / length) * sin;
                double unitZ = (dx / length) * sin + (dz / length) * cos;
                BlockPos base = BlockPos.containing(
                    resident.getX() + unitX * radius,
                    resident.getY(),
                    resident.getZ() + unitZ * radius);
                BlockPos stand = standAt(level, zones, base);
                if (stand == null || stand.distSqr(from) < 1.0D) {
                    continue;
                }
                resident.getNavigation().stop();
                resident.getMoveControl().setWantedPosition(
                    stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D, 0.0D);
                resident.teleportTo(stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D);
                resident.setDeltaMovement(Vec3.ZERO);
                WorldPlayers.LOGGER.info("[rescue] {} {} -> {} (卡住 {}s, 本趟第 {} 次) target={}",
                    resident.getName().getString(), from.toShortString(), stand.toShortString(),
                    stuckTicks / 20L, STATES.get(resident) == null ? 0 : STATES.get(resident).rescues + 1,
                    destination.pos().toShortString());
                return true;
            }
        }
        return false;
    }

    /** 工程区员工：是否已经站在区域外圈（到区域包围盒的水平距离 ≤ 4 格）＝已到岗。 */
    private static boolean nearProjectZone(ResidentEntity resident, WorkZone zone) {
        return zone.horizontalDistanceTo(resident) <= 4.0D;
    }

    /** 候选格本身 / 上方一格能不能站（脚下要有方块）；禁行区域和工程区（含正上方）都不传。 */
    @Nullable
    private static BlockPos standAt(ServerLevel level, WorkZoneData zones, BlockPos base) {
        if (!level.isLoaded(base)) {
            return null;
        }
        for (BlockPos candidate : new BlockPos[]{base, base.above()}) {
            // 工程区是危险施工区：区域里、区域正上方都不许落点
            if (zones.isForbidden(candidate) || zones.isProjectArea(candidate)
                    || zones.isProjectArea(candidate.below())) {
                continue;
            }
            if (ResidentEntity.isSafeStand(level, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static double sq(double value) {
        return value * value;
    }

    private record Destination(BlockPos pos, String key) {
    }
}
