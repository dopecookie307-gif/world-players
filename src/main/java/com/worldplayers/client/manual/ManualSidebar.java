package com.worldplayers.client.manual;

import com.worldplayers.client.ManualTheme;
import com.worldplayers.config.WPClientConfig;
import com.worldplayers.ui.widget.WpPaintedButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import static com.worldplayers.client.manual.ManualLayout.*;

/**
 * 手册左侧的栏位栏：编辑按钮（羽毛笔 ↔ ✓）、三个栏位、拖拽排序、栏位命中。
 *
 * <p>顺序与命中都按 0.3.3alpha7 原逻辑；持有 host 只为读写 {@code order} / {@code currentTab}。</p>
 */
final class ManualSidebar {
    private final ManualScreen host;

    private boolean editMode;
    /** 正在拖动的栏位 id；-1 = 没在拖。 */
    private int dragTab = -1;
    private int dragSlot = -1;
    private int hoverSlot = -1;

    ManualSidebar(ManualScreen host) {
        this.host = host;
    }

    boolean editMode() {
        return editMode;
    }

    boolean dragActive() {
        return dragTab >= 0;
    }

    /** 正在拖拽的栏位 id（画拖拽影像用）。 */
    int dragTabId() {
        return dragTab;
    }

    /** 窗口尺寸变了，拖动状态作废。 */
    void resetDrag() {
        this.dragTab = -1;
        this.dragSlot = -1;
        this.hoverSlot = -1;
    }

    /** 把保存的顺序读进 {@code host.order}（构造时一次）。 */
    void loadOrder() {
        boolean[] used = new boolean[TAB_COUNT];
        int n = 0;
        String raw = WPClientConfig.sidebarOrder();
        for (String part : raw.split(",")) {
            int tab = tabFromId(part.trim());
            if (tab >= 0 && !used[tab] && n < TAB_COUNT) {
                host.order[n++] = tab;
                used[tab] = true;
            }
        }
        // 2026-12-14（基地阶段 1）：配置里没有的新栏位按默认顺序插位 —— 基地仓储默认第二。
        // 旧配置里只有 region,render,members 时 → 插在 region 之后，原来的顺序不乱。
        for (int tab : TAB_DEFAULT_ORDER) {
            if (used[tab]) {
                continue;
            }
            int defaultIndex = 0;
            for (int i = 0; i < TAB_DEFAULT_ORDER.length; i++) {
                if (TAB_DEFAULT_ORDER[i] == tab) {
                    defaultIndex = i;
                    break;
                }
            }
            int insert = Math.min(defaultIndex, n);
            for (int i = n; i > insert; i--) {
                host.order[i] = host.order[i - 1];
            }
            host.order[insert] = tab;
            used[tab] = true;
            n++;
        }
    }

    private static int tabFromId(String id) {
        for (int i = 0; i < TAB_COUNT; i++) {
            if (TAB_IDS[i].equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /** 把当前内存里的顺序写进配置（只有点 ✓ 才调用）。 */
    private void saveOrder() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < TAB_COUNT; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(TAB_IDS[host.order[i]]);
        }
        WPClientConfig.setSidebarOrder(builder.toString());
        WPClientConfig.save();
    }

    private void moveSlot(int from, int to) {
        // 视觉上两者互换位置 → 实际也做互换
        int swap = host.order[from];
        host.order[from] = host.order[to];
        host.order[to] = swap;
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    void render(GuiGraphics guiGraphics, float mouseX, float mouseY) {
        // ---- 左上角：编辑按钮（白色羽毛笔 ↔ 绿色 ✓） ----
        boolean penHovered = ManualUi.inside(mouseX, mouseY, PEN_X, PEN_Y, PEN_SIZE, PEN_SIZE);
        if (penHovered && !this.editMode) {
            guiGraphics.fill(PEN_X, PEN_Y, PEN_X + PEN_SIZE, PEN_Y + PEN_SIZE,
                host.theme.tabHoverColor());
        }
        if (this.editMode) {
            guiGraphics.fill(PEN_X, PEN_Y, PEN_X + PEN_SIZE, PEN_Y + PEN_SIZE,
                host.theme.tabActiveColor());
            ManualUi.drawTick(guiGraphics, PEN_X + 2, PEN_Y + 2, 14, host.theme.editIconColor());
        } else {
            guiGraphics.blit(ICON_PEN, PEN_X + 1, PEN_Y + 1, 0, 0, 16, 16, 16, 16);
        }

        // ---- 栏位 ----
        for (int slot = 0; slot < TAB_COUNT; slot++) {
            int x = TAB_X;
            int y = TAB_TOP + slot * (TAB_H + TAB_GAP);
            int tab = host.order[slot];

            boolean dragging = this.dragTab >= 0;
            boolean emptied = dragging && (slot == this.dragSlot || slot == this.hoverSlot);

            if (emptied) {
                host.ui.drawEmptySlot(guiGraphics, x, y, TAB_W, TAB_H);
                // 拖拽悬停在别的栏位上时：原位置出现"被悬浮栏位的半透明影像"
                if (slot == this.dragSlot && this.hoverSlot >= 0 && this.hoverSlot != this.dragSlot) {
                    drawTab(guiGraphics, x, y, host.order[this.hoverSlot], false, false, 0.45F);
                }
            } else {
                boolean hovered = ManualUi.inside(mouseX, mouseY, x, y, TAB_W, TAB_H) && !dragging;
                drawTab(guiGraphics, x, y, tab, tab == host.currentTab, hovered, 1.0F);
            }
        }
    }

    void drawTab(GuiGraphics guiGraphics, int x, int y, int tab, boolean active,
                 boolean hovered, float alpha) {
        int alphaByte = (int) (Mth.clamp(alpha, 0.0F, 1.0F) * 255.0F);
        int back = active ? host.theme.tabActiveColor()
            : (hovered ? host.theme.tabHoverColor() : host.theme.tabBackColor());
        int border = host.theme.tabBorderColor();
        if (alpha < 1.0F) {
            back = ManualTheme.withAlpha(back, (int) (alphaByte * 0.45F));
            border = ManualTheme.withAlpha(border, (int) (alphaByte * 0.55F));
        }

        guiGraphics.fill(x, y, x + TAB_W, y + TAB_H, back);
        WpPaintedButton.border(guiGraphics, x, y, TAB_W, TAB_H, border);

        // 图标
        if (alpha < 1.0F) {
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        }
        if (tab == TAB_MEMBERS) {
            // 玩家头颅走物品模型渲染 → 自动适配材质包
            guiGraphics.renderItem(new net.minecraft.world.item.ItemStack(
                net.minecraft.world.item.Items.PLAYER_HEAD), x + 4, y + 3);
        } else if (tab == TAB_STORAGE) {
            // 基地仓储：箱子物品（主人 2026-12-13 定，图标 = 箱子）
            guiGraphics.renderItem(new net.minecraft.world.item.ItemStack(
                net.minecraft.world.item.Items.CHEST), x + 4, y + 3);
        } else {
            guiGraphics.blit(TAB_ICONS[tab], x + 5, y + 4, 0, 0, 16, 16, 16, 16);
        }
        if (alpha < 1.0F) {
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }

        int textColor = host.theme.tabTextColor();
        if (alpha < 1.0F) {
            textColor = ManualTheme.withAlpha(textColor, alphaByte);
        }
        guiGraphics.drawString(host.font(), Component.translatable(TAB_KEYS[tab]), x + 25, y + 8,
            textColor, false);
    }

    /** 编辑按钮的悬浮提示（羽毛 = 编辑顺序，勾 = 保存）。 */
    void renderTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY, float pageX, float pageY) {
        if (!ManualUi.inside(pageX, pageY, PEN_X, PEN_Y, PEN_SIZE, PEN_SIZE)) {
            return;
        }
        Component hint = Component.translatable(this.editMode
            ? "gui.worldplayers.manual.save_hint"
            : "gui.worldplayers.manual.edit_hint");
        guiGraphics.renderTooltip(host.font(), hint, mouseX, mouseY);
    }

    // ------------------------------------------------------------------
    // 命中 / 拖拽
    // ------------------------------------------------------------------

    int slotAt(float pageX, float pageY) {
        for (int slot = 0; slot < TAB_COUNT; slot++) {
            int y = TAB_TOP + slot * (TAB_H + TAB_GAP);
            if (ManualUi.inside(pageX, pageY, TAB_X, y, TAB_W, TAB_H)) {
                return slot;
            }
        }
        return -1;
    }

    /** 编辑按钮 / 栏位：命中就处理并返回 true（只在类型列表视图调用）。 */
    boolean handleClick(float pageX, float pageY) {
        if (ManualUi.inside(pageX, pageY, PEN_X, PEN_Y, PEN_SIZE, PEN_SIZE)) {
            host.playButtonClick();
            if (this.editMode) {
                this.saveOrder();
                this.editMode = false;
            } else {
                this.editMode = true;
            }
            resetDrag();
            return true;
        }
        int slot = slotAt(pageX, pageY);
        if (slot >= 0) {
            if (this.editMode) {
                this.dragTab = host.order[slot];
                this.dragSlot = slot;
                this.hoverSlot = -1;
            } else {
                host.currentTab = host.order[slot];
                host.playButtonClick();
            }
            return true;
        }
        return false;
    }

    void dragTo(float pageX, float pageY) {
        this.hoverSlot = slotAt(pageX, pageY);
    }

    /** 松手：互换两个栏位。 */
    void release(float pageX, float pageY) {
        int slot = slotAt(pageX, pageY);
        if (slot >= 0 && slot != this.dragSlot) {
            moveSlot(this.dragSlot, slot);
            host.playButtonClick();
        }
        resetDrag();
    }
}
