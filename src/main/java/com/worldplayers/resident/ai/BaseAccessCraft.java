package com.worldplayers.resident.ai;

import com.worldplayers.domain.service.BaseService;
import com.worldplayers.resident.ResidentCrafting;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.base.BaseCraftPlan;
import com.worldplayers.resident.craft.CraftStation;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

/**
 * 基地存取里的「先搬材料，再在工作台合成」运行时（基地阶段 3，2026-12-15）。
 *
 * <p>由 {@code ResidentBaseAccessGoal} 驱动；本类只做合成那一段，避免主 goal 超过维护规则的行数上限。</p>
 */
final class BaseAccessCraft {
    /** 每步合成 1 秒（和阶段 0 同口径）。 */
    private static final int STEP_TICKS = 20;

    private final ResidentBaseAccessGoal goal;
    private final ResidentEntity resident;

    private boolean active;
    private List<ResidentCrafting.Step> steps = List.of();
    private List<BaseCraftPlan.Need> withdrawals = List.of();
    private int stepIndex;
    private int stepTicks = -1;
    private boolean withdrawing;
    private boolean stationRequired;
    @Nullable
    private BlockPos station;

    BaseAccessCraft(ResidentBaseAccessGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
    }

    boolean active() {
        return this.active;
    }

    void reset() {
        this.active = false;
        this.steps = List.of();
        this.withdrawals = List.of();
        this.withdrawing = false;
        this.stepIndex = 0;
        this.stepTicks = -1;
        this.stationRequired = false;
        this.station = null;
    }

    /**
     * 开始一段合成：先确认工作台，再进入「搬材料 → 走过去 → 每步 1 秒」。
     *
     * @return true = 已接管；false = 没有工作台 / 不能开始（调用方跳过这个目标）
     */
    boolean start(ServerLevel level, BaseCraftPlan plan, Item target) {
        // 合成本身不碰容器（搬材料会重新开箱）；先把上一段开着的箱子合上
        this.goal.ops.closeOpen(level);
        this.steps = plan.steps();
        this.withdrawals = new ArrayList<>(plan.withdrawals());
        this.stepIndex = 0;
        this.stepTicks = -1;
        this.withdrawing = !this.withdrawals.isEmpty();
        this.stationRequired = ResidentCrafting.needsWorkbench(this.steps);
        this.station = null;
        if (this.stationRequired) {
            this.station = this.findStation(level);
            if (this.station == null) {
                this.goal.reportNoWorkbench(level, target);
                this.reset();
                return false;
            }
        }
        this.active = true;
        this.goal.ops.resetWalk();
        return true;
    }

    void tick(ServerLevel level) {
        if (!this.active) {
            return;
        }
        if (this.withdrawing) {
            this.tickWithdraw(level);
            return;
        }
        if (this.stationRequired) {
            BaseAccessOps.MoveResult move = this.goal.ops.approach(
                level, this.station, CraftStation.REACH_BLOCKS, true);
            if (move == BaseAccessOps.MoveResult.MOVING) {
                return;
            }
            if (move == BaseAccessOps.MoveResult.UNREACHABLE) {
                this.abort();
                return;
            }
        }
        this.resident.getNavigation().stop();
        this.resident.setActivity(ResidentJobs.CRAFTING);
        if (this.stepTicks < 0) {
            // 0.3.4alpha9：存取里的合成每步也吃工作速度倍率（基准 20 tick，最低 1 tick）
            this.stepTicks = com.worldplayers.config.WPServerConfig.scaleTicks(STEP_TICKS);
        }
        if (--this.stepTicks > 0) {
            return;
        }
        this.stepTicks = -1;
        if (this.stepIndex >= this.steps.size()) {
            this.finish();
            return;
        }
        ResidentCrafting.Step step = this.steps.get(this.stepIndex);
        if (!this.goal.ops.ensureBagSpace(level, step.result())) {
            this.abort();
            return;
        }
        if (!ResidentCrafting.executeToInventory(this.resident, step)) {
            this.abort();
            return;
        }
        this.stepIndex++;
        this.resident.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        if (this.stepIndex >= this.steps.size()) {
            this.finish();
        }
    }

    // ------------------------------------------------------------------

    private void tickWithdraw(ServerLevel level) {
        this.resident.setActivity(ResidentJobs.SUPPLY);
        for (int i = 0; i < this.withdrawals.size(); i++) {
            BaseCraftPlan.Need need = this.withdrawals.get(i);
            if (need.count() <= 0) {
                continue;
            }
            if (!this.goal.ops.ensureBagSpace(level, need.stack().copyWithCount(need.count()))) {
                this.abort();
                return;
            }
            java.util.function.Predicate<ItemStack> match =
                stack -> ItemStack.isSameItemSameComponents(stack, need.stack());
            BlockPos pos = this.goal.ops.findContainer(level, match);
            if (pos == null) {
                this.abort();
                return;
            }
            BaseAccessOps.MoveResult move =
                this.goal.ops.approach(level, pos, BaseAccessOps.CONTAINER_REACH, true);
            if (move == BaseAccessOps.MoveResult.MOVING) {
                return;
            }
            if (move == BaseAccessOps.MoveResult.UNREACHABLE) {
                this.goal.blocked.add(pos);
                this.goal.ops.resetWalk();
                return;
            }
            Container container = BaseService.containerAt(level, pos);
            if (container == null) {
                this.goal.blocked.add(pos);
                this.goal.ops.resetWalk();
                return;
            }
            ItemStack taken = BaseService.take(container, match, need.count());
            if (taken.isEmpty()) {
                this.goal.blocked.add(pos);
                this.goal.ops.resetWalk();
                return;
            }
            ItemStack rest = this.resident.inventory().addItem(taken);
            if (!rest.isEmpty()) {
                this.resident.spawnAtLocation(rest);
            }
            this.withdrawals.set(i, new BaseCraftPlan.Need(need.stack(), need.count() - taken.getCount()));
            this.goal.ops.openContainer(level, pos);
            this.goal.ops.resetWalk();
            return;
        }
        this.withdrawing = false;
        this.goal.ops.resetWalk();
    }

    @Nullable
    private BlockPos findStation(ServerLevel level) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : this.goal.stations) {
            if (this.goal.blocked.contains(pos)) {
                continue;
            }
            if (!level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) {
                continue;
            }
            if (CraftStation.standSpot(level, this.resident, pos) == null) {
                continue;
            }
            double distance = this.resident.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D,
                pos.getZ() + 0.5D);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos;
            }
        }
        return best;
    }

    private void finish() {
        this.resident.inventory().equipBestGear();
        this.active = false;
        this.steps = List.of();
        this.withdrawals = List.of();
        this.withdrawing = false;
        this.stationRequired = false;
        this.station = null;
        this.stepIndex = 0;
        this.stepTicks = -1;
        this.goal.ops.resetWalk();
    }

    private void abort() {
        this.active = false;
        this.steps = List.of();
        this.withdrawals = List.of();
        this.withdrawing = false;
        this.stationRequired = false;
        this.station = null;
        this.stepIndex = 0;
        this.stepTicks = -1;
        this.goal.abortStep = true;
        this.goal.ops.resetWalk();
    }
}
