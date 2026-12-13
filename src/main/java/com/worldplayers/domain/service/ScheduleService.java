package com.worldplayers.domain.service;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.schedule.ResidentSchedule;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.server.level.ServerLevel;

/**
 * 日程计时与阶段的唯一读取 / 切换入口（E2 服务壳，2026-12-11）。
 *
 * <p><b>这是「读配置、算剩余时间、强制切阶段、重置计时、mm:ss 换算」的唯一入口。</b>
 * 0.4 的互动菜单、手册工作按钮、配置界面都只调这里，不许各自去读
 * {@code ResidentSchedule} 的字段或自己算倒计时。</p>
 *
 * <p>E2 阶段先做只读封装（阶段 / 剩余时间 / 换算）；{@code forcePhase} / {@code resetTimers}
 * 要等 {@code ResidentSchedule} 开放包内 setter 后接线，现在返回 {@code false}
 * 表示「本次没有改变状态」，调用方可以据此提示玩家。接线时只改本类内部，调用方零改动。</p>
 */
public final class ScheduleService {
    /** MC 一秒 = 20 tick。 */
    public static final int TICKS_PER_SECOND = 20;

    /** 当前日程阶段。 */
    public static ResidentSchedule.Phase phase(ResidentEntity resident) {
        return resident.schedule().phase();
    }

    /** 今天已经工作了多少 tick（工作阶段内计时）。 */
    public static int workedTicks(ResidentEntity resident) {
        return resident.schedule().workTicks();
    }

    /**
     * 当前阶段还剩多少 tick（倒计时口径）：
     * <ul>
     *   <li>WORK：10 分钟 − 已工作；</li>
     *   <li>FREE：这一轮自由时间剩余（有工作 10 分钟 / 无业 20 分钟）；</li>
     *   <li>SLEEP：0（睡眠没有倒计时，睡到体力满为止）。</li>
     * </ul>
     */
    public static int remainingTicks(ResidentEntity resident) {
        ResidentSchedule schedule = resident.schedule();
        return switch (schedule.phase()) {
            case WORK -> Math.max(0, ResidentSchedule.workDurationTicks() - schedule.workTicks());
            case FREE -> schedule.remainingFreeTicks();
            case SLEEP -> 0;
        };
    }

    /** 当前阶段的总时长（SLEEP 返回 0，表示没有固定时长）。 */
    public static int totalTicks(ResidentEntity resident) {
        return switch (resident.schedule().phase()) {
            case WORK -> ResidentSchedule.workDurationTicks();
            case FREE -> freeDurationTicks(resident);
            case SLEEP -> 0;
        };
    }

    /**
     * 自由时间的总时长：有工作 = 配置的自由时长，无业 = 工作 + 自由（两者之和）。
     */
    public static int freeDurationTicks(ResidentEntity resident) {
        return hasWork(resident)
            ? ResidentSchedule.freeWorkDurationTicks()
            : ResidentSchedule.freeIdleDurationTicks();
    }

    /**
     * 这个居民现在算不算「有工作」：绑定了工作区，且不是道路 / 禁行 / 娱乐。
     *
     * <p>与 {@code ResidentSchedule#refreshWork} 的判定完全一致；只读，不改任何状态。</p>
     */
    public static boolean hasWork(ResidentEntity resident) {
        if (!(resident.level() instanceof ServerLevel level)) {
            return false;
        }
        WorkZone zone = WorkZoneData.get(level).findByEmployee(resident.getUUID().toString());
        return zone != null && com.worldplayers.resident.ZoneType.of(zone.type()).workplace();
    }

    /** mm:ss 显示（倒计时向上取整，剩 1 tick 也显示 00:01）。负数按 00:00。 */
    public static String formatMmSs(int ticks) {
        if (ticks <= 0) {
            return "00:00";
        }
        int totalSeconds = (ticks + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND;
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    /** 当前阶段的 mm:ss（配置界面 / 互动菜单直接用）。 */
    public static String remainingMmSs(ResidentEntity resident) {
        return formatMmSs(remainingTicks(resident));
    }

    /** 工作阶段的总时长（读 {@code WPServerConfig}，调用方不变）。 */
    public static int configuredWorkTicks() {
        return ResidentSchedule.workDurationTicks();
    }

    /**
     * 这个居民绑定的工作区名字（没有 = 空字符串）。
     *
     * <p>互动 HUD 左上角显示「工作地点：xxx」用；道路 / 禁行 / 娱乐区不算工作地点。</p>
     */
    public static String workZoneName(ResidentEntity resident) {
        if (!(resident.level() instanceof ServerLevel level)) {
            return "";
        }
        WorkZone zone = WorkZoneData.get(level).findByEmployee(resident.getUUID().toString());
        return zone == null ? "" : zone.name();
    }

    /**
     * 强制定到某个阶段（0.4 的「去工作 / 去休息」按钮）。
     *
     * <p>调用方只认本方法；具体重置哪些计时在 {@code ResidentSchedule#forcePhase} 里。
     * 返回 {@code true} = 已切换。</p>
     */
    public static boolean forcePhase(ResidentEntity resident, ResidentSchedule.Phase phase) {
        Objects.requireNonNull(resident, "resident");
        Objects.requireNonNull(phase, "phase");
        resident.schedule().forcePhase(phase);
        return true;
    }

    /** 重置当前阶段的计时（0.4 的「重新计时」）。 */
    public static boolean resetTimers(ResidentEntity resident) {
        Objects.requireNonNull(resident, "resident");
        resident.schedule().resetTimers();
        return true;
    }

    private ScheduleService() {
    }
}
