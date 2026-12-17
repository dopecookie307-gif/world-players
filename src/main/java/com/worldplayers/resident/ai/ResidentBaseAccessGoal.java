package com.worldplayers.resident.ai;

import com.worldplayers.domain.service.BaseAccessTracker;
import com.worldplayers.domain.service.BaseService;
import com.worldplayers.resident.ResidentChat;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.base.BaseItemRules;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 基地存取行为（基地阶段 3，2026-12-15）。
 *
 * <p>一次「存取日程」= **先存再取**：</p>
 * <ol>
 *   <li>存：按 {@link BaseItemRules#keepCounts} 把「该留的」留下，其余走到 4.5 格内放进容器
 *       （挥手 + 箱子开盖 + 音效）；</li>
 *   <li>取：盾牌 → 盔甲 → 弓弩 → 箭 → 食物 → 剑 → 水桶，先看背包、再看基地容器、最后合成
 *       （合成时先把容器材料搬进背包，再走到工作台每步 1 秒）。</li>
 * </ol>
 *
 * <p>触发：{@code BaseAccessTracker} 只认**真正进区事件**（离开再进），30 秒冷却；
 * 跟随 / 站立 / 睡觉 / 战斗不触发。调试命令可以直接 {@link #request} 强行送入一次。</p>
 *
 * <p>实现拆在 {@link BaseAccessOps}（走路 / 容器 / 背包）、{@link BaseAccessTake}（取阶段）和
 * {@link BaseAccessCraft}（合成运行时）里，本类只做生命周期、存阶段与分派。</p>
 */
public class ResidentBaseAccessGoal extends Goal {
    private record StockTarget(int slot, BlockPos container) {
    }

    enum Phase {
        TRAVEL, STOCK, TAKE
    }

    final ResidentEntity resident;
    final Set<BlockPos> blocked = new HashSet<>();
    final List<BlockPos> stations = new ArrayList<>();
    final List<BlockPos> containers = new ArrayList<>();
    final List<BlockPos> cauldrons = new ArrayList<>();
    final BaseAccessOps ops;
    final BaseAccessTake take;
    final BaseAccessCraft craft;
    /** 进区通勤：原版寻路走不到时借路网绕过去（与上班 / 娱乐通勤同一套）。 */
    private final PathShortcut travelShortcut;
    /** 进区通勤的超时（45 秒，与 ResidentCommuteGoal 一致）。 */
    private static final int TRAVEL_TIMEOUT_TICKS = 20 * 45;
    boolean abortStep;
    @Nullable
    WorkZone assignedWorkZone;

    private WorkZone zone;
    private boolean forced;
    /** 自由时间外出选中基地触发的存取（2026-12-15 新日程）：允许 FREE 阶段、结束由日程收尾。 */
    private boolean freeOuting;
    private boolean requested;
    @Nullable
    private WorkZone requestedZone;
    private boolean requestedForced;
    private boolean requestedFree;
    private boolean active;
    private int[] keepCounts = new int[0];
    private Phase phase = Phase.TRAVEL;

    public ResidentBaseAccessGoal(ResidentEntity resident) {
        this.resident = resident;
        this.ops = new BaseAccessOps(this);
        this.take = new BaseAccessTake(this);
        this.craft = new BaseAccessCraft(this);
        // 0.3.4alpha12：存取期间（含进区通勤）不允许任何传送 —— 路网借路也不走 TELEPORT 节点
        this.travelShortcut = new PathShortcut(resident, false);
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    /** 是否正在跑一次存取日程（含通勤 / 存 / 取 / 合成）。 */
    public boolean isRunning() {
        return this.active;
    }

    /** 有没有排队的 / 正在跑的存取（自由时间外出超时兜底用）。 */
    public boolean isRequestedOrRunning() {
        return this.requested || this.active;
    }

    /** 当前基地名（聊天用；还没启动时为空串）。 */
    String baseName() {
        return this.zone == null ? "" : this.zone.name();
    }

    /**
     * 玩家打开互动界面等「打断 AI」的场合：先把正开着的容器合上（基地阶段 3 实测反馈 1.1）。
     * 音效 / 开盖动画在这里关；AI 恢复后会按原存取流程继续。
     */
    public static void closeOpenContainer(ResidentEntity resident) {
        if (!(resident.level() instanceof ServerLevel level)) {
            return;
        }
        ResidentBaseAccessGoal goal = find(resident);
        if (goal != null) {
            goal.ops.closeOpen(level);
        }
    }

    @Nullable
    public static ResidentBaseAccessGoal find(ResidentEntity resident) {
        for (WrappedGoal wrapped : resident.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof ResidentBaseAccessGoal goal) {
                return goal;
            }
        }
        return null;
    }

    /**
     * 请求一次存取日程。
     *
     * @param forced true = 调试命令强行送入（不看日程 / 绑定，走正常通勤寻路进区，不传送）
     * @return false = 已经在跑 / 已经有排队的请求
     */
    public boolean request(WorkZone base, boolean forced) {
        return this.request(base, forced, false);
    }

    /**
     * 请求一次存取日程（`freeTime = true`：自由时间外出选中基地触发，允许在 FREE 阶段跑）。
     *
     * @param forced   true = 无视日程 / 绑定（调试命令 / 挖掘工完工）
     * @param freeTime true = 自由时间外出（FREE 阶段；结束由日程清外出计划）
     */
    public boolean request(WorkZone base, boolean forced, boolean freeTime) {
        if (this.requested || this.active || base == null || !base.isBase()) {
            return false;
        }
        this.requested = true;
        this.requestedZone = base;
        this.requestedForced = forced;
        this.requestedFree = freeTime;
        return true;
    }

    /** 日程要求立刻收掉这一趟（自由时间结束 / 换阶段）：下一 tick GoalSelector 会调 stop 关箱。 */
    public void cancel() {
        if (this.resident.level() instanceof ServerLevel level) {
            this.ops.closeOpen(level);
        }
        this.active = false;
        this.requested = false;
        this.requestedZone = null;
        this.requestedForced = false;
        this.requestedFree = false;
    }

    @Override
    public boolean canUse() {
        return this.requested && this.resident.isAlive() && !this.resident.isDeadOrDying()
            && !this.resident.isRemoved() && this.resident.level() instanceof ServerLevel;
    }

    @Override
    public boolean canContinueToUse() {
        if (!this.active || this.resident.isDeadOrDying() || this.resident.isRemoved()) {
            return false;
        }
        if (!(this.resident.level() instanceof ServerLevel)) {
            return false;
        }
        if (!this.forced) {
            if (!ResidentJobs.IDLE.equals(this.resident.jobKey())) {
                return false;
            }
            if (this.freeOuting) {
                // 自由时间外出：阶段必须是 FREE，且日程还认这个基地为目标
                WorkZone outing = this.resident.schedule().outingTarget();
                if (!this.resident.schedule().isFree() || outing == null || this.zone == null
                        || !outing.key().equals(this.zone.key())) {
                    return false;
                }
            } else if (!this.resident.schedule().isWorkPhase()) {
                return false;
            }
        }
        // 跟随 / 站立是玩家指挥（含调试命令强行送入的存取），战斗增援也要立刻让位并关箱
        if (ResidentJobs.FOLLOW.equals(this.resident.jobKey())
                || ResidentJobs.STAND.equals(this.resident.jobKey())
                || this.resident.isInCombat()) {
            return false;
        }
        return !this.resident.isSleeping();
    }

    @Override
    public void start() {
        this.active = true;
        this.requested = false;
        this.zone = this.requestedZone;
        this.forced = this.requestedForced;
        this.freeOuting = this.requestedFree;
        this.requestedZone = null;
        this.requestedForced = false;
        this.requestedFree = false;
        if (this.zone == null || !this.zone.isBase()
                || !(this.resident.level() instanceof ServerLevel level)) {
            this.active = false;
            return;
        }
        this.assignedWorkZone = WorkZoneData.get(level).findByEmployee(this.resident.getUUID().toString());
        this.containers.clear();
        this.containers.addAll(BaseService.containerPositions(level, this.zone));
        this.stations.clear();
        this.stations.addAll(BaseService.craftingStationPositions(level, this.zone));
        this.cauldrons.clear();
        this.cauldrons.addAll(BaseService.waterCauldronPositions(level, this.zone));
        this.keepCounts = BaseItemRules.keepCounts(this.resident, this.assignedWorkZone);
        this.blocked.clear();
        this.phase = this.zone.inWorkRangeBody(this.resident) ? Phase.STOCK : Phase.TRAVEL;
        this.abortStep = false;
        this.take.reset();
        this.craft.reset();
        this.travelShortcut.reset();
        this.ops.resetWalk();
        this.ops.resetHand();
        this.resident.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (!this.active || this.zone == null
                || !(this.resident.level() instanceof ServerLevel level)) {
            return;
        }
        // 每次取放后的操作间隔（箱子保持开着，不关盖）
        if (this.ops.tickHand()) {
            return;
        }
        switch (this.phase) {
            case TRAVEL -> this.tickTravel(level);
            case STOCK -> this.tickStock(level);
            case TAKE -> this.tickTake(level);
        }
    }

    @Override
    public void stop() {
        ServerLevel level = this.resident.level() instanceof ServerLevel serverLevel ? serverLevel : null;
        if (level != null) {
            this.ops.closeOpen(level);
        }
        this.craft.reset();
        boolean wasFreeOuting = this.freeOuting;
        this.active = false;
        this.requested = false;
        this.freeOuting = false;
        this.zone = null;
        this.travelShortcut.reset();
        this.ops.resetWalk();
        this.ops.resetHand();
        this.resident.applyMovementSpeed(ResidentEntity.BASE_MOVEMENT_SPEED);
        this.resident.getNavigation().stop();
        if (level != null) {
            BaseAccessTracker.markFinished(this.resident, level);
        }
        String activity = this.resident.activityKey();
        if (ResidentJobs.SUPPLY.equals(activity) || ResidentJobs.STOCK.equals(activity)
                || ResidentJobs.HANDLING_BAG.equals(activity) || ResidentJobs.CRAFTING.equals(activity)
                || (this.forced && ResidentJobs.COMMUTE.equals(activity))) {
            this.resident.setWorkActivity(null, "");
        }
        // 自由时间外出：这一趟存取算这一次外出事件结束 → 回游荡重新计时（0.3.4alpha9）
        if (wasFreeOuting) {
            this.resident.schedule().onOutingFinishedFromGoal();
        }
    }

    // ------------------------------------------------------------------
    // 去基地 / 存
    // ------------------------------------------------------------------

    private void tickTravel(ServerLevel level) {
        if (this.zone.inWorkRangeBody(this.resident)) {
            this.arriveAtBase();
            return;
        }
        // 前往基地区域时通勤状态下方显示目的地基地名（0.3.4alpha11；员工上班 / 自由时间 / 调试命令 /
        // 基地补给 都走这里）
        this.resident.setWorkActivity(ResidentJobs.COMMUTE, this.zone.name());
        this.resident.applyTravelSpeed();
        BlockPos arrival = ResidentWorkGoal.zoneArrivalTarget(level, this.zone);
        // 原版寻路走不到时借路网绕过去（与上班 / 娱乐通勤一致；不传送）
        if (this.travelShortcut.tick(arrival, 1.0D)) {
            return;
        }
        BaseAccessOps.MoveResult move = this.ops.approach(level, arrival, 3.0D, false,
            TRAVEL_TIMEOUT_TICKS);
        if (move == BaseAccessOps.MoveResult.ARRIVED || this.zone.inWorkRangeBody(this.resident)) {
            this.arriveAtBase();
            return;
        }
        if (move == BaseAccessOps.MoveResult.UNREACHABLE) {
            // 走不到 / 超时：明确告诉玩家，不偷偷传送
            ResidentChat.say(level, this.resident, Component.translatable(
                "chat.worldplayers.base.unreachable", this.zone.name()));
            this.active = false;
        }
    }

    private void arriveAtBase() {
        this.phase = Phase.STOCK;
        this.travelShortcut.reset();
        this.ops.resetWalk();
        this.resident.applyMovementSpeed(ResidentEntity.BASE_MOVEMENT_SPEED);
    }

    private void tickStock(ServerLevel level) {
        this.resident.setActivity(ResidentJobs.STOCK);
        ResidentInventory inventory = this.resident.inventory();
        StockTarget target = null;
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            int keep = slot < this.keepCounts.length ? this.keepCounts[slot] : 0;
            if (stack.getCount() <= keep) {
                continue;
            }
            BlockPos container = this.ops.findContainerAccepting(level, stack);
            if (container != null) {
                target = new StockTarget(slot, container);
                break;
            }
        }
        if (target == null) {
            ItemStack offhand = inventory.getItem(ResidentInventory.OFFHAND);
            if (!offhand.isEmpty()) {
                int keep = ResidentInventory.OFFHAND < this.keepCounts.length
                    ? this.keepCounts[ResidentInventory.OFFHAND] : 0;
                if (offhand.getCount() > keep) {
                    BlockPos container = this.ops.findContainerAccepting(level, offhand);
                    if (container != null) {
                        target = new StockTarget(ResidentInventory.OFFHAND, container);
                    }
                }
            }
        }
        if (target == null) {
            // 存阶段结束：把开着的箱子合上，进入取阶段
            this.ops.closeOpen(level);
            this.phase = Phase.TAKE;
            this.ops.resetWalk();
            return;
        }
        BaseAccessOps.MoveResult move = this.ops.approach(level, target.container(),
            BaseAccessOps.CONTAINER_REACH, true);
        if (move == BaseAccessOps.MoveResult.MOVING) {
            return;
        }
        if (move == BaseAccessOps.MoveResult.UNREACHABLE) {
            this.blocked.add(target.container());
            this.ops.resetWalk();
            return;
        }
        Container container = BaseService.containerAt(level, target.container());
        if (container == null) {
            this.blocked.add(target.container());
            this.ops.resetWalk();
            return;
        }
        ItemStack stack = inventory.getItem(target.slot());
        if (stack.isEmpty()) {
            this.ops.resetWalk();
            return;
        }
        int keep = target.slot() < this.keepCounts.length ? this.keepCounts[target.slot()] : 0;
        int excess = stack.getCount() - keep;
        if (excess <= 0) {
            this.ops.resetWalk();
            return;
        }
        ItemStack rest = BaseService.put(container, stack.copyWithCount(excess));
        int moved = excess - rest.getCount();
        if (moved > 0) {
            stack.shrink(moved);
            if (stack.isEmpty()) {
                inventory.setItem(target.slot(), ItemStack.EMPTY);
            } else {
                inventory.setChanged();
            }
            this.ops.openContainer(level, target.container());
        }
        this.ops.resetWalk();
    }

    // ------------------------------------------------------------------
    // 取
    // ------------------------------------------------------------------

    private void tickTake(ServerLevel level) {
        if (this.craft.active()) {
            this.craft.tick(level);
            if (this.abortStep) {
                this.abortStep = false;
                if (this.take.abortCurrentStep()) {
                    this.active = false;
                }
            }
            return;
        }
        if (this.take.tick(level)) {
            this.active = false;
        }
    }

    /** 没工作台：走合成失败聊天池（C 池，可和禁用 / 缺料同时触发，同一物品只说一次）。 */
    void reportNoWorkbench(ServerLevel level, Item target) {
        com.worldplayers.resident.CraftFailChat.say(level, this.resident,
            com.worldplayers.resident.CraftFailChat.Kind.NO_WORKBENCH, target,
            com.worldplayers.resident.CraftFailChat.itemName(target), this.baseName());
    }
}
