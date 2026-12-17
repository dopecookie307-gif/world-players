package com.worldplayers.resident.ai;

import com.worldplayers.domain.service.BaseService;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.base.BaseItemRules;
import com.worldplayers.resident.craft.CraftStation;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 基地存取的「走路 / 找容器 / 开箱动画 / 背包空间」操作助手（基地阶段 3，2026-12-15）。
 *
 * <p>从 {@code ResidentBaseAccessGoal} 拆出，避免 AI goal 超过维护规则的行数上限；
 * 共享状态（容器表 / 拉黑集合 / 绑定工作区）仍由 goal 持有。</p>
 */
final class BaseAccessOps {
    /** 容器取放距离（= 玩家方块交互距离）。 */
    static final double CONTAINER_REACH = 4.5D;
    /** 走到一个目标的最长等待（10 秒）。 */
    private static final int WALK_TIMEOUT = 200;

    enum MoveResult {
        ARRIVED, MOVING, UNREACHABLE
    }

    enum TakeResult {
        NONE, WORKING, FAILED
    }

    private final ResidentBaseAccessGoal goal;
    private final ResidentEntity resident;

    @Nullable
    private BlockPos walkTarget;
    private int walkTicks;
    @Nullable
    private BlockPos walkStand;
    /** 这次走向目标是不是要求直线视野（换要求时要重新挑站位，0.3.4alpha12）。 */
    private boolean walkNeedLos;
    /** 当前开着的容器（同一容器连续取放保持开盖）。 */
    private final ContainerOpenState openState = new ContainerOpenState();

    BaseAccessOps(ResidentBaseAccessGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
    }

    boolean isOpen() {
        return this.openState.isOpen();
    }

    // ------------------------------------------------------------------
    // 容器取放
    // ------------------------------------------------------------------

    TakeResult tryTakeFromContainer(ServerLevel level, Predicate<ItemStack> filter,
                                    int maxCount, boolean equipAfter) {
        BlockPos pos = this.findContainer(level, filter);
        if (pos == null) {
            return TakeResult.NONE;
        }
        // 0.3.4alpha12：开容器必须有直线视野（不能隔墙伸进去）
        MoveResult move = this.approach(level, pos, CONTAINER_REACH, true);
        if (move == MoveResult.MOVING) {
            return TakeResult.WORKING;
        }
        if (move == MoveResult.UNREACHABLE) {
            this.goal.blocked.add(pos);
            this.resetWalk();
            return TakeResult.WORKING;
        }
        Container container = BaseService.containerAt(level, pos);
        if (container == null) {
            this.goal.blocked.add(pos);
            this.resetWalk();
            return TakeResult.WORKING;
        }
        ItemStack preview = this.preview(container, filter);
        if (preview == null) {
            this.goal.blocked.add(pos);
            this.resetWalk();
            return TakeResult.WORKING;
        }
        int want = Math.min(maxCount, preview.getCount());
        if (!this.ensureBagSpace(level, preview.copyWithCount(want))) {
            return TakeResult.FAILED;
        }
        ItemStack taken = BaseService.take(container, filter, want);
        if (taken.isEmpty()) {
            this.goal.blocked.add(pos);
            this.resetWalk();
            return TakeResult.WORKING;
        }
        ItemStack rest = this.resident.inventory().addItem(taken);
        if (!rest.isEmpty()) {
            this.resident.spawnAtLocation(rest);
        }
        if (equipAfter) {
            this.resident.inventory().equipBestGear();
        }
        this.openContainer(level, pos);
        this.resetWalk();
        return TakeResult.WORKING;
    }

    @Nullable
    BlockPos findContainer(ServerLevel level, Predicate<ItemStack> filter) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : this.goal.containers) {
            if (this.goal.blocked.contains(pos)) {
                continue;
            }
            Container container = BaseService.containerAt(level, pos);
            if (container == null || !this.containerHas(container, filter)) {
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

    @Nullable
    BlockPos findContainerAccepting(ServerLevel level, ItemStack sample) {
        BlockPos best = null;
        boolean bestHasItems = false;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : this.goal.containers) {
            if (this.goal.blocked.contains(pos)) {
                continue;
            }
            Container container = BaseService.containerAt(level, pos);
            if (container == null || !this.canAccept(container, sample)) {
                continue;
            }
            double distance = this.resident.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D,
                pos.getZ() + 0.5D);
            boolean hasItems = this.hasAnyItem(container);
            if (!betterStoreTarget(hasItems, distance, bestHasItems, bestDistance)) {
                continue;
            }
            best = pos;
            bestHasItems = hasItems;
            bestDistance = distance;
        }
        return best;
    }

    /**
     * 存物品候选比较（基地阶段 3 实测反馈 1.2）：先挑**内容非空**的容器
     * （尽量集中到已有物品的箱子），都没有非空容器时才用全空容器；同一优先级内再比距离。
     */
    static boolean betterStoreTarget(boolean candidateHasItems, double candidateDistance,
                                     boolean bestHasItems, double bestDistance) {
        if (candidateHasItems != bestHasItems) {
            return candidateHasItems;
        }
        return candidateDistance < bestDistance;
    }

    private boolean hasAnyItem(Container container) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (!container.getItem(i).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private boolean containerHas(Container container, Predicate<ItemStack> filter) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (!stack.isEmpty() && filter.test(stack)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private ItemStack preview(Container container, Predicate<ItemStack> filter) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (!stack.isEmpty() && filter.test(stack)) {
                return stack.copy();
            }
        }
        return null;
    }

    private boolean canAccept(Container container, ItemStack sample) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack current = container.getItem(i);
            if (current.isEmpty()) {
                return true;
            }
            if (ItemStack.isSameItemSameComponents(current, sample)
                    && current.getCount() < Math.min(container.getMaxStackSize(), current.getMaxStackSize())) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 背包空间 / 垃圾
    // ------------------------------------------------------------------

    boolean ensureBagSpace(ServerLevel level, ItemStack sample) {
        if (this.canFit(sample)) {
            return true;
        }
        for (int attempt = 0; attempt < 4; attempt++) {
            int slot = this.findJunkSlot(level);
            if (slot < 0) {
                break;
            }
            ItemStack stack = this.resident.inventory().getItem(slot);
            this.resident.inventory().setItem(slot, ItemStack.EMPTY);
            ItemEntity dropped = this.resident.spawnAtLocation(stack.copy());
            if (dropped != null) {
                dropped.setPickUpDelay(100);
            }
            this.resident.setActivity(ResidentJobs.HANDLING_BAG);
            if (this.canFit(sample)) {
                return true;
            }
        }
        return this.canFit(sample);
    }

    /** 背包里能不能**完整**放下这一叠（空格 × 上限 + 同类堆叠的剩余空间）。 */
    private boolean canFit(ItemStack sample) {
        int capacity = 0;
        for (int slot : this.storageSlots()) {
            ItemStack current = this.resident.inventory().getItem(slot);
            if (current.isEmpty()) {
                capacity += sample.getMaxStackSize();
            } else if (ItemStack.isSameItemSameComponents(current, sample)) {
                capacity += Math.max(0, Math.min(current.getMaxStackSize(), sample.getMaxStackSize())
                    - current.getCount());
            }
            if (capacity >= sample.getCount()) {
                return true;
            }
        }
        return capacity >= sample.getCount();
    }

    private int findJunkSlot(ServerLevel level) {
        for (int slot : this.storageSlots()) {
            ItemStack stack = this.resident.inventory().getItem(slot);
            if (!stack.isEmpty() && BaseItemRules.isJunk(level, stack, this.goal.assignedWorkZone)) {
                return slot;
            }
        }
        return -1;
    }

    /** 背包（主手 / 快捷栏 / 主背包 / 副手）里满足条件的最强物品；没有 → null。 */
    @Nullable
    ItemStack bestItem(Predicate<ItemStack> filter,
                       java.util.function.BiPredicate<ItemStack, ItemStack> better) {
        ItemStack best = null;
        for (int slot : this.storageSlots()) {
            ItemStack stack = this.resident.inventory().getItem(slot);
            if (stack.isEmpty() || !filter.test(stack)) {
                continue;
            }
            if (best == null || better.test(stack, best)) {
                best = stack.copy();
            }
        }
        return best;
    }

    /** 当前开着的容器坐标（没有 → null）。 */
    @Nullable
    BlockPos openPos() {
        return this.openState.openPos();
    }

    /**
     * 把物品放进刚刚开着的容器（0.3.4alpha12，装备升级时旧装备直接放回原箱）。
     *
     * @return 没放下的部分（容器满时）；没有开着的容器也把原栈原样返回
     */
    ItemStack putIntoOpenContainer(ServerLevel level, ItemStack stack) {
        BlockPos pos = this.openState.openPos();
        if (pos == null || stack.isEmpty()) {
            return stack;
        }
        Container container = BaseService.containerAt(level, pos);
        if (container == null) {
            return stack;
        }
        return BaseService.put(container, stack);
    }

    boolean hasItem(Predicate<ItemStack> filter) {
        for (int slot : this.storageSlots()) {
            ItemStack stack = this.resident.inventory().getItem(slot);
            if (!stack.isEmpty() && filter.test(stack)) {
                return true;
            }
        }
        return false;
    }

    int countItems(Predicate<ItemStack> filter) {
        int total = 0;
        for (int slot : this.storageSlots()) {
            ItemStack stack = this.resident.inventory().getItem(slot);
            if (!stack.isEmpty() && filter.test(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    int findSlot(Predicate<ItemStack> filter) {
        for (int slot : this.storageSlots()) {
            ItemStack stack = this.resident.inventory().getItem(slot);
            if (!stack.isEmpty() && filter.test(stack)) {
                return slot;
            }
        }
        return -1;
    }

    private List<Integer> storageSlots() {
        List<Integer> slots = new ArrayList<>();
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            slots.add(slot);
        }
        slots.add(ResidentInventory.OFFHAND);
        return slots;
    }

    // ------------------------------------------------------------------
    // 移动 / 开箱动画
    // ------------------------------------------------------------------

    MoveResult approach(ServerLevel level, @Nullable BlockPos pos, double reach, boolean needLos) {
        return this.approach(level, pos, reach, needLos, WALK_TIMEOUT);
    }

    /**
     * @param timeoutTicks 走到目标的最长等待；进区通勤要比开箱走位给更多时间（0.3.4alpha6，1.4）
     */
    MoveResult approach(ServerLevel level, @Nullable BlockPos pos, double reach, boolean needLos,
                        int timeoutTicks) {
        if (pos == null) {
            return MoveResult.UNREACHABLE;
        }
        // 换目标（去别的容器 / 工作台 / 炼药锅）：先把上一个容器的盖子合上
        if (this.openState.isOpen() && !pos.equals(this.openState.openPos())) {
            this.closeOpen(level);
        }
        if (this.inReach(level, pos, reach, needLos)) {
            return MoveResult.ARRIVED;
        }
        if (this.walkTarget == null || !this.walkTarget.equals(pos)
                || this.walkNeedLos != needLos) {
            this.walkTarget = pos.immutable();
            this.walkTicks = 0;
            this.walkStand = null;
            this.walkNeedLos = needLos;
        }
        if (this.walkStand == null || this.walkTicks % 80 == 0
                || !ResidentEntity.isSafeStand(level, this.walkStand)) {
            this.walkStand = this.findStandSpot(level, pos, needLos);
        }
        if (this.walkTicks++ > timeoutTicks) {
            return MoveResult.UNREACHABLE;
        }
        BlockPos dest = this.walkStand != null ? this.walkStand : pos;
        if (this.walkTicks <= 1 || this.walkTicks % 10 == 0
                || this.resident.getNavigation().isDone()) {
            boolean moved = this.resident.getNavigation().moveTo(dest.getX() + 0.5D, dest.getY(),
                dest.getZ() + 0.5D, 1.0D);
            if (!moved) {
                this.resident.getMoveControl().setWantedPosition(dest.getX() + 0.5D, dest.getY(),
                    dest.getZ() + 0.5D, 1.0D);
            }
        }
        return MoveResult.MOVING;
    }

    private boolean inReach(ServerLevel level, BlockPos pos, double reach, boolean needLos) {
        if (needLos && !CraftStation.hasLineOfSight(level, this.resident, pos)) {
            return false;
        }
        return this.resident.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= reach * reach;
    }

    @Nullable
    BlockPos findStandSpot(ServerLevel level, BlockPos pos, boolean needLos) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos candidate = pos.offset(dx, dy, dz);
                    if (Vec3.atCenterOf(candidate).distanceToSqr(Vec3.atCenterOf(pos)) > 9.0D) {
                        continue;
                    }
                    if (!ResidentEntity.isSafeStand(level, candidate)) {
                        continue;
                    }
                    // 0.3.4alpha12：开箱子 / 炼药锅 / 工作台要站到能直线看到它的一侧
                    if (needLos && !CraftStation.hasLineOfSightFrom(level, this.resident, candidate, pos)) {
                        continue;
                    }
                    double distance = this.resident.blockPosition().distSqr(candidate);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = candidate.immutable();
                    }
                }
            }
        }
        return best;
    }

    void resetWalk() {
        this.walkTarget = null;
        this.walkTicks = 0;
        this.walkStand = null;
    }

    /**
     * 一次取放完成：确保这个容器开着（同一容器保持开盖，不重复播开箱音效 / 开盖动画；
     * 换容器才先关旧的开新的），挥手，并留下操作间隔。关盖只发生在换容器、本轮存取结束
     * 或被打断时（{@link #closeOpen}）。
     */
    void openContainer(ServerLevel level, BlockPos pos) {
        BlockPos previous = this.openState.openPos();
        // 0.3.4alpha9：每次取放的间隔（基准 8 tick）跟着工作速度倍率缩放，最低 1 tick
        ContainerOpenState.Change change = this.openState.touch(pos,
            com.worldplayers.config.WPServerConfig.scaleTicks(ContainerOpenState.HAND_TICKS));
        if (change == ContainerOpenState.Change.SWITCHED
                || change == ContainerOpenState.Change.OPENED) {
            if (change == ContainerOpenState.Change.SWITCHED && previous != null) {
                this.closeOpened(level, previous);
            }
            BlockState state = level.getBlockState(pos);
            boolean barrel = state.is(Blocks.BARREL);
            level.playSound(null, pos, barrel ? SoundEvents.BARREL_OPEN : SoundEvents.CHEST_OPEN,
                SoundSource.BLOCKS, 0.5F, 1.0F);
            level.blockEvent(pos, state.getBlock(), 1, 1);
        }
        this.resident.swing(InteractionHand.MAIN_HAND);
    }

    /** 操作间隔（不关箱）：返回 true = 这一 tick 先歇着。 */
    boolean tickHand() {
        return this.openState.tickHand();
    }

    void resetHand() {
        this.openState.clearHand();
    }

    void closeOpen(ServerLevel level) {
        BlockPos pos = this.openState.openPos();
        if (pos != null) {
            this.openState.close();
            this.closeOpened(level, pos);
        }
    }

    private void closeOpened(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        boolean barrel = state.is(Blocks.BARREL);
        level.playSound(null, pos, barrel ? SoundEvents.BARREL_CLOSE : SoundEvents.CHEST_CLOSE,
            SoundSource.BLOCKS, 0.5F, 1.0F);
        level.blockEvent(pos, state.getBlock(), 1, 0);
    }
}
