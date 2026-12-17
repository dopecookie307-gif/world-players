package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import com.worldplayers.resident.ResidentEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 客户端在居民背包 GUI 里改了名字 / 模型 / 皮肤 → 发给服务端。
 *
 * <p>一个包带三项，简单省事；GUI 关闭或选择变化时发一次。</p>
 */
public record ResidentSettingsPayload(int entityId, String name, int model, String skin, String ysm)
        implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ResidentSettingsPayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("resident_settings"));

    public static final StreamCodec<FriendlyByteBuf, ResidentSettingsPayload> STREAM_CODEC =
        StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ResidentSettingsPayload::entityId,
            ByteBufCodecs.STRING_UTF8, ResidentSettingsPayload::name,
            ByteBufCodecs.VAR_INT, ResidentSettingsPayload::model,
            ByteBufCodecs.STRING_UTF8, ResidentSettingsPayload::skin,
            ByteBufCodecs.STRING_UTF8, ResidentSettingsPayload::ysm,
            ResidentSettingsPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ResidentSettingsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            Entity entity = player.level().getEntity(payload.entityId());
            if (!(entity instanceof ResidentEntity resident)) {
                return;
            }
            // 从手册成员列表点开的只读界面：不受 64 格距离限制（主人 2026-11-20，
            // 之前站远了改名/换模型会静默失败，看起来"有的居民不能改"）
            boolean remoteView = player.containerMenu instanceof com.worldplayers.menu.ResidentMenu menu
                && menu.remote() && menu.resident() == resident;
            if (!remoteView && player.distanceToSqr(resident) > 64.0D) {
                return;
            }
            resident.setDisplayName(payload.name());
            // 步骤 5（0.3.4alpha10）：首次把居民命名为「李三光」或「Resident Nice」（不区分大小写）→ 隐藏史诗成就
            String renamed = payload.name() == null ? "" : payload.name().strip();
            if (renamed.equals("李三光") || renamed.equalsIgnoreCase("Resident Nice")) {
                com.worldplayers.server.Achievements.award(player,
                    com.worldplayers.server.Achievements.RESIDENT_NICE);
            }
            resident.setModelType(payload.model());
            if (payload.skin() != null && !payload.skin().isBlank()) {
                resident.setSkinName(payload.skin());
            }
            if (payload.ysm() != null) {
                resident.setYsmModel(payload.ysm());
            }
        });
    }
}
