package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端 → 客户端：强制关闭互动 HUD（受伤 / 死亡 / 走远 / 登出，0.4 F1，R2）。
 *
 * <p>客户端只关界面，不再回包（否则会来回关两次）。</p>
 */
public record ResidentInteractForcedClosePayload(UUID resident) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ResidentInteractForcedClosePayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("resident_interact_forced_close"));

    public static final StreamCodec<FriendlyByteBuf, ResidentInteractForcedClosePayload> STREAM_CODEC =
        StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, ResidentInteractForcedClosePayload::resident,
            ResidentInteractForcedClosePayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ResidentInteractForcedClosePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
                com.worldplayers.ui.hud.InteractHudScreen.forceClose(payload.resident());
            }
        });
    }
}
