package com.worldplayers.domain.service;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.ZoneType;
import com.worldplayers.resident.ai.ResidentBaseAccessGoal;
import com.worldplayers.resident.base.WorkNeeds;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;

/**
 * 基地存取的「真正进区事件」检测器（基地阶段 3，2026-12-15）。
 *
 * <p>只认<b>离开再进</b>：第一次看到某个居民（读档 / 刚生成 / 复活）时把当前是否在基地
 * 记成初始值，不会一上来就触发；进入自己的基地时才发一次存取请求，并记 30 秒冷却。</p>
 *
 * <p>跟随 / 站立（不是 IDLE）、自由时间、睡觉、战斗里都不触发。由 {@code ResidentEntity#tick}
 * 每 10 tick 调一次，开销只有「查自己绑定的基地 + 一次 inWorkRangeBody」。</p>
 */
public final class BaseAccessTracker {
    /** 存取冷却：30 秒（25 号任务单）。 */
    public static final int COOLDOWN_TICKS = 20 * 30;
    /** 每 10 tick 采样一次。 */
    private static final int SAMPLE_TICKS = 10;

    private static final class State {
        boolean initialized;
        boolean inside;
        String zoneKey = "";
        long lastAccessTick = Long.MIN_VALUE;
        /** 阶段 4 工具检查链（0.3.4alpha9）：本轮工作阶段是否已经查过工具 / 材料。 */
        boolean toolInitialized;
        String toolZoneKey = "";
        String lastPhase = "";
        boolean toolChecked;
        /** 0.3.4alpha14：这次工具检查自己排的那次存取还在排队 / 跑（结束由 markFinished 收尾）。 */
        boolean toolAttemptActive;
    }

    private static final Map<ResidentEntity, State> STATES = new WeakHashMap<>();

    public static void tick(ServerLevel level, ResidentEntity resident) {
        if (resident.isDeadOrDying() || resident.isRemoved()) {
            STATES.remove(resident);
            return;
        }
        if (resident.tickCount % SAMPLE_TICKS != 0) {
            return;
        }
        State state = STATES.computeIfAbsent(resident, key -> new State());
        WorkZone base = assignedBase(level, resident);
        boolean inside = base != null && base.inWorkRangeBody(resident);
        boolean wasInside = state.initialized && state.inside && base != null
            && base.key().equals(state.zoneKey);
        if (state.initialized && inside && !wasInside) {
            long now = level.getGameTime();
            boolean allowed = ResidentJobs.IDLE.equals(resident.jobKey())
                && resident.schedule().isWorkPhase()
                && !resident.isSleeping()
                && resident.canLookAround()
                && !resident.isInCombat();
            boolean cooling = state.lastAccessTick != Long.MIN_VALUE
                && now - state.lastAccessTick < COOLDOWN_TICKS;
            if (allowed && !cooling) {
                ResidentBaseAccessGoal goal = ResidentBaseAccessGoal.find(resident);
                if (goal != null && goal.request(base, false)) {
                    state.lastAccessTick = now;
                }
            }
        }
        state.initialized = true;
        state.inside = inside;
        state.zoneKey = base == null ? "" : base.key();
        toolCheckTick(level, resident, state);
        freeOutingTick(level, resident, state);
    }

    /**
     * 自由时间外出选中基地（0.3.4alpha9 新日程）：居民真正走进这个基地时触发一次存取。
     *
     * <p>与「绑定基地 + 30 秒冷却」共用同一份冷却（{@link #state}）；存取结束后的收尾
     * 由 {@code ResidentBaseAccessGoal#stop} 通知日程。</p>
     */
    private static void freeOutingTick(ServerLevel level, ResidentEntity resident, State state) {
        if (!resident.schedule().isFree()) {
            return;
        }
        WorkZone outing = resident.schedule().outingTarget();
        if (outing == null || !outing.isBase() || !outing.inWorkRangeBody(resident)) {
            return;
        }
        if (!ResidentJobs.IDLE.equals(resident.jobKey()) || resident.isSleeping()
                || !resident.canLookAround() || resident.isInCombat()) {
            return;
        }
        if (inCooldown(resident, level)) {
            return;
        }
        ResidentBaseAccessGoal goal = ResidentBaseAccessGoal.find(resident);
        if (goal == null || goal.isRequestedOrRunning()) {
            return;
        }
        if (goal.request(outing, false, true)) {
            state.lastAccessTick = level.getGameTime();
        }
    }

    /**
     * 阶段 4 工具检查链（0.3.4alpha9）：每个工作阶段开始 / 新绑工作时查一次身上缺不缺工具和材料。
     *
     * <p>缺 → 找离工作区最近的基地请求一次普通存取（先存再取，取阶段会拿 / 做工具与材料）；
     * 不缺 / 没有基地 → 不打扰，照旧直接上班（没工具时到工作区侦测喊话）。</p>
     */
    private static void toolCheckTick(ServerLevel level, ResidentEntity resident, State state) {
        WorkZone work = activeWorkZone(level, resident);
        String workKey = work == null ? "" : work.key();
        if (!state.toolInitialized || !workKey.equals(state.toolZoneKey)) {
            state.toolInitialized = true;
            state.toolZoneKey = workKey;
            state.toolChecked = false;
            state.toolAttemptActive = false;
        }
        // 新绑工作（ZoneEmployeesPayload 置的标志）：本轮重新查一次
        if (resident.toolCheckRequested()) {
            resident.clearToolCheckRequest();
            state.toolChecked = false;
            state.toolAttemptActive = false;
        }
        // 进入工作阶段（起床 / 新工作轮次）：重新查一次
        String phase = resident.schedule().phase().name();
        if (!phase.equals(state.lastPhase)) {
            if ("WORK".equals(phase)) {
                state.toolChecked = false;
                state.toolAttemptActive = false;
            }
            state.lastPhase = phase;
        }
        if (work == null || state.toolChecked) {
            return;
        }
        // 0.3.4alpha14：这次检查自己排的存取还在跑 / 排着 → 等它结束，别再每 10 tick 重新排一次
        // （以前这里会在存取期间把 toolChecked 置回 false，存取一失败就立刻再排 → 合成失败聊天每秒 1 条刷屏）
        if (state.toolAttemptActive) {
            return;
        }
        if (!ResidentJobs.IDLE.equals(resident.jobKey())
                || !resident.schedule().isWorkPhase()
                || resident.isSleeping()
                || !resident.canLookAround()
                || resident.isInCombat()) {
            return;
        }
        // 本轮只试一次：无论成不成都不反复往基地跑
        if (WorkNeeds.satisfied(resident, work)) {
            state.toolChecked = true;
            return;
        }
        WorkZone base = nearestBase(level, work);
        if (base == null) {
            state.toolChecked = true;
            return;
        }
        ResidentBaseAccessGoal goal = ResidentBaseAccessGoal.find(resident);
        if (goal == null) {
            return;
        }
        if (goal.isRequestedOrRunning()) {
            // 已有别的存取在跑 / 排着 → 等它结束再判断（这次检查不算完成）
            return;
        }
        if (goal.request(base, false)) {
            state.lastAccessTick = level.getGameTime();
            state.toolAttemptActive = true;
        }
    }

    /** 居民当前真正需要工具 / 材料的工作区（道路 / 禁行 / 基地本身不算）。 */
    @javax.annotation.Nullable
    private static WorkZone activeWorkZone(ServerLevel level, ResidentEntity resident) {
        WorkZone zone = WorkZoneData.get(level).findByEmployee(resident.getUUID().toString());
        if (zone == null || zone.isBase() || !ZoneType.of(zone.type()).workplace()) {
            return null;
        }
        if (zone.isProject() && (!zone.projectRunning()
                || (zone.isFill() && zone.projectBlock().isEmpty()))) {
            return null;
        }
        return zone;
    }

    /** 离这个工作区最近的基地（没有 → null）。挖掘工完工后追加存取也用这个。 */
    @javax.annotation.Nullable
    public static WorkZone nearestBase(ServerLevel level, WorkZone work) {
        net.minecraft.world.phys.Vec3 center = work.box().getCenter();
        WorkZone best = null;
        double bestDistance = Double.MAX_VALUE;
        for (WorkZone zone : WorkZoneData.get(level).zones()) {
            if (!zone.isBase()) {
                continue;
            }
            double distance = zone.box().distanceToSqr(center);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = zone;
            }
        }
        return best;
    }

    /** 一次存取日程结束 / 被打断：从这里开始重新算 30 秒冷却。 */
    public static void markFinished(ResidentEntity resident, ServerLevel level) {
        State state = STATES.computeIfAbsent(resident, key -> new State());
        if (state.toolAttemptActive) {
            // 0.3.4alpha14：工具检查排的那次存取结束了（不管拿到没有）→ 本轮检查到此为止，别立刻再排
            state.toolAttemptActive = false;
            state.toolChecked = true;
        }
        state.lastAccessTick = level.getGameTime();
    }

    /** 这个居民是不是还在 30 秒存取冷却里（自由时间外出选区 / 触发共用）。 */
    public static boolean inCooldown(ResidentEntity resident, ServerLevel level) {
        State state = STATES.get(resident);
        return state != null && state.lastAccessTick != Long.MIN_VALUE
            && level.getGameTime() - state.lastAccessTick < COOLDOWN_TICKS;
    }

    @javax.annotation.Nullable
    private static WorkZone assignedBase(ServerLevel level, ResidentEntity resident) {
        WorkZone zone = WorkZoneData.get(level).findByEmployee(resident.getUUID().toString());
        return zone != null && zone.isBase() ? zone : null;
    }

    private BaseAccessTracker() {
    }
}
