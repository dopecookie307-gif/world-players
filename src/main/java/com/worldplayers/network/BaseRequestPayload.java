package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 客户端 → 服务端：请给我一份最新的基地内容快照（打开手册 / 基地仓储页时发）。 */
public record BaseRequestPayload() implements CustomPacketPayload {

    public static final BaseRequestPayload INSTANCE = new BaseRequestPayload();

    public static final CustomPacketPayload.Type<BaseRequestPayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("base_request"));

    public static final StreamCodec<FriendlyByteBuf, BaseRequestPayload> STREAM_CODEC =
        StreamCodec.unit(INSTANCE);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BaseRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                com.worldplayers.domain.service.BaseService.syncTo(player);
            }
        });
    }
}
