package com.worldplayers.client.manual;

import com.worldplayers.client.ZoneStore;
import com.worldplayers.resident.ZoneType;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.ui.widget.WpPaintedButton;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.List;

import static com.worldplayers.client.manual.ManualLayout.*;

/**
 * 区域清单的两种行：类型行（图标 + 名称 + &gt;）与工作区行（图标 + 名称 + 坐标 + 类型 + ✕），
 * 外加细分清单滚动条。纯绘制，不持有状态。
 */
final class ManualZoneRows {
    private ManualZoneRows() {
    }

    /** 类型列表的一行：灰白按钮 + 类型图标 + 名称 + &gt;（alpha &lt; 1 时是拖拽影像）。 */
    static void drawTypeRow(ManualScreen host, GuiGraphics guiGraphics, String type,
                            int x, int y, int w, boolean hovered, float alpha) {
        int alphaByte = (int) (Mth.clamp(alpha, 0.0F, 1.0F) * 255.0F);
        if (alpha >= 1.0F) {
            WpPaintedButton.spriteBack(guiGraphics, x, y, w, 20, hovered);
        } else {
            guiGraphics.fill(x, y, x + w, y + 20,
                com.worldplayers.client.ManualTheme.withAlpha(0xFF3C3C3C, (int) (alphaByte * 0.6F)));
        }
        if (alpha < 1.0F) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        }
        guiGraphics.renderItem(ManualUi.zoneIcon(type), x + 4, y + 2);
        if (alpha < 1.0F) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
        int color = alpha >= 1.0F ? 0xFFFFFF
            : com.worldplayers.client.ManualTheme.withAlpha(0xFFFFFF, alphaByte);
        // 类型名放不下就截断，悬浮时横向滚动显示全文
        String name = Component.translatable(ManualUi.zoneTypeKey(type)).getString();
        host.ui.drawMarquee(guiGraphics, name, x + 24, y + 6, Math.max(8, w - 24 - 16),
            hovered && alpha >= 1.0F, color, 1.0F, true);
        guiGraphics.drawString(host.font(), ">", x + w - 12, y + 6, color, true);
    }

    /** 清单一行（图标 + 边框/徽标 + 名称 + 坐标 + 类型 + X）。 */
    static void drawZoneRow(ManualScreen host, GuiGraphics guiGraphics, WorkZone zone,
                            int y, float pageX, float pageY) {
        // 图标 + 名称是**同一个可点击框**（点它进详情页）；坐标栏、类型、X 各自独立
        int[] coord = host.ui.coordBounds(zone);
        int coordLeft = coord[0];
        int coordW = coord[1];
        int nameLeft = CONTENT_X + 20;
        int nameMax = Math.max(4, coordLeft - nameLeft - 4);
        boolean iconHover = ManualUi.inside(pageX, pageY, CONTENT_X - 1, y - 1, 18, 18);
        boolean nameHovered = ManualUi.inside(pageX, pageY, nameLeft, y, nameMax, 16);
        boolean boxHovered = iconHover || nameHovered;
        if (boxHovered) {
            // 整段（图标 + 名称）一起高亮 → 视觉上就是一个框
            WpPaintedButton.rowHover(guiGraphics, CONTENT_X - 1, y - 1,
                nameLeft + nameMax - CONTENT_X + 1, 18);
        }
        guiGraphics.renderItem(ManualUi.zoneIcon(zone.type()), CONTENT_X, y);
        host.ui.drawIconBorder(guiGraphics, CONTENT_X, y, 16);
        // 农田：右下角叠加「泥土 / 数量最多的作物产物」（并列最高会轮换）
        if (ZoneType.FARM.equals(ZoneType.of(zone.type()))) {
            List<ItemStack> badges = ZoneStore.cropBadges(zone.key());
            if (!badges.isEmpty()) {
                ItemStack badge = badges.get((int) ((System.currentTimeMillis() / 2000L) % badges.size()));
                host.ui.renderCropBadge(guiGraphics, badge, CONTENT_X, y);
            }
        }

        // 类型（靠右、X 左边；固定上限宽度 + 悬浮滚动）
        Component typeName = Component.translatable(ManualUi.zoneTypeKey(zone.type()));
        int typeW = Math.min(TYPE_LABEL_MAX_W, host.font().width(typeName));
        int typeX = host.theme.pageWidth() - CONTENT_X - ZONE_X_SIZE - 6 - typeW;
        boolean typeHovered = ManualUi.inside(pageX, pageY, typeX, y - 1, typeW, 18);

        // 坐标栏（类型左边；宽度 = 类型文字宽 ×2），字体 0.75 倍
        boolean coordHovered = ManualUi.inside(pageX, pageY, coordLeft, y - 1, coordW, 18);
        if (coordHovered) {
            WpPaintedButton.rowHover(guiGraphics, coordLeft, y - 1, coordW, 18);
        }
        host.ui.drawMarquee(guiGraphics, ManualUi.coordText(zone), coordLeft, y + 5, coordW,
            coordHovered, host.theme.inkMutedColor(), 0.75F, true);

        // 名称：优先占位（坐标栏不许盖它），太长截断 + 悬浮滚动
        host.ui.drawMarquee(guiGraphics, zone.name(), nameLeft, y + 4, nameMax,
            nameHovered, boxHovered ? 0xFFD24A : host.theme.inkColor(), 1.0F, true);

        // 类型名：固定上限宽度，放不下时悬浮滚动
        host.ui.drawMarquee(guiGraphics, typeName.getString(), typeX, y + 4, typeW,
            typeHovered, host.theme.inkMutedColor(), 1.0F, true);
        // X 按钮（12x12，垂直居中）
        int xX = host.theme.pageWidth() - CONTENT_X - ZONE_X_SIZE;
        boolean xHovered = ManualUi.inside(pageX, pageY, xX, y + 2, ZONE_X_SIZE, ZONE_X_SIZE);
        host.ui.drawSmallClose(guiGraphics, xX, y + 2, ZONE_X_SIZE, xHovered);
    }

    /** 清单滚动条（数量多于可见行时出现）。 */
    static void renderScrollbar(ManualScreen host, GuiGraphics guiGraphics,
                                int total, int visible, int scroll) {
        int x = host.theme.pageWidth() - ZONE_SCROLL_GAP - ZONE_SCROLL_W;
        int top = ZONE_LIST_TOP;
        int height = visible * ZONE_ROW - 2;
        guiGraphics.fill(x, top, x + ZONE_SCROLL_W, top + height, 0x33000000);
        int thumb = Math.max(12, height * visible / total);
        int maxScroll = Math.max(1, total - visible);
        int thumbY = top + (height - thumb) * scroll / maxScroll;
        guiGraphics.fill(x, thumbY, x + ZONE_SCROLL_W, thumbY + thumb, 0x99000000);
    }
}
