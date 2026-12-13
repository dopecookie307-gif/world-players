package com.worldplayers.resident.ai;

import com.worldplayers.domain.service.PickupService;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import java.util.EnumSet;
import javax.annotation.Nullable;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;

/**
 * 拾取：没有任何优先级、没有冷却、没有动画。
 *
 * <p>0.4 F3（2026-12-11 晚主人定稿）：</p>
 * <ul>
 *   <li>主动走过去捡的**搜索半径 5 格、每 200 tick（10 秒）扫一次**；</li>
 *   <li>「能不能捡」的规则全部交给 {@link PickupService}：
 *       别人的工作区不碰、自己的区域只在工作时间捡、工作阶段只捡自己范围（树场外扩 3 格）；</li>
 *   <li>只有「自由活动」且没有战斗目标时才主动走；脚边拾取由
 *       {@code ResidentEntity#pickUpAtFeet} 照旧每 5 tick 处理（跟随 / 站立也捡）。</li>
 * </ul>
 *
 * <p>仍然保留「物品丢出 0.5 秒之后才能捡」的防抢规则。</p>
 */
public class ResidentPickupGoal extends Goal {
    /** 0.5 秒：物品丢出后要等一下才能被居民捡。 */
    public static final int PICKUP_DELAY_TICKS = ResidentEntity.PICKUP_DELAY_TICKS;

    /** 主动扫描间隔：10 秒 / 200 tick（19 号 F3，主人 2026-12-11 定不再调）。 */
    public static final int SCAN_INTERVAL_TICKS = 200;

    private final ResidentEntity resident;
    @Nullable
    private ItemEntity target;
    /** 上次扫描的 tick；初值给一个很远的负数，保证第一次能扫。 */
    private long lastScanTick = -10_000L;

    public ResidentPickupGoal(ResidentEntity resident) {
        this.resident = resident;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        // 只有自由活动且**没有战斗目标**时才「专门走过去」捡东西。
        // 战斗 / 赶路 / 站立时不动腿，但脚边的东西由 ResidentEntity#pickUpAtFeet 照捡不误。
        if (!ResidentJobs.IDLE.equals(this.resident.jobKey()) || this.resident.getTarget() != null) {
            return false;
        }
        if (this.resident.tickCount - this.lastScanTick < SCAN_INTERVAL_TICKS) {
            return false;
        }
        this.lastScanTick = this.resident.tickCount;
        this.target = PickupService.findTarget(this.resident);
        return this.target != null;
    }

    @Override
    public void start() {
        if (this.target != null) {
            this.resident.getNavigation().moveTo(this.target, 1.0D);
        }
    }

    @Override
    public void tick() {
        if (this.target == null || !this.target.isAlive()) {
            return;
        }
        if (!PickupService.inReach(this.resident, this.target)) {
            this.resident.getNavigation().moveTo(this.target, 1.0D);
            return;
        }
        this.resident.getNavigation().stop();
        this.resident.tryPickUp(this.target);
    }

    @Override
    public boolean canContinueToUse() {
        return PickupService.canContinue(this.resident, this.target);
    }

    @Override
    public void stop() {
        this.target = null;
        this.resident.getNavigation().stop();
    }
}
