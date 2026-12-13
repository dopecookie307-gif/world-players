package com.worldplayers.ui.widget;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * 旧屏（手册 / 区域详情 / 居民界面）手绘按钮的**过渡组件**（F5 · 2026-12-12）。
 *
 * <p>为什么需要它：这三个屏的「按钮」不是原版 {@code Button}，而是各画各的
 * {@code fill(...)} 方框 + 像素勾 / 叉 / 箭头。直接换成 {@link WpButton}
 * 会改掉外观（原版贴图 ≠ 手绘，F5 要求像素级不变），所以先把**结构完全同构**的那几种
 * 图形抽到这里：颜色、像素偏移、绘制顺序逐字节照抄旧代码，调用点只留一行。</p>
 *
 * <p>规矩：</p>
 * <ul>
 *   <li><b>新 UI 不许用这里的东西</b> —— 新界面一律 {@link WpButton} + {@link WpButtonBar}；</li>
 *   <li>这里只收「旧屏里出现 ≥2 次且参数完全一致」的图形，形状不同的各留各的；</li>
 *   <li>任何改动都必须保持像素一致（F5 验收：逐屏截图比对）。</li>
 * </ul>
 */
public final class WpPaintedButton {
    private WpPaintedButton() {
    }

    /** 浅白框的常态底色（区域详情 / 手册里的勾选框、设置行、加号框都是这一套）。 */
    public static final int BOX_IDLE = 0x22FFFFFF;
    /** 浅白框的悬浮底色。 */
    public static final int BOX_HOVER = 0x44FFFFFF;

    /** 列表行 / 可点文字块的悬浮底色（比按钮框更淡一层）。 */
    public static final int ROW_HOVER = 0x33FFFFFF;

    /** 区域详情勾选框里那个绿勾的颜色。 */
    public static final int CHECK_COLOR = 0xFF2FA83C;
    /** 区域详情工程行里那个红叉的颜色。 */
    public static final int CROSS_COLOR = 0xFF9A3A3A;

    /** 「浅白框」底：常态 / 悬浮两色。 */
    public static void box(GuiGraphics gui, int x, int y, int w, int h, boolean hover) {
        gui.fill(x, y, x + w, y + h, hover ? BOX_HOVER : BOX_IDLE);
    }

    /** 列表行 / 可点文字块的悬浮底：手册、区域详情、成员清单统一用这一层。 */
    public static void rowHover(GuiGraphics gui, int x, int y, int w, int h) {
        gui.fill(x, y, x + w, y + h, ROW_HOVER);
    }

    /** 1px 描边（四条 fill，和区域详情原来的 drawBorder 完全一致）。 */
    public static void border(GuiGraphics gui, int x, int y, int w, int h, int color) {
        gui.fill(x, y, x + w, y + 1, color);
        gui.fill(x, y + h - 1, x + w, y + h, color);
        gui.fill(x, y, x + 1, y + h, color);
        gui.fill(x + w - 1, y, x + w, y + h, color);
    }

    /**
     * 14×14 框里的像素勾（斜下 5 步 + 斜上 7 步）。
     * 与区域详情原来的勾选框 / 工程按钮同形，原点就是框的左上角。
     */
    public static void tick(GuiGraphics gui, int x, int y, int color) {
        for (int i = 0; i < 5; i++) {
            gui.fill(x + 3 + i, y + 8 + i, x + 4 + i, y + 9 + i, color);
        }
        for (int i = 0; i < 7; i++) {
            gui.fill(x + 6 + i, y + 10 - i, x + 7 + i, y + 11 - i, color);
        }
    }

    /** 14×14 框里的像素叉（两条 8 步斜线），与区域详情工程按钮的红叉同形。 */
    public static void cross14(GuiGraphics gui, int x, int y, int color) {
        for (int i = 0; i < 8; i++) {
            gui.fill(x + 3 + i, y + 3 + i, x + 4 + i, y + 4 + i, color);
            gui.fill(x + 14 - 4 - i, y + 3 + i, x + 14 - 3 - i, y + 4 + i, color);
        }
    }

    /**
     * size×size 方块里的细 ✕（从内缩 2 像素起画，逐格 1px 斜线）。
     * 手册清单行尾的 ✕、详情页右上角的 ✕ 都是这个形状。
     */
    public static void thinCross(GuiGraphics gui, int x, int y, int size, int color) {
        for (int i = 2; i < size - 2; i++) {
            gui.fill(x + i, y + i, x + i + 1, y + i + 1, color);
            gui.fill(x + size - 1 - i, y + i, x + size - i, y + i + 1, color);
        }
    }

    /** 12×12 方块里的「← 」箭头（手册子页 / 区域详情 / 居民界面的返回键同形）。 */
    public static void arrowLeft(GuiGraphics gui, int x, int y, int glyph) {
        gui.fill(x + 3, y + 5, x + 9, y + 7, glyph);
        gui.fill(x + 3, y + 4, x + 5, y + 8, glyph);
        gui.fill(x + 4, y + 3, x + 6, y + 5, glyph);
        gui.fill(x + 4, y + 7, x + 6, y + 9, glyph);
    }

    /** 原版贴图按钮的底（常态 / 悬浮）。 */
    public static void spriteBack(GuiGraphics gui, int x, int y, int w, int h, boolean hover) {
        gui.blitSprite(ResourceLocation.withDefaultNamespace(
            hover ? "widget/button_highlighted" : "widget/button"), x, y, w, h);
    }

    /** 原版贴图按钮 + 居中白字（带阴影），等价于手册 / 详情页原来的 drawVanillaButton。 */
    public static void sprite(GuiGraphics gui, Font font, int x, int y, int w, int h,
                              Component label, boolean hover) {
        spriteBack(gui, x, y, w, h, hover);
        gui.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2, 0xFFFFFF, true);
    }
}
