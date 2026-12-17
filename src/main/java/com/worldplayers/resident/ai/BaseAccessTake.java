package com.worldplayers.resident.ai;

import com.worldplayers.domain.service.BaseService;
import com.worldplayers.resident.ResidentCrafting;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.base.BaseCraftPlan;
import com.worldplayers.resident.base.BaseItemRules;
import com.worldplayers.resident.base.WeaponRules;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 基地存取里的「取」阶段（基地阶段 3，2026-12-15）：盾牌 → 盔甲 → 弓弩 → 箭 → 食物 → 剑 → 水桶。
 *
 * <p>从 {@code ResidentBaseAccessGoal} 拆出，避免 AI goal 超过维护规则的行数上限。</p>
 */
final class BaseAccessTake {
    private static final EquipmentSlot[] ARMOR_ORDER = {
        EquipmentSlot.FEET, EquipmentSlot.HEAD, EquipmentSlot.LEGS, EquipmentSlot.CHEST
    };
    private static final String[] ARMOR_SUFFIX = {"boots", "helmet", "leggings", "chestplate"};
    /** 盔甲合成材料优先级（25 号任务单：钻石 > 铁 > 铜 > 黄金 > 皮革）。 */
    private static final String[] ARMOR_MATERIALS = {"diamond", "iron", "copper", "gold", "leather"};
    private static final Item[] ARMOR_MATERIAL_ITEMS = {
        Items.DIAMOND, Items.IRON_INGOT, Items.COPPER_INGOT, Items.GOLD_INGOT, Items.LEATHER
    };
    /** 剑的合成材料优先级（2026-12-16 主人定：钻石 > 铁 > 圆石 > 木，禁用 / 不足就往下降级）。 */
    private static final String[] SWORD_MATERIALS = {"diamond", "iron", "stone", "wooden"};

    private final ResidentBaseAccessGoal goal;
    private final ResidentEntity resident;
    private final BaseAccessOps ops;
    private final BaseAccessWork work;
    private final BaseAccessGear gear;

    private int takeStep;
    private boolean[] armorDone = new boolean[4];

    BaseAccessTake(ResidentBaseAccessGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
        this.ops = goal.ops;
        this.work = new BaseAccessWork(goal, this.ops);
        this.gear = new BaseAccessGear(goal, this.ops);
    }

    void reset() {
        this.takeStep = 0;
        this.armorDone = new boolean[4];
        this.work.reset();
    }

    boolean active() {
        return this.takeStep <= 7;
    }

    /** 当前这一步没做成（合成被放弃）：直接跳过这一步。返回 true = 整个取阶段结束。 */
    boolean abortCurrentStep() {
        this.takeStep++;
        this.ops.resetWalk();
        return this.takeStep > 7;
    }

    /** 取一步；返回 true = 整个取阶段完成。 */
    boolean tick(ServerLevel level) {
        this.resident.setActivity(ResidentJobs.SUPPLY);
        boolean done = switch (this.takeStep) {
            case 0 -> this.tickShield(level);
            case 1 -> this.tickArmor(level);
            case 2 -> this.tickRanged(level);
            case 3 -> this.tickArrows(level);
            case 4 -> this.tickFood(level);
            case 5 -> this.tickSword(level);
            case 6 -> this.tickBucket(level);
            case 7 -> this.work.tick(level);
            default -> true;
        };
        if (done) {
            this.takeStep++;
            this.ops.resetWalk();
        }
        return this.takeStep > 7;
    }

    private boolean tickShield(ServerLevel level) {
        if (this.ops.countItems(BaseItemRules::isShield) > 0) {
            return true;
        }
        BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
            stack -> BaseItemRules.isShield(stack) && BaseItemRules.isTakeAllowed(level, stack),
            1, false);
        if (take == BaseAccessOps.TakeResult.WORKING) {
            return false;
        }
        if (take == BaseAccessOps.TakeResult.FAILED) {
            return true;
        }
        BaseCraftPlan plan = this.planFor(level, Items.SHIELD, 1);
        if (plan != null) {
            if (this.beginCraft(level, plan, Items.SHIELD)) {
                return false;
            }
        } else {
            // 2026-12-16 接入聊天池：被禁 → 禁用池；否则缺料池（顺带没有工作台）
            this.work.reportFailure(level, Items.SHIELD);
        }
        return true;
    }

    private boolean tickArmor(ServerLevel level) {
        for (int i = 0; i < ARMOR_ORDER.length; i++) {
            if (this.armorDone[i]) {
                continue;
            }
            EquipmentSlot slot = ARMOR_ORDER[i];
            ItemStack worn = this.resident.getItemBySlot(slot);
            boolean hasWorn = !worn.isEmpty();
            double wornScore = hasWorn ? ResidentInventory.gearScore(worn) : 0.0D;
            ItemStack best = this.gear.findBestArmor(level, slot);
            // 0.3.4alpha12：仓库有更好的就拿来换（不只补空槽）；换下来的旧装备直接放回刚开的容器
            if (best != null && (!hasWorn || ResidentInventory.gearScore(best) > wornScore)) {
                ItemStack old = worn.copy();
                ItemStack sample = best;
                BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
                    stack -> ItemStack.isSameItemSameComponents(stack, sample)
                        && BaseItemRules.isTakeAllowed(level, stack), 1, true);
                if (take == BaseAccessOps.TakeResult.WORKING) {
                    // 取放成功也返回 WORKING（接下来有 8 tick 手部间隔）：看身上是否已经换上了新装备
                    if (!old.isEmpty() && ItemStack.isSameItemSameComponents(
                            this.resident.getItemBySlot(slot), sample)) {
                        this.gear.storeOldGear(level, old);
                        this.armorDone[i] = true;
                    }
                    return false;
                }
                if (take == BaseAccessOps.TakeResult.FAILED) {
                    this.armorDone[i] = true;
                    continue;
                }
            }
            if (hasWorn) {
                // 身上这件已经不比仓库差：不再补 / 不做新的
                this.armorDone[i] = true;
                continue;
            }
            if (this.craftArmor(level, i)) {
                return false;
            }
            this.armorDone[i] = true;
        }
        return true;
    }

    /** 返回 true = 合成已经开始；false = 这一格弄不到 / 没有工作台（改试下一格或收手）。 */
    private boolean craftArmor(ServerLevel level, int index) {
        String suffix = ARMOR_SUFFIX[index];
        for (int i = 0; i < ARMOR_MATERIALS.length; i++) {
            Item target = vanillaItem(ARMOR_MATERIALS[i] + "_" + suffix);
            if (target == null) {
                continue;
            }
            BaseCraftPlan plan = this.planFor(level, target, 1);
            if (plan == null) {
                continue;
            }
            if (this.beginCraft(level, plan, target)) {
                return true;
            }
            for (int j = 0; j < this.armorDone.length; j++) {
                this.armorDone[j] = true;
            }
            return false;
        }
        return false;
    }

    private boolean tickRanged(ServerLevel level) {
        ItemStack current = this.ops.bestItem(BaseItemRules::isRangedWeapon, WeaponRules::betterWeapon);
        if (current != null) {
            // 0.3.4alpha12：同类型远程武器（弓 ↔ 弓、弩 ↔ 弩）仓库有更好的就换，旧武器放回容器
            ItemStack best = this.gear.findBestRanged(level, BaseItemRules.toolCategory(current), current);
            if (best == null) {
                return true;
            }
            ItemStack sample = best;
            ItemStack old = current.copy();
            BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
                stack -> ItemStack.isSameItemSameComponents(stack, sample)
                    && BaseItemRules.isTakeAllowed(level, stack), 1, false);
            if (take == BaseAccessOps.TakeResult.WORKING) {
                if (this.ops.hasItem(stack -> ItemStack.isSameItemSameComponents(stack, sample))) {
                    this.gear.storeOldGear(level, old);
                }
                return false;
            }
            return true;
        }
        BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
            stack -> BaseItemRules.isRangedWeapon(stack) && BaseItemRules.isTakeAllowed(level, stack),
            1, false);
        return take != BaseAccessOps.TakeResult.WORKING;
    }

    private boolean tickArrows(ServerLevel level) {
        if (!this.ops.hasItem(BaseItemRules::isRangedWeapon)) {
            return true;
        }
        int need = 64 - this.ops.countItems(BaseItemRules::isArrow);
        if (need <= 0) {
            return true;
        }
        BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
            stack -> BaseItemRules.isArrow(stack) && BaseItemRules.isTakeAllowed(level, stack),
            need, false);
        return take != BaseAccessOps.TakeResult.WORKING;
    }

    private boolean tickFood(ServerLevel level) {
        if (this.ops.countItems(stack -> BaseItemRules.isFood(level, stack)) > 0) {
            return true;
        }
        ItemStack best = null;
        float bestScore = -1.0F;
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
                if (stack.isEmpty() || !BaseItemRules.isFood(level, stack)
                        || !BaseItemRules.isTakeAllowed(level, stack)) {
                    continue;
                }
                float score = BaseItemRules.foodScore(stack);
                if (score > bestScore) {
                    bestScore = score;
                    best = stack.copy();
                }
            }
        }
        if (best == null) {
            return true;
        }
        ItemStack sample = best;
        BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
            stack -> ItemStack.isSameItemSameComponents(stack, sample)
                && BaseItemRules.isTakeAllowed(level, stack), sample.getMaxStackSize(), false);
        return take != BaseAccessOps.TakeResult.WORKING;
    }

    private boolean tickSword(ServerLevel level) {
        ItemStack current = this.ops.bestItem(
            stack -> BaseItemRules.toolCategory(stack) == BaseItemRules.ToolCategory.SWORD,
            WeaponRules::betterWeapon);
        // 0.3.4alpha12：菜刀（#c:tools/knife）不算剑；缺剑（哪怕有斧头）也照样取 / 造一把剑
        if (current != null) {
            ItemStack best = this.gear.findBestSword(level, current);
            if (best == null) {
                return true;
            }
            ItemStack sample = best;
            ItemStack old = current.copy();
            BaseAccessOps.TakeResult upgrade = this.ops.tryTakeFromContainer(level,
                stack -> ItemStack.isSameItemSameComponents(stack, sample)
                    && BaseItemRules.isTakeAllowed(level, stack), 1, true);
            if (upgrade == BaseAccessOps.TakeResult.WORKING) {
                if (this.ops.hasItem(stack -> ItemStack.isSameItemSameComponents(stack, sample))) {
                    ResidentCombat.equipBestMeleeWeapon(this.resident);
                    this.gear.storeOldGear(level, old);
                }
                return false;
            }
            return true;
        }
        // 没剑：先看仓库有没有现成的，没有才走下面的降级合成
        BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
            stack -> BaseItemRules.toolCategory(stack) == BaseItemRules.ToolCategory.SWORD
                && BaseItemRules.isTakeAllowed(level, stack), 1, false);
        if (take == BaseAccessOps.TakeResult.WORKING) {
            if (this.ops.hasItem(stack -> BaseItemRules.toolCategory(stack)
                    == BaseItemRules.ToolCategory.SWORD)) {
                ResidentCombat.equipBestMeleeWeapon(this.resident);
            }
            return false;
        }
        if (take == BaseAccessOps.TakeResult.FAILED) {
            return true;
        }
        Item lowest = null;
        Item bannedTarget = null;
        ItemStack bannedStack = null;
        for (String material : SWORD_MATERIALS) {
            Item target = vanillaItem(material + "_sword");
            if (target == null) {
                continue;
            }
            lowest = target;
            BaseCraftPlan plan = this.planFor(level, target, 1);
            if (plan != null) {
                if (this.beginCraft(level, plan, target)) {
                    return false;
                }
                return true;
            }
            ItemStack banned = this.work.bannedIngredient(level, target);
            if (banned != null && bannedTarget == null) {
                bannedTarget = target;
                bannedStack = banned;
            }
        }
        // 2026-12-16 聊天池：全都降级失败 → 被禁的优先报禁用池，否则按最低等级（木剑）报缺料池
        if (bannedTarget != null) {
            this.work.reportBanned(level, bannedTarget, bannedStack);
        } else if (lowest != null) {
            this.work.reportMissing(level, lowest);
        }
        return true;
    }

    private boolean tickBucket(ServerLevel level) {
        if (this.ops.hasItem(BaseItemRules::isWaterBucket)) {
            return true;
        }
        if (this.ops.hasItem(BaseItemRules::isBucket)) {
            if (this.ops.hasItem(stack -> stack.is(Items.BUCKET))) {
                return this.fillFromCauldron(level);
            }
            return true;
        }
        BaseAccessOps.TakeResult take = this.ops.tryTakeFromContainer(level,
            stack -> BaseItemRules.isWaterBucket(stack) && BaseItemRules.isTakeAllowed(level, stack),
            1, false);
        if (take == BaseAccessOps.TakeResult.WORKING) {
            return false;
        }
        if (take == BaseAccessOps.TakeResult.FAILED) {
            return true;
        }
        take = this.ops.tryTakeFromContainer(level,
            stack -> BaseItemRules.isBucket(stack) && BaseItemRules.isTakeAllowed(level, stack),
            1, false);
        if (take == BaseAccessOps.TakeResult.WORKING) {
            return false;
        }
        if (take == BaseAccessOps.TakeResult.FAILED) {
            return true;
        }
        BaseCraftPlan plan = this.planFor(level, Items.BUCKET, 1);
        if (plan != null) {
            if (this.beginCraft(level, plan, Items.BUCKET)) {
                return false;
            }
        } else {
            // 2026-12-16 聊天池：铁桶做不出来（铁锭被禁 / 缺料 / 没工作台）
            this.work.reportFailure(level, Items.BUCKET);
        }
        return true;
    }

    private boolean fillFromCauldron(ServerLevel level) {
        // 不碰箱子了：去炼药锅前先把开着的容器合上
        this.ops.closeOpen(level);
        BlockPos cauldron = this.nearestCauldron(level);
        if (cauldron == null) {
            return true;
        }
        BaseAccessOps.MoveResult move = this.ops.approach(level, cauldron,
            BaseAccessOps.CONTAINER_REACH, true);
        if (move == BaseAccessOps.MoveResult.MOVING) {
            return false;
        }
        if (move == BaseAccessOps.MoveResult.UNREACHABLE) {
            this.goal.blocked.add(cauldron);
            this.ops.resetWalk();
            return false;
        }
        BlockState state = level.getBlockState(cauldron);
        if (!state.is(Blocks.WATER_CAULDRON)) {
            return true;
        }
        int emptySlot = this.ops.findSlot(stack -> stack.is(Items.BUCKET));
        if (emptySlot < 0) {
            return true;
        }
        this.resident.inventory().setItem(emptySlot, new ItemStack(Items.WATER_BUCKET));
        LayeredCauldronBlock.lowerFillLevel(state, level, cauldron);
        level.playSound(null, cauldron, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 1.0F, 1.0F);
        this.resident.swing(InteractionHand.MAIN_HAND);
        this.ops.resetWalk();
        return false;
    }

    @Nullable
    private BlockPos nearestCauldron(ServerLevel level) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : this.goal.cauldrons) {
            if (this.goal.blocked.contains(pos) || !level.getBlockState(pos).is(Blocks.WATER_CAULDRON)) {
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

    // ------------------------------------------------------------------

    @Nullable
    private BaseCraftPlan planFor(ServerLevel level, Item target, int count) {
        List<ItemStack> baseStacks = new ArrayList<>();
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
                    baseStacks.add(stack.copy());
                }
            }
        }
        return BaseCraftPlan.plan(level, this.resident, baseStacks, stack -> stack.is(target),
            count, ResidentCrafting.DEFAULT_DEPTH, ResidentCrafting.GRID_WORKBENCH);
    }

    private boolean beginCraft(ServerLevel level, BaseCraftPlan plan, Item target) {
        return this.goal.craft.start(level, plan, target);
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
