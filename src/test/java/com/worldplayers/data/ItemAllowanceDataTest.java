package com.worldplayers.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 物品允许（Item Allowance）全局策略的纯逻辑回归（阶段 2，0.3.4alpha7）。 */
class ItemAllowanceDataTest {

    @Test
    void defaultItemBlacklistBlocksOnlyTheListedItems() {
        ItemAllowanceData data = new ItemAllowanceData();
        assertFalse(data.itemWhitelist());
        assertFalse(data.isTakeAllowedId("minecraft:leather"));
        assertFalse(data.isTakeAllowedId("minecraft:netherite_ingot"));
        assertFalse(data.isTakeAllowedId("minecraft:copper_ingot"));
        assertFalse(data.isTakeAllowedId("minecraft:iron_ingot"));
        assertFalse(data.isTakeAllowedId("minecraft:diamond"));
        // 新默认不再禁用金锭
        assertTrue(data.isTakeAllowedId("minecraft:gold_ingot"));
        assertTrue(data.isTakeAllowedId("minecraft:bread"));
    }

    @Test
    void defaultFoodBlacklistCoversTheListedFoodsAndAllRawMeatFish() {
        ItemAllowanceData data = new ItemAllowanceData();
        assertFalse(data.foodWhitelist());
        for (String id : List.of(
                "minecraft:golden_apple", "minecraft:enchanted_golden_apple",
                "minecraft:rotten_flesh", "minecraft:poisonous_potato",
                "minecraft:pufferfish", "minecraft:spider_eye",
                "minecraft:cod", "minecraft:salmon", "minecraft:tropical_fish",
                "minecraft:beef", "minecraft:porkchop", "minecraft:chicken",
                "minecraft:mutton", "minecraft:rabbit")) {
            assertFalse(data.isFoodAllowedId(id), id + " 默认应在食物黑名单里");
        }
        assertTrue(data.isFoodAllowedId("minecraft:bread"));
        assertTrue(data.isFoodAllowedId("minecraft:apple"));
    }

    @Test
    void emptyWhitelistBlocksEverythingInThatCategory() {
        ItemAllowanceData data = new ItemAllowanceData();
        data.update(true, List.of(), true, List.of());
        assertTrue(data.itemWhitelist());
        assertTrue(data.foodWhitelist());
        assertFalse(data.isTakeAllowedId("minecraft:iron_ingot"));
        assertFalse(data.isTakeAllowedId("minecraft:bread"));
        assertFalse(data.isFoodAllowedId("minecraft:bread"));
        assertFalse(data.isFoodAllowedId("minecraft:golden_apple"));
    }

    @Test
    void whitelistAllowsOnlyListedIds() {
        ItemAllowanceData data = new ItemAllowanceData();
        data.update(true, List.of("minecraft:iron_ingot", "minecraft:bread"),
            false, List.of("minecraft:golden_apple"));
        assertTrue(data.isTakeAllowedId("minecraft:iron_ingot"));
        assertTrue(data.isTakeAllowedId("minecraft:bread"));
        assertFalse(data.isTakeAllowedId("minecraft:diamond"));
        // 食物是黑名单模式、只禁金苹果：面包照常算食物
        assertFalse(data.isFoodAllowedId("minecraft:golden_apple"));
        assertTrue(data.isFoodAllowedId("minecraft:bread"));
    }

    @Test
    void updateNormalizesAndDropsInvalidIds() {
        ItemAllowanceData data = new ItemAllowanceData();
        data.update(false, List.of("not a valid id", "MINECRAFT:IRON_INGOT", "minecraft:iron_ingot"),
            false, List.of());
        assertFalse(data.isTakeAllowedId("minecraft:iron_ingot"));
        // 空食物黑名单：全部放行
        assertTrue(data.isFoodAllowedId("minecraft:golden_apple"));
    }
}
