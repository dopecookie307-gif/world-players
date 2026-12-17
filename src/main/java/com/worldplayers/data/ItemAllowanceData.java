package com.worldplayers.data;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 物品允许（Item Allowance）全局策略（基地阶段 2，2026-12-15 晚）。
 *
 * <p>主人 2026-12-15 晚定稿的语义：</p>
 * <ul>
 *   <li><b>物品</b>：黑名单 = 居民不准从基地容器拿走这些物品；白名单 = 居民只能拿走名单里的物品。
 *       空白名单 = 全部禁止（拿不走任何东西）。</li>
 *   <li><b>食物</b>：黑名单 = 名单内的食物不算食物；白名单 = 只有名单内的食物算食物。
 *       不算食物 = 不会被吃、不会被社交当食物、存取时当普通物品。</li>
 * </ul>
 *
 * <p>全局一份、所有玩家共通（主人定），存主世界 SavedData；数据改动由客户端把全部名单发上来后整体替换。</p>
 */
public class ItemAllowanceData extends SavedData {
    private static final String DATA_NAME = "worldplayers_item_allowance";
    private static final String TAG_ITEM_WHITELIST = "ItemWhitelist";
    private static final String TAG_ITEM_IDS = "ItemIds";
    private static final String TAG_FOOD_WHITELIST = "FoodWhitelist";
    private static final String TAG_FOOD_IDS = "FoodIds";

    /** 默认物品黑名单（主人 2026-12-15 晚定）。 */
    public static final List<String> DEFAULT_ITEMS = List.of(
        "minecraft:leather",
        "minecraft:netherite_ingot",
        "minecraft:copper_ingot",
        "minecraft:iron_ingot",
        "minecraft:diamond");

    /** 默认食物黑名单：金苹果 / 附魔金苹果 / 腐肉 / 毒马铃薯 / 河豚 / 蜘蛛眼 + 所有原版生鱼与生肉。 */
    public static final List<String> DEFAULT_FOODS = List.of(
        "minecraft:golden_apple",
        "minecraft:enchanted_golden_apple",
        "minecraft:rotten_flesh",
        "minecraft:poisonous_potato",
        "minecraft:pufferfish",
        "minecraft:spider_eye",
        "minecraft:cod",
        "minecraft:salmon",
        "minecraft:tropical_fish",
        "minecraft:beef",
        "minecraft:porkchop",
        "minecraft:chicken",
        "minecraft:mutton",
        "minecraft:rabbit");

    private boolean itemWhitelist;
    private final Set<String> itemIds = new LinkedHashSet<>();
    private boolean foodWhitelist;
    private final Set<String> foodIds = new LinkedHashSet<>();

    public ItemAllowanceData() {
        this.itemIds.addAll(DEFAULT_ITEMS);
        this.foodIds.addAll(DEFAULT_FOODS);
    }

    /** 存主世界；任何维度的 ServerLevel 都拿同一份。 */
    public static ItemAllowanceData get(ServerLevel anyLevel) {
        ServerLevel overworld = anyLevel.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(ItemAllowanceData::new, ItemAllowanceData::load), DATA_NAME);
    }

    public boolean itemWhitelist() {
        return this.itemWhitelist;
    }

    public List<String> itemIds() {
        return List.copyOf(this.itemIds);
    }

    public boolean foodWhitelist() {
        return this.foodWhitelist;
    }

    public List<String> foodIds() {
        return List.copyOf(this.foodIds);
    }

    /** 物品黑 / 白名单判定（id 字符串，方便纯逻辑单测）。 */
    public boolean isTakeAllowedId(@Nullable String itemId) {
        return allows(this.itemWhitelist, this.itemIds, itemId);
    }

    /** 食物黑 / 白名单判定：true = 这个物品可以当食物。 */
    public boolean isFoodAllowedId(@Nullable String foodId) {
        return allows(this.foodWhitelist, this.foodIds, foodId);
    }

    public boolean isTakeAllowed(Item item) {
        return item != null && this.isTakeAllowedId(idOf(item));
    }

    public boolean isFoodAllowed(Item item) {
        return item != null && this.isFoodAllowedId(idOf(item));
    }

    public boolean isTakeAllowed(ItemStack stack) {
        return !stack.isEmpty() && this.isTakeAllowed(stack.getItem());
    }

    public boolean isFoodAllowed(ItemStack stack) {
        return !stack.isEmpty() && this.isFoodAllowed(stack.getItem());
    }

    private static boolean allows(boolean whitelist, Set<String> ids, @Nullable String id) {
        if (id == null || id.isBlank()) {
            return true;
        }
        return whitelist ? ids.contains(id) : !ids.contains(id);
    }

    @Nullable
    private static String idOf(Item item) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        return key == null ? null : key.toString();
    }

    /**
     * 整体替换两份策略（客户端保存时用）。
     *
     * @return true = 真的有变化（调用方据此决定是否 setDirty；本方法已经处理 dirty）
     */
    public boolean update(boolean newItemWhitelist, List<String> newItemIds,
                          boolean newFoodWhitelist, List<String> newFoodIds) {
        LinkedHashSet<String> items = normalize(newItemIds);
        LinkedHashSet<String> foods = normalize(newFoodIds);
        boolean changed = this.itemWhitelist != newItemWhitelist
            || !this.itemIds.equals(items)
            || this.foodWhitelist != newFoodWhitelist
            || !this.foodIds.equals(foods);
        if (!changed) {
            return false;
        }
        this.itemWhitelist = newItemWhitelist;
        this.foodWhitelist = newFoodWhitelist;
        this.itemIds.clear();
        this.itemIds.addAll(items);
        this.foodIds.clear();
        this.foodIds.addAll(foods);
        this.setDirty();
        return true;
    }

    /** 规范化 id：只保留合法 ResourceLocation（不要求当前注册表里有，模组卸载后的旧 id 不会崩）。 */
    private static LinkedHashSet<String> normalize(List<String> raw) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (raw == null) {
            return out;
        }
        for (String value : raw) {
            if (value == null || value.isBlank()) {
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(value.strip().toLowerCase(Locale.ROOT));
            if (id != null) {
                out.add(id.toString());
            }
        }
        return out;
    }

    private static List<String> readIds(CompoundTag tag, String key) {
        List<String> out = new ArrayList<>();
        ListTag list = tag.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            out.add(list.getString(i));
        }
        return out;
    }

    private static void writeIds(CompoundTag tag, String key, Set<String> ids) {
        ListTag list = new ListTag();
        for (String id : ids) {
            list.add(net.minecraft.nbt.StringTag.valueOf(id));
        }
        tag.put(key, list);
    }

    public static ItemAllowanceData load(CompoundTag tag, HolderLookup.Provider registries) {
        ItemAllowanceData data = new ItemAllowanceData();
        if (tag.contains(TAG_ITEM_WHITELIST) || tag.contains(TAG_ITEM_IDS)) {
            data.itemWhitelist = tag.getBoolean(TAG_ITEM_WHITELIST);
            data.itemIds.clear();
            data.itemIds.addAll(normalize(readIds(tag, TAG_ITEM_IDS)));
        }
        if (tag.contains(TAG_FOOD_WHITELIST) || tag.contains(TAG_FOOD_IDS)) {
            data.foodWhitelist = tag.getBoolean(TAG_FOOD_WHITELIST);
            data.foodIds.clear();
            data.foodIds.addAll(normalize(readIds(tag, TAG_FOOD_IDS)));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean(TAG_ITEM_WHITELIST, this.itemWhitelist);
        writeIds(tag, TAG_ITEM_IDS, this.itemIds);
        tag.putBoolean(TAG_FOOD_WHITELIST, this.foodWhitelist);
        writeIds(tag, TAG_FOOD_IDS, this.foodIds);
        return tag;
    }
}
