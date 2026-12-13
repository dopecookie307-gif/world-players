package com.worldplayers.ui.widget;

import java.util.ArrayList;
import java.util.List;

/**
 * 按钮排列器（R1 · 2026-12-11）。
 *
 * <p><b>坐标只在这里算。</b>业务界面只负责「按顺序 add 哪些按钮、锚点在哪、边距多少」，
 * 不许出现 {@code x + 21 * i} 这种手算（19 号文档的硬约束）。</p>
 *
 * <p>排列器本身不渲染、不处理鼠标：排好坐标后由 Screen {@code addRenderableWidget}
 * 统一收编，原版的 hover / 点击 / 音效全部白拿。</p>
 *
 * <p>没有分割线：MCA Reborn 7.8.1 的互动界面本来就没有分割线（主人 2026-12-11 拍板不要）。</p>
 */
public final class WpButtonBar {
    /** 排列方向。 */
    public enum Axis {
        /** 从上往下。 */
        VERTICAL,
        /** 从左往右。 */
        HORIZONTAL
    }

    private final Axis axis;
    private final int spacing;
    private final List<WpButton> buttons = new ArrayList<>();
    /** 第 i 个按钮前面要留多少像素（i = 0 不使用）。 */
    private final List<Integer> spacings = new ArrayList<>();
    /** 下一次 {@link #add} 之前要额外留的组间距；用掉就清零。 */
    private int pendingGap;

    public WpButtonBar(Axis axis, int spacing) {
        this.axis = axis == null ? Axis.VERTICAL : axis;
        this.spacing = Math.max(0, spacing);
    }

    /**
     * 在下一个按钮前多留一段距离（模式组 / 互动组之间的空档）。
     * 只影响紧随其后的那一个按钮。
     */
    public WpButtonBar groupGap(int pixels) {
        this.pendingGap = Math.max(0, pixels);
        return this;
    }

    public WpButtonBar add(WpButton button) {
        if (button == null) {
            return this;
        }
        if (!this.buttons.isEmpty()) {
            this.spacings.add(this.pendingGap > 0 ? this.pendingGap : this.spacing);
        } else {
            this.spacings.add(0);
        }
        this.pendingGap = 0;
        this.buttons.add(button);
        return this;
    }

    public List<WpButton> buttons() {
        return List.copyOf(this.buttons);
    }

    /** 排列后的总宽（纵向时 = 最宽按钮；横向时 = 全宽 + 间距）。 */
    public int width() {
        if (this.buttons.isEmpty()) {
            return 0;
        }
        if (this.axis == Axis.HORIZONTAL) {
            int total = 0;
            for (int i = 0; i < this.buttons.size(); i++) {
                total += this.buttons.get(i).getWidth() + this.spacings.get(i);
            }
            return total;
        }
        int max = 0;
        for (WpButton button : this.buttons) {
            max = Math.max(max, button.getWidth());
        }
        return max;
    }

    /** 排列后的总高（纵向时 = 全高 + 间距；横向时 = 最高按钮）。 */
    public int height() {
        if (this.buttons.isEmpty()) {
            return 0;
        }
        if (this.axis == Axis.VERTICAL) {
            int total = 0;
            for (int i = 0; i < this.buttons.size(); i++) {
                total += this.buttons.get(i).getHeight() + this.spacings.get(i);
            }
            return total;
        }
        int max = 0;
        for (WpButton button : this.buttons) {
            max = Math.max(max, button.getHeight());
        }
        return max;
    }

    /**
     * 右上角排列：整条 bar 贴右边缘 {@code marginRight}、顶边 {@code marginTop}，按钮左对齐。
     *
     * @param screenWidth 当前 GUI 宽度（{@code Screen#width}，已含 GUI 缩放）
     */
    public void layoutTopRight(int screenWidth, int marginRight, int marginTop) {
        int left = screenWidth - marginRight - this.width();
        int top = marginTop;
        for (int i = 0; i < this.buttons.size(); i++) {
            WpButton button = this.buttons.get(i);
            if (this.axis == Axis.VERTICAL) {
                top += this.spacings.get(i);
                button.setPosition(left, top);
                top += button.getHeight();
            } else {
                left += this.spacings.get(i);
                button.setPosition(left, top);
                left += button.getWidth();
            }
        }
    }

    /**
     * 左上角排列：贴左边缘 {@code marginLeft}、顶边 {@code marginTop}。
     * 互动菜单的「模式组」以后可能用，R1 先备着。
     */
    public void layoutTopLeft(int marginLeft, int marginTop) {
        int left = marginLeft;
        int top = marginTop;
        for (int i = 0; i < this.buttons.size(); i++) {
            WpButton button = this.buttons.get(i);
            if (this.axis == Axis.VERTICAL) {
                top += this.spacings.get(i);
                button.setPosition(left, top);
                top += button.getHeight();
            } else {
                left += this.spacings.get(i);
                button.setPosition(left, top);
                left += button.getWidth();
            }
        }
    }
}
