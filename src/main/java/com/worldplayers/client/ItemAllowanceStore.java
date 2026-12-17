package com.worldplayers.client;

import com.worldplayers.network.ItemAllowanceRequestPayload;
import com.worldplayers.network.ItemAllowanceSavePayload;
import java.util.List;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 客户端缓存：物品允许（Item Allowance）策略（阶段 2，2026-12-15 晚）。
 *
 * <p>服务端在登录 / 打开页面 / 有人保存后发 {@code ItemAllowanceSyncPayload}，
 * 这里保存全玩家共通的当前策略；页面保存后先本地更新，再等服务端广播。</p>
 */
public final class ItemAllowanceStore {
    private static volatile boolean itemWhitelist;
    private static volatile List<String> itemIds = List.of();
    private static volatile boolean foodWhitelist;
    private static volatile List<String> foodIds = List.of();

    public static void set(boolean newItemWhitelist, List<String> newItemIds,
                           boolean newFoodWhitelist, List<String> newFoodIds) {
        itemWhitelist = newItemWhitelist;
        itemIds = newItemIds == null ? List.of() : List.copyOf(newItemIds);
        foodWhitelist = newFoodWhitelist;
        foodIds = newFoodIds == null ? List.of() : List.copyOf(newFoodIds);
    }

    public static void clear() {
        itemWhitelist = false;
        itemIds = List.of();
        foodWhitelist = false;
        foodIds = List.of();
    }

    public static void request() {
        PacketDistributor.sendToServer(ItemAllowanceRequestPayload.INSTANCE);
    }

    /** 保存整份策略（服务端会广播给所有玩家）。 */
    public static void save(boolean newItemWhitelist, List<String> newItemIds,
                            boolean newFoodWhitelist, List<String> newFoodIds) {
        set(newItemWhitelist, newItemIds, newFoodWhitelist, newFoodIds);
        PacketDistributor.sendToServer(new ItemAllowanceSavePayload(
            newItemWhitelist, List.copyOf(newItemIds),
            newFoodWhitelist, List.copyOf(newFoodIds)));
    }

    public static boolean itemWhitelist() {
        return itemWhitelist;
    }

    public static List<String> itemIds() {
        return itemIds;
    }

    public static boolean foodWhitelist() {
        return foodWhitelist;
    }

    public static List<String> foodIds() {
        return foodIds;
    }

    private ItemAllowanceStore() {
    }
}
