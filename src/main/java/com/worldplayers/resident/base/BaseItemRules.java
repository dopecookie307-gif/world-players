package com.worldplayers.resident.base;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.ranch.RanchType;
import com.worldplayers.resident.tree.TreeSpecies;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.Tags;

/**
 * 基地存取规则（基地阶段 3，2026-12-15）。
 *
 * <p>纯判定：该存什么 / 该留什么 / 该拿什么；真正走路和开箱在 {@code ResidentBaseAccessGoal}。
 * 这里不碰网络 / UI，条目口径照 23 号文档 §3.3~3.6 与 25 号任务单。</p>
 */
public final class BaseItemRules {

    /** 工具种类（同种类只留最优的一把）。 */
    public enum ToolCategory {
        AXE, PICKAXE, SHOVEL, HOE, SWORD, SHEARS, FISHING_ROD, BOW, CROSSBOW, KNIFE
    }

    private static final TagKey<Item> C_TOOLS_AXE = cTag("tools/axe");
    private static final TagKey<Item> C_TOOLS_PICKAXE = cTag("tools/pickaxe");
    private static final TagKey<Item> C_TOOLS_SHOVEL = cTag("tools/shovel");
    private static final TagKey<Item> C_TOOLS_HOE = cTag("tools/hoe");
    private static final TagKey<Item> C_TOOLS_SWORD = cTag("tools/sword");
    /** 模组菜刀（农夫乐事 / 森罗物语等，0.3.4alpha9）：牧场宰杀 / 存取保留用。 */
    private static final TagKey<Item> C_TOOLS_KNIFE = cTag("tools/knife");

    // ------------------------------------------------------------------
    // 物品允许（Item Allowance）
    // ------------------------------------------------------------------

    /** 居民能不能从基地容器拿走这个物品（黑 / 白名单规则见 {@code ItemAllowanceData}）。 */
    public static boolean isTakeAllowed(net.minecraft.world.level.Level level, ItemStack stack) {
        return !stack.isEmpty()
            && com.worldplayers.domain.service.ItemAllowanceService.isTakeAllowed(level, stack);
    }

    public static boolean isTakeAllowed(net.minecraft.world.level.Level level, Item item) {
        return com.worldplayers.domain.service.ItemAllowanceService.isTakeAllowed(level, item);
    }

    // ------------------------------------------------------------------
    // 物品分类
    // ------------------------------------------------------------------

    public static boolean isShield(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof ShieldItem;
    }

    /** 只认 #minecraft:arrows（荧光箭算），药水箭按垃圾处理。 */
    public static boolean isArrow(ItemStack stack) {
        return !stack.isEmpty() && stack.is(ItemTags.ARROWS) && !stack.is(Items.TIPPED_ARROW);
    }

    public static boolean isFirework(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Items.FIREWORK_ROCKET);
    }

    public static boolean isTotem(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Items.TOTEM_OF_UNDYING);
    }

    public static boolean isFood(net.minecraft.world.level.Level level, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        FoodProperties food = stack.get(DataComponents.FOOD);
        return food != null && food.nutrition() >= 1
            && com.worldplayers.domain.service.ItemAllowanceService.isFoodAllowed(level, stack);
    }

    /** 食物分数：饥饿值 + 饱和度 / 2（饱和度为 FoodProperties#saturation 字段）。 */
    public static float foodScore(ItemStack stack) {
        FoodProperties food = stack.get(DataComponents.FOOD);
        return food == null ? 0.0F : food.nutrition() + food.saturation() / 2.0F;
    }

    public static boolean isBucket(ItemStack stack) {
        return !stack.isEmpty()
            && (stack.is(Items.BUCKET) || stack.is(Items.WATER_BUCKET)
                || stack.is(Tags.Items.BUCKETS) || stack.is(Tags.Items.BUCKETS_EMPTY));
    }

    public static boolean isWaterBucket(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(Items.WATER_BUCKET) || stack.is(Tags.Items.BUCKETS_WATER));
    }

    @Nullable
    public static EquipmentSlot armorSlot(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        EquipmentSlot slot = ResidentInventory.equipmentSlotFor(stack);
        if (slot == null || slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND) {
            return null;
        }
        return slot;
    }

    public static boolean isArmor(ItemStack stack) {
        return armorSlot(stack) != null;
    }

    public static boolean isNetherite(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id != null && id.getPath().startsWith("netherite_");
    }

    /** 是不是模组菜刀（{@code #c:tools/knife}）：只当工具，不当攻击武器（0.3.4alpha12）。 */
    public static boolean isKnife(ItemStack stack) {
        return !stack.isEmpty() && stack.is(C_TOOLS_KNIFE);
    }

    @Nullable
    public static ToolCategory toolCategory(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        Item item = stack.getItem();
        if (item instanceof AxeItem || stack.is(ItemTags.AXES) || stack.is(C_TOOLS_AXE)) {
            return ToolCategory.AXE;
        }
        if (item instanceof PickaxeItem || stack.is(ItemTags.PICKAXES) || stack.is(C_TOOLS_PICKAXE)) {
            return ToolCategory.PICKAXE;
        }
        if (item instanceof ShovelItem || stack.is(ItemTags.SHOVELS) || stack.is(C_TOOLS_SHOVEL)) {
            return ToolCategory.SHOVEL;
        }
        if (item instanceof HoeItem || stack.is(ItemTags.HOES) || stack.is(C_TOOLS_HOE)) {
            return ToolCategory.HOE;
        }
        // 菜刀先于剑判定：不少模组刀同时带 #c:tools/sword，不能让剑抢先命中（0.3.4alpha12）
        if (stack.is(C_TOOLS_KNIFE)) {
            return ToolCategory.KNIFE;
        }
        if (item instanceof SwordItem || stack.is(ItemTags.SWORDS) || stack.is(C_TOOLS_SWORD)) {
            return ToolCategory.SWORD;
        }
        if (item instanceof ShearsItem || stack.is(Tags.Items.TOOLS_SHEAR)) {
            return ToolCategory.SHEARS;
        }
        if (item instanceof FishingRodItem || stack.is(Tags.Items.TOOLS_FISHING_ROD)) {
            return ToolCategory.FISHING_ROD;
        }
        if (item instanceof BowItem || stack.is(Tags.Items.TOOLS_BOW)) {
            return ToolCategory.BOW;
        }
        if (item instanceof CrossbowItem || stack.is(Tags.Items.TOOLS_CROSSBOW)) {
            return ToolCategory.CROSSBOW;
        }
        return null;
    }

    /**
     * 该工作区需要的工具类别（基地阶段 4 工具检查链，0.3.4alpha9）。
     *
     * <p>牧场：剪刀（菜刀只拿不合成、剑走取剑那一步）→ 这里只列剪刀；
     * 树场：斧；渔场：钓竿；挖掘：镐 + 铲 + 斧；农田：锄；填充 / 自订 / 基地：无硬性工具需求。</p>
     */
    public static List<ToolCategory> requiredTools(@Nullable WorkZone zone) {
        if (zone == null) {
            return List.of();
        }
        // 0.3.4alpha12：只有「绵羊 + 勾选剪毛」才需要剪刀（牛 / 猪 / 鸡不需要）
        if (zone.isRanch()) {
            return zone.ranchType().canShear() && zone.animalShear()
                ? List.of(ToolCategory.SHEARS) : List.of();
        }
        if (zone.isTreeFarm()) {
            return List.of(ToolCategory.AXE);
        }
        if (zone.isFishery()) {
            return List.of(ToolCategory.FISHING_ROD);
        }
        if (zone.isMine()) {
            return List.of(ToolCategory.PICKAXE, ToolCategory.SHOVEL, ToolCategory.AXE);
        }
        if (WorkZone.TYPE_FARM.equals(zone.type())) {
            return List.of(ToolCategory.HOE);
        }
        return List.of();
    }

    /** 牧场是否需要摸一把菜刀（只从仓库拿现成的，不主动合成）。 */
    public static boolean ranchWantsKnife(@Nullable WorkZone zone) {
        return zone != null && zone.isRanch();
    }

    /** 牧场饲料候选（牛羊小麦 / 猪胡萝卜土豆甜菜根 / 鸡四种种子）。非牧场 / 未知类型为空。 */
    public static List<Item> ranchFeed(@Nullable WorkZone zone) {
        if (zone == null || !zone.isRanch()) {
            return List.of();
        }
        return switch (zone.ranchType()) {
            case COW, SHEEP -> List.of(Items.WHEAT);
            case PIG -> List.of(Items.CARROT, Items.POTATO, Items.BEETROOT);
            case CHICKEN -> List.of(Items.WHEAT_SEEDS, Items.MELON_SEEDS,
                Items.PUMPKIN_SEEDS, Items.BEETROOT_SEEDS);
        };
    }

    public static boolean isRangedWeapon(ItemStack stack) {
        ToolCategory category = toolCategory(stack);
        return category == ToolCategory.BOW || category == ToolCategory.CROSSBOW;
    }

    /** 工具等级：优先读 MINING_EFFICIENCY 属性，原版工具退回 Tier 的挖速。 */
    public static double toolEfficiency(ItemStack stack) {
        double attribute = 0.0D;
        for (var entry : stack.getAttributeModifiers().modifiers()) {
            if (entry.attribute().value() == Attributes.MINING_EFFICIENCY.value()) {
                attribute += entry.modifier().amount();
            }
        }
        if (attribute > 0.0D) {
            return attribute;
        }
        if (stack.getItem() instanceof TieredItem tiered) {
            return tiered.getTier().getSpeed();
        }
        return 0.0D;
    }

    public static int remainingDurability(ItemStack stack) {
        if (!stack.isDamageableItem()) {
            return Integer.MAX_VALUE;
        }
        return Math.max(0, stack.getMaxDamage() - stack.getDamageValue());
    }

    /** a 是否比 b 更值得保留（种类相同才比较）。 */
    public static boolean betterTool(ItemStack a, ItemStack b) {
        double ea = toolEfficiency(a);
        double eb = toolEfficiency(b);
        if (ea != eb) {
            return ea > eb;
        }
        return remainingDurability(a) > remainingDurability(b);
    }

    public static boolean isRelevant(net.minecraft.world.level.Level level, ItemStack stack) {
        return toolCategory(stack) != null
            || isShield(stack)
            || isArmor(stack)
            || isArrow(stack)
            || isFirework(stack)
            || isFood(level, stack)
            || isTotem(stack)
            || isBucket(stack);
    }

    /** 当前工作区需要的材料（树场指定树苗 / 牧场饲料 / 填充方块）。 */
    public static boolean isWorkMaterial(@Nullable WorkZone zone, ItemStack stack) {
        if (zone == null || stack.isEmpty()) {
            return false;
        }
        if (zone.isTreeFarm()) {
            TreeSpecies species = zone.species();
            return species.saplingItem() != null && stack.is(species.saplingItem());
        }
        if (zone.isRanch()) {
            RanchType type = zone.ranchType();
            return switch (type) {
                case COW, SHEEP -> stack.is(Items.WHEAT);
                case PIG -> stack.is(Items.CARROT) || stack.is(Items.POTATO) || stack.is(Items.BEETROOT);
                case CHICKEN -> stack.is(Items.WHEAT_SEEDS) || stack.is(Items.MELON_SEEDS)
                    || stack.is(Items.PUMPKIN_SEEDS) || stack.is(Items.BEETROOT_SEEDS);
            };
        }
        if (zone.isFill()) {
            Item item = itemForBlockId(zone.projectBlock());
            return item != null && stack.is(item);
        }
        return false;
    }

    @Nullable
    private static Item itemForBlockId(String blockId) {
        ResourceLocation id = blockId == null ? null : ResourceLocation.tryParse(blockId);
        if (id == null) {
            return null;
        }
        if (BuiltInRegistries.ITEM.containsKey(id)) {
            return BuiltInRegistries.ITEM.get(id);
        }
        if (BuiltInRegistries.BLOCK.containsKey(id)) {
            Block block = BuiltInRegistries.BLOCK.get(id);
            if (block != Blocks.AIR) {
                ItemStack stack = new ItemStack(block);
                return stack.isEmpty() ? null : stack.getItem();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 「存」：每格保留多少个（剩下的存进容器）
    // ------------------------------------------------------------------

    /**
     * 计算 41 槽背包里每格**应该留下**的数量。
     * <ul>
     *   <li>已穿装备（36~39）全部保留；</li>
     *   <li>工具 / 武器按种类留最优的一把；盾牌留 1、图腾留 1、桶留 1（优先水桶）；</li>
     *   <li>箭留至多 64、烟花留至多 64；工作材料保留；</li>
     *   <li>食物全部存（0）；其余一律当垃圾存。</li>
     * </ul>
     */
    public static int[] keepCounts(ResidentEntity resident, @Nullable WorkZone assignedWorkZone) {
        int[] keep = new int[ResidentInventory.SIZE];
        ResidentInventory inventory = resident.inventory();
        for (int slot = ResidentInventory.ARMOR_START;
             slot < ResidentInventory.ARMOR_START + ResidentInventory.ARMOR_COUNT; slot++) {
            keep[slot] = inventory.getItem(slot).getCount();
        }
        List<Integer> slots = orderedStorageSlots();

        Map<ToolCategory, Integer> bestTools = new EnumMap<>(ToolCategory.class);
        // 0.3.4alpha12：锄头只留给农田员工；其它员工带锄头时按普通物品存进基地
        boolean keepHoe = assignedWorkZone != null
            && WorkZone.TYPE_FARM.equals(assignedWorkZone.type());
        for (int slot : slots) {
            ItemStack stack = inventory.getItem(slot);
            ToolCategory category = toolCategory(stack);
            if (category == null || (category == ToolCategory.HOE && !keepHoe)) {
                continue;
            }
            Integer current = bestTools.get(category);
            if (current == null || betterTool(stack, inventory.getItem(current))) {
                bestTools.put(category, slot);
            }
        }
        for (int slot : bestTools.values()) {
            keep[slot] = inventory.getItem(slot).getCount();
        }

        int shields = 0;
        int totems = 0;
        int arrows = 0;
        int fireworks = 0;
        for (int slot : slots) {
            if (keep[slot] > 0) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            if (isShield(stack) && shields < 1) {
                keep[slot] = Math.min(stack.getCount(), 1 - shields);
                shields += keep[slot];
            } else if (isTotem(stack) && totems < 1) {
                keep[slot] = Math.min(stack.getCount(), 1 - totems);
                totems += keep[slot];
            } else if (isArrow(stack) && arrows < 64) {
                keep[slot] = Math.min(stack.getCount(), 64 - arrows);
                arrows += keep[slot];
            } else if (isFirework(stack) && fireworks < 64) {
                keep[slot] = Math.min(stack.getCount(), 64 - fireworks);
                fireworks += keep[slot];
            }
        }

        for (int slot : slots) {
            if (keep[slot] > 0) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && isWorkMaterial(assignedWorkZone, stack)) {
                keep[slot] = stack.getCount();
            }
        }

        int bestBucket = -1;
        boolean bestIsWater = false;
        for (int slot : slots) {
            if (keep[slot] > 0) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (!isBucket(stack)) {
                continue;
            }
            boolean water = isWaterBucket(stack);
            if (bestBucket < 0 || (water && !bestIsWater)) {
                bestBucket = slot;
                bestIsWater = water;
            }
        }
        if (bestBucket >= 0) {
            keep[bestBucket] = 1;
        }
        return keep;
    }

    /** 检查顺序：副手 → 主手 → 快捷栏 → 主背包（保留更顺手的东西）。 */
    private static List<Integer> orderedStorageSlots() {
        List<Integer> slots = new ArrayList<>();
        slots.add(ResidentInventory.OFFHAND);
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            slots.add(slot);
        }
        return slots;
    }

    /**
     * 背包满时能扔的「垃圾」= 存取物品表里没提到的、也不是合成材料 / 禁用资源的东西。
     * 只在背包真塞不下时才调，所以这里允许遍历配方。
     */
    public static boolean isJunk(ServerLevel level, ItemStack stack, @Nullable WorkZone assignedWorkZone) {
        if (stack.isEmpty()) {
            return false;
        }
        if (isRelevant(level, stack) || isWorkMaterial(assignedWorkZone, stack)
                || !isTakeAllowed(level, stack)) {
            return false;
        }
        for (RecipeHolder<CraftingRecipe> holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            CraftingRecipe recipe = holder.value();
            if (!(recipe instanceof ShapedRecipe) && !(recipe instanceof ShapelessRecipe)) {
                continue;
            }
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (!ingredient.isEmpty() && ingredient.test(stack)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static TagKey<Item> cTag(String path) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", path));
    }

    private BaseItemRules() {
    }
}
