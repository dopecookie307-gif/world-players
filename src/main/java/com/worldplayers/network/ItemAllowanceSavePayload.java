package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 客户端 → 服务端：整份保存物品允许策略（全玩家共通，不查 OP）。 */
public record ItemAllowanceSavePayload(boolean itemWhitelist, List<String> itemIds,
                                       boolean foodWhitelist, List<String> foodIds)
        implements CustomPacketPayload {

    public ItemAllowanceSavePayload {
        itemIds = List.copyOf(itemIds);
        foodIds = List.copyOf(foodIds);
    }

    public static final CustomPacketPayload.Type<ItemAllowanceSavePayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("item_allowance_save"));

    public static final StreamCodec<FriendlyByteBuf, ItemAllowanceSavePayload> STREAM_CODEC =
        new StreamCodec<>() {
            @Override
            public ItemAllowanceSavePayload decode(FriendlyByteBuf buf) {
                boolean itemWhitelist = buf.readBoolean();
                List<String> itemIds = ItemAllowanceSyncPayload.readIds(buf);
                boolean foodWhitelist = buf.readBoolean();
                List<String> foodIds = ItemAllowanceSyncPayload.readIds(buf);
                return new ItemAllowanceSavePayload(itemWhitelist, itemIds, foodWhitelist, foodIds);
            }

            @Override
            public void encode(FriendlyByteBuf buf, ItemAllowanceSavePayload payload) {
                buf.writeBoolean(payload.itemWhitelist());
                ItemAllowanceSyncPayload.writeIds(buf, payload.itemIds());
                buf.writeBoolean(payload.foodWhitelist());
                ItemAllowanceSyncPayload.writeIds(buf, payload.foodIds());
            }
        };

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ItemAllowanceSavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                com.worldplayers.domain.service.ItemAllowanceService.update(player,
                    payload.itemWhitelist(), payload.itemIds(),
                    payload.foodWhitelist(), payload.foodIds());
            }
        });
    }
}
