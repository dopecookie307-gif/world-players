package com.worldplayers.resident.craft;

import com.worldplayers.resident.ResidentCrafting;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

/**
 * 「还差什么材料、差几个」的报告器（基地阶段 0，给 {@code /worldplayers craft} 的失败提示用）。
 *
 * <p>只按**目标配方的直接材料**统计，不再递归展开。</p>
 *
 * <p>0.3.4alpha3 修过一次：以前会递归到「铁块 → 9 铁锭」「9 铁粒 → 1 铁锭」这类配方里，
 * 结果只缺 1 个铁锭时会报「缺铁锭 ×9」（主人实测），完全看不懂。现在报的就是**缺的那一样材料本身**，
 * 玩家照着补最直接。能不能做仍然以 {@link ResidentCrafting#plan} 为准，这个类只负责解释原因。</p>
 */
public final class CraftShortfall {

    /** 一项缺口：缺哪种物品、缺几个。 */
    public record Missing(Item item, int count) {
    }

    /** 计算从当前背包出发、做出 {@code count} 个 {@code target} 还缺哪些材料（空 = 配方都找不到）。 */
    public static List<Missing> of(Level level, ResidentEntity resident, Item target, int count, int grid) {
        RecipeHolder<CraftingRecipe> recipe = findRecipe(level, target, grid);
        if (recipe == null) {
            return List.of();
        }
        int perCraft = Math.max(1, recipe.value().getResultItem(level.registryAccess()).getCount());
        int batches = (Math.max(1, count) + perCraft - 1) / perCraft;
        Map<Item, Integer> stock = stock(resident.inventory());
        Map<Item, Integer> missing = new LinkedHashMap<>();
        for (Ingredient ingredient : recipe.value().getIngredients()) {
            if (ingredient.isEmpty()) {
                continue;
            }
            ItemStack[] options = ingredient.getItems();
            if (options.length == 0) {
                continue;
            }
            Item item = options[0].getItem();
            int have = Math.min(stock.getOrDefault(item, 0), batches);
            stock.put(item, stock.getOrDefault(item, 0) - have);
            int need = batches - have;
            if (need > 0) {
                missing.merge(item, need, Integer::sum);
            }
        }
        List<Missing> out = new ArrayList<>(missing.size());
        missing.forEach((item, amount) -> out.add(new Missing(item, amount)));
        return out;
    }

    /**
     * 基地版缺口报告（0.3.4alpha9 合成失败聊天池）：材料来源 = 居民背包 + 基地容器可用物品。
     *
     * <p>只报「仓库现有材料都无法合成」的直接材料：某样直接材料仓库里有 / 能靠仓库材料再合成，
     * 就不报；不能合成时才报这一样和还差的数量（不再往它的子材料里钻）。</p>
     */
    public static List<Missing> forBase(Level level, ResidentEntity resident, List<ItemStack> baseStacks,
                                        Item target, int count, int grid) {
        RecipeHolder<CraftingRecipe> recipe = findRecipe(level, target, grid);
        if (recipe == null) {
            return List.of();
        }
        int perCraft = Math.max(1, recipe.value().getResultItem(level.registryAccess()).getCount());
        int batches = (Math.max(1, count) + perCraft - 1) / perCraft;
        List<ItemStack> pool = new ArrayList<>();
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (!ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = resident.inventory().getItem(slot);
            if (!stack.isEmpty()) {
                pool.add(stack.copy());
            }
        }
        for (ItemStack stack : baseStacks) {
            if (!stack.isEmpty()
                    && com.worldplayers.resident.base.BaseItemRules.isTakeAllowed(level, stack)) {
                pool.add(stack.copy());
            }
        }
        Map<Item, Integer> missing = new LinkedHashMap<>();
        for (Ingredient ingredient : recipe.value().getIngredients()) {
            if (ingredient.isEmpty()) {
                continue;
            }
            int need = batches;
            int have = 0;
            for (ItemStack stack : pool) {
                if (!stack.isEmpty() && ingredient.test(stack)) {
                    have += stack.getCount();
                }
            }
            int direct = Math.min(have, need);
            if (direct > 0) {
                consume(pool, ingredient, direct);
            }
            if (direct >= need) {
                continue;
            }
            int lack = need - direct;
            List<ItemStack> copy = new ArrayList<>(pool.size());
            for (ItemStack stack : pool) {
                copy.add(stack.copy());
            }
            if (!ResidentCrafting.plan(level, copy, ingredient::test, lack,
                    ResidentCrafting.DEFAULT_DEPTH, grid).isEmpty()) {
                // 仓库材料还能把它做出来 → 不算缺这样
                continue;
            }
            ItemStack[] options = ingredient.getItems();
            if (options.length == 0) {
                continue;
            }
            missing.merge(options[0].getItem(), lack, Integer::sum);
        }
        List<Missing> out = new ArrayList<>(missing.size());
        missing.forEach((item, amount) -> out.add(new Missing(item, amount)));
        return out;
    }

    private static void consume(List<ItemStack> pool, Ingredient ingredient, int amount) {
        int left = amount;
        for (ItemStack stack : pool) {
            if (left <= 0) {
                return;
            }
            if (!stack.isEmpty() && ingredient.test(stack)) {
                int take = Math.min(left, stack.getCount());
                stack.shrink(take);
                left -= take;
            }
        }
    }

    private static Map<Item, Integer> stock(ResidentInventory inventory) {
        Map<Item, Integer> stock = new LinkedHashMap<>();
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (!ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                stock.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        return stock;
    }

    private static RecipeHolder<CraftingRecipe> findRecipe(Level level, Item item, int grid) {
        for (RecipeHolder<CraftingRecipe> holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            CraftingRecipe recipe = holder.value();
            if (!(recipe instanceof ShapedRecipe) && !(recipe instanceof ShapelessRecipe)) {
                continue;
            }
            if (!recipe.canCraftInDimensions(grid, grid)) {
                continue;
            }
            if (recipe.getResultItem(level.registryAccess()).is(item)) {
                return holder;
            }
        }
        return null;
    }

    private CraftShortfall() {
    }
}
