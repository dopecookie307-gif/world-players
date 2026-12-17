package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import java.util.EnumSet;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * 自由时间「随机外出 · 基地目标」的走路 goal（0.3.4alpha9 自由时间日程重构）。
 *
 * <p>新日程里自订 / 娱乐区由 {@link ResidentEntertainmentGoal} 负责；基地目标没有「逗留」事件，
 * 只要把居民带到基地里，进门后由 {@code BaseAccessTracker} 触发一次存取（{@code freeOuting} 模式），
 * 存取结束由调度清掉外出计划。本 goal 只管「走到基地」与「闲逛（基地名）」显示。</p>
 *
 * <p>被更高优先级 goal（存取 / 战斗 / 跟随）打断时：如果存取已经排队或正在跑 → 保留外出计划；
 * 否则按「其他区域被打断」处理，回游荡 30 秒后再选。</p>
 */
public class ResidentOutingGoal extends Goal {
    private final ResidentEntity resident;
    @Nullable
    private WorkZone zone;
    @Nullable
    private BlockPos arrival;
    private boolean arrived;

    public ResidentOutingGoal(ResidentEntity resident) {
        this.resident = resident;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        if (!ResidentJobs.IDLE.equals(this.resident.jobKey())
                || this.resident.isInCombat()
                || !this.resident.canLookAround()
                || this.resident.commuteTarget() != null
                || !this.resident.schedule().isFree()) {
            return false;
        }
        if (this.resident.stamina() <= ResidentEntity.EXHAUSTED_STAMINA_THRESHOLD
                && this.resident.bedPos() != null && !this.resident.bedReturnGivenUp()) {
            return false;
        }
        WorkZone outing = this.resident.schedule().outingTarget();
        if (outing == null || !outing.isBase()) {
            return false;
        }
        if (WorkZoneData.get(level).findByKey(outing.key()) == null) {
            this.resident.schedule().failEntertainmentPlan();
            return false;
        }
        BlockPos target = ResidentWorkGoal.zoneArrivalTarget(level, outing);
        if (target == null) {
            this.resident.schedule().failEntertainmentPlan();
            return false;
        }
        this.zone = outing;
        this.arrival = target;
        this.arrived = false;
        return true;
    }

    @Override
    public void start() {
        this.arrived = false;
        if (this.zone != null) {
            // 通勤显示「闲逛（目的地名）」（0.3.4alpha9 主人确认版）
            this.resident.setWorkActivity(ResidentJobs.STROLLING, this.zone.name());
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        if (!ResidentJobs.IDLE.equals(this.resident.jobKey())
                || this.resident.isInCombat()
                || !this.resident.canLookAround()
                || this.resident.commuteTarget() != null
                || !this.resident.schedule().isFree()) {
            return false;
        }
        if (this.zone == null || this.arrival == null) {
            return false;
        }
        if (WorkZoneData.get(level).findByKey(this.zone.key()) == null) {
            return false;
        }
        return true;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return false;
    }

    @Override
    public void tick() {
        WorkZone zone = this.zone;
        if (zone == null || !(this.resident.level() instanceof ServerLevel level)) {
            return;
        }
        if (zone.inWorkRangeBody(this.resident)) {
            if (!this.arrived) {
                this.arrived = true;
                // 到达基地：状态先回「闲逛（基地名）」，进门后由存取 goal 切成 STOCK / SUPPLY
                this.resident.setWorkActivity(ResidentJobs.STROLLING, zone.name());
                this.resident.getNavigation().stop();
            }
            return;
        }
        this.arrived = false;
        this.resident.setWorkActivity(ResidentJobs.STROLLING, zone.name());
        BlockPos target = this.arrival;
        if (target == null) {
            return;
        }
        if (this.resident.getNavigation().isDone()) {
            this.resident.getNavigation().moveTo(target.getX() + 0.5D, target.getY(),
                target.getZ() + 0.5D, 1.0D);
        }
    }

    @Override
    public void stop() {
        this.resident.getNavigation().stop();
        if (this.zone != null) {
            // 被存取 goal 接走时不算打断：存取结束会由日程清掉这次外出
            ResidentBaseAccessGoal access = ResidentBaseAccessGoal.find(this.resident);
            if (access == null || !access.isRequestedOrRunning()) {
                this.resident.schedule().onOutingInterrupted();
            }
        }
        this.zone = null;
        this.arrival = null;
        this.arrived = false;
    }

    @Override
    public boolean isInterruptable() {
        return true;
    }
}
