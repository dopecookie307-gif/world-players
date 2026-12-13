package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端 → 客户端：打开居民互动 HUD（0.4 F1，R2）。
 *
 * <p>客户端收到后把空壳 / 正式 HUD 设为当前 Screen；真正的按钮布局在 R3 接。</p>
 *
 * @param resident UUID（客户端回包时用它定位居民）
 * @param name     居民显示名（HUD 标题；避免在客户端反查实体）
 */
public record ResidentInteractOpenPayload(UUID resident, String name) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ResidentInteractOpenPayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("resident_interact_open"));

    public static final StreamCodec<FriendlyByteBuf, ResidentInteractOpenPayload> STREAM_CODEC =
        StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, ResidentInteractOpenPayload::resident,
            ByteBufCodecs.STRING_UTF8, ResidentInteractOpenPayload::name,
            ResidentInteractOpenPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ResidentInteractOpenPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
                return;
            }
            com.worldplayers.ui.hud.InteractHudScreen.open(payload.resident(), payload.name());
        });
    }
}
