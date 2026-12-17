package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 客户端 → 服务端：请给我一份最新的物品允许策略（打开物品允许页 / 基地仓储页时发）。 */
public record ItemAllowanceRequestPayload() implements CustomPacketPayload {

    public static final ItemAllowanceRequestPayload INSTANCE = new ItemAllowanceRequestPayload();

    public static final CustomPacketPayload.Type<ItemAllowanceRequestPayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("item_allowance_request"));

    public static final StreamCodec<FriendlyByteBuf, ItemAllowanceRequestPayload> STREAM_CODEC =
        StreamCodec.unit(INSTANCE);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ItemAllowanceRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                com.worldplayers.domain.service.ItemAllowanceService.syncTo(player);
            }
        });
    }
}
