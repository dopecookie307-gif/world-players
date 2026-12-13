package com.worldplayers.ui.widget;

import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;

/**
 * World Players 的统一按钮（R1 · 2026-12-11）。
 *
 * <p><b>这是新 UI 唯一允许使用的按钮。</b>任何地方都不许再手绘
 * {@code fill(...)} + {@code drawString} 拼一个按钮出来（维护规则第 9 条）。</p>
 *
 * <p>四态（与 MCA Reborn 7.8.1 的观感一致）：</p>
 * <ol>
 *   <li><b>常态</b>：原版 {@code widget/button}，白字；</li>
 *   <li><b>hover</b>：原版 {@code widget/button_highlighted}（原版同款高亮）；</li>
 *   <li><b>已按下 / 当前状态</b>：{@code widget/button_disabled} + 亮字（看得出是「选中」）；</li>
 *   <li><b>不可点</b>：{@code widget/button_disabled} + 灰字。</li>
 * </ol>
 *
 * <p>点击行为照抄原版 {@link AbstractButton}：按下瞬间播 {@code UI_BUTTON_CLICK} 并执行回调
 * （不是松开时）；不可点时不响、不执行。</p>
 *
 * <p>坐标一律由 {@link WpButtonBar} 排，业务代码不手算。</p>
 */
public final class WpButton extends AbstractButton {
    /** 按钮的视觉 / 可用状态。 */
    public enum State {
        /** 常态。 */
        NORMAL,
        /** 鼠标悬停（原版高亮）。 */
        HOVERED,
        /** 已按下 / 当前状态：不可点，但视觉上是「选中」。 */
        SELECTED,
        /** 不可点：没有对应功能或条件不满足。 */
        DISABLED
    }

    private WpButtonStyle style = WpButtonStyle.vanilla();
    private Runnable action = () -> {
    };
    /** 悬停提示（倒计时 / 不可点原因）；null = 不显示。 */
    @Nullable
    private Supplier<Component> tooltipSupplier;
    /** 业务上的「当前已处于该状态」（互动菜单的置灰用）。 */
    private boolean selected;
    /** 仅给四态演示屏用的强制外观；正常界面保持 null。 */
    @Nullable
    private State previewState;

    public WpButton(int x, int y, int width, int height, Component label) {
        super(x, y, width, height, label);
    }

    /** 常用构造：位置 + 尺寸 + 文案 + 点击回调。 */
    public static WpButton of(int x, int y, int width, int height, Component label, Runnable action) {
        WpButton button = new WpButton(x, y, width, height, label);
        button.action = action == null ? () -> {
        } : action;
        return button;
    }

    public WpButton style(WpButtonStyle style) {
        this.style = style == null ? WpButtonStyle.vanilla() : style;
        return this;
    }

    /** 覆盖点击回调（链式写法，供演示屏 / 组装器用）。 */
    public WpButton onPress(Runnable callback) {
        this.action = callback == null ? () -> {
        } : callback;
        return this;
    }

    /** 悬停提示；传 null 关掉。定时刷新请用不可变的 supplier（每 tick 求值只发生在 hover 时）。 */
    public WpButton tooltip(@Nullable Supplier<Component> supplier) {
        this.tooltipSupplier = supplier;
        return this;
    }

    /** 标记「当前已经处于这个状态」：外观变 disabled、且不可点。 */
    public WpButton selected(boolean selected) {
        this.selected = selected;
        if (selected) {
            this.active = false;
        }
        return this;
    }

    /**
     * 一次设定「能不能点 + 是不是当前状态」（互动 HUD 每帧状态刷新用）。
     *
     * <p>分开调 {@link #setEnabled} / {@link #selected} 会互相覆盖 {@code active}，
     * 所以这里给一个组合入口。</p>
     */
    public WpButton state(boolean enabled, boolean selected) {
        this.selected = selected;
        this.active = enabled && !selected;
        return this;
    }

    public boolean isSelected() {
        return this.selected;
    }

    /** 只给四态演示屏：强制某个外观（不影响可点性）。 */
    public WpButton previewState(@Nullable State state) {
        this.previewState = state;
        return this;
    }

    /** 业务层开关（与 {@link #selected} 分开：disabled 是「条件不满足」）。 */
    public void setEnabled(boolean enabled) {
        this.active = enabled;
        if (enabled) {
            this.selected = false;
        }
    }

    @Override
    public void onPress() {
        this.action.run();
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        State state = this.currentState(mouseX, mouseY);
        graphics.setColor(1.0F, 1.0F, 1.0F, this.alpha);
        graphics.blitSprite(this.style.spriteFor(state), this.getX(), this.getY(), this.getWidth(), this.getHeight());
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        int color = this.style.textColorFor(state);
        graphics.drawCenteredString(
            Minecraft.getInstance().font,
            this.getMessage(),
            this.getX() + this.getWidth() / 2,
            this.getY() + (this.getHeight() - 8) / 2,
            color);
    }

    /**
     * 画悬停提示。由 Screen 在「所有按钮都画完之后」统一调用——
     * 放在按钮自己的 render 里会被后画的兄弟按钮盖住。
     */
    public void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        // 提示只看指针的几何位置：不可点 / 已按下的按钮也要能显示原因或倒计时
        if (this.tooltipSupplier == null || !this.visible || !this.pointerInside(mouseX, mouseY)) {
            return;
        }
        Component text = this.tooltipSupplier.get();
        if (text == null) {
            return;
        }
        graphics.renderTooltip(Minecraft.getInstance().font, text, mouseX, mouseY);
    }

    /** 指针是否落在按钮矩形内（纯几何，不看 active / focused）。 */
    private boolean pointerInside(int mouseX, int mouseY) {
        return mouseX >= this.getX() && mouseX < this.getX() + this.getWidth()
            && mouseY >= this.getY() && mouseY < this.getY() + this.getHeight();
    }

    /**
     * 鼠标是否真的落在这个按钮上。
     *
     * <p>**不要用 {@code isHoveredOrFocused()}**：点击后按钮会拿到键盘焦点，
     * 那个方法会在鼠标移开之后继续返回 true —— 表现就是「点过的按钮一直亮着、提示一直挂着」。
     * 这里只看指针几何位置，并且不可点的按钮不参与 hover。</p>
     */
    private boolean isPointerOver(int mouseX, int mouseY) {
        return this.visible && this.active && this.isMouseOver(mouseX, mouseY);
    }

    private State currentState(int mouseX, int mouseY) {
        if (this.previewState != null) {
            return this.previewState;
        }
        if (!this.active) {
            return this.selected ? State.SELECTED : State.DISABLED;
        }
        return this.isPointerOver(mouseX, mouseY) ? State.HOVERED : State.NORMAL;
    }

    @Override
    public void playDownSound(SoundManager soundManager) {
        if (this.style.clickSound()) {
            super.playDownSound(soundManager);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, this.getMessage());
    }
}
