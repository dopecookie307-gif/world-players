package com.worldplayers.domain.service;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import java.util.Objects;
import javax.annotation.Nullable;

/**
 * 居民「手册模式」的唯一切换入口（E2 服务壳，2026-12-11）。
 *
 * <p><b>这是手册可见模式（跟随 / 站立 / 自由活动）的唯一入口。</b>
 * 手册左键、互动菜单按钮、命令、以后的快捷键都必须走这里，不许各自调
 * {@link ResidentEntity#setJobKey(String)}。</p>
 *
 * <p>「工作 / 自由 / 休息」不是手册模式，而是 {@code ResidentSchedule} 的阶段：
 * 0.4 起由 {@link ScheduleService#forcePhase} 负责。调用方先
 * {@code setMode(resident, Mode.IDLE)} 再强制阶段，模式与日程不会互相覆盖。</p>
 *
 * <p>E2 阶段只做纯委托：行为与直接调用 {@code setJobKey} 完全一致（零行为变化）。</p>
 */
public final class ResidentModeService {
    /** 手册可见的三种模式。存档里仍然只存 {@code jobKey} 字符串（id 不变）。 */
    public enum Mode {
        /** 跟随玩家。 */
        FOLLOW(ResidentJobs.FOLLOW),
        /** 站在原地点（站岗）。 */
        STAND(ResidentJobs.STAND),
        /** 自由活动（游荡 / 工作 / 娱乐都由日程决定）。 */
        IDLE(ResidentJobs.IDLE);

        private final String jobKey;

        Mode(String jobKey) {
            this.jobKey = jobKey;
        }

        /** 写进 {@code DATA_JOB} / 存档的值（老存档兼容，别改）。 */
        public String jobKey() {
            return this.jobKey;
        }

        /** 从存档值反查模式；未知值返回 {@code null}（由调用方决定回退）。 */
        @Nullable
        public static Mode byJobKey(@Nullable String jobKey) {
            if (jobKey == null) {
                return null;
            }
            for (Mode mode : values()) {
                if (mode.jobKey.equals(jobKey)) {
                    return mode;
                }
            }
            return null;
        }
    }

    /** 当前模式（未知 / 临时状态一律按「自由活动」处理）。 */
    public static Mode modeOf(ResidentEntity resident) {
        Objects.requireNonNull(resident, "resident");
        Mode mode = Mode.byJobKey(resident.jobKey());
        return mode == null ? Mode.IDLE : mode;
    }

    /** 切到指定模式（唯一入口）。重复设置同一模式是安全的。 */
    public static void setMode(ResidentEntity resident, Mode mode) {
        Objects.requireNonNull(resident, "resident");
        Objects.requireNonNull(mode, "mode");
        resident.setJobKey(mode.jobKey());
    }

    /**
     * 手册左键的循环：跟随 → 站立 → 闲逛 → 跟随。
     *
     * <p>与服务端 {@code ResidentEntity#hurt} 里的手册判定保持同一顺序；
     * 0.4 起手册左键应改调这里。</p>
     */
    public static Mode cycle(ResidentEntity resident) {
        Mode next = switch (modeOf(resident)) {
            case FOLLOW -> Mode.STAND;
            case STAND -> Mode.IDLE;
            case IDLE -> Mode.FOLLOW;
        };
        setMode(resident, next);
        return next;
    }

    /** 这个模式会不会冻结日程计时（跟随 / 站立冻结，自由活动不冻结）。 */
    public static boolean freezesSchedule(Mode mode) {
        return mode != Mode.IDLE;
    }

    /** 当前是否被跟随 / 站立冻结（{@code ResidentSchedule} 的同一口径）。 */
    public static boolean freezesSchedule(ResidentEntity resident) {
        return freezesSchedule(modeOf(resident));
    }

    /** 居民现在是不是在这个模式里。 */
    public static boolean is(ResidentEntity resident, Mode mode) {
        return modeOf(resident) == mode;
    }

    private ResidentModeService() {
    }
}
