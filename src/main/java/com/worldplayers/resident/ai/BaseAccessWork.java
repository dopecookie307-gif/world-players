package com.worldplayers.resident.ai;

import com.worldplayers.domain.service.BaseService;
import com.worldplayers.resident.CraftFailChat;
import com.worldplayers.resident.ResidentCrafting;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.base.BaseCraftPlan;
import com.worldplayers.resident.base.BaseItemRules;
import com.worldplayers.resident.craft.CraftShortfall;
import com.worldplayers.resident.craft.CraftStation;
import com.worldplayers.resident.project.ProjectQueue;
import com.worldplayers.resident.project.ProjectRules;
import com.worldplayers.resident.tree.TreeSpecies;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * 基地存取「取阶段」的最后一步：**工作工具 + 工作材料**（基地阶段 4 工具检查链，0.3.4alpha9）。
 *
 * <p>主人 2026-12-16 的细则：</p>
 * <ul>
 *   <li>不同工作区需要不同工具 / 材料；身上已有同类工具就跳过；没有就取仓库现成的，
 *       没有就按「钻石 → 铁 → 圆石 → 木」降级合成（菜刀只拿现成、不主动合成）；</li>
 *   <li>材料 / 工具都弄不到时：禁用池 / 缺料池 / 没有工作台池（{@link CraftFailChat}）；</li>
 *   <li>工作材料：树场树苗（至多一组）、牧场饲料（牛羊小麦 / 猪三种 / 鸡数量最多的种子，至多一组）、
 *       填充方块（对应所需数量）；农田不拿种子。</li>
 * </ul>
 *
 * <p>从 {@code BaseAccessTake} 拆出来，避免取阶段那个类超过维护规则的行数上限。</p>
 */
final class BaseAccessWork {
    /** 工具合成的材料等级（主人 2026-12-16：钻石 → 铁 → 圆石 → 木）。 */
    private static final String[] TOOL_MATERIALS = {"diamond", "iron", "stone", "wooden"};

    private final ResidentBaseAccessGoal goal;
    private final ResidentEntity resident;
    private final BaseAccessOps ops;
    /** 填充方块已经交给合成运行时（本批合成结束后这一步就收手，别反复合成，0.3.4alpha12）。 */
    private boolean supplyCraftIssued;

    BaseAccessWork(ResidentBaseAccessGoal goal, BaseAccessOps ops) {
        this.goal = goal;
        this.resident = goal.resident;
        this.ops = ops;
    }

    /** 每次新存取开始（BaseAccessTake.reset）：清掉上一次没消费完的合成标记。 */
    void reset() {
        this.supplyCraftIssued = false;
    }

    /**
     * 一步做完工作工具 + 工作材料。
     *
     * @return true = 这一步做完了（没有在走路 / 合成中）
     */
    boolean tick(ServerLevel level) {
        this.resident.setActivity(ResidentJobs.SUPPLY);
        WorkZone zone = this.goal.assignedWorkZone;
        if (zone == null) {
            return true;
        }
        // 1) 工具：已有同类跳过 → 取现成 → 合成（降级）
        for (BaseItemRules.ToolCategory category : BaseItemRules.requiredTools(zone)) {
            if (this.ops.hasItem(stack -> BaseItemRules.toolCategory(stack) == category)) {
                continue;
            }
            BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
                stack -> BaseItemRules.toolCategory(stack) == category
                    && BaseItemRules.isTakeAllowed(level, stack), 1, false);
            if (take == BaseAccessOps.TakeResult.WORKING) {
                return false;
            }
            if (take == BaseAccessOps.TakeResult.FAILED) {
                return true;
            }
            if (this.craftTool(level, category)) {
                return false;
            }
        }
        // 2) 牧场菜刀：只拿现成的（没有不主动合成）
        if (BaseItemRules.ranchWantsKnife(zone)
                && !this.ops.hasItem(stack -> BaseItemRules.toolCategory(stack)
                    == BaseItemRules.ToolCategory.KNIFE)) {
            BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
                stack -> BaseItemRules.toolCategory(stack) == BaseItemRules.ToolCategory.KNIFE
                    && BaseItemRules.isTakeAllowed(level, stack), 1, false);
            if (take == BaseAccessOps.TakeResult.WORKING) {
                return false;
            }
        }
        // 3) 工作材料（树苗 / 饲料 / 填充方块）
        return this.tickSupplies(level, zone);
    }

    // ------------------------------------------------------------------
    // 工具合成
    // ------------------------------------------------------------------

    /** 试做一种工具（等级从高到低）。返回 true = 已经开工（调用方本 tick 收手）。 */
    private boolean craftTool(ServerLevel level, BaseItemRules.ToolCategory category) {
        if (category == BaseItemRules.ToolCategory.SHEARS) {
            return this.craftOne(level, Items.SHEARS);
        }
        if (category == BaseItemRules.ToolCategory.FISHING_ROD) {
            return this.craftOne(level, Items.FISHING_ROD);
        }
        String suffix = switch (category) {
            case AXE -> "axe";
            case PICKAXE -> "pickaxe";
            case SHOVEL -> "shovel";
            case HOE -> "hoe";
            default -> "";
        };
        if (suffix.isEmpty()) {
            return false;
        }
        Item lowest = null;
        Item bannedTarget = null;
        ItemStack bannedStack = null;
        for (String material : TOOL_MATERIALS) {
            Item target = vanillaItem(material + "_" + suffix);
            if (target == null) {
                continue;
            }
            lowest = target;
            BaseCraftPlan plan = this.planFor(level, target);
            if (plan != null) {
                if (this.goal.craft.start(level, plan, target)) {
                    return true;
                }
                // 开工失败（没工作台，Craft 已经报过池子）→ 不往下降级了，先这样
                return false;
            }
            ItemStack banned = this.bannedIngredient(level, target);
            if (banned != null && bannedTarget == null) {
                bannedTarget = target;
                bannedStack = banned;
            }
        }
        if (bannedTarget != null) {
            this.reportBanned(level, bannedTarget, bannedStack);
        } else if (lowest != null) {
            this.reportMissing(level, lowest);
        }
        return false;
    }

    /** 只有一种做法的工具（剪刀 / 钓竿）：能做就开工，做不了就报池子。 */
    private boolean craftOne(ServerLevel level, Item target) {
        BaseCraftPlan plan = this.planFor(level, target);
        if (plan != null) {
            return this.goal.craft.start(level, plan, target);
        }
        this.reportFailure(level, target);
        return false;
    }

    @Nullable
    private BaseCraftPlan planFor(ServerLevel level, Item target) {
        return BaseCraftPlan.plan(level, this.resident, this.baseStacks(level),
            stack -> stack.is(target), 1, ResidentCrafting.DEFAULT_DEPTH, ResidentCrafting.GRID_WORKBENCH);
    }

    // ------------------------------------------------------------------
    // 失败聊天池（禁用 / 缺料 / 没有工作台）
    // ------------------------------------------------------------------

    /** 目标做不出来：被禁 → 禁用池；否则缺料池；两种都顺带看有没有工作台。 */
    void reportFailure(ServerLevel level, Item target) {
        ItemStack banned = this.bannedIngredient(level, target);
        if (banned != null) {
            this.reportBanned(level, target, banned);
        } else {
            this.reportMissing(level, target);
        }
    }

    void reportBanned(ServerLevel level, Item target, ItemStack banned) {
        this.maybeReportNoWorkbench(level, target);
        CraftFailChat.say(level, this.resident, CraftFailChat.Kind.BANNED, target,
            CraftFailChat.itemName(target), this.goal.baseName(), banned.getHoverName());
    }

    void reportMissing(ServerLevel level, Item target) {
        this.maybeReportNoWorkbench(level, target);
        List<CraftShortfall.Missing> missing = CraftShortfall.forBase(level, this.resident,
            this.baseStacks(level), target, 1, ResidentCrafting.GRID_WORKBENCH);
        CraftFailChat.say(level, this.resident, CraftFailChat.Kind.MISSING, target,
            CraftFailChat.itemName(target), this.goal.baseName(), CraftFailChat.missingText(missing));
    }

    private void maybeReportNoWorkbench(ServerLevel level, Item target) {
        if (this.needsWorkbench(level, target) && !this.hasStation(level)) {
            CraftFailChat.say(level, this.resident, CraftFailChat.Kind.NO_WORKBENCH, target,
                CraftFailChat.itemName(target), this.goal.baseName());
        }
    }

    /** 如果「物品允许」不禁这些物品，这个目标能不能做出来 → 返回被禁的材料（否则 null）。 */
    @Nullable
    ItemStack bannedIngredient(ServerLevel level, Item target) {
        BaseCraftPlan ignoring = BaseCraftPlan.planIgnoringAllowance(level, this.resident,
            this.baseStacks(level), stack -> stack.is(target), 1,
            ResidentCrafting.DEFAULT_DEPTH, ResidentCrafting.GRID_WORKBENCH);
        if (ignoring == null) {
            return null;
        }
        for (BaseCraftPlan.Need need : ignoring.withdrawals()) {
            if (!BaseItemRules.isTakeAllowed(level, need.stack())) {
                return need.stack();
            }
        }
        return null;
    }

    /** 这个物品的配方要不要工作台（摆不进 2×2）。 */
    private boolean needsWorkbench(ServerLevel level, Item target) {
        for (var holder : level.getRecipeManager().getAllRecipesFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING)) {
            var recipe = holder.value();
            if (!(recipe instanceof net.minecraft.world.item.crafting.ShapedRecipe)
                    && !(recipe instanceof net.minecraft.world.item.crafting.ShapelessRecipe)) {
                continue;
            }
            if (recipe.getResultItem(level.registryAccess()).is(target)) {
                return !recipe.canCraftInDimensions(2, 2);
            }
        }
        return false;
    }

    /** 基地里有没有能用的合成台（3 格 + 能站的位置）。 */
    private boolean hasStation(ServerLevel level) {
        for (BlockPos pos : this.goal.stations) {
            if (this.goal.blocked.contains(pos)) {
                continue;
            }
            if (!level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) {
                continue;
            }
            if (CraftStation.standSpot(level, this.resident, pos) != null) {
                return true;
            }
        }
        return false;
    }

    private List<ItemStack> baseStacks(ServerLevel level) {
        List<ItemStack> stacks = new ArrayList<>();
        for (BlockPos pos : this.goal.containers) {
            if (this.goal.blocked.contains(pos)) {
                continue;
            }
            Container container = BaseService.containerAt(level, pos);
            if (container == null) {
                continue;
            }
            for (int i = 0; i < container.getContainerSize(); i++) {
                ItemStack stack = container.getItem(i);
                if (!stack.isEmpty()) {
                    stacks.add(stack.copy());
                }
            }
        }
        return stacks;
    }

    // ------------------------------------------------------------------
    // 工作材料
    // ------------------------------------------------------------------

    private boolean tickSupplies(ServerLevel level, WorkZone zone) {
        if (zone.isTreeFarm()) {
            TreeSpecies species = zone.species();
            Item sapling = species == null ? null : species.saplingItem();
            if (sapling != null) {
                int max = new ItemStack(sapling).getMaxStackSize();
                int have = this.ops.countItems(stack -> stack.is(sapling));
                int want = Math.min(max - have, max);
                if (want > 0) {
                    BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
                        stack -> stack.is(sapling) && BaseItemRules.isTakeAllowed(level, stack), want, false);
                    if (take == BaseAccessOps.TakeResult.WORKING) {
                        return false;
                    }
                }
            }
            return true;
        }
        if (zone.isRanch()) {
            List<Item> feed = BaseItemRules.ranchFeed(zone);
            if (feed.isEmpty() || this.ops.hasItem(stack -> feed.stream().anyMatch(stack::is))) {
                return true;
            }
            Item chosen = this.mostStockedInContainers(level, feed);
            if (chosen != null) {
                int max = new ItemStack(chosen).getMaxStackSize();
                BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
                    stack -> stack.is(chosen) && BaseItemRules.isTakeAllowed(level, stack), max, false);
                if (take == BaseAccessOps.TakeResult.WORKING) {
                    return false;
                }
            }
            return true;
        }
        if (zone.isFill()) {
            if (this.supplyCraftIssued) {
                // 上一轮的填充方块合成已经结束（成功 / 材料不够都已由运行时处理）
                this.supplyCraftIssued = false;
                return true;
            }
            Block block = ProjectRules.blockById(zone.projectBlock());
            ItemStack sample = ProjectRules.itemOf(block);
            if (!sample.isEmpty()) {
                long remaining = ProjectQueue.get(zone).remaining();
                int max = sample.getMaxStackSize();
                int have = this.ops.countItems(stack -> stack.is(sample.getItem()));
                long need = remaining - have;
                if (need > 0) {
                    int want = (int) Math.min(Math.min(need, max), remaining);
                    BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
                        stack -> stack.is(sample.getItem()) && BaseItemRules.isTakeAllowed(level, stack),
                        want, false);
                    if (take == BaseAccessOps.TakeResult.WORKING) {
                        return false;
                    }
                    if (take == BaseAccessOps.TakeResult.FAILED) {
                        return true;
                    }
                    // 0.3.4alpha12：仓库没有现成方块（或不够）时用仓库材料合成（干草块这类 3×3 要走工作台）
                    int haveAfter = this.ops.countItems(stack -> stack.is(sample.getItem()));
                    long stillNeed = ProjectQueue.get(zone).remaining() - haveAfter;
                    if (stillNeed > 0) {
                        int craft = (int) Math.min(stillNeed, max);
                        BaseCraftPlan plan = BaseCraftPlan.plan(level, this.resident,
                            this.baseStacks(level), stack -> stack.is(sample.getItem()), craft,
                            ResidentCrafting.DEFAULT_DEPTH, ResidentCrafting.GRID_WORKBENCH);
                        if (plan != null) {
                            if (this.goal.craft.start(level, plan, sample.getItem())) {
                                this.supplyCraftIssued = true;
                                return false;
                            }
                            // 开工失败（没有工作台）：Craft 已经报过 C 池，本步收手
                            return true;
                        }
                        this.reportFailure(level, sample.getItem());
                    }
                }
            }
            return true;
        }
        return true;
    }

    /** 仓库里数量最多的那种饲料（鸡：种子；猪：胡萝卜 / 土豆 / 甜菜根）；都不够 → null。 */
    @Nullable
    private Item mostStockedInContainers(ServerLevel level, List<Item> candidates) {
        Item best = null;
        int bestCount = 0;
        for (Item candidate : candidates) {
            int count = 0;
            for (BlockPos pos : this.goal.containers) {
                if (this.goal.blocked.contains(pos)) {
                    continue;
                }
                Container container = BaseService.containerAt(level, pos);
                if (container == null) {
                    continue;
                }
                for (int i = 0; i < container.getContainerSize(); i++) {
                    ItemStack stack = container.getItem(i);
                    if (!stack.isEmpty() && stack.is(candidate)
                            && BaseItemRules.isTakeAllowed(level, stack)) {
                        count += stack.getCount();
                    }
                }
            }
            if (count > bestCount) {
                bestCount = count;
                best = candidate;
            }
        }
        return best;
    }

    @Nullable
    private static Item vanillaItem(String path) {
        ResourceLocation id = ResourceLocation.withDefaultNamespace(path);
        if (!BuiltInRegistries.ITEM.containsKey(id)) {
            return null;
        }
        Item item = BuiltInRegistries.ITEM.get(id);
        return item == Items.AIR ? null : item;
    }
}
