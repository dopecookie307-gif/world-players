package com.worldplayers.resident;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

/**
 * 居民的「工作台 2×2 手搓」能力（v0.2.2）。
 *
 * <h3>不用硬编码任何物品</h3>
 * <p>所有配方都现场从 {@link RecipeType#CRAFTING} 里查，并且只认**能在 2×2 里摆下**的
 * {@link ShapedRecipe} / {@link ShapelessRecipe} —— 也就是说：原版的木板、木棍、火把、
 * 工作台、箱子……以及以后任何模组加的 2×2 有序/无序配方，居民天生就会，不需要改代码。</p>
 *
 * <p>「当前只做火把」只是**触发条件**层面的限制（见 {@code ResidentCraftingGoal}）：
 * 计划器的目标物是参数，以后想接区域划分/工作日程，直接把目标换成别的东西即可。</p>
 *
 * <h3>计划 vs 执行</h3>
 * <ul>
 *   <li>{@link #planTorch} / {@link #plan} 只做**纸面推演**：盘一下背包里的物品够不够，
 *       不够就往回找子配方（原木 → 木板 → 木棍 → 火把这种链式合成会自动串起来），
 *       返回按顺序执行的步骤表；背包一点都不会动。</li>
 *   <li>{@link #execute} 才真正扣材料、把成品放进**主手**（主人要求：合成完的成品先拿在手上，
 *       之后就当普通物品，谁有优先级谁把它挤下去）。</li>
 * </ul>
 */
public final class ResidentCrafting {
    /**
     * 链式合成的最大回溯深度。
     *
     * <p>0.3.4alpha2（基地阶段 0）从 4 加大到 6：铁锭 ↔ 铁粒、原木 → 木板 → 木棍 → 工具这类
     * 多级链以前会在第 4 层就断掉，做不出 3×3 的装备。</p>
     */
    public static final int DEFAULT_DEPTH = 6;

    /** 居民原有能力：不依赖工作台的 2×2 手搓网格（闲逛插火把还在用）。 */
    public static final int GRID_HAND = 2;
    /** 依赖工作台的 3×3 网格（基地阶段 0 新增）。 */
    public static final int GRID_WORKBENCH = 3;

    /**
     * 一步合成：配方 + 这一步要消耗的材料 + 产物。
     *
     * @param needsWorkbench 这条配方摆不进 2×2（必须靠工作台的 3×3），执行前要有工作台
     */
    public record Step(RecipeHolder<CraftingRecipe> recipe, List<Ingredient> ingredients, ItemStack result,
                       boolean needsWorkbench) {
        @Override
        public String toString() {
            return recipe.id() + " -> " + result + (needsWorkbench ? " [3x3]" : "");
        }
    }

    /** 步骤表里有没有「必须 3×3」的步骤（有就必须站在工作台旁）。 */
    public static boolean needsWorkbench(List<Step> steps) {
        for (Step step : steps) {
            if (step.needsWorkbench()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 给「火把」做一个执行计划。
     *
     * <p>顺序永远是**先决步骤在前**：例如背包里只有原木时，计划是
     * 「原木→木板」「木板→木棍」「木棍+煤→火把」三步，居民一秒做一步。</p>
     *
     * @return 空列表 = 现有材料做不出来（不包含"背包里已经有火把"的情况，那个走 {@code hasTorch}）
     */
    public static List<Step> planTorch(Level level, ResidentEntity resident) {
        return plan(level, resident, stack -> stack.is(net.minecraft.world.item.Items.TORCH), 1, DEFAULT_DEPTH);
    }

    /**
     * 通用 2×2 计划器：在不动背包的前提下，算出「凑出 {@code count} 个符合 {@code target} 的物品」的步骤表。
     *
     * @param target 目标物品的判定（例如 {@code stack -> stack.is(Items.TORCH)}）
     * @param count  需要几个
     * @param depth  回溯深度（{@link #DEFAULT_DEPTH}）
     */
    public static List<Step> plan(Level level, ResidentEntity resident, Predicate<ItemStack> target,
                                  int count, int depth) {
        return plan(level, resident, target, count, depth, GRID_HAND);
    }

    /**
     * 通用计划器：{@code grid = 3} 时允许 3×3 配方（必须配工作台），{@code grid = 2} 时只做手搓。
     *
     * <p>1.21.1 的 {@code canCraftInDimensions(3,3)} 天然覆盖 1×1 / 2×2，所以 3×3 计划器
     * 同时能算出「先手搓木板、再在工作台上做剑」这种混合链。</p>
     *
     * @param grid 合成网格边长（{@link #GRID_HAND} / {@link #GRID_WORKBENCH}）
     */
    public static List<Step> plan(Level level, ResidentEntity resident, Predicate<ItemStack> target,
                                  int count, int depth, int grid) {
        return plan(level, snapshot(resident.inventory()), target, count, depth, grid);
    }

    /**
     * 用一份**现成的物品快照**做计划（基地阶段 3：把基地容器里的材料也当成可用来源）。
     *
     * @param snapshot 可用物品（会被拷贝，不会改调用者的表）
     */
    public static List<Step> plan(Level level, List<ItemStack> snapshot, Predicate<ItemStack> target,
                                  int count, int depth, int grid) {
        List<ItemStack> trial = copy(snapshot);
        List<Step> steps = new ArrayList<>();
        return ensure(level, trial, target, count, depth, steps, grid) ? steps : List.of();
    }

    /**
     * 递归：确保 {@code snapshot} 里至少有 {@code count} 个满足 {@code target} 的物品。
     *
     * <p>先看现有；不够就找一条「产物符合目标」的 2×2 配方，把它的每个材料也递归凑齐
     * （材料同样可以靠别的配方现做），然后把这一步追加到步骤表末尾 —— 所以执行顺序天然是先决在前。</p>
     */
    private static boolean ensure(Level level, List<ItemStack> snapshot, Predicate<ItemStack> target,
                                  int count, int depth, List<Step> steps, int grid) {
        if (countMatching(snapshot, target) >= count) {
            return true;
        }
        if (depth <= 0) {
            return false;
        }
        for (RecipeHolder<CraftingRecipe> holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            CraftingRecipe recipe = holder.value();
            // 只认玩家能摆下的有序/无序合成；染料、地图复制、烟花这类特殊配方一律跳过
            if (!(recipe instanceof ShapedRecipe) && !(recipe instanceof ShapelessRecipe)) {
                continue;
            }
            if (!recipe.canCraftInDimensions(grid, grid)) {
                continue;
            }
            ItemStack result = recipe.getResultItem(level.registryAccess()).copy();
            if (result.isEmpty() || !target.test(result)) {
                continue;
            }
            List<ItemStack> trial = copy(snapshot);
            List<Step> local = new ArrayList<>();
            boolean ok = true;
            // 0.3.4alpha4：多批量合成 —— 一次配方做一批，不够 count 就继续做同一批，
            // 直到数量够（12 个丛林告示牌 = 同一条「6 木板 + 1 木棍 → 3 告示牌」做 4 次）。
            // 以前只做 1 批、不够就判失败，所以命令 12 个告示牌会说「缺木板和木棍」（其实背包里有原木）。
            while (countMatching(trial, target) < count) {
                List<Ingredient> used = new ArrayList<>();
                boolean batchOk = true;
                for (Ingredient ingredient : recipe.getIngredients()) {
                    if (ingredient.isEmpty()) {
                        continue;
                    }
                    if (!ensure(level, trial, ingredient, 1, depth - 1, local, grid)) {
                        batchOk = false;
                        break;
                    }
                    if (!consumeOne(trial, ingredient)) {
                        batchOk = false;
                        break;
                    }
                    used.add(ingredient);
                }
                if (!batchOk) {
                    ok = false;
                    break;
                }
                // addToSnapshot 会改传入的栈（扣掉已放进去的数量），所以每次传拷贝
                addToSnapshot(trial, result.copy());
                local.add(new Step(holder, List.copyOf(used), result.copy(),
                    !recipe.canCraftInDimensions(GRID_HAND, GRID_HAND)));
            }
            if (!ok) {
                continue;
            }
            // v0.2.7 修复：递归出来的子步骤会消耗材料、产出中间产物，这些变化必须**写回调用者的快照**，
            // 否则上一层拿到的还是原样的材料表 —— 会出现"推演里已经做出木板，外层却扣不到木板"，
            // 导致任何需要两步以上的链式合成（原木→木板→木棍→火把、煤块→煤→火把）永远算出 0 步。
            snapshot.clear();
            for (ItemStack stack : trial) {
                snapshot.add(stack.copy());
            }
            steps.addAll(local);
            return true;
        }
        return false;
    }

    /** 按计划执行一步：扣材料 → 成品放进主手（原来的主手物品塞回背包或掉在地上）。 */
    public static boolean execute(ResidentEntity resident, Step step) {
        if (!consumeIngredients(resident, step)) {
            return false;
        }
        ResidentInventory inventory = resident.inventory();
        ItemStack previous = inventory.getItem(ResidentInventory.MAIN_HAND).copy();
        inventory.setItem(ResidentInventory.MAIN_HAND, step.result().copy());
        if (!previous.isEmpty()) {
            ItemStack rest = inventory.addItem(previous);
            if (!rest.isEmpty()) {
                resident.spawnAtLocation(rest);
            }
        }
        return true;
    }

    /**
     * 按计划执行一步，成品**直接进背包**（0.3.4 alpha2，基地阶段 0 的 `/worldplayers craft` 用）。
     *
     * <p>和 {@link #execute} 的区别只有产物放哪儿：命令场景不该把居民主手的工具挤掉。</p>
     */
    public static boolean executeToInventory(ResidentEntity resident, Step step) {
        if (!consumeIngredients(resident, step)) {
            return false;
        }
        ResidentInventory inventory = resident.inventory();
        ItemStack rest = inventory.addItem(step.result().copy());
        if (!rest.isEmpty()) {
            resident.spawnAtLocation(rest);
        }
        return true;
    }

    private static boolean consumeIngredients(ResidentEntity resident, Step step) {
        ResidentInventory inventory = resident.inventory();
        for (Ingredient ingredient : step.ingredients()) {
            if (!consumeOne(inventory, ingredient)) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------
    // 背包快照 / 材料计数
    // ------------------------------------------------------------------

    private static List<ItemStack> snapshot(ResidentInventory inventory) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (!ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                stacks.add(stack.copy());
            }
        }
        return stacks;
    }

    private static List<ItemStack> copy(List<ItemStack> snapshot) {
        List<ItemStack> copy = new ArrayList<>(snapshot.size());
        for (ItemStack stack : snapshot) {
            copy.add(stack.copy());
        }
        return copy;
    }

    private static int countMatching(List<ItemStack> snapshot, Predicate<ItemStack> target) {
        int total = 0;
        for (ItemStack stack : snapshot) {
            if (target.test(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** 从快照里消耗一个满足材料的物品（每种材料按 1 个算，重复材料会分别消耗）。 */
    private static boolean consumeOne(List<ItemStack> snapshot, Ingredient ingredient) {
        for (ItemStack stack : snapshot) {
            if (stack.isEmpty() || !ingredient.test(stack)) {
                continue;
            }
            stack.shrink(1);
            return true;
        }
        return false;
    }

    /**
     * 从**真实**背包里消耗一个满足材料的物品。
     *
     * <p>直接改手上/槽位里的那份 stack 再 {@code setChanged()}，避免每扣一个都走一遍
     * {@code setItemSlot} 的装备音效/装备事件。</p>
     */
    private static boolean consumeOne(ResidentInventory inventory, Ingredient ingredient) {
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (!ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || !ingredient.test(stack)) {
                continue;
            }
            stack.shrink(1);
            if (stack.isEmpty()) {
                inventory.setItem(slot, ItemStack.EMPTY);
            } else {
                inventory.setChanged();
            }
            return true;
        }
        return false;
    }

    private static void addToSnapshot(List<ItemStack> snapshot, ItemStack result) {
        for (ItemStack stack : snapshot) {
            if (ItemStack.isSameItemSameComponents(stack, result) && stack.getCount() < stack.getMaxStackSize()) {
                int moved = Math.min(result.getCount(), stack.getMaxStackSize() - stack.getCount());
                stack.grow(moved);
                result.shrink(moved);
                if (result.isEmpty()) {
                    return;
                }
            }
        }
        if (!result.isEmpty()) {
            snapshot.add(result.copy());
        }
    }

    private ResidentCrafting() {
    }
}
