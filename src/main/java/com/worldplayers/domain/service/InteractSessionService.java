package com.worldplayers.domain.service;

import com.worldplayers.resident.ResidentEntity;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.world.entity.player.Player;

/**
 * 居民互动会话的唯一入口（E2 服务壳，2026-12-11）。
 *
 * <p><b>这是「开 / 关互动会话、每居民一把锁、受伤取消」的唯一入口。</b>
 * 0.4 的互动菜单、以后的对话 / 交易界面都必须走这里；不许各自调
 * {@link ResidentEntity#startViewing(Player)} / {@link ResidentEntity#stopViewing(Player)}。</p>
 *
 * <p>规则：<b>每居民同时只允许一个互动会话</b>（防两个玩家同时把居民冻在原地互相抢界面）。
 * 会话期间居民停 AI、原地站好（沿用现有 {@code startViewing} 的行为）。</p>
 *
 * <p>运行时表（{@link WeakHashMap}，不进存档）：键是居民实体，实体卸载后可被 GC，
 * 不会把旧世界的会话带到新存档。只是服务器线程用；服务器停止时由接线方调 {@link #clearAll()}。
 * E2 暂未接线，现有 {@code ResidentMenu} 仍直接走 startViewing / stopViewing。</p>
 */
public final class InteractSessionService {
    /** 居民 → 正在互动的玩家 UUID。WeakHashMap：实体没了，会话自动消失。 */
    private static final Map<ResidentEntity, UUID> SESSIONS = new WeakHashMap<>();

    /**
     * 开一个互动会话（唯一入口）。
     *
     * @return true = 已打开（或本来就是这名玩家）；false = 居民正被别的玩家 / 界面占用
     */
    public static boolean enter(ResidentEntity resident, Player player) {
        if (resident == null || player == null) {
            return false;
        }
        UUID owner = SESSIONS.get(resident);
        if (owner != null) {
            // 同一个玩家重复点开：幂等，不重复冻结
            return owner.equals(player.getUUID());
        }
        if (!resident.canLookAround()) {
            // 有界面（例如旧的 ResidentMenu）绕过本服务打开了，先不抢
            return false;
        }
        SESSIONS.put(resident, player.getUUID());
        resident.startViewing(player);
        // 互动 HUD 不是「翻背包」：日程时间照走（倒计时要继续跑）
        resident.setInteractHudOpen(true);
        return true;
    }

    /** 关掉这名玩家的会话；不是他开的返回 false（不会误关别人的）。 */
    public static boolean exit(ResidentEntity resident, Player player) {
        if (resident == null || player == null) {
            return false;
        }
        UUID owner = SESSIONS.get(resident);
        if (owner == null || !owner.equals(player.getUUID())) {
            return false;
        }
        SESSIONS.remove(resident);
        resident.stopViewing(player);
        resident.setInteractHudOpen(false);
        return true;
    }

    /** 居民现在有没有互动会话（本服务的锁，或别的界面已经冻住了它）。 */
    public static boolean isLocked(ResidentEntity resident) {
        return SESSIONS.containsKey(resident) || !resident.canLookAround();
    }

    /** 当前会话属于哪个玩家（没有 = null）。 */
    @Nullable
    public static UUID owner(ResidentEntity resident) {
        return SESSIONS.get(resident);
    }

    /**
     * 取消这个居民的所有会话（受伤 / 死亡 / 强制关闭时调）。
     *
     * <p>玩家在线才会真正 {@code stopViewing}；退出登录由 {@code ResidentMenu.removed} 兜底。</p>
     *
     * @return 被取消的会话所有者（没有会话 = null）；调用方据此决定要不要给客户端发关闭包
     */
    @Nullable
    public static UUID cancel(ResidentEntity resident) {
        if (resident == null) {
            return null;
        }
        UUID owner = SESSIONS.remove(resident);
        if (owner == null) {
            return null;
        }
        resident.setInteractHudOpen(false);
        Player player = online(resident, owner);
        if (player != null) {
            resident.stopViewing(player);
        }
        return owner;
    }

    /** 当前所有会话的只读快照（ticker 用；不要拿它改状态）。 */
    public static Map<ResidentEntity, UUID> snapshot() {
        return Map.copyOf(SESSIONS);
    }

    /**
     * 清空所有会话（服务器停止 / 换存档时由接线方调用）。
     *
     * <p>只清本服务的表；如果有玩家还开着界面，由各自的 {@code removed} 收尾。</p>
     */
    public static void clearAll() {
        SESSIONS.clear();
    }

    @Nullable
    private static Player online(ResidentEntity resident, UUID playerId) {
        if (resident.getServer() == null) {
            return null;
        }
        return resident.getServer().getPlayerList().getPlayer(playerId);
    }

    private InteractSessionService() {
    }
}
