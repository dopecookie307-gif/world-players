package com.worldplayers.network;

import com.worldplayers.domain.service.InteractSessionService;
import com.worldplayers.domain.service.ScheduleService;
import com.worldplayers.resident.ResidentEntity;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 互动 HUD 的服务端发包辅助（R2，2026-12-11）。
 *
 * <p>把「状态 → payload」的组装收在这里，实体 / 命令 / ticker 都不自己拼包。</p>
 */
public final class InteractNetwork {
    /** 打开 HUD：先发名字与 UUID，再立刻补一份状态（否则要等 1 秒才有数据）。 */
    public static void open(ServerPlayer player, ResidentEntity resident) {
        PacketDistributor.sendToPlayer(player,
            new ResidentInteractOpenPayload(resident.getUUID(), resident.getDisplayName().getString()));
        state(player, resident);
    }

    /** 推一份状态快照。 */
    public static void state(ServerPlayer player, ResidentEntity resident) {
        PacketDistributor.sendToPlayer(player, buildState(resident));
    }

    /** 组装状态快照（只读服务，不改任何状态）。 */
    public static ResidentInteractStatePayload buildState(ResidentEntity resident) {
        int phase = ScheduleService.phase(resident).ordinal();
        int remaining = ScheduleService.remainingTicks(resident);
        boolean hasWork = ScheduleService.hasWork(resident);
        boolean hasBed = resident.bedPos() != null;
        int flags = (hasWork ? ResidentInteractStatePayload.FLAG_HAS_WORK : 0)
            | (hasBed ? ResidentInteractStatePayload.FLAG_HAS_BED : 0);
        return new ResidentInteractStatePayload(
            resident.getUUID(),
            resident.jobKey(),
            phase,
            remaining,
            flags,
            ScheduleService.workZoneName(resident));
    }

    /** 服务端强制关闭：给客户端发「关界面」包。 */
    public static void close(ServerPlayer player, ResidentEntity resident) {
        PacketDistributor.sendToPlayer(player,
            new ResidentInteractForcedClosePayload(resident.getUUID()));
    }

    /** 只有 owner UUID 时（受伤取消）用：查在线玩家再发关闭包。 */
    public static void close(ServerLevel level, UUID owner, ResidentEntity resident) {
        ServerPlayer player = findPlayer(level, owner);
        if (player != null) {
            close(player, resident);
        }
    }

    /** 用来在只有 UUID 的情况下找玩家（受伤取消时用）。 */
    @Nullable
    public static ServerPlayer findPlayer(ServerLevel level, UUID playerId) {
        return level.getServer() == null ? null
            : level.getServer().getPlayerList().getPlayer(playerId);
    }

    /** 客户端请求关闭：只关自己开的会话。 */
    public static void requestClose(ServerPlayer player, UUID residentId) {
        if (!(player.serverLevel().getEntity(residentId) instanceof ResidentEntity resident)) {
            return;
        }
        InteractSessionService.exit(resident, player);
    }

    private InteractNetwork() {
    }
}
