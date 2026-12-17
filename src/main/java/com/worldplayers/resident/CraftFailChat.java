package com.worldplayers.resident;

import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;

/**
 * 合成失败聊天池（基地阶段 4，0.3.4alpha9；0.3.4alpha12 改成「可重复、可同时」）。
 *
 * <p>主人 2026-12-16 定的规则：</p>
 * <ul>
 *   <li>三池：{@link Kind#BANNED}（想拿的某个材料被物品允许禁了）、
 *       {@link Kind#MISSING}（材料允许但仓库里不够）、{@link Kind#NO_WORKBENCH}（没有工作台，可与前两类同时触发）；</li>
 *   <li>**每次失败都说**（不再「每样物品每种原因只说一次」）；一次存取里盾牌与铁桶都失败 → 两条都发；</li>
 *   <li>不打 1 秒排队：发生在同 tick 的失败直接按调用顺序发出（不再因为排队 / 冷却吞消息）；</li>
 *   <li>同一池的句子按序号轮着用（不是纯随机），保证每句都能轮到。</li>
 * </ul>
 *
 * <p>参数按池子固定：BANNED =（目标物品, 基地名, 被禁材料）；MISSING =（目标物品, 基地名, 缺料文本）；
 * NO_WORKBENCH =（目标物品, 基地名）。语言键里的占位符用 {@code %1$s} 这类位置参数，句子顺序可以随意。</p>
 */
public final class CraftFailChat {
    /** 三池；{@code prefix} 是语言键前缀，{@code variants} 是句子数量。 */
    public enum Kind {
        BANNED("chat.worldplayers.craft.banned", 6),
        MISSING("chat.worldplayers.craft.missing", 5),
        NO_WORKBENCH("chat.worldplayers.craft.no_workbench", 5);

        private final String prefix;
        private final int variants;

        Kind(String prefix, int variants) {
            this.prefix = prefix;
            this.variants = variants;
        }

        String key(int index) {
            return this.prefix + "." + (Math.floorMod(index, this.variants) + 1);
        }
    }

    private static final class State {
        private final Map<Kind, Integer> next = new EnumMap<>(Kind.class);
    }

    private static final Map<ResidentEntity, State> STATES = new WeakHashMap<>();

    /**
     * 登记并立刻发一条失败聊天（同一居民 + 同一物品 + 同一原因可以重复发）。
     *
     * @param target 失败的目标物品（只用于日志 / 调试语义，不再做去重键）
     * @param args   BANNED: [目标物品名, 基地名, 被禁材料名]；MISSING: [目标物品名, 基地名, 缺料文本]；
     *               NO_WORKBENCH: [目标物品名, 基地名]
     */
    public static void say(ServerLevel level, ResidentEntity resident, Kind kind, Item target,
                           Object... args) {
        State state = STATES.computeIfAbsent(resident, key -> new State());
        int index = state.next.merge(kind, 1, Integer::sum) - 1;
        ResidentChat.say(level, resident, Component.translatable(kind.key(index), args));
    }

    /**
     * 每 tick 调一次（{@code ResidentEntity#tick}）：现在没有排队，只负责清掉死亡 / 卸载居民的轮句状态。
     */
    public static void tick(ServerLevel level, ResidentEntity resident) {
        if (resident.isDeadOrDying() || resident.isRemoved()) {
            STATES.remove(resident);
        }
    }

    /** 缺料文本：缺哪种报哪种，带数量（{@code 铁锭 ×2、木板 ×6}）。算不出具体缺什么时给个泛称。 */
    public static Component missingText(java.util.List<com.worldplayers.resident.craft.CraftShortfall.Missing> missing) {
        StringBuilder builder = new StringBuilder();
        for (com.worldplayers.resident.craft.CraftShortfall.Missing entry : missing) {
            if (builder.length() > 0) {
                builder.append("、");
            }
            builder.append(new net.minecraft.world.item.ItemStack(entry.item()).getHoverName().getString())
                .append(" ×").append(entry.count());
        }
        if (builder.length() == 0) {
            return Component.translatable("chat.worldplayers.craft.missing_unknown");
        }
        return Component.literal(builder.toString());
    }

    /** 目标物品显示名。 */
    public static Component itemName(Item item) {
        return new net.minecraft.world.item.ItemStack(item).getHoverName();
    }

    /** 调试 / 测试用：现在没有排队（保持旧签名，恒为 0）。 */
    public static int pending(@Nullable ResidentEntity resident) {
        return 0;
    }

    private CraftFailChat() {
    }
}
