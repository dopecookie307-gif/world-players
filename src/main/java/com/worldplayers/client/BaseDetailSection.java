package com.worldplayers.client;

import com.worldplayers.network.BaseSyncPayload;
import com.worldplayers.resident.WorkZone;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * 区域详情页的「基地内容 / 基地详情」两段（基地阶段 2，0.3.4alpha4）。
 *
 * <p>从 {@code WorkZoneDetailScreen} 只调一行，免得那个 1600 行的大文件继续长大。
 * 数据来自 {@link BaseStore}（服务端扫描后同步来的快照）。</p>
 */
public final class BaseDetailSection {
    private static final int LINE = 14;

    private BaseDetailSection() {
    }

    /** 这一段占多高（滚动用）；不是基地 → 0。 */
    public static int height(WorkZone zone) {
        if (!zone.isBase()) {
            return 0;
        }
        BaseSyncPayload.ZoneSummary summary = BaseStore.summary(zone.key());
        int h = LINE * 2;
        if (summary == null) {
            return h + LINE;
        }
        h += Math.max(1, summary.items().size()) * LINE;
        h += Math.max(1, summary.containers().size() + summary.works().size()) * LINE;
        if (!summary.complete()) {
            h += LINE;
        }
        return h + LINE;
    }

    /** 画「基地内容」与「基地详情」，返回画完后的 y。 */
    public static int render(GuiGraphics gui, Font font, ManualTheme theme, WorkZone zone, int x, int y) {
        if (!zone.isBase()) {
            return y;
        }
        BaseSyncPayload.ZoneSummary summary = BaseStore.summary(zone.key());
        // 2026-12-15 主人定：先「基地详情」，再「基地内容」；详情里的容器 / 工作方块也带图标。
        gui.drawString(font, Component.translatable("gui.worldplayers.zone.base_detail"),
            x, y, theme.inkColor(), false);
        y += LINE;
        if (summary == null) {
            gui.drawString(font, Component.translatable("gui.worldplayers.zone.base_loading"),
                x, y, theme.inkMutedColor(), false);
            y += LINE + LINE;
            return y;
        }
        if (summary.containers().isEmpty() && summary.works().isEmpty()) {
            gui.drawString(font, Component.translatable("gui.worldplayers.zone.base_detail_empty"),
                x, y, theme.inkMutedColor(), false);
            y += LINE;
        } else {
            for (BaseSyncPayload.BlockLine line : summary.containers()) {
                y = renderBlockLine(gui, font, theme, line, x, y);
            }
            for (BaseSyncPayload.BlockLine line : summary.works()) {
                y = renderBlockLine(gui, font, theme, line, x, y);
            }
        }
        gui.drawString(font, Component.translatable("gui.worldplayers.zone.base_content"),
            x, y, theme.inkColor(), false);
        y += LINE;
        if (summary.items().isEmpty()) {
            gui.drawString(font, Component.translatable("gui.worldplayers.zone.base_content_empty"),
                x, y, theme.inkMutedColor(), false);
            y += LINE;
        } else {
            for (BaseSyncPayload.ItemLine line : summary.items()) {
                gui.renderItem(line.stack(), x, y + 1);
                gui.drawString(font, Component.literal(line.stack().getHoverName().getString()
                    + " ×" + line.total()), x + 20, y + 3, theme.inkColor(), false);
                y += LINE;
            }
        }
        if (!summary.complete()) {
            gui.drawString(font, Component.translatable("gui.worldplayers.zone.base_incomplete"),
                x, y, theme.inkMutedColor(), false);
            y += LINE;
        }
        return y + LINE;
    }

    private static int renderBlockLine(GuiGraphics gui, Font font, ManualTheme theme,
                                       BaseSyncPayload.BlockLine line, int x, int y) {
        gui.renderItem(BaseStore.blockIcon(line.blockId()), x, y + 1);
        gui.drawString(font, describe(line), x + 20, y + 3, theme.inkColor(), false);
        return y + LINE;
    }

    private static Component describe(BaseSyncPayload.BlockLine line) {
        return Component.literal(BaseStore.blockName(line.blockId()).getString() + " ×" + line.count());
    }
}
