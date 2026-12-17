package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 客户端 → 服务端：登记 / 取消登记一个「独立工作方块」（基地阶段 1）。 */
public record BaseRegisterPayload(int action, BlockPos pos) implements CustomPacketPayload {
    public static final int REGISTER = 0;
    public static final int UNREGISTER = 1;

    public static final CustomPacketPayload.Type<BaseRegisterPayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("base_register"));

    public static final StreamCodec<FriendlyByteBuf, BaseRegisterPayload> STREAM_CODEC =
        StreamCodec.composite(
            ByteBufCodecs.VAR_INT, BaseRegisterPayload::action,
            BlockPos.STREAM_CODEC, BaseRegisterPayload::pos,
            BaseRegisterPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BaseRegisterPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                com.worldplayers.server.BaseActions.handle(player, payload.action(), payload.pos());
            }
        });
    }
}
