package com.worldplayers.ui.debug;

import com.worldplayers.ui.widget.WpButton;
import com.worldplayers.ui.widget.WpButtonBar;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 按钮四态演示屏（R1 · 2026-12-11，只给开发者验收用）。
 *
 * <p>按 F9 打开 / F9 或 ESC 关闭。演示内容：</p>
 * <ul>
 *   <li>常态按钮：可点、按下即响、带 hover 提示；</li>
 *   <li>hover 按钮：强制高亮（不用把鼠标挪过去也能看到原版高亮贴图）；</li>
 *   <li>已按下按钮：当前状态的样子（disabled 贴图 + 亮字）；</li>
 *   <li>不可点按钮：disabled 贴图 + 灰字，**点了必须没反应、没声音**；</li>
 *   <li>计数按钮：连点验证音效与回调，每次 +1。</li>
 * </ul>
 *
 * <p>正式界面（互动菜单）落地后本页仍保留，作为以后改按钮组件时的回归自测。</p>
 */
public final class WpButtonGalleryScreen extends Screen {
    private static final int BUTTON_WIDTH = 176;
    private static final int BUTTON_HEIGHT = 20;
    private static final int SPACING = 4;
    private static final int GROUP_GAP = 10;

    private final List<WpButton> buttons = new ArrayList<>();
    private int counterClicks;
    private int disabledClicks;
    private WpButton counterButton;
    private int layoutTop;
    private int layoutBottom;

    public WpButtonGalleryScreen() {
        super(Component.translatable("gui.worldplayers.button_gallery.title"));
    }

    @Override
    protected void init() {
        this.buttons.clear();
        this.counterClicks = 0;

        WpButton normal = WpButton.of(0, 0, BUTTON_WIDTH, BUTTON_HEIGHT,
                tr("gui.worldplayers.button_gallery.normal"), this::countClick)
            .tooltip(() -> Component.translatable("gui.worldplayers.button_gallery.tooltip"));
        WpButton hover = WpButton.of(0, 0, BUTTON_WIDTH, BUTTON_HEIGHT,
                tr("gui.worldplayers.button_gallery.hover"), this::countClick)
            .previewState(WpButton.State.HOVERED);
        WpButton selected = WpButton.of(0, 0, BUTTON_WIDTH, BUTTON_HEIGHT,
                tr("gui.worldplayers.button_gallery.selected"), this::countClick)
            .selected(true);
        WpButton disabled = WpButton.of(0, 0, BUTTON_WIDTH, BUTTON_HEIGHT,
                tr("gui.worldplayers.button_gallery.disabled"), () -> this.disabledClicks++);
        disabled.setEnabled(false);

        this.counterButton = WpButton.of(0, 0, BUTTON_WIDTH, BUTTON_HEIGHT,
            Component.translatable("gui.worldplayers.button_gallery.counter", 0), this::countClick);

        WpButtonBar bar = new WpButtonBar(WpButtonBar.Axis.VERTICAL, SPACING);
        bar.add(normal).add(hover).add(selected).add(disabled)
            .groupGap(GROUP_GAP).add(this.counterButton);

        int left = (this.width - bar.width()) / 2;
        this.layoutTop = (this.height - bar.height()) / 2 - 10;
        this.layoutBottom = this.layoutTop + bar.height();
        bar.layoutTopLeft(left, this.layoutTop);

        for (WpButton button : bar.buttons()) {
            this.buttons.add(button);
            this.addRenderableWidget(button);
        }
    }

    private void countClick() {
        this.counterClicks++;
        this.counterButton.setMessage(
            Component.translatable("gui.worldplayers.button_gallery.counter", this.counterClicks));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);

        graphics.drawCenteredString(this.font, this.title, this.width / 2, this.layoutTop - 26, 0xFFFFFFFF);
        graphics.drawCenteredString(this.font,
            Component.translatable("gui.worldplayers.button_gallery.note"),
            this.width / 2, this.layoutTop - 14, 0xFFA0A0A0);
        graphics.drawCenteredString(this.font,
            Component.translatable("gui.worldplayers.button_gallery.hint"),
            this.width / 2, this.layoutBottom + 8, 0xFFA0A0A0);
        if (this.disabledClicks > 0) {
            graphics.drawCenteredString(this.font,
                Component.translatable("gui.worldplayers.button_gallery.leak", this.disabledClicks),
                this.width / 2, this.layoutBottom + 22, 0xFFFF5555);
        }

        // 提示最后画，免得被兄弟按钮盖住
        for (WpButton button : this.buttons) {
            button.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_F9) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 单人游戏不暂停：和以后的互动 HUD 保持同一手感。 */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static Component tr(String key) {
        return Component.translatable(key);
    }
}
