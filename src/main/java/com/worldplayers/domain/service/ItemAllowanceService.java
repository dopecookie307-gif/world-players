package com.worldplayers.domain.service;

import com.worldplayers.data.ItemAllowanceData;
import com.worldplayers.network.ItemAllowanceSyncPayload;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 物品允许（Item Allowance）的唯一服务入口（基地阶段 2，2026-12-15 晚）。
 *
 * <p>规则判定 / 客户端同步 / 保存都走这里；{@code net/*Payload} 只委托本类。
 * 权限：主人定「全玩家共通」，所以这里不检查 OP。</p>
 */
public final class ItemAllowanceService {

    /** 物品能不能从基地容器拿走（非服务端环境一律放行，只有服务端会真正做存取判定）。 */
    public static boolean isTakeAllowed(Level level, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return true;
        }
        return ItemAllowanceData.get(serverLevel).isTakeAllowed(stack);
    }

    public static boolean isTakeAllowed(Level level, Item item) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return true;
        }
        return ItemAllowanceData.get(serverLevel).isTakeAllowed(item);
    }

    /** 食物名单判定（只问名单，不判断是不是真食物；调用方自己再查 FoodProperties）。 */
    public static boolean isFoodAllowed(Level level, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return true;
        }
        return ItemAllowanceData.get(serverLevel).isFoodAllowed(stack);
    }

    public static void syncTo(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ItemAllowanceData data = ItemAllowanceData.get(player.serverLevel());
        PacketDistributor.sendToPlayer(player, new ItemAllowanceSyncPayload(
            data.itemWhitelist(), data.itemIds(), data.foodWhitelist(), data.foodIds()));
    }

    public static void syncAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        ItemAllowanceData data = ItemAllowanceData.get(server.overworld());
        ItemAllowanceSyncPayload payload = new ItemAllowanceSyncPayload(
            data.itemWhitelist(), data.itemIds(), data.foodWhitelist(), data.foodIds());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    /**
     * 客户端保存：整体替换策略并广播给所有玩家。
     *
     * @return true = 有变化
     */
    public static boolean update(ServerPlayer player, boolean itemWhitelist, List<String> itemIds,
                                 boolean foodWhitelist, List<String> foodIds) {
        if (player == null) {
            return false;
        }
        ItemAllowanceData data = ItemAllowanceData.get(player.serverLevel());
        boolean changed = data.update(itemWhitelist, itemIds, foodWhitelist, foodIds);
        syncAll(player.server);
        return changed;
    }

    private ItemAllowanceService() {
    }
}
