package com.worldplayers.client.manual;

import com.worldplayers.config.WPClientConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import static com.worldplayers.client.manual.ManualLayout.*;

/**
 * 手册「手册渲染」页：七个勾选项（居民状态浮窗 / 道路 / 工作区域 / 工程 / 床 / 禁行 / 娱乐），
 * 直接读写 {@link WPClientConfig}，勾选立即影响渲染并存盘。
 */
public final class ManualRenderPage {
    private final ManualScreen host;

    /** 勾选项滚动（以后勾选项会更多）。 */
    private int scroll;
    private boolean scrollDragging;

    ManualRenderPage(ManualScreen host) {
        this.host = host;
    }

    private ManualUi ui() {
        return host.ui;
    }

    void resetDrag() {
        this.scrollDragging = false;
    }

    private static boolean[] values() {
        return new boolean[]{
            WPClientConfig.showResidentStatusCard(),
            WPClientConfig.showCityRoads(),
            WPClientConfig.showWorkArea(),
            WPClientConfig.showBuildingProject(),
            WPClientConfig.showBedBinding(),
            WPClientConfig.showForbidden(),
            WPClientConfig.showEntertainment()
        };
    }

    void render(GuiGraphics guiGraphics) {
        boolean[] values = values();
        int visible = ui().visibleRowsFor(CHECK_TOP, CHECK_ROW);
        this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, values.length - visible));
        int end = Math.min(values.length, this.scroll + visible);
        for (int i = this.scroll; i < end; i++) {
            int y = CHECK_TOP + (i - this.scroll) * CHECK_ROW;
            drawCheckbox(guiGraphics, CONTENT_X, y, values[i]);
            guiGraphics.drawString(host.font(), Component.translatable(RENDER_KEYS[i]),
                CONTENT_X + 18, y + 1, host.theme.inkColor(), false);
        }
        ui().renderListScrollbar(guiGraphics, CHECK_TOP, CHECK_ROW, values.length, visible, this.scroll);
    }

    private void drawCheckbox(GuiGraphics guiGraphics, int x, int y, boolean checked) {
        // 黑色外线 → 白色边框 → 灰色底
        guiGraphics.fill(x - 1, y - 1, x + CHECK_SIZE + 1, y + CHECK_SIZE + 1,
            host.theme.checkLineColor());
        guiGraphics.fill(x, y, x + CHECK_SIZE, y + CHECK_SIZE, host.theme.checkBorderColor());
        guiGraphics.fill(x + 1, y + 1, x + CHECK_SIZE - 1, y + CHECK_SIZE - 1,
            host.theme.checkBackColor());
        if (checked) {
            ManualUi.drawTick(guiGraphics, x + 2, y + 2, CHECK_SIZE - 4, host.theme.checkMarkColor());
        }
    }

    private int checkboxAt(float pageX, float pageY) {
        int visible = ui().visibleRowsFor(CHECK_TOP, CHECK_ROW);
        int start = Mth.clamp(this.scroll, 0, Math.max(0, RENDER_KEYS.length - visible));
        int end = Math.min(RENDER_KEYS.length, start + visible);
        for (int i = start; i < end; i++) {
            int y = CHECK_TOP + (i - start) * CHECK_ROW;
            // 勾选框 + 右侧文字一起算点击区
            if (ManualUi.inside(pageX, pageY, CONTENT_X - 2, y - 3, 118, CHECK_SIZE + 6)) {
                return i;
            }
        }
        return -1;
    }

    /** 勾选项点击 / 滚动条。返回 true = 已处理。 */
    boolean handleClick(float pageX, float pageY) {
        int visible = ui().visibleRowsFor(CHECK_TOP, CHECK_ROW);
        if (ui().listScrollbarAt(pageX, pageY, CHECK_TOP, CHECK_ROW, RENDER_KEYS.length, visible)) {
            this.scrollDragging = true;
            this.scroll = ui().listScrollFromMouse(pageY, CHECK_TOP, CHECK_ROW,
                RENDER_KEYS.length, visible);
            return true;
        }
        int option = checkboxAt(pageX, pageY);
        if (option >= 0) {
            toggleOption(option);
            return true;
        }
        return false;
    }

    boolean scroll(float pageX, float pageY, double scrollY) {
        if (scrollY == 0.0D) {
            return false;
        }
        int visible = ui().visibleRowsFor(CHECK_TOP, CHECK_ROW);
        if (ManualUi.inside(pageX, pageY, CONTENT_X - 4, CHECK_TOP - 2,
                host.theme.pageWidth() - CONTENT_X * 2 + 8, host.theme.pageHeight() - CHECK_TOP)) {
            int max = Math.max(0, RENDER_KEYS.length - visible);
            this.scroll = Mth.clamp(this.scroll - (int) Math.signum(scrollY), 0, max);
            return true;
        }
        return false;
    }

    boolean drag(float pageY) {
        if (!this.scrollDragging) {
            return false;
        }
        this.scroll = ui().listScrollFromMouse(pageY, CHECK_TOP, CHECK_ROW,
            RENDER_KEYS.length, ui().visibleRowsFor(CHECK_TOP, CHECK_ROW));
        return true;
    }

    boolean release() {
        if (!this.scrollDragging) {
            return false;
        }
        this.scrollDragging = false;
        return true;
    }

    /** 禁行区域勾选项 → 说明文字。返回 true = 已处理。 */
    boolean tooltip(GuiGraphics guiGraphics, int mouseX, int mouseY, float pageX, float pageY) {
        if (checkboxAt(pageX, pageY) != 5) {
            return false;
        }
        guiGraphics.renderTooltip(host.font(),
            Component.translatable("gui.worldplayers.zone.type.forbidden.tooltip"),
            mouseX, mouseY);
        return true;
    }

    /** 勾选项 → 配置。 */
    private void toggleOption(int index) {
        switch (index) {
            case 0 -> WPClientConfig.setShowResidentStatusCard(!WPClientConfig.showResidentStatusCard());
            case 1 -> WPClientConfig.setShowCityRoads(!WPClientConfig.showCityRoads());
            case 2 -> WPClientConfig.setShowWorkArea(!WPClientConfig.showWorkArea());
            case 3 -> WPClientConfig.setShowBuildingProject(!WPClientConfig.showBuildingProject());
            case 4 -> WPClientConfig.setShowBedBinding(!WPClientConfig.showBedBinding());
            case 5 -> WPClientConfig.setShowForbidden(!WPClientConfig.showForbidden());
            case 6 -> WPClientConfig.setShowEntertainment(!WPClientConfig.showEntertainment());
            default -> {
                return;
            }
        }
        WPClientConfig.save();
        host.playButtonClick();
    }
}
