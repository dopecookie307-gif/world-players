package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 客户端 → 服务端：玩家主动关闭互动 HUD（按 ESC / E，0.4 F1，R2）。
 *
 * <p>服务端只关这名玩家自己开的会话；服务端强制关闭走
 * {@link ResidentInteractForcedClosePayload}。</p>
 */
public record ResidentInteractClosePayload(UUID resident) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ResidentInteractClosePayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("resident_interact_close"));

    public static final StreamCodec<FriendlyByteBuf, ResidentInteractClosePayload> STREAM_CODEC =
        StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, ResidentInteractClosePayload::resident,
            ResidentInteractClosePayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ResidentInteractClosePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                InteractNetwork.requestClose(player, payload.resident());
            }
        });
    }
}
