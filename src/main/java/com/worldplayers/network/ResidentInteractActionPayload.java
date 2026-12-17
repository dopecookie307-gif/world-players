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
 * 客户端 → 服务端：互动 HUD 上的一个动作（0.4 F1，R2）。
 *
 * <p>只做编解码；真正执行在 {@code server.InteractActions}（服务端会校验会话归属）。</p>
 *
 * @param resident 居民 UUID
 * @param action   动作序号，见 {@link Action}
 */
public record ResidentInteractActionPayload(UUID resident, int action) implements CustomPacketPayload {
    /** 互动 HUD 能发的动作。序号写进网络包，**只准往后加**。 */
    public enum Action {
        /** 跟随。 */
        FOLLOW,
        /** 站立。 */
        STAND,
        /** 自由活动。 */
        IDLE,
        /** 去工作（强制切工作阶段 + 清今日累计）。 */
        WORK,
        /** 回家休息（强制切休息阶段，需要床）。 */
        SLEEP,
        /** 打开背包（现有居民界面）。 */
        INVENTORY,
        /** 分配床铺（沿用现有的绑定模式）。 */
        BIND_BED,
        /** 聊天（R5 接）。 */
        CHAT,
        /** 基地补给（0.3.4alpha11）：强制居民去最近的已加载基地存取一次。 */
        SUPPLY;

        public static Action byIndex(int index) {
            Action[] values = values();
            return index >= 0 && index < values.length ? values[index] : IDLE;
        }
    }

    public static final CustomPacketPayload.Type<ResidentInteractActionPayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("resident_interact_action"));

    public static final StreamCodec<FriendlyByteBuf, ResidentInteractActionPayload> STREAM_CODEC =
        StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, ResidentInteractActionPayload::resident,
            ByteBufCodecs.VAR_INT, ResidentInteractActionPayload::action,
            ResidentInteractActionPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ResidentInteractActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                com.worldplayers.server.InteractActions.perform(player, payload.resident(),
                    Action.byIndex(payload.action()));
            }
        });
    }
}
