package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentCrafting;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.craft.CraftShortfall;
import com.worldplayers.resident.craft.CraftStation;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 「被命令指派的一次合成」（基地阶段 0，0.3.4alpha2）。
 *
 * <h3>做什么</h3>
 * <p>由 {@code /worldplayers craft <居民> <物品> [数量]} 挂上一个任务，然后：</p>
 * <ol>
 *   <li>用 3×3 计划器（{@link ResidentCrafting#GRID_WORKBENCH}）算步骤表——需要工作台的配方要有台子；</li>
 *   <li>需要台子 → 走到 16 格内最近的合成台，进入 **3 格 + 直线视野** 才动手；</li>
 *   <li>**每步 1 秒**（{@value #STEP_TICKS} tick）：呆站 → 扣材料 + 出成品（同一 tick 完成）+ 挥臂一次；</li>
 *   <li>成品**直接进背包**（不挤主手），做完用**系统提示**告诉命令来源；失败就说清缺什么缺几个。</li>
 * </ol>
 *
 * <h3>不可打断</h3>
 * <p>「一步」= 同一 tick 里扣材料 + 出成品，所以被战斗 / 危险逃离抢走时，最坏也只是**停在步骤之间**，
 * 不会出现「材料扣了却出不了成品」。任务本身保留，玩家看到居民打完架会接着做。</p>
 *
 * <h3>并发</h3>
 * <p>工作台**不限制使用人数**（25 号任务单定稿），这里不加任何占用标记，两个居民共用一个台子互不影响。</p>
 */
public class ResidentCraftTaskGoal extends Goal {
    /** 每步合成耗时：1 秒。 */
    private static final int STEP_TICKS = 20;
    /** 走向工作台的超时（20 秒）。 */
    private static final int WALK_TIMEOUT = 200;

    private final ResidentEntity resident;

    @Nullable
    private Item target;
    private int count = 1;
    @Nullable
    private ServerPlayer requester;

    private final List<ResidentCrafting.Step> plan = new ArrayList<>();
    private int stepIndex;
    private int stepTicks = -1;
    private int walkTicks;
    private boolean stationRequired;
    @Nullable
    private BlockPos station;
    /** 台子旁边能站的格子（走过去的落点；台子本身是实心方块，走不进去）。 */
    @Nullable
    private BlockPos stationSpot;

    public ResidentCraftTaskGoal(ResidentEntity resident) {
        this.resident = resident;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    /** 找到某个居民身上这个 goal 的实例（命令靠它下达任务，不往实体里加字段）。 */
    @Nullable
    public static ResidentCraftTaskGoal find(ResidentEntity resident) {
        for (WrappedGoal wrapped : resident.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof ResidentCraftTaskGoal goal) {
                return goal;
            }
        }
        return null;
    }

    /** 下达任务；{@code requester} 用来发系统提示（可以是 null = 只写日志）。 */
    public void request(Item target, int count, @Nullable ServerPlayer requester) {
        this.target = target;
        this.count = Math.max(1, count);
        this.requester = requester;
        this.plan.clear();
        this.stepIndex = 0;
        this.stepTicks = -1;
        this.walkTicks = 0;
        this.station = null;
        this.stationSpot = null;
        this.stationRequired = false;
    }

    public boolean hasTask() {
        return this.target != null;
    }

    @Override
    public boolean canUse() {
        return this.target != null && this.resident.isAlive() && !this.resident.isDeadOrDying()
            && !this.resident.isNoAi() && this.resident.level() instanceof ServerLevel;
    }

    @Override
    public boolean canContinueToUse() {
        return this.canUse();
    }

    @Override
    public void start() {
        ServerLevel level = (ServerLevel) this.resident.level();
        Item item = this.target;
        if (item == null) {
            return;
        }
        this.plan.clear();
        this.plan.addAll(ResidentCrafting.plan(level, this.resident,
            stack -> stack.is(item), this.count, ResidentCrafting.DEFAULT_DEPTH, ResidentCrafting.GRID_WORKBENCH));
        if (this.plan.isEmpty()) {
            // 先看是不是背包里已经有了（make 个够就不用做）
            int owned = countOwned(item);
            if (owned >= this.count) {
                this.report("command.worldplayers.craft.already", residentName(), itemName(item), this.count);
            } else {
                List<CraftShortfall.Missing> missing = CraftShortfall.of(level, this.resident, item, this.count,
                    ResidentCrafting.GRID_WORKBENCH);
                if (missing.isEmpty()) {
                    this.report("command.worldplayers.craft.no_recipe", residentName(), itemName(item));
                } else {
                    this.report("command.worldplayers.craft.fail_missing", residentName(), missingText(missing));
                }
            }
            this.clearTask();
            return;
        }
        this.stationRequired = ResidentCrafting.needsWorkbench(this.plan);
        if (this.stationRequired) {
            this.station = CraftStation.find(level, this.resident, CraftStation.SEARCH_RADIUS);
            if (this.station == null) {
                this.report("command.worldplayers.craft.fail_no_station", residentName(), itemName(item));
                this.clearTask();
                return;
            }
            this.stationSpot = CraftStation.standSpot(level, this.resident, this.station);
            if (this.stationSpot == null) {
                this.report("command.worldplayers.craft.fail_no_spot", residentName(), itemName(item),
                    coords(this.station));
                this.clearTask();
                return;
            }
            this.report("command.worldplayers.craft.station_found", residentName(), coords(this.station));
        }
        this.stepIndex = 0;
        this.stepTicks = -1;
        this.walkTicks = 0;
        this.resident.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (this.target == null) {
            return;
        }
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return;
        }
        if (this.stationRequired && !CraftStation.inReach(level, this.resident, this.station)) {
            this.walkToStation();
            return;
        }
        this.resident.getNavigation().stop();
        this.resident.setActivity(ResidentJobs.CRAFTING);
        if (this.stepTicks < 0) {
            // 0.3.4alpha9：命令合成也吃工作速度倍率（基准 20 tick，最低 1 tick）
            this.stepTicks = com.worldplayers.config.WPServerConfig.scaleTicks(STEP_TICKS);
        }
        if (--this.stepTicks > 0) {
            return;
        }
        this.stepTicks = -1;

        if (this.stepIndex >= this.plan.size()) {
            this.finish();
            return;
        }
        ResidentCrafting.Step step = this.plan.get(this.stepIndex);
        if (!ResidentCrafting.executeToInventory(this.resident, step)) {
            this.report("command.worldplayers.craft.fail_aborted", residentName(), itemName(this.target));
            this.clearTask();
            return;
        }
        this.stepIndex++;
        this.resident.swing(InteractionHand.MAIN_HAND);
        if (this.stepIndex >= this.plan.size()) {
            this.finish();
        }
    }

    @Override
    public void stop() {
        this.resident.setActivity(null);
        this.resident.getNavigation().stop();
        this.stepTicks = -1;
        this.walkTicks = 0;
    }

    // ------------------------------------------------------------------

    private void walkToStation() {
        BlockPos pos = this.station;
        if (pos == null) {
            return;
        }
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return;
        }
        this.resident.setActivity(null);
        if (this.walkTicks++ > WALK_TIMEOUT) {
            double distance = CraftStation.eyeDistance(this.resident, pos);
            boolean los = CraftStation.hasLineOfSight(level, this.resident, pos);
            if (distance <= CraftStation.REACH_BLOCKS) {
                // 已经在 3 格内却用不了：多半是视线被方块挡住（墙 / 半砖 / 台子侧面）
                this.report("command.worldplayers.craft.fail_reach", residentName(), itemName(this.target),
                    String.format(java.util.Locale.ROOT, "%.1f", distance),
                    los ? Component.translatable("command.worldplayers.craft.los.yes")
                        : Component.translatable("command.worldplayers.craft.los.no"));
            } else {
                this.report("command.worldplayers.craft.fail_timeout", residentName(), itemName(this.target),
                    String.format(java.util.Locale.ROOT, "%.1f", distance));
            }
            this.clearTask();
            return;
        }
        // 每 10 tick 重新下一段路，避免撞了一下就再也不动了；落点是台子旁边能站的格子
        BlockPos goal = this.stationSpot != null ? this.stationSpot : pos;
        if (this.walkTicks % 10 == 0 || this.resident.getNavigation().isDone()) {
            this.resident.getNavigation().moveTo(goal.getX() + 0.5D, goal.getY(), goal.getZ() + 0.5D, 1.0D);
        }
    }

    private static Component coords(BlockPos pos) {
        return Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ());
    }

    private void finish() {
        Item item = this.target;
        if (item != null) {
            this.report("command.worldplayers.craft.done", residentName(), itemName(item), this.count);
        }
        this.clearTask();
    }

    private void clearTask() {
        this.target = null;
        this.plan.clear();
        this.stepIndex = 0;
        this.stepTicks = -1;
        this.walkTicks = 0;
        this.station = null;
        this.stationSpot = null;
        this.stationRequired = false;
        this.resident.setActivity(null);
        this.resident.getNavigation().stop();
    }

    /** 系统提示：只给下命令的玩家（不是居民说话）。 */
    private void report(String key, Object... args) {
        com.worldplayers.WorldPlayers.LOGGER.info("World Players: craft task {} {}", key, java.util.Arrays.toString(args));
        if (this.requester != null && !this.requester.hasDisconnected()) {
            this.requester.sendSystemMessage(Component.translatable(key, args));
        }
    }

    private Component residentName() {
        return this.resident.getDisplayName();
    }

    private static Component itemName(Item item) {
        return new ItemStack(item).getHoverName();
    }

    private static Component missingText(List<CraftShortfall.Missing> missing) {
        StringBuilder builder = new StringBuilder();
        for (CraftShortfall.Missing entry : missing) {
            if (builder.length() > 0) {
                builder.append("、");
            }
            builder.append(new ItemStack(entry.item()).getHoverName().getString())
                .append(" ×").append(entry.count());
        }
        return Component.literal(builder.toString());
    }

    private int countOwned(Item item) {
        int total = 0;
        for (int slot = 0; slot < com.worldplayers.resident.ResidentInventory.SIZE; slot++) {
            if (!com.worldplayers.resident.ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = this.resident.inventory().getItem(slot);
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }
}
