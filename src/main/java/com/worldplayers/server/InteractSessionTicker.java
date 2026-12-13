package com.worldplayers.server;

import com.worldplayers.WorldPlayers;
import com.worldplayers.domain.service.InteractSessionService;
import com.worldplayers.network.InteractNetwork;
import com.worldplayers.resident.ResidentEntity;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 互动会话的每 tick 维护（R2，2026-12-11）。
 *
 * <p>负责三件事，全部只读会话表 + 发关闭/状态包：</p>
 * <ol>
 *   <li>所有者不在线 / 居民死亡 / 走出 8 格 → 关会话 + 通知客户端关界面；</li>
 *   <li>每 20 tick 推一次状态（mm:ss 倒计时靠它校正）；</li>
 *   <li>不做任何游戏规则 —— 规则都在 E2 的服务里。</li>
 * </ol>
 */
@EventBusSubscriber(modid = WorldPlayers.MOD_ID)
public final class InteractSessionTicker {
    /** 会话距离上限（与 {@code InteractActions} 同一口径）。 */
    private static final double MAX_DISTANCE_SQ = 8.0D * 8.0D;
    /** 状态推送间隔。 */
    private static final int SYNC_INTERVAL = 20;

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        Map<ResidentEntity, UUID> sessions = InteractSessionService.snapshot();
        if (sessions.isEmpty()) {
            return;
        }
        for (Map.Entry<ResidentEntity, UUID> entry : sessions.entrySet()) {
            ResidentEntity resident = entry.getKey();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getValue());
            if (player == null) {
                // 登出：会话作废（没有玩家可 stopViewing）
                InteractSessionService.cancel(resident);
                continue;
            }
            boolean gone = resident.isRemoved() || resident.isDeadOrDying();
            if (gone || resident.distanceToSqr(player) > MAX_DISTANCE_SQ) {
                InteractSessionService.cancel(resident);
                InteractNetwork.close(player, resident);
                continue;
            }
            if (resident.tickCount % SYNC_INTERVAL == 0) {
                InteractNetwork.state(player, resident);
            }
        }
    }

    private InteractSessionTicker() {
    }
}
