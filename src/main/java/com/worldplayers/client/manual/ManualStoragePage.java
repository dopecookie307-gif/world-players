package com.worldplayers.client.manual;

import com.worldplayers.client.BaseBlockPickMode;
import com.worldplayers.client.BaseStore;
import com.worldplayers.client.RegionPlanner;
import com.worldplayers.network.BaseSyncPayload;
import com.worldplayers.ui.widget.WpPaintedButton;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import static com.worldplayers.client.manual.ManualLayout.*;

/**
 * 手册「基地仓储」页（基地阶段 1，0.3.4alpha4）。
 *
 * <p>侧边栏只加这一栏；进页面后**页顶三块大按钮**切换内容（不是下拉、不是子标签栏），
 * 三块按钮纵向排列、全宽、文字居左：</p>
 * <ol>
 *   <li>殖民地物品 = 所有基地容器物品合计（工作方块内容物不记）；</li>
 *   <li>基地 = 基地实例列表（与区域选择栏同一数据源 {@link ZoneStore}），点进去 → 区域详情；</li>
 *   <li>独立工作方块 = 「登记工作方块」按钮 + 已登记列表（图标 / 名称 / 坐标，点击高亮）。</li>
 * </ol>
 */
final class ManualStoragePage {
    private static final int MODE_COLONY = 0;
    private static final int MODE_BASES = 1;
    private static final int MODE_STANDALONE = 2;
    private static final String[] MODE_KEYS = {
        "gui.worldplayers.manual.storage.colony",
        "gui.worldplayers.manual.storage.bases",
        "gui.worldplayers.manual.storage.standalone"
    };

    private final ManualScreen host;
    private int mode;
    private int scroll;
    private boolean scrollDragging;

    ManualStoragePage(ManualScreen host) {
        this.host = host;
    }

    /** 打开「基地仓储」页时调用：重置滚动并请服务端重发一份基地快照。 */
    void onOpen() {
        this.scroll = 0;
        this.scrollDragging = false;
        BaseStore.requestRefresh();
        com.worldplayers.client.ItemAllowanceStore.request();
    }

    // ------------------------------------------------------------------
    // 布局辅助
    // ------------------------------------------------------------------

    private int contentTop() {
        int top = STORAGE_LIST_TOP;
        if (this.mode == MODE_STANDALONE) {
            top += STORAGE_ACTION_H + 6;
        }
        if (this.mode == MODE_COLONY) {
            // 「物品允许」按钮（在「所有物品」下、物品清单上，2026-12-15 晚）
            top += STORAGE_ACTION_H + 6;
            if (!BaseStore.colonyComplete()) {
                top += 12;
            }
        }
        return top;
    }

    private int visibleRows() {
        return this.host.ui.visibleRowsFor(contentTop(), STORAGE_ROW);
    }

    private int rowCount() {
        return switch (this.mode) {
            case MODE_COLONY -> BaseStore.colony().size();
            default -> BaseStore.standalone().size();
        };
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    void render(GuiGraphics gui, float pageX, float pageY) {
        int buttonW = this.host.theme.pageWidth() - STORAGE_MARGIN * 2;
        for (int i = 0; i < 3; i++) {
            int y = STORAGE_BUTTON_TOP + i * (STORAGE_BUTTON_H + STORAGE_BUTTON_GAP);
            boolean hovered = ManualUi.inside(pageX, pageY, STORAGE_MARGIN, y, buttonW, STORAGE_BUTTON_H);
            boolean active = this.mode == i;
            WpPaintedButton.spriteBack(gui, STORAGE_MARGIN, y, buttonW, STORAGE_BUTTON_H, hovered || active);
            if (active) {
                gui.fill(STORAGE_MARGIN, y, STORAGE_MARGIN + buttonW, y + STORAGE_BUTTON_H, 0x33000000);
            }
            Component label = Component.translatable(MODE_KEYS[i]);
            gui.drawString(this.host.font(), label, STORAGE_MARGIN + 8,
                y + (STORAGE_BUTTON_H - 8) / 2, 0xFFFFFF, true);
        }

        switch (this.mode) {
            case MODE_COLONY -> renderColony(gui, pageX, pageY);
            default -> renderStandalone(gui, pageX, pageY);
        }
    }

    private void renderColony(GuiGraphics gui, float pageX, float pageY) {
        int buttonW = this.host.theme.pageWidth() - STORAGE_MARGIN * 2;
        boolean allowanceHovered = ManualUi.inside(pageX, pageY, STORAGE_MARGIN, STORAGE_LIST_TOP,
            buttonW, STORAGE_ACTION_H);
        WpPaintedButton.spriteBack(gui, STORAGE_MARGIN, STORAGE_LIST_TOP, buttonW, STORAGE_ACTION_H,
            allowanceHovered);
        Component allowance = Component.translatable("gui.worldplayers.manual.storage.allowance");
        gui.drawString(this.host.font(), allowance, STORAGE_MARGIN + 8,
            STORAGE_LIST_TOP + (STORAGE_ACTION_H - 8) / 2, 0xFFFFFF, true);

        int top = contentTop();
        if (!BaseStore.colonyComplete()) {
            gui.drawString(this.host.font(),
                Component.translatable("gui.worldplayers.manual.storage.incomplete"),
                CONTENT_X, top - 12, this.host.theme.inkMutedColor(), false);
        }
        List<BaseSyncPayload.ItemLine> items = BaseStore.colony();
        if (items.isEmpty()) {
            gui.drawString(this.host.font(),
                Component.translatable("gui.worldplayers.manual.storage.colony_empty"),
                CONTENT_X, top, this.host.theme.inkMutedColor(), false);
            return;
        }
        int visible = visibleRows();
        this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, items.size() - visible));
        int end = Math.min(items.size(), this.scroll + visible);
        for (int i = this.scroll; i < end; i++) {
            int y = top + (i - this.scroll) * STORAGE_ROW;
            BaseSyncPayload.ItemLine line = items.get(i);
            gui.renderItem(line.stack(), CONTENT_X, y + 2);
            this.host.ui.drawMarquee(gui, line.stack().getHoverName().getString(), CONTENT_X + 20, y + 6,
                this.host.theme.pageWidth() - CONTENT_X * 2 - 20 - 48, false,
                this.host.theme.inkColor(), 1.0F, true);
            String count = "×" + line.total();
            gui.drawString(this.host.font(), count,
                this.host.theme.pageWidth() - CONTENT_X - this.host.font().width(count),
                y + 6, this.host.theme.inkMutedColor(), false);
        }
        this.host.ui.renderListScrollbar(gui, top, STORAGE_ROW, items.size(), visible, this.scroll);
    }

    private void renderStandalone(GuiGraphics gui, float pageX, float pageY) {
        int buttonW = this.host.theme.pageWidth() - STORAGE_MARGIN * 2;
        boolean hovered = ManualUi.inside(pageX, pageY, STORAGE_MARGIN, STORAGE_LIST_TOP,
            buttonW, STORAGE_ACTION_H);
        WpPaintedButton.spriteBack(gui, STORAGE_MARGIN, STORAGE_LIST_TOP, buttonW, STORAGE_ACTION_H, hovered);
        Component label = Component.translatable("gui.worldplayers.manual.storage.register");
        gui.drawString(this.host.font(), label, STORAGE_MARGIN + 8,
            STORAGE_LIST_TOP + (STORAGE_ACTION_H - 8) / 2, 0xFFFFFF, true);

        int top = contentTop();
        List<BaseSyncPayload.Standalone> list = BaseStore.standalone();
        if (list.isEmpty()) {
            gui.drawString(this.host.font(),
                Component.translatable("gui.worldplayers.manual.storage.standalone_empty"),
                CONTENT_X, top, this.host.theme.inkMutedColor(), false);
            return;
        }
        int visible = visibleRows();
        this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, list.size() - visible));
        int end = Math.min(list.size(), this.scroll + visible);
        for (int i = this.scroll; i < end; i++) {
            int y = top + (i - this.scroll) * STORAGE_ROW;
            BaseSyncPayload.Standalone entry = list.get(i);
            ItemStack icon = BaseStore.blockIcon(entry.blockId());
            gui.renderItem(icon.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.CRAFTING_TABLE) : icon,
                CONTENT_X, y + 2);
            this.host.ui.drawMarquee(gui, BaseStore.blockName(entry.blockId()).getString(),
                CONTENT_X + 20, y + 6, this.host.theme.pageWidth() - CONTENT_X * 3 - 20, false,
                this.host.theme.inkColor(), 1.0F, true);
            String coords = entry.pos().getX() + ", " + entry.pos().getY() + ", " + entry.pos().getZ();
            this.host.ui.drawMarquee(gui, coords, this.host.theme.pageWidth() - CONTENT_X - 56, y + 7, 56,
                false, this.host.theme.inkMutedColor(), 0.75F, true);
        }
        this.host.ui.renderListScrollbar(gui, top, STORAGE_ROW, list.size(), visible, this.scroll);
    }

    // ------------------------------------------------------------------
    // 点击 / 滚轮 / 滚动条
    // ------------------------------------------------------------------

    boolean handleClick(float pageX, float pageY) {
        int buttonW = this.host.theme.pageWidth() - STORAGE_MARGIN * 2;
        for (int i = 0; i < 3; i++) {
            int y = STORAGE_BUTTON_TOP + i * (STORAGE_BUTTON_H + STORAGE_BUTTON_GAP);
            if (ManualUi.inside(pageX, pageY, STORAGE_MARGIN, y, buttonW, STORAGE_BUTTON_H)) {
                // 2026-12-15 主人定：「基地 >」不再展示基地列表，直接去区域选择的基地子类列表。
                if (i == MODE_BASES) {
                    this.host.openBaseListFromStorage();
                    return true;
                }
                this.mode = i;
                this.scroll = 0;
                this.scrollDragging = false;
                this.host.playButtonClick();
                return true;
            }
        }
        if (this.mode == MODE_COLONY
                && ManualUi.inside(pageX, pageY, STORAGE_MARGIN, STORAGE_LIST_TOP, buttonW, STORAGE_ACTION_H)) {
            this.host.playButtonClick();
            if (this.host.minecraft() != null) {
                this.host.minecraft().setScreen(new com.worldplayers.client.ItemAllowanceScreen());
            }
            return true;
        }
        if (this.mode == MODE_STANDALONE
                && ManualUi.inside(pageX, pageY, STORAGE_MARGIN, STORAGE_LIST_TOP, buttonW, STORAGE_ACTION_H)) {
            this.host.playButtonClick();
            BaseBlockPickMode.enter();
            this.host.onClose();
            return true;
        }
        int top = contentTop();
        int visible = visibleRows();
        int row = rowAt(pageX, pageY);
        if (row >= 0) {
            if (this.mode == MODE_STANDALONE) {
                List<BaseSyncPayload.Standalone> list = BaseStore.standalone();
                if (row < list.size()) {
                    this.host.playButtonClick();
                    RegionPlanner.highlightBlock(list.get(row).pos());
                    if (this.host.minecraft() != null) {
                        this.host.minecraft().setScreen(null);
                    }
                    return true;
                }
            }
            return true;
        }
        // 滚动条
        if (this.rowCount() > visible
                && this.host.ui.listScrollbarAt(pageX, pageY, top, STORAGE_ROW, rowCount(), visible)) {
            this.scrollDragging = true;
            this.scroll = this.host.ui.listScrollFromMouse(pageY, top, STORAGE_ROW, rowCount(), visible);
            return true;
        }
        return false;
    }

    private int rowAt(float pageX, float pageY) {
        int top = contentTop();
        if (!ManualUi.inside(pageX, pageY, CONTENT_X - 2, top - 2,
                this.host.theme.pageWidth() - CONTENT_X * 2 + 4, visibleRows() * STORAGE_ROW + 4)) {
            return -1;
        }
        int index = this.scroll + (int) ((pageY - top) / STORAGE_ROW);
        return index >= 0 && index < rowCount() ? index : -1;
    }

    boolean scroll(float pageX, float pageY, double scrollY) {
        if (scrollY == 0.0D) {
            return false;
        }
        int top = contentTop();
        if (!ManualUi.inside(pageX, pageY, CONTENT_X - 2, top - 2,
                this.host.theme.pageWidth() - CONTENT_X * 2 + 4, visibleRows() * STORAGE_ROW + 4)) {
            return false;
        }
        int max = Math.max(0, rowCount() - visibleRows());
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(scrollY), 0, max);
        return true;
    }

    boolean drag(float pageX, float pageY) {
        if (!this.scrollDragging) {
            return false;
        }
        this.scroll = this.host.ui.listScrollFromMouse(pageY, contentTop(), STORAGE_ROW,
            rowCount(), visibleRows());
        return true;
    }

    boolean release() {
        if (this.scrollDragging) {
            this.scrollDragging = false;
            return true;
        }
        return false;
    }
}
