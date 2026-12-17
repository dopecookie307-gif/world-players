package com.worldplayers.resident.base;

import com.worldplayers.resident.ResidentCrafting;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;

/**
 * 基地存取里的「从背包 + 基地容器一起找材料」的合成计划（基地阶段 3，2026-12-15）。
 *
 * <p>先让 {@link ResidentCrafting#plan(Level, List, Predicate, int, int, int)} 用
 * 「背包 + 容器物品」的总快照算出步骤表；再在副本上回放一遍，精确记下哪些材料
 * 必须先从容器搬进背包（{@link #withdrawals}）。执行时先把这些材料搬进背包，
 * 再照步骤表真正合成 —— 这样「在取的过程中合成」和「消耗材料影响后续取」都是自然顺序。</p>
 */
public final class BaseCraftPlan {

    /** 要从容器搬进背包的一样材料。 */
    public record Need(ItemStack stack, int count) {
    }

    private final List<ResidentCrafting.Step> steps;
    private final List<Need> withdrawals;

    private BaseCraftPlan(List<ResidentCrafting.Step> steps, List<Need> withdrawals) {
        this.steps = steps;
        this.withdrawals = withdrawals;
    }

    public List<ResidentCrafting.Step> steps() {
        return this.steps;
    }

    public List<Need> withdrawals() {
        return this.withdrawals;
    }

    /**
     * 算一个目标的合成计划（材料来源 = 居民背包 + 基地容器物品）。
     *
     * @param baseStacks 基地容器里的物品副本（调用方已经过滤掉禁用物品）
     * @return 空计划 = 做不出来（材料不够 / 没有配方 / 全被禁用）
     */
    public static BaseCraftPlan plan(Level level, ResidentEntity resident, List<ItemStack> baseStacks,
                                     Predicate<ItemStack> target, int count, int depth, int grid) {
        return plan(level, resident, baseStacks, target, count, depth, grid, true);
    }

    /**
     * 同上，但**不按物品允许过滤基地容器**（0.3.4alpha9，聊天池判断「是材料被禁了还是根本不够」用）。
     *
     * <p>只用于算「如果玩家不禁这些物品，计划能不能成立」；真正执行时仍必须用带过滤的
     * {@link #plan(Level, ResidentEntity, List, Predicate, int, int, int)}。</p>
     */
    public static BaseCraftPlan planIgnoringAllowance(Level level, ResidentEntity resident,
                                                      List<ItemStack> baseStacks, Predicate<ItemStack> target,
                                                      int count, int depth, int grid) {
        return plan(level, resident, baseStacks, target, count, depth, grid, false);
    }

    private static BaseCraftPlan plan(Level level, ResidentEntity resident, List<ItemStack> baseStacks,
                                      Predicate<ItemStack> target, int count, int depth, int grid,
                                      boolean respectAllowance) {
        // 物品允许的新语义（2026-12-15 晚）：黑 / 白名单只限制「从基地容器拿走」；
        // 已经在自己背包里的东西不受限制。因此这里只过滤基地容器那一半。
        List<ItemStack> bag = new ArrayList<>();
        ResidentInventory inventory = resident.inventory();
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                bag.add(stack.copy());
            }
        }
        ItemStack offhand = inventory.getItem(ResidentInventory.OFFHAND);
        if (!offhand.isEmpty()) {
            bag.add(offhand.copy());
        }
        List<ItemStack> base = new ArrayList<>();
        for (ItemStack stack : baseStacks) {
            if (!stack.isEmpty()
                    && (!respectAllowance || BaseItemRules.isTakeAllowed(level, stack))) {
                base.add(stack.copy());
            }
        }
        List<ItemStack> combined = new ArrayList<>(bag.size() + base.size());
        for (ItemStack stack : bag) {
            combined.add(stack.copy());
        }
        for (ItemStack stack : base) {
            combined.add(stack.copy());
        }
        List<ResidentCrafting.Step> steps = ResidentCrafting.plan(level, combined, target, count, depth, grid);
        if (steps.isEmpty()) {
            return null;
        }

        // 回放：背包先用，不够才从基地搬。这样 withdrawals 就是真正必须搬进背包的那部分。
        List<ItemStack> bagPool = new ArrayList<>();
        for (ItemStack stack : bag) {
            bagPool.add(stack.copy());
        }
        List<ItemStack> basePool = new ArrayList<>();
        for (ItemStack stack : base) {
            basePool.add(stack.copy());
        }
        List<Need> withdrawals = new ArrayList<>();
        for (ResidentCrafting.Step step : steps) {
            for (Ingredient ingredient : step.ingredients()) {
                if (ingredient.isEmpty()) {
                    continue;
                }
                if (consumeOne(bagPool, ingredient)) {
                    continue;
                }
                ItemStack fromBase = takeOne(basePool, ingredient);
                if (fromBase == null) {
                    return null;
                }
                addNeed(withdrawals, fromBase.copyWithCount(1));
            }
            addToBag(bagPool, step.result().copy());
        }
        return new BaseCraftPlan(List.copyOf(steps), List.copyOf(withdrawals));
    }

    private static void addNeed(List<Need> needs, ItemStack sample) {
        for (int i = 0; i < needs.size(); i++) {
            Need need = needs.get(i);
            if (ItemStack.isSameItemSameComponents(need.stack(), sample)) {
                needs.set(i, new Need(need.stack(), need.count() + 1));
                return;
            }
        }
        needs.add(new Need(sample.copyWithCount(1), 1));
    }

    private static boolean consumeOne(List<ItemStack> pool, Ingredient ingredient) {
        for (ItemStack stack : pool) {
            if (!stack.isEmpty() && ingredient.test(stack)) {
                stack.shrink(1);
                return true;
            }
        }
        return false;
    }

    private static ItemStack takeOne(List<ItemStack> pool, Ingredient ingredient) {
        for (ItemStack stack : pool) {
            if (!stack.isEmpty() && ingredient.test(stack)) {
                ItemStack taken = stack.copyWithCount(1);
                stack.shrink(1);
                return taken;
            }
        }
        return null;
    }

    private static void addToBag(List<ItemStack> bag, ItemStack result) {
        if (result.isEmpty()) {
            return;
        }
        for (ItemStack stack : bag) {
            if (ItemStack.isSameItemSameComponents(stack, result)
                    && stack.getCount() < stack.getMaxStackSize()) {
                int moved = Math.min(result.getCount(), stack.getMaxStackSize() - stack.getCount());
                stack.grow(moved);
                result.shrink(moved);
                if (result.isEmpty()) {
                    return;
                }
            }
        }
        if (!result.isEmpty()) {
            bag.add(result.copy());
        }
    }
}
