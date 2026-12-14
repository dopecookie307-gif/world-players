package com.worldplayers.client.manual;

import com.worldplayers.client.ManualTheme;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.ui.widget.WpPaintedButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * 手册的通用绘制原语：文字跑马灯、滚动条、勾选、小 ✕、类型图标 / 语言键。
 *
 * <p>所有方法都只是把 0.3.3alpha7 里 {@code ManualScreen} 的私有辅助方法原样搬出来，
 * 参数、取整与颜色都没有改。持有 host 只为读 {@code theme} / {@code font} / 页面尺寸。</p>
 */
final class ManualUi {
    private final ManualScreen host;

    ManualUi(ManualScreen host) {
        this.host = host;
    }

    static boolean inside(float x, float y, int rx, int ry, int rw, int rh) {
        return x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
    }

    /** 这个列表能显示几行。 */
    int visibleRowsFor(int top, int rowH) {
        return Math.max(1, (host.theme.pageHeight() - top - ManualLayout.LIST_BOTTOM_PAD) / rowH);
    }

    /** 在 size×size 的方框里画一个像素勾（左上原点）。 */
    static void drawTick(GuiGraphics guiGraphics, int x, int y, int size, int color) {
        int thickness = Math.max(1, size / 8);
        float x0 = x + size * 0.15F;
        float y0 = y + size * 0.52F;
        float x1 = x + size * 0.40F;
        float y1 = y + size * 0.80F;
        float x2 = x + size * 0.88F;
        float y2 = y + size * 0.12F;
        drawLine(guiGraphics, x0, y0, x1, y1, thickness, color);
        drawLine(guiGraphics, x1, y1, x2, y2, thickness, color);
    }

    static void drawLine(GuiGraphics guiGraphics, float x0, float y0, float x1, float y1,
                         int thickness, int color) {
        int steps = Math.max(1, Math.round(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)) * 2.0F));
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            int px = Math.round(Mth.lerp(t, x0, x1));
            int py = Math.round(Mth.lerp(t, y0, y1));
            guiGraphics.fill(px, py, px + thickness, py + thickness, color);
        }
    }

    /**
     * 在页面坐标 (x, y) 的 width 宽区域里画一行文字：
     * 放得下就正常画；放不下就截成「…」；鼠标悬浮时缓慢滚动显示全文。
     * {@code scale} 是字的缩放（坐标栏用 0.75）；{@code leftAlign} 为 true 时左对齐、否则居中。
     */
    void drawMarquee(GuiGraphics gui, String text, int x, int y, int width,
                     boolean hovered, int color, float scale, boolean leftAlign) {
        if (width <= 0 || text.isEmpty()) {
            return;
        }
        int fullW = Math.round(host.font().width(text) * scale);
        if (fullW > width && hovered) {
            // 悬浮 + 放不下：横向缓慢滚动，末尾停一下再回到开头。
            // 不走 scissor（在缩放 pose 下容易裁空）：按像素偏移截子串，文字永远在框内。
            int overflow = Math.max(1, Math.round(fullW - width + 14.0F));
            int shift = (int) ((System.currentTimeMillis() / 50L) % (overflow + 40L));
            if (shift > overflow) {
                shift = overflow;
            }
            String scrolled = substrFrom(text, shift);
            String visible = host.font().plainSubstrByWidth(scrolled,
                Math.max(1, (int) (width / scale)));
            gui.pose().pushPose();
            gui.pose().translate(x, y, 0.0F);
            gui.pose().scale(scale, scale, 1.0F);
            gui.drawString(host.font(), visible, 0, 0, color, false);
            gui.pose().popPose();
            return;
        }
        String shown = text;
        if (fullW > width) {
            shown = host.font().plainSubstrByWidth(text,
                Math.max(0, (int) (width / scale) - host.font().width("…"))) + "…";
        }
        int shownW = Math.round(host.font().width(shown) * scale);
        int drawX = leftAlign ? x : x + (width - shownW) / 2;
        gui.pose().pushPose();
        gui.pose().translate(drawX, y, 0.0F);
        gui.pose().scale(scale, scale, 1.0F);
        gui.drawString(host.font(), shown, 0, 0, color, false);
        gui.pose().popPose();
    }

    /** 从文本里跳过前 shift 像素，返回剩下的部分（滚动显示用，避免 scissor 裁剪）。 */
    private String substrFrom(String text, int shift) {
        int acc = 0;
        for (int i = 0; i < text.length(); i++) {
            int w = host.font().width(String.valueOf(text.charAt(i)));
            if (acc + w > shift) {
                return text.substring(i);
            }
            acc += w;
        }
        return "";
    }

    /** 清单图标的一圈细线边框。 */
    void drawIconBorder(GuiGraphics gui, int x, int y, int size) {
        drawIconBorderStatic(gui, host.theme, x, y, size);
    }

    /** 静态版：详情页也要画同样的边框。 */
    public static void drawIconBorderStatic(GuiGraphics gui, ManualTheme theme, int x, int y, int size) {
        int color = ManualTheme.withAlpha(theme.inkMutedColor(), 0x66);
        gui.fill(x, y, x + size, y + 1, color);
        gui.fill(x, y + size - 1, x + size, y + size, color);
        gui.fill(x, y, x + 1, y + size, color);
        gui.fill(x + size - 1, y, x + size, y + size, color);
    }

    /** 农田区域的右下角小图标：没有作物 → 泥土；有 → 数量最多那种作物的种子。 */
    void renderCropBadge(GuiGraphics gui, ItemStack stack, int iconX, int iconY) {
        if (stack.isEmpty()) {
            return;
        }
        gui.pose().pushPose();
        gui.pose().translate(iconX + 8.0F, iconY + 8.0F, 200.0F);
        gui.pose().scale(0.5F, 0.5F, 1.0F);
        gui.renderItem(stack, 0, 0);
        gui.pose().popPose();
    }

    /** 空槽（拖拽编辑时的源位置）。 */
    void drawEmptySlot(GuiGraphics guiGraphics, int x, int y, int w, int h) {
        guiGraphics.fill(x, y, x + w, y + h, host.theme.slotEmptyBackColor());
        WpPaintedButton.border(guiGraphics, x, y, w, h, host.theme.slotEmptyBorderColor());
    }

    /** 小 ✕ 按钮（清单行尾）。 */
    void drawSmallClose(GuiGraphics guiGraphics, int x, int y, int size, boolean hovered) {
        guiGraphics.fill(x, y, x + size, y + size,
            hovered ? host.theme.closeHoverColor() : host.theme.closeColor());
        WpPaintedButton.thinCross(guiGraphics, x, y, size, host.theme.closeGlyphColor());
    }

    /** 原版样式按钮（删除确认窗）。 */
    void drawVanillaButton(GuiGraphics guiGraphics, int x, int y, int w, int h,
                           Component label, boolean hovered) {
        WpPaintedButton.sprite(guiGraphics, host.font(), x, y, w, h, label, hovered);
    }

    /** 画竖向滚动条（内容多于可见行才画；勾选项 / 类型列表共用）。 */
    void renderListScrollbar(GuiGraphics gui, int top, int rowH, int total, int visible, int scroll) {
        if (total <= visible) {
            return;
        }
        int x = host.theme.pageWidth() - ManualLayout.LIST_SCROLL_GAP - ManualLayout.LIST_SCROLL_W;
        int height = visible * rowH - 2;
        gui.fill(x, top, x + ManualLayout.LIST_SCROLL_W, top + height, 0x33000000);
        int thumb = Math.max(12, height * visible / total);
        int maxScroll = Math.max(1, total - visible);
        int thumbY = top + (height - thumb) * Math.max(0, scroll) / maxScroll;
        gui.fill(x, thumbY, x + ManualLayout.LIST_SCROLL_W, thumbY + thumb, 0x99000000);
    }

    /** 点到滚动条了吗。 */
    boolean listScrollbarAt(float pageX, float pageY, int top, int rowH, int total, int visible) {
        if (total <= visible) {
            return false;
        }
        int x = host.theme.pageWidth() - ManualLayout.LIST_SCROLL_GAP - ManualLayout.LIST_SCROLL_W;
        return inside(pageX, pageY, x - 2, top, ManualLayout.LIST_SCROLL_W + 4, visible * rowH - 2);
    }

    /** 拖滚动条 → 对应的滚动行数。 */
    int listScrollFromMouse(float pageY, int top, int rowH, int total, int visible) {
        int max = Math.max(0, total - visible);
        if (max <= 0) {
            return 0;
        }
        int height = visible * rowH - 2;
        int thumb = Math.max(12, height * visible / total);
        float ratio = (pageY - top - thumb / 2.0F) / Math.max(1, height - thumb);
        return Mth.clamp(Math.round(ratio * max), 0, max);
    }

    /** 编辑羽毛：白色羽毛 ↔ 绿色 ✓（成员页 / 类型顺序 / 工作区顺序共用）。 */
    void renderFeather(GuiGraphics guiGraphics, float mouseX, float mouseY, int y, boolean editActive) {
        int x = ManualLayout.FEATHER_X;
        boolean hovered = inside(mouseX, mouseY, x, y,
            ManualLayout.FEATHER_SIZE, ManualLayout.FEATHER_SIZE);
        if (editActive) {
            guiGraphics.fill(x, y, x + ManualLayout.FEATHER_SIZE, y + ManualLayout.FEATHER_SIZE,
                host.theme.tabActiveColor());
            drawTick(guiGraphics, x + 2, y + 2, 12, host.theme.editIconColor());
            return;
        }
        if (hovered) {
            guiGraphics.fill(x, y, x + ManualLayout.FEATHER_SIZE, y + ManualLayout.FEATHER_SIZE,
                host.theme.tabHoverColor());
        }
        guiGraphics.blit(ManualLayout.ICON_PEN, x, y, 0, 0,
            ManualLayout.FEATHER_SIZE, ManualLayout.FEATHER_SIZE, 16, 16);
    }

    static ItemStack zoneIcon(String type) {
        // 图标、颜色、名称、说明都在元数据表里（supplier 懒取，类加载期不碰 registry）
        return com.worldplayers.resident.ZoneType.of(type).icon().get();
    }

    static String zoneTypeKey(String type) {
        return com.worldplayers.resident.ZoneType.of(type).nameKey();
    }

    /** 详情页用：类型 → 语言键。 */
    static String typeKey(String type) {
        return zoneTypeKey(type);
    }

    /** 清单里的坐标文本：工作区的第一选择点。 */
    static String coordText(WorkZone zone) {
        var first = zone.origin();
        return first.getX() + ", " + first.getY() + ", " + first.getZ();
    }

    /** 坐标栏 [左边, 宽度]：固定上限，避免长类型名 / 长坐标挤压名称栏。 */
    int[] coordBounds(WorkZone zone) {
        Component typeName = Component.translatable(zoneTypeKey(zone.type()));
        int typeW = Math.min(ManualLayout.TYPE_LABEL_MAX_W, host.font().width(typeName));
        int typeX = host.theme.pageWidth() - ManualLayout.CONTENT_X - ManualLayout.ZONE_X_SIZE - 6 - typeW;
        int width = Mth.clamp(Math.round(host.font().width(coordText(zone)) * 0.75F) + 4, 44, 64);
        return new int[]{typeX - 6 - width, width};
    }
}
