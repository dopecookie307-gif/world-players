package com.worldplayers.resident.schedule;

import com.worldplayers.resident.ResidentChatPool;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.ZoneType;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BedBlock;

/**
 * 每居民的日程状态机（2026-11-23，14 号文档第三节 = 第 2 包）。
 *
 * <p>这一包把「天」这个概念补上，所有计时都在这里：</p>
 * <ul>
 *   <li><b>WORK</b>：**走进工作区域**才开始计（10 分钟）。跟随 / 站立 / 调试棒 / 被翻背包 / 战斗 / 社交
 *       都会暂停工作计时（事件结束后继续）；员工被撤或工作区被删 → 立刻进自由时间。</li>
 *   <li><b>FREE</b>：有工作 10 分钟、无业 20 分钟。**只有游荡和娱乐计时，去娱乐区的通勤不计**；
 *       游荡满 1 分钟且剩余自由 ≥6 分钟、心情 &lt;90 → 挑一个 128 格内的娱乐区过去；
 *       找不到就继续游荡。娱乐 5 分钟也计入自由时间。自由时间结束 → 回床。</li>
 *   <li><b>SLEEP</b>：回床睡到体力满（{@code ResidentSleepGoal}），自然醒 = 新一天；
 *       回笼觉失败也算新一天（跳过剩余）。没有床（流浪）不进休息节点，直接开下一轮。</li>
 * </ul>
 *
 * <p>冻结规则：**跟随 / 站立**、**调试棒通勤中**、**被玩家翻背包** → 所有计时冻结（连回笼觉窗口一起，
 * 见 {@code ResidentEntity#tickBedReturn} 的窗口刷新）。战斗与社交只暂停**工作**计时，自由时间照走。</p>
 *
 * <p>存读档：阶段 / 三个计时器都进 NBT（读档从 0 开始本来也能接受，存了体验更连贯）。</p>
 */
public final class ResidentSchedule {
    /** 工作时间默认值：10 分钟（真实值走 {@code WPServerConfig.workDurationTicks()}）。 */
    public static final int WORK_TICKS = 20 * 60 * 10;
    /** 自由时间默认值：有工作 10 分钟（真实值走配置）。 */
    public static final int FREE_WORK_TICKS = 20 * 60 * 10;
    /** 自由时间默认值：无业 20 分钟（真实值走 {@code WPServerConfig.freeIdleDurationTicks()}）。 */
    public static final int FREE_IDLE_TICKS = 20 * 60 * 20;
    /** 游荡多久才去选区（0.3.4alpha9 主人确认版：实际先游荡 30 秒再选）。 */
    public static final int STROLL_CHECK_TICKS = 20 * 30;
    /** 外出选区的最大距离（128 格，主人 2026-12-15 拍板）。 */
    private static final double MAX_OUTING_DISTANCE = 128.0D;
    /** 自订区域进区事件时长：10 秒（主人 2026-12-15 拍板）。 */
    public static final int CUSTOM_EVENT_TICKS = 20 * 10;
    /** 外出通勤超时兜底：3 分钟（goal 没启动 / 走不到时回游荡）。 */
    private static final int OUTING_PLAN_TIMEOUT = 20 * 180;
    /** 工作区缓存刷新间隔。 */
    private static final int ZONE_CACHE_TICKS = 40;

    /** 日程阶段。 */
    public enum Phase {
        /** 工作（走进区域才开始计）。 */
        WORK,
        /** 自由时间（游荡 / 娱乐）。 */
        FREE,
        /** 回床休息（睡眠由 SleepGoal 执行）。 */
        SLEEP
    }

    private final ResidentEntity resident;
    private Phase phase = Phase.FREE;
    /** 这一轮工作已经计了多少 tick（走进区域才算）。 */
    private int workTicks;
    /** 这一轮自由时间已经用了多少 tick。 */
    private int freeTicks;
    /** 当前游荡段已经多久（满 30 秒去选区）。 */
    private int strollTicks;
    /** 自由时间外出计划（0.3.4alpha9）：随机选中的自订 / 娱乐 / 基地区域。 */
    private boolean outingPlanned;
    @Nullable
    private WorkZone outingTarget;
    /** 外出通勤已经多久（超时兜底，防止 goal 因别的原因不启动时卡死）。 */
    private int outingPlanTicks;
    /** 是否已经抵达外出目标（抵达那一刻 +5% 心情，每次外出只给一次）。 */
    private boolean outingArrived;
    private boolean outingRewarded;
    /** 抵达后事件已经进行了多久（基地没触发存取时的兜底）。 */
    private int outingEventTicks;
    /** 日程要求回床睡觉（体力满之前不结束）。 */
    private boolean sleepRequested;
    /** 工作区缓存。 */
    @Nullable
    private WorkZone workZone;
    private boolean hasWork;
    private boolean initialized;
    private int zoneCacheCd;
    /** 流浪聊天：已经发到第几档（0 = 没发过；每天重置）。 */
    private int homelessChatLevel;

    public ResidentSchedule(ResidentEntity resident) {
        this.resident = resident;
    }

    public Phase phase() {
        return this.phase;
    }

    /** 日程要求回床休息（SleepGoal 用它放行「体力没见底也睡」）。 */
    public boolean wantsSleep() {
        return this.phase == Phase.SLEEP && this.sleepRequested;
    }

    /** 今天已经工作多久（tick）。 */
    public int workTicks() {
        return this.workTicks;
    }

    /** 这一轮自由时间剩下多少 tick。 */
    public int remainingFreeTicks() {
        return Math.max(0, freeDuration() - this.freeTicks);
    }

    /** 有工作的居民现在是不是在自由时间（娱乐 goal 用）。 */
    public boolean isFree() {
        return this.phase == Phase.FREE;
    }

    /** 现在是不是工作阶段（工作 goal 用）。 */
    public boolean isWorkPhase() {
        return this.phase == Phase.WORK;
    }

    /** 日程挑好的外出目标（自订 / 娱乐 / 基地；没挑好 = null）。 */
    @Nullable
    public WorkZone outingTarget() {
        return this.outingPlanned ? this.outingTarget : null;
    }

    /** 日程挑好的娱乐区（只有目标是娱乐区时才返回；娱乐 goal 用）。 */
    @Nullable
    public WorkZone entertainmentTarget() {
        WorkZone target = this.outingTarget();
        return target != null && target.isEntertainment() ? target : null;
    }

    /** 日程挑好的「可逗留」区域：娱乐区或自订区域（娱乐 goal 复用来自订区域 10 秒事件）。 */
    @Nullable
    public WorkZone leisureTarget() {
        WorkZone target = this.outingTarget();
        return target != null && (target.isEntertainment() || target.isCustom()) ? target : null;
    }

    /** 娱乐 / 外出 goal 答应去（离开游荡阶段）。 */
    public void onEntertainmentStarted() {
        this.outingPlanned = true;
        this.outingPlanTicks = 0;
        this.strollTicks = 0;
    }

    /** 已抵达外出目标：立刻给 +5% 心情（每次外出只给一次，娱乐被打断回去继续不重复给）。 */
    public void onEntertainmentArrived() {
        if (this.outingArrived) {
            return;
        }
        this.outingArrived = true;
        this.outingPlanTicks = 0;
        this.outingEventTicks = 0;
        if (!this.outingRewarded) {
            this.outingRewarded = true;
            this.resident.setMood(this.resident.mood() + 5.0F);
        }
    }

    /** 自由时间基地存取的 goal 结束时调用：只结束对应的那次基地外出（不误清其它计划）。 */
    public void onOutingFinishedFromGoal() {
        WorkZone target = this.outingTarget();
        if (target != null && target.isBase()) {
            this.clearOuting();
            this.strollTicks = 0;
        }
    }

    /** 外出失败（去不了 / 区没了）：回到游荡，30 秒后再选。 */
    public void failEntertainmentPlan() {
        this.clearOuting();
        this.strollTicks = 0;
    }

    /** 外出事件正常结束（娱乐到点 / 自订 10 秒到 / 基地存取结束）：回游荡重新计时。 */
    public void onEntertainmentEnded() {
        this.clearOuting();
        this.strollTicks = 0;
    }

    /**
     * 外出被打断（战斗 / 社交 / 跟随等）：
     * 娱乐区保持计划、回去继续（+5% 不重复给）；自订 / 基地被打断则回游荡，30 秒后重新选区。
     */
    public void onOutingInterrupted() {
        WorkZone target = this.outingTarget();
        if (target != null && target.isEntertainment()) {
            this.outingPlanTicks = 0;
            this.strollTicks = 0;
            return;
        }
        this.failEntertainmentPlan();
    }

    /** 清空外出计划（所有字段一起清；下次选区从头开始）。 */
    private void clearOuting() {
        this.outingPlanned = false;
        this.outingTarget = null;
        this.outingPlanTicks = 0;
        this.outingArrived = false;
        this.outingRewarded = false;
        this.outingEventTicks = 0;
    }

    // ------------------------------------------------------------------
    // 外部强制切阶段（0.4 互动 HUD / ScheduleService，2026-12-11 新增）
    // ------------------------------------------------------------------

    /**
     * 强制切到指定阶段（互动 HUD 的「工作 / 自由活动 / 回家休息」按钮）。
     *
     * <p>只会重置该阶段的计时；不会改写居民的模式（jobKey），模式由
     * {@code ResidentModeService} 管。切 WORK 时**清今日工作累计**（主人 2026-12-11 定）。</p>
     */
    public void forcePhase(Phase phase) {
        // 别让下一次 tick 的 init 把刚切好的阶段又覆盖回去
        this.initialized = true;
        this.phase = phase;
        switch (phase) {
            case WORK -> {
                this.workTicks = 0;
                this.clearOuting();
            }
            case FREE -> {
                this.freeTicks = 0;
                this.strollTicks = 0;
                this.clearOuting();
            }
            case SLEEP -> {
                this.sleepRequested = true;
                this.clearOuting();
            }
        }
    }

    /** 重置当前阶段的计时（不换阶段）。 */
    public void resetTimers() {
        switch (this.phase) {
            case WORK -> this.workTicks = 0;
            case FREE -> {
                this.freeTicks = 0;
                this.strollTicks = 0;
                this.clearOuting();
            }
            case SLEEP -> this.sleepRequested = true;
        }
    }

    // ------------------------------------------------------------------
    // 每 tick
    // ------------------------------------------------------------------

    /** 每 tick 调一次（服务端）。 */
    public void tick(ServerLevel level) {
        if (!this.initialized) {
            this.init(level);
        }
        // 跟随 / 站立：所有计时冻结（14 号文档 3.11）
        if (!ResidentJobs.IDLE.equals(this.resident.jobKey())) {
            return;
        }
        // 调试棒通勤中：暂停所有计时，结束后回到原有行为（问题 9 取的方案）
        if (this.resident.commuteTarget() != null) {
            return;
        }
        // 被玩家翻背包：视同事件，冻结
        // 0.4：互动 HUD 例外 —— 玩家看倒计时时日程必须继续走（主人 2026-12-11 要求）
        if (!this.resident.canLookAround() && !this.resident.interactHudOpen()) {
            return;
        }
        this.refreshWork(level);
        switch (this.phase) {
            case WORK -> this.tickWork(level);
            case FREE -> this.tickFree(level);
            case SLEEP -> this.tickSleep();
            default -> {
            }
        }
        this.tickHomelessChat(level);
    }

    private void init(ServerLevel level) {
        this.initialized = true;
        this.refreshWork(level);
        this.phase = this.hasWork ? Phase.WORK : Phase.FREE;
    }

    /** 刷新「有没有工作区」（每 2 秒一次，别每 tick 遍历）。 */
    private void refreshWork(ServerLevel level) {
        if (--this.zoneCacheCd > 0) {
            return;
        }
        this.zoneCacheCd = ZONE_CACHE_TICKS;
        WorkZone zone = WorkZoneData.get(level).findByEmployee(this.resident.getUUID().toString());
        boolean hadWork = this.hasWork;
        // 道路 / 禁行 / 娱乐都不算「工作场所」（元数据表 workplace）
        this.hasWork = zone != null && ZoneType.of(zone.type()).workplace();
        this.workZone = this.hasWork ? zone : null;
        // 新指派到工作区：**立刻去上班**（2026-11-23 主人报「被指派后继续游荡」：
        // 以前要等自由时间走完 / 下一轮才开始，流浪居民又没有床，体感就是"永远不上班"）
        if (!hadWork && this.hasWork && this.phase == Phase.FREE) {
            this.phase = Phase.WORK;
            this.workTicks = 0;
            this.clearOuting();
        }
        // 工作被撤 / 工作区被删：立刻进自由时间（规则 5）
        // 2026-11-23 第 10 轮（14 号文档问题清单）：**今日工作累计清零**（视为今日工作结束；
        // 重新指派从 0 开始），否则新工作区一上任就会被上一条「工作时间已满」直接判定下班。
        if (!this.hasWork && this.phase == Phase.WORK) {
            this.workTicks = 0;
            this.enterFree();
        }
    }

    // ------------------------------------------------------------------
    // 工作
    // ------------------------------------------------------------------

    private void tickWork(ServerLevel level) {
        if (!this.hasWork) {
            // 员工被撤 / 工作区被删 → 立刻结束工作阶段（规则 5）；今日工作累计清零（第 10 轮）
            this.workTicks = 0;
            this.enterFree();
            return;
        }
        // 流浪（无床）累瘫：没有床可以恢复，按 14 号文档 3.22 离开工作、在殖民地游荡，不再上班
        if (this.resident.bedPos() == null
                && this.resident.stamina() <= ResidentEntity.EXHAUSTED_STAMINA_THRESHOLD) {
            this.enterFree();
            return;
        }
        if (this.workZone == null
                || WorkZoneData.get(level).findByKey(this.workZone.key()) == null) {
            this.enterFree();
            return;
        }
        // 走进去才开始计时（规则 1）；工作区外 = 通勤，不计
        // 2026-11-23：树场允许在区域外几格里工作（树叶 / 树苗占满时），用 inWorkRangeBody 统一口径
        if (!this.workZone.inWorkRangeBody(this.resident)) {
            return;
        }
        // 战斗 / 社交：暂停工作计时，事件结束后继续（规则 2）
        if (this.resident.isInCombat()) {
            return;
        }
        if (ResidentJobs.SOCIAL.equals(this.resident.activityKey())) {
            return;
        }
        if (++this.workTicks >= workDurationTicks()) {
            this.enterFree();
        }
    }

    // ------------------------------------------------------------------
    // 自由
    // ------------------------------------------------------------------

    private void tickFree(ServerLevel level) {
        // 自由时间**通勤也照常倒计时**（0.3.4alpha9 主人确认版）
        this.freeTicks++;
        if (this.freeTicks >= this.freeDuration()) {
            this.enterSleep(level);
            return;
        }
        // 有外出计划：处理抵达 / 超时 / 区域被删
        if (this.outingPlanned) {
            WorkZone outing = this.outingTarget;
            if (outing == null || WorkZoneData.get(level).findByKey(outing.key()) == null) {
                this.failEntertainmentPlan();
                return;
            }
            if (!this.outingArrived) {
                // 兜底：3 分钟还没开始外出事件（goal 没启动 / 走不到）→ 当这次失败，回游荡重来
                if (++this.outingPlanTicks > OUTING_PLAN_TIMEOUT) {
                    this.failEntertainmentPlan();
                    return;
                }
                // 抵达检测统一在这里：一走进目标区域就 +5% 心情（每次外出只给一次）
                if (outing.inWorkRangeBody(this.resident)) {
                    this.onEntertainmentArrived();
                }
                return;
            }
            // 自订区域：离开就作废（10 秒重新计时）
            if (outing.isCustom() && !outing.inWorkRangeBody(this.resident)) {
                this.failEntertainmentPlan();
                return;
            }
            // 基地：抵达后 10 秒还没人触发存取（冷却 / goal 被别的事占着）→ 这趟作废，回游荡
            if (outing.isBase() && ++this.outingEventTicks > 20 * 10) {
                com.worldplayers.resident.ai.ResidentBaseAccessGoal access =
                    com.worldplayers.resident.ai.ResidentBaseAccessGoal.find(this.resident);
                if (access == null || !access.isRequestedOrRunning()) {
                    this.failEntertainmentPlan();
                }
            }
            return;
        }
        // 战斗中不选新的外出目标
        if (this.resident.isInCombat()) {
            return;
        }
        // 游荡满 30 秒 → 128 格内等权随机选一个自订 / 娱乐 / 基地区域
        if (++this.strollTicks < STROLL_CHECK_TICKS) {
            return;
        }
        this.strollTicks = 0;
        WorkZone zone = this.pickOuting(level);
        if (zone != null) {
            this.outingTarget = zone;
            this.outingPlanned = true;
            this.outingPlanTicks = 0;
            this.outingArrived = false;
            this.outingRewarded = false;
            this.outingEventTicks = 0;
        }
    }

    /** 工作结束 / 被撤 → 自由时间（规则 5）。 */
    private void enterFree() {
        this.phase = Phase.FREE;
        this.freeTicks = 0;
        this.strollTicks = 0;
        this.clearOuting();
    }

    /**
     * 随机选一个外出目标（0.3.4alpha9 主人确认版）：
     * 128 格内、已加载、可达；自订 / 娱乐 / 基地**等权**；排除居民当前所在区域；
     * x 与 z 都为 1 的自订区域不选；基地与绑定基地存取共用 30 秒冷却。
     */
    @Nullable
    private WorkZone pickOuting(ServerLevel level) {
        java.util.List<WorkZone> candidates = new java.util.ArrayList<>();
        double max = MAX_OUTING_DISTANCE * MAX_OUTING_DISTANCE;
        for (WorkZone zone : WorkZoneData.get(level).zones()) {
            if (!(zone.isCustom() || zone.isEntertainment() || zone.isBase())) {
                continue;
            }
            if (zone.containsBody(this.resident)) {
                continue;
            }
            if (zone.isCustom()) {
                int sizeX = zone.max().getX() - zone.min().getX() + 1;
                int sizeZ = zone.max().getZ() - zone.min().getZ() + 1;
                if (sizeX == 1 && sizeZ == 1) {
                    continue;
                }
            }
            if (zone.box().distanceToSqr(this.resident.position()) > max) {
                continue;
            }
            if (!level.hasChunkAt(zone.min()) || !level.hasChunkAt(zone.max())) {
                continue;
            }
            if (zone.isBase()
                    && com.worldplayers.domain.service.BaseAccessTracker.inCooldown(this.resident, level)) {
                continue;
            }
            candidates.add(zone);
        }
        if (candidates.isEmpty()) {
            return null;
        }
        java.util.Collections.shuffle(candidates,
            new java.util.Random(this.resident.getRandom().nextLong()));
        // 可达：寻路验一次（最多验 16 个，避免大殖民地时卡顿）；能到的记下来再等权抽
        java.util.List<WorkZone> reachable = new java.util.ArrayList<>();
        int checks = 0;
        for (WorkZone zone : candidates) {
            if (checks++ >= 16) {
                break;
            }
            BlockPos arrival = com.worldplayers.resident.ai.ResidentWorkGoal.zoneArrivalTarget(level, zone);
            if (arrival == null) {
                continue;
            }
            net.minecraft.world.level.pathfinder.Path path =
                this.resident.getNavigation().createPath(arrival, 1);
            if (path != null && path.canReach()) {
                reachable.add(zone);
            }
        }
        if (reachable.isEmpty()) {
            return null;
        }
        return reachable.get(this.resident.getRandom().nextInt(reachable.size()));
    }

    /** 回床休息（规则 14）：有床就回去睡到体力满；没床（流浪）直接开下一轮。 */
    private void enterSleep(ServerLevel level) {
        // 0.3.4alpha9：自由时间结束立刻取消外出 / 存取 / 娱乐 / 通勤、清状态（关箱交给存取 goal 的 stop）
        this.resident.clearWorkActivity();
        this.resident.clearCommute();
        com.worldplayers.resident.ai.ResidentBaseAccessGoal access =
            com.worldplayers.resident.ai.ResidentBaseAccessGoal.find(this.resident);
        if (access != null) {
            access.cancel();
        }
        this.clearOuting();
        this.strollTicks = 0;
        this.phase = Phase.SLEEP;
        this.sleepRequested = true;
        BlockPos bed = this.resident.bedPos();
        if (bed != null && isRealBed(level, bed)) {
            // 走到床边交给 tickBedReturn / 通勤 goal
            return;
        }
        // 没有（有效的）床：不进入休息节点，直接下一轮
        this.sleepRequested = false;
        this.startNextRound();
    }

    /** 流浪 / 无床：本轮结束后的下一轮（工作 → 自由，或继续自由）。 */
    private void startNextRound() {
        this.workTicks = 0;
        this.freeTicks = 0;
        this.strollTicks = 0;
        this.clearOuting();
        this.phase = this.hasWork ? Phase.WORK : Phase.FREE;
    }

    // ------------------------------------------------------------------
    // 睡眠
    // ------------------------------------------------------------------

    private void tickSleep() {
        // 兜底：体力已经满、SleepGoal 却没接管（例如躺在满体力时被叫去睡觉）→ 直接新一天
        if (this.sleepRequested
                && this.resident.stamina()
                    >= com.worldplayers.resident.ai.ResidentSleepGoal.WAKE_THRESHOLD) {
            this.onNaturalWake();
        }
    }

    /** 自然睡醒 = 新一天（14 号文档 3.16）。 */
    public void onNaturalWake() {
        this.sleepRequested = false;
        this.homelessChatLevel = 0;
        this.resident.clearCommute();
        this.startNextRound();
    }

    /** 回笼觉失败 = 新一天，跳过剩余（14 号文档 3.15 / 3.16）。 */
    public void onSleepGaveUp() {
        this.onNaturalWake();
    }

    /** 这个居民现在是不是在 SLEEP 阶段且还没睡着（要回床）。 */
    public boolean needsBed() {
        return this.phase == Phase.SLEEP && this.sleepRequested;
    }

    // ------------------------------------------------------------------
    // 流浪聊天
    // ------------------------------------------------------------------

    /** 流浪（无床）居民按体力档位喊话，**每一档每天只发一次**（14 号文档 3.23 + 问题 6 的建议）。 */
    private void tickHomelessChat(ServerLevel level) {
        if (this.resident.bedPos() != null) {
            return;
        }
        int levelIndex = ResidentChatPool.homelessLevel(this.resident.stamina());
        if (levelIndex <= this.homelessChatLevel) {
            return;
        }
        this.homelessChatLevel = levelIndex;
        ResidentChatPool.sayHomeless(level, this.resident, levelIndex);
    }

    // ------------------------------------------------------------------
    // 存读档
    // ------------------------------------------------------------------

    public void save(net.minecraft.nbt.CompoundTag tag) {
        tag.putString("SchedulePhase", this.phase.name());
        tag.putInt("ScheduleWorkTicks", this.workTicks);
        tag.putInt("ScheduleFreeTicks", this.freeTicks);
        tag.putInt("ScheduleStrollTicks", this.strollTicks);
        tag.putBoolean("ScheduleSleepRequested", this.sleepRequested);
        tag.putInt("ScheduleHomelessChat", this.homelessChatLevel);
    }

    public void load(net.minecraft.nbt.CompoundTag tag) {
        if (!tag.contains("SchedulePhase")) {
            // 旧存档：第一次 tick 时按「有没有工作区」自动初始化
            return;
        }
        try {
            this.phase = Phase.valueOf(tag.getString("SchedulePhase"));
        } catch (IllegalArgumentException unknown) {
            this.phase = Phase.FREE;
        }
        this.workTicks = Math.max(0, tag.getInt("ScheduleWorkTicks"));
        this.freeTicks = Math.max(0, tag.getInt("ScheduleFreeTicks"));
        this.strollTicks = Math.max(0, tag.getInt("ScheduleStrollTicks"));
        this.sleepRequested = tag.getBoolean("ScheduleSleepRequested");
        this.homelessChatLevel = tag.getInt("ScheduleHomelessChat");
        this.initialized = true;
    }

    private int freeDuration() {
        return this.hasWork ? freeWorkDurationTicks() : freeIdleDurationTicks();
    }

    /** 工作阶段时长（tick，走服务端配置；默认 12000 = 10 分钟）。 */
    public static int workDurationTicks() {
        return com.worldplayers.config.WPServerConfig.workDurationTicks();
    }

    /** 有工作时的自由阶段时长（tick，走服务端配置）。 */
    public static int freeWorkDurationTicks() {
        return com.worldplayers.config.WPServerConfig.freeWorkDurationTicks();
    }

    /**
     * 无业居民的自由阶段时长（tick）= 工作时长 + 自由时长。
     *
     * <p>主人 2026-12-11 定：无业居民一天内的日程依旧是「工作 + 自由」的总时长，
     * 两项都配成 10 分钟时就是 20 分钟。</p>
     */
    /** 无业居民的自由阶段时长（tick，走服务端配置；默认 24000 = 20 分钟）。 */
    public static int freeIdleDurationTicks() {
        return com.worldplayers.config.WPServerConfig.freeIdleDurationTicks();
    }

    private static boolean isRealBed(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof BedBlock;
    }
}
