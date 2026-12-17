package com.worldplayers.server;

import com.worldplayers.WorldPlayers;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * 成就触发（步骤 5，0.3.4alpha10）。
 *
 * <p>成就本身是数据包 JSON（{@code data/worldplayers/advancement/*.json}），触发器统一用
 * {@code minecraft:impossible}，由这里在对应事件发生时手动授予（{@code mayor_dream} 例外：
 * 用原版 {@code inventory_changed}，首次拿到居民手册自动触发；送礼时也补授一次）。</p>
 */
public final class Achievements {
    /** 别忘了市长梦：首次获得居民手册（原版 inventory_changed 触发）。 */
    public static final ResourceLocation MAYOR_DREAM = WorldPlayers.id("mayor_dream");
    /** 一位新居民入住：首次用手册对床招募居民。 */
    public static final ResourceLocation NEW_RESIDENT = WorldPlayers.id("new_resident");
    /** 生化安全：首次把居民命名为「李三光」/「Resident Nice」（隐藏 + 史诗）。 */
    public static final ResourceLocation RESIDENT_NICE = WorldPlayers.id("resident_nice");
    /** 一群猪仰慕你，希望加入你的城市：首次创建牧场区域。 */
    public static final ResourceLocation RANCH = WorldPlayers.id("ranch");
    /** 要致富，先撸树：首次创建树场区域。 */
    public static final ResourceLocation LUMBER = WorldPlayers.id("lumber");
    /** 鱼，好大的鱼：首次创建渔场区域。 */
    public static final ResourceLocation FISHERY = WorldPlayers.id("fishery");

    /** 授予一个成就（criterion = "done"；成就里没有这条 criterion 时什么也不发生）。 */
    public static void award(ServerPlayer player, ResourceLocation advancement) {
        award(player, advancement, "done");
    }

    /** 授予指定 criterion（存在性由成就 JSON 决定；重复授予是幂等的）。 */
    public static void award(ServerPlayer player, ResourceLocation advancement, String criterion) {
        if (player == null) {
            return;
        }
        AdvancementHolder holder = player.server.getAdvancements().get(advancement);
        if (holder != null) {
            player.getAdvancements().award(holder, criterion);
        }
    }

    private Achievements() {
    }
}
