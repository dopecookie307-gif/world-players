package com.worldplayers.ui.widget;

import net.minecraft.resources.ResourceLocation;

/**
 * 按钮的视觉参数（R1 · 2026-12-11）。
 *
 * <p>只描述「长什么样」，不描述「点了做什么」。想换主题 = 换一个实例，
 * 不用碰 {@link WpButton} 的渲染代码。</p>
 *
 * <p>贴图全部是原版资源，不复制任何 png：
 * <ul>
 *   <li>{@code widget/button}：常态（灰白）</li>
 *   <li>{@code widget/button_highlighted}：hover（原版高亮）</li>
 *   <li>{@code widget/button_disabled}：已按下 / 不可点（同一张，靠文字色区分）</li>
 * </ul>
 * 原版 1.21 没有独立的「按下」贴图（按下时鼠标在按钮上 = hover），
 * MCA Reborn 的互动按钮也是这个观感，所以这里不发明第四张图。</p>
 *
 * @param spriteNormal     常态贴图
 * @param spriteHovered    hover 贴图
 * @param spriteDisabled   「已按下 / 不可点」共用的贴图
 * @param textColor        常态文字色（ARGB）
 * @param textColorHovered hover 文字色（ARGB）
 * @param textColorSelected 已按下（当前状态）文字色（ARGB）——比 disabled 亮，看得出是「选中」不是「坏掉」
 * @param textColorDisabled 不可点文字色（ARGB）
 * @param clickSound       点击是否播原版 {@code UI_BUTTON_CLICK}
 */
public record WpButtonStyle(
    ResourceLocation spriteNormal,
    ResourceLocation spriteHovered,
    ResourceLocation spriteDisabled,
    int textColor,
    int textColorHovered,
    int textColorSelected,
    int textColorDisabled,
    boolean clickSound
) {
    /** 原版三张图 + 原版文字色（白 / 白 / 白 / 灰）。 */
    public static final WpButtonStyle VANILLA = new WpButtonStyle(
        ResourceLocation.withDefaultNamespace("widget/button"),
        ResourceLocation.withDefaultNamespace("widget/button_highlighted"),
        ResourceLocation.withDefaultNamespace("widget/button_disabled"),
        0xFFFFFFFF,
        0xFFFFFFFF,
        0xFFFFFFFF,
        0xFFA0A0A0,
        true);

    /** 以后旧屏的「黑色按钮」主题预留位；现在与 {@link #VANILLA} 相同，不参与旧屏改造。 */
    public static WpButtonStyle vanilla() {
        return VANILLA;
    }

    /** 按状态取贴图。 */
    public ResourceLocation spriteFor(WpButton.State state) {
        return switch (state) {
            case NORMAL -> this.spriteNormal;
            case HOVERED -> this.spriteHovered;
            case SELECTED, DISABLED -> this.spriteDisabled;
        };
    }

    /** 按状态取文字色。 */
    public int textColorFor(WpButton.State state) {
        return switch (state) {
            case NORMAL -> this.textColor;
            case HOVERED -> this.textColorHovered;
            case SELECTED -> this.textColorSelected;
            case DISABLED -> this.textColorDisabled;
        };
    }
}
