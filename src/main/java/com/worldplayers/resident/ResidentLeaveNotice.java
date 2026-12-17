package com.worldplayers.resident;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * 流浪居民死亡 1 秒后的「离开游戏」黄色讯息（0.3.4alpha14）。
 *
 * <p>主人 2026-12-17 定的规则：只对**没有床的流浪居民**发；死亡后延迟 1 秒（{@link #DELAY_TICKS}）在聊天栏显示：</p>
 * <ul>
 *   <li>中文：{@code {居民名称}离开了游戏。}；英文：{@code {居民名称} left the game.}</li>
 *   <li>名字用被命名的裸名（不含「（流浪）」后缀）；没有名字时用默认「居民」/「Resident」。</li>
 * </ul>
 *
 * <p>名字在死亡那一刻就由 {@code ResidentEntity#die} 取好传进来 —— 1 秒后实体早已移除，不能再从实体读。
 * 队列由服务端 tick 推进；换服 / 重开世界（server 实例变了）会清掉上次世界没发完的讯息。</p>
 */
public final class ResidentLeaveNotice {
    /** 死亡后延迟多久发（1 秒）。 */
    public static final int DELAY_TICKS = 20;

    private static final class Pending {
        private final ResourceKey<Level> dimension;
        private final Component name;
        private int ticksLeft;

        private Pending(ResourceKey<Level> dimension, Component name, int delay) {
            this.dimension = dimension;
            this.name = name;
            this.ticksLeft = delay;
        }
    }

    private static final List<Pending> QUEUE = new ArrayList<>();
    private static MinecraftServer owner;

    /** 流浪居民死亡时登记一条；{@code name} 用 {@link ResidentDisplayNames#plain}（裸名，已回退默认名）。 */
    public static void schedule(Level level, Component name) {
        MinecraftServer server = level.getServer();
        if (server == null || name == null) {
            return;
        }
        if (owner != server) {
            QUEUE.clear();
            owner = server;
        }
        QUEUE.add(new Pending(level.dimension(), name.copy(), DELAY_TICKS));
    }

    /** 服务端每 tick 调一次：到时间就广播黄色讯息（全服玩家聊天栏）。 */
    public static void tick(MinecraftServer server) {
        if (owner != server) {
            QUEUE.clear();
            owner = server;
            return;
        }
        if (QUEUE.isEmpty()) {
            return;
        }
        Iterator<Pending> iterator = QUEUE.iterator();
        while (iterator.hasNext()) {
            Pending pending = iterator.next();
            if (--pending.ticksLeft > 0) {
                continue;
            }
            iterator.remove();
            ServerLevel level = server.getLevel(pending.dimension);
            if (level == null) {
                continue;
            }
            Component name = pending.name.copy().withStyle(ChatFormatting.YELLOW);
            Component line = Component.translatable("chat.worldplayers.resident.left", name)
                .withStyle(ChatFormatting.YELLOW);
            server.getPlayerList().broadcastSystemMessage(line, false);
        }
    }

    public static void clear() {
        QUEUE.clear();
    }

    private ResidentLeaveNotice() {
    }
}
