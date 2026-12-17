package com.worldplayers.client;

import com.worldplayers.network.BaseRequestPayload;
import com.worldplayers.network.BaseSyncPayload;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 客户端缓存：基地内容快照（基地阶段 2，0.3.4alpha4）。
 *
 * <p>数据由服务端扫描后通过 {@link BaseSyncPayload} 推过来；打开手册 / 基地仓储页时
 * {@link #requestRefresh()} 请服务端重发一份（换容器、开箱子、区块加载后都能刷新）。</p>
 */
public final class BaseStore {
    private static volatile List<BaseSyncPayload.ZoneSummary> zones = List.of();
    private static volatile List<BaseSyncPayload.Standalone> standalone = List.of();
    private static volatile List<BaseSyncPayload.ItemLine> colony = List.of();
    private static volatile boolean colonyComplete = true;

    public static void set(List<BaseSyncPayload.ZoneSummary> newZones,
                           List<BaseSyncPayload.Standalone> newStandalone) {
        zones = newZones == null ? List.of() : List.copyOf(newZones);
        standalone = newStandalone == null ? List.of() : List.copyOf(newStandalone);
        colony = aggregateColony(zones);
        boolean complete = true;
        for (BaseSyncPayload.ZoneSummary zone : zones) {
            complete &= zone.complete();
        }
        colonyComplete = complete;
    }

    public static void clear() {
        zones = List.of();
        standalone = List.of();
        colony = List.of();
        colonyComplete = true;
    }

    public static void requestRefresh() {
        PacketDistributor.sendToServer(BaseRequestPayload.INSTANCE);
    }

    public static List<BaseSyncPayload.ZoneSummary> zones() {
        return zones;
    }

    @Nullable
    public static BaseSyncPayload.ZoneSummary summary(String zoneKey) {
        for (BaseSyncPayload.ZoneSummary zone : zones) {
            if (zone.zoneKey().equals(zoneKey)) {
                return zone;
            }
        }
        return null;
    }

    public static List<BaseSyncPayload.Standalone> standalone() {
        return standalone;
    }

    /** 殖民地物品 = 所有基地容器物品合计（按数量从多到少）。 */
    public static List<BaseSyncPayload.ItemLine> colony() {
        return colony;
    }

    public static boolean colonyComplete() {
        return colonyComplete;
    }

    /** 方块 id → 图标栈（找不到 → 空栈）。 */
    public static ItemStack blockIcon(String blockId) {
        net.minecraft.resources.ResourceLocation id =
            blockId == null ? null : net.minecraft.resources.ResourceLocation.tryParse(blockId);
        net.minecraft.world.level.block.Block block = id == null ? null
            : net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(id);
        if (block == null || block == net.minecraft.world.level.block.Blocks.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(block);
    }

    /** 方块 id → 显示名（找不到 → 原 id）。 */
    public static net.minecraft.network.chat.Component blockName(String blockId) {
        ItemStack icon = blockIcon(blockId);
        return icon.isEmpty()
            ? net.minecraft.network.chat.Component.literal(blockId == null ? "?" : blockId)
            : icon.getHoverName();
    }

    private static List<BaseSyncPayload.ItemLine> aggregateColony(
            List<BaseSyncPayload.ZoneSummary> summaries) {
        List<BaseSyncPayload.ItemLine> out = new ArrayList<>();
        for (BaseSyncPayload.ZoneSummary zone : summaries) {
            for (BaseSyncPayload.ItemLine line : zone.items()) {
                boolean merged = false;
                for (int i = 0; i < out.size(); i++) {
                    BaseSyncPayload.ItemLine existing = out.get(i);
                    if (ItemStack.isSameItemSameComponents(existing.stack(), line.stack())) {
                        out.set(i, new BaseSyncPayload.ItemLine(existing.stack(),
                            existing.total() + line.total()));
                        merged = true;
                        break;
                    }
                }
                if (!merged) {
                    out.add(line);
                }
            }
        }
        out.sort((a, b) -> Integer.compare(b.total(), a.total()));
        return out;
    }

    private BaseStore() {
    }
}
