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
 * 服务端 → 客户端：互动 HUD 的状态快照（0.4 F1，R3）。
 *
 * <p>每 20 tick 推一次；客户端本地每秒递减一次，用来显示 mm:ss 倒计时（工作按钮的 hover 文案）。</p>
 *
 * @param resident       居民 UUID
 * @param jobKey         手册模式 / 当前状态 id（{@code follow} / {@code stand} / {@code idle} …）
 * @param phase          日程阶段序号：0 = WORK，1 = FREE，2 = SLEEP（与服务端枚举顺序一致）
 * @param remainingTicks 当前阶段剩余 tick；SLEEP 时为 0
 * @param flags          bit0 = 有工作区，bit1 = 有床
 * @param workZoneName   绑定的工作区名字（没有 = 空字符串；HUD 显示「工作地点」用）
 */
public record ResidentInteractStatePayload(
    UUID resident,
    String jobKey,
    int phase,
    int remainingTicks,
    int flags,
    String workZoneName
) implements CustomPacketPayload {
    /** 有工作区。 */
    public static final int FLAG_HAS_WORK = 1;
    /** 有床。 */
    public static final int FLAG_HAS_BED = 2;

    public static final CustomPacketPayload.Type<ResidentInteractStatePayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("resident_interact_state"));

    public static final StreamCodec<FriendlyByteBuf, ResidentInteractStatePayload> STREAM_CODEC =
        StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, ResidentInteractStatePayload::resident,
            ByteBufCodecs.STRING_UTF8, ResidentInteractStatePayload::jobKey,
            ByteBufCodecs.VAR_INT, ResidentInteractStatePayload::phase,
            ByteBufCodecs.VAR_INT, ResidentInteractStatePayload::remainingTicks,
            ByteBufCodecs.VAR_INT, ResidentInteractStatePayload::flags,
            ByteBufCodecs.STRING_UTF8, ResidentInteractStatePayload::workZoneName,
            ResidentInteractStatePayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** 有工作区？ */
    public boolean hasWork() {
        return (this.flags & FLAG_HAS_WORK) != 0;
    }

    /** 有床？ */
    public boolean hasBed() {
        return (this.flags & FLAG_HAS_BED) != 0;
    }

    public static void handle(ResidentInteractStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
                return;
            }
            com.worldplayers.ui.hud.InteractHudScreen.update(payload);
        });
    }
}
