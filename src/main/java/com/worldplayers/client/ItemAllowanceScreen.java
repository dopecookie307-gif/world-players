package com.worldplayers.client;

import com.worldplayers.client.manual.ManualScreen;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * 物品允许（Item Allowance）页面（阶段 2，2026-12-15 晚）。
 *
 * <p>全局一份、全玩家共通。物品名单 = 居民能从基地拿走什么（黑名单禁止 / 白名单只允许）；
 * 食物名单 = 哪些食物算食物（黑名单不算 / 白名单只算名单内）。改动先留在本页面，
 * 退出时如果某个白名单为空会弹确认框，确认后才整体保存并回到「所有物品」。</p>
 */
public final class ItemAllowanceScreen extends Screen {
    private static final int TAB_ITEMS = 0;
    private static final int TAB_FOOD = 1;
    private static final int ROW_H = 18;
    private static final int RESULT_ROW_H = 14;

    private final List<String> itemList = new ArrayList<>();
    private final List<String> foodList = new ArrayList<>();
    private final boolean[] whitelist = new boolean[2];
    private int tab;

    private boolean initialized;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int backX;
    private int backY;
    private int backW;
    private int backH;
    private int tabY;
    private int tabX0;
    private int tabW;
    private int tabH;
    private int modeX;
    private int modeY;
    private int modeW;
    private int modeH;
    private int searchX;
    private int searchY;
    private int searchW;
    private int searchH;
    private int addX;
    private int addY;
    private int addW;
    private int addH;
    private int dropY;
    private int listTop;
    private int listBottom;

    @Nullable
    private EditBox searchBox;
    private String query = "";
    private List<ItemSearch.Entry> results = List.of();
    private int selectedResult = -1;
    private boolean dropdownOpen;
    private int listScroll;
    /** 搜索结果浮层的滚动起点（结果超出浮层高度时用滚轮翻）。 */
    private int resultScroll;

    private boolean modalOpen;
    private boolean modalItemEmpty;
    private boolean modalFoodEmpty;
    private int modalX;
    private int modalY;
    private int modalW;
    private int modalH;
    private int modalYesX;
    private int modalYesY;
    private int modalNoX;

    public ItemAllowanceScreen() {
        super(Component.translatable("gui.worldplayers.item_allowance.title"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 同手册：不要原版菜单模糊。 */
    @Override
    public void renderBackground(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    protected void init() {
        super.init();
        if (!this.initialized) {
            this.initialized = true;
            this.itemList.clear();
            this.itemList.addAll(ItemAllowanceStore.itemIds());
            this.foodList.clear();
            this.foodList.addAll(ItemAllowanceStore.foodIds());
            this.whitelist[TAB_ITEMS] = ItemAllowanceStore.itemWhitelist();
            this.whitelist[TAB_FOOD] = ItemAllowanceStore.foodWhitelist();
            ItemAllowanceStore.request();
        }
        this.computeLayout();
        this.searchBox = new EditBox(this.font, this.searchX, this.searchY, this.searchW, this.searchH,
            Component.translatable("gui.worldplayers.item_allowance.search_hint"));
        this.searchBox.setMaxLength(64);
        this.searchBox.setHint(Component.translatable("gui.worldplayers.item_allowance.search_hint"));
        this.searchBox.setResponder(this::onSearchChanged);
        this.searchBox.setValue(this.query);
        this.addRenderableWidget(this.searchBox);
        this.onSearchChanged(this.query);
    }

    private void computeLayout() {
        this.panelW = Math.min(380, Math.max(200, this.width - 16));
        this.panelH = Math.min(230, Math.max(160, this.height - 16));
        this.panelX = (this.width - this.panelW) / 2;
        this.panelY = (this.height - this.panelH) / 2;

        this.backX = this.panelX + 8;
        this.backY = this.panelY + 6;
        this.backW = 48;
        this.backH = 14;

        this.tabY = this.panelY + 26;
        this.tabW = 64;
        this.tabH = 16;
        this.tabX0 = this.panelX + 10;

        this.modeX = this.panelX + 10;
        this.modeY = this.panelY + 46;
        this.modeW = this.panelW - 20;
        this.modeH = 16;

        this.searchX = this.panelX + 10;
        this.searchY = this.panelY + 68;
        this.addW = 36;
        this.addH = 14;
        this.addX = this.panelX + this.panelW - 10 - this.addW;
        this.addY = this.searchY;
        this.searchW = Math.max(60, this.addX - this.searchX - 4);
        this.searchH = 14;
        this.dropY = this.searchY + this.searchH + 2;
        this.listTop = this.searchY + 22;
        this.listBottom = this.panelY + this.panelH - 10;
    }

    private List<String> currentList() {
        return this.tab == TAB_FOOD ? this.foodList : this.itemList;
    }

    private int visibleRows() {
        return Math.max(1, (this.listBottom - this.listTop) / ROW_H);
    }

    private static ItemStack stackOf(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.get(location);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(item);
    }

    private void onSearchChanged(String text) {
        this.query = text == null ? "" : text;
        if (this.query.isBlank()) {
            this.results = List.of();
            this.selectedResult = -1;
            this.dropdownOpen = false;
            this.resultScroll = 0;
            return;
        }
        this.results = ItemSearch.search(this.query, this.tab == TAB_FOOD);
        this.selectedResult = this.results.isEmpty() ? -1 : 0;
        this.resultScroll = 0;
        this.dropdownOpen = !this.results.isEmpty();
    }

    private void switchTab(int newTab) {
        if (newTab == this.tab) {
            return;
        }
        this.tab = newTab;
        this.query = "";
        if (this.searchBox != null) {
            this.searchBox.setValue("");
        }
        this.results = List.of();
        this.selectedResult = -1;
        this.dropdownOpen = false;
        this.resultScroll = 0;
        this.listScroll = 0;
    }

    private void addSelected() {
        if (this.selectedResult < 0 || this.selectedResult >= this.results.size()) {
            return;
        }
        String id = this.results.get(this.selectedResult).id();
        List<String> list = this.currentList();
        if (!list.contains(id)) {
            list.add(id);
            this.listScroll = Math.max(0, list.size() - this.visibleRows());
        }
        this.playClick();
        this.query = "";
        if (this.searchBox != null) {
            this.searchBox.setValue("");
        }
        this.results = List.of();
        this.selectedResult = -1;
        this.dropdownOpen = false;
        this.resultScroll = 0;
    }

    private void tryExit() {
        boolean itemEmpty = this.whitelist[TAB_ITEMS] && this.itemList.isEmpty();
        boolean foodEmpty = this.whitelist[TAB_FOOD] && this.foodList.isEmpty();
        if (itemEmpty || foodEmpty) {
            this.modalItemEmpty = itemEmpty;
            this.modalFoodEmpty = foodEmpty;
            this.modalOpen = true;
            this.playClick();
            return;
        }
        this.saveAndReturn();
    }

    private void saveAndReturn() {
        ItemAllowanceStore.save(this.whitelist[TAB_ITEMS], List.copyOf(this.itemList),
            this.whitelist[TAB_FOOD], List.copyOf(this.foodList));
        ManualScreen.openStorage();
    }

    private void playClick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
        }
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        gui.fill(0, 0, this.width, this.height, 0x99000000);
        gui.fill(this.panelX - 1, this.panelY - 1, this.panelX + this.panelW + 1,
            this.panelY + this.panelH + 1, 0xFF000000);
        gui.fill(this.panelX, this.panelY, this.panelX + this.panelW,
            this.panelY + this.panelH, 0xE0221C16);

        this.renderTop(gui, mouseX, mouseY);
        // 0.3.4alpha12：搜索浮层打开时整块名单区不画 —— 物品图标走独立绘制批次，z 抬高盖不住它，
        // 直接不画就不会从结果浮层底下漏出来（结果区就是完整的名单区）
        if (!this.dropdownOpen) {
            this.renderList(gui);
        }
        // widget（搜索框）先画；候选清单 / 弹窗 / 悬浮提示在它上面
        super.render(gui, mouseX, mouseY, partialTick);
        if (this.dropdownOpen) {
            this.renderResults(gui);
        }
        if (this.modalOpen) {
            this.renderModal(gui);
        } else if (this.inside(mouseX, mouseY, this.modeX, this.modeY, this.modeW, this.modeH)) {
            // 2026-12-16 步骤 2 收尾：物品 / 食物用各自的黑白 hover 文案
            String suffix = this.tab == TAB_FOOD ? ".food" : "";
            gui.renderTooltip(this.font, Component.translatable(
                (this.whitelist[this.tab]
                    ? "gui.worldplayers.item_allowance.white.tooltip"
                    : "gui.worldplayers.item_allowance.black.tooltip") + suffix), mouseX, mouseY);
        }
    }

    private void renderTop(GuiGraphics gui, int mouseX, int mouseY) {
        boolean backHover = this.inside(mouseX, mouseY, this.backX, this.backY, this.backW, this.backH);
        gui.fill(this.backX, this.backY, this.backX + this.backW, this.backY + this.backH,
            backHover ? 0xFF4B3A24 : 0xFF2E251B);
        gui.drawCenteredString(this.font, Component.translatable("gui.worldplayers.item_allowance.back"),
            this.backX + this.backW / 2, this.backY + (this.backH - 8) / 2, 0xFFFFF4D8);
        gui.drawString(this.font, this.title, this.backX + this.backW + 8, this.panelY + 9,
            0xFFFFF4D8, false);

        for (int i = 0; i < 2; i++) {
            int x = this.tabX0 + i * (this.tabW + 4);
            boolean active = this.tab == i;
            boolean hover = this.inside(mouseX, mouseY, x, this.tabY, this.tabW, this.tabH);
            gui.fill(x, this.tabY, x + this.tabW, this.tabY + this.tabH,
                active ? 0xFF4B3A24 : hover ? 0xFF342A1C : 0xFF241D15);
            gui.drawCenteredString(this.font,
                Component.translatable(i == TAB_FOOD
                    ? "gui.worldplayers.item_allowance.tab.food"
                    : "gui.worldplayers.item_allowance.tab.items"),
                x + this.tabW / 2, this.tabY + (this.tabH - 8) / 2,
                active ? 0xFFFFFFFF : 0xFFD8C8A8);
        }

        // 黑 / 白名单切换：黑 / 白普通正方形 + 名单名
        boolean white = this.whitelist[this.tab];
        int squareX = this.modeX + 2;
        int squareY = this.modeY + 3;
        gui.fill(squareX, squareY, squareX + 10, squareY + 10, white ? 0xFFFFFFFF : 0xFF000000);
        gui.fill(squareX - 1, squareY - 1, squareX + 11, squareY, 0xFF8A6B4A);
        gui.fill(squareX - 1, squareY + 10, squareX + 11, squareY + 11, 0xFF8A6B4A);
        gui.fill(squareX - 1, squareY, squareX, squareY + 10, 0xFF8A6B4A);
        gui.fill(squareX + 10, squareY, squareX + 11, squareY + 10, 0xFF8A6B4A);
        gui.drawString(this.font, Component.translatable(white
                ? "gui.worldplayers.item_allowance.mode.white"
                : "gui.worldplayers.item_allowance.mode.black"),
            squareX + 16, this.modeY + 4, 0xFFFFFFFF, false);

        boolean addHover = this.inside(mouseX, mouseY, this.addX, this.addY, this.addW, this.addH);
        gui.fill(this.addX, this.addY, this.addX + this.addW, this.addY + this.addH,
            addHover ? 0xFF4B3A24 : 0xFF2E251B);
        gui.drawCenteredString(this.font, "✓", this.addX + this.addW / 2,
            this.addY + (this.addH - 8) / 2, 0xFFFFFFFF);
    }

    private void renderList(GuiGraphics gui) {
        List<String> list = this.currentList();
        int visible = this.visibleRows();
        this.listScroll = Mth.clamp(this.listScroll, 0, Math.max(0, list.size() - visible));
        if (list.isEmpty()) {
            gui.drawString(this.font, Component.translatable("gui.worldplayers.item_allowance.empty"),
                this.panelX + 12, this.listTop + 4, 0xFFB8B8B8, false);
            return;
        }
        int iconX = this.panelX + 12;
        int nameX = iconX + 20;
        int maxNameW = this.panelX + this.panelW - 10 - 16 - nameX;
        for (int i = 0; i < visible; i++) {
            int index = this.listScroll + i;
            if (index >= list.size()) {
                break;
            }
            String id = list.get(index);
            int y = this.listTop + i * ROW_H;
            ItemStack stack = stackOf(id);
            if (!stack.isEmpty()) {
                gui.renderItem(stack, iconX, y);
                gui.drawString(this.font,
                    this.font.plainSubstrByWidth(stack.getHoverName().getString(), maxNameW),
                    nameX, y + 4, 0xFFFFFFFF, false);
            } else {
                gui.drawString(this.font, this.font.plainSubstrByWidth(id, maxNameW),
                    iconX, y + 4, 0xFFB8B8B8, false);
            }
            int xX = this.panelX + this.panelW - 10 - 12;
            gui.fill(xX, y + 3, xX + 12, y + 15, 0xFF3A2E20);
            gui.drawCenteredString(this.font, "✕", xX + 6, y + 5, 0xFFFF9A9A);
        }
        if (list.size() > visible) {
            int max = list.size() - visible;
            int barX = this.panelX + this.panelW - 4;
            gui.fill(barX, this.listTop, barX + 2, this.listBottom, 0x33FFFFFF);
            int track = this.listBottom - this.listTop;
            int thumb = Math.max(8, track * visible / list.size());
            int thumbY = this.listTop + (track - thumb) * this.listScroll / Math.max(1, max);
            gui.fill(barX, thumbY, barX + 2, thumbY + thumb, 0xAAFFFFFF);
        }
    }

    /** 搜索浮层最多能完整显示几行（浮层盖住整块名单区，高度跟名单区一致）。 */
    private int resultVisibleRows() {
        return Math.max(1, (this.listBottom - this.dropY - 2) / RESULT_ROW_H);
    }

    private int resultLeft() {
        return this.panelX + 10;
    }

    private int resultWidth() {
        return this.panelW - 20;
    }

    private void renderResults(GuiGraphics gui) {
        int left = this.resultLeft();
        int width = this.resultWidth();
        int rows = this.resultVisibleRows();
        int maxScroll = Math.max(0, this.results.size() - rows);
        this.resultScroll = Mth.clamp(this.resultScroll, 0, maxScroll);
        // 结果浮层 = 名单区整块（z 抬高，画在列表之后），不再让名单图标 / 文字漏出来
        gui.pose().pushPose();
        gui.pose().translate(0.0F, 0.0F, 100.0F);
        gui.fill(left - 1, this.dropY - 1, left + width + 1, this.listBottom + 1, 0xFF000000);
        gui.fill(left, this.dropY, left + width, this.listBottom, 0xFF2B2B2B);
        for (int i = 0; i < rows; i++) {
            int index = this.resultScroll + i;
            if (index >= this.results.size()) {
                break;
            }
            ItemSearch.Entry entry = this.results.get(index);
            int y = this.dropY + 1 + i * RESULT_ROW_H;
            if (index == this.selectedResult) {
                gui.fill(left, y, left + width, y + RESULT_ROW_H, 0x3300FF88);
            }
            gui.pose().pushPose();
            gui.pose().translate(left + 2.0F, y + 1.0F, 200.0F);
            gui.pose().scale(0.625F, 0.625F, 1.0F);
            gui.renderItem(entry.stack(), 0, 0);
            gui.pose().popPose();
            gui.drawString(this.font,
                this.font.plainSubstrByWidth(entry.name(), width - 22),
                left + 16, y + 3, 0xFFFFFFFF, false);
        }
        if (this.results.size() > rows) {
            int barX = left + width - 4;
            int trackTop = this.dropY + 1;
            int track = this.listBottom - 1 - trackTop;
            gui.fill(barX, trackTop, barX + 2, this.listBottom - 1, 0x33FFFFFF);
            int thumb = Math.max(8, track * rows / this.results.size());
            int thumbY = trackTop + (track - thumb) * this.resultScroll / Math.max(1, maxScroll);
            gui.fill(barX, thumbY, barX + 2, thumbY + thumb, 0xAAFFFFFF);
        }
        gui.pose().popPose();
    }

    private void renderModal(GuiGraphics gui) {
        gui.fill(0, 0, this.width, this.height, 0x99000000);
        this.modalW = Math.min(320, this.panelW - 20);
        int lines = (this.modalItemEmpty ? 1 : 0) + (this.modalFoodEmpty ? 1 : 0);
        this.modalH = 58 + lines * 12;
        this.modalX = (this.width - this.modalW) / 2;
        this.modalY = (this.height - this.modalH) / 2;
        gui.fill(this.modalX - 1, this.modalY - 1, this.modalX + this.modalW + 1,
            this.modalY + this.modalH + 1, 0xFF000000);
        gui.fill(this.modalX, this.modalY, this.modalX + this.modalW,
            this.modalY + this.modalH, 0xFF2B241C);
        int textY = this.modalY + 10;
        if (this.modalItemEmpty) {
            gui.drawWordWrap(this.font, Component.translatable(
                "gui.worldplayers.item_allowance.whitelist_empty.item"),
                this.modalX + 10, textY, this.modalW - 20, 0xFFFFFFFF);
            textY += 12;
        }
        if (this.modalFoodEmpty) {
            gui.drawWordWrap(this.font, Component.translatable(
                "gui.worldplayers.item_allowance.whitelist_empty.food"),
                this.modalX + 10, textY, this.modalW - 20, 0xFFFFFFFF);
        }
        int buttonW = 56;
        int buttonH = 16;
        int buttonY = this.modalY + this.modalH - buttonH - 8;
        this.modalYesX = this.modalX + this.modalW / 2 - buttonW - 4;
        this.modalYesY = buttonY;
        this.modalNoX = this.modalX + this.modalW / 2 + 4;
        gui.fill(this.modalYesX, buttonY, this.modalYesX + buttonW, buttonY + buttonH, 0xFF4B3A24);
        gui.fill(this.modalNoX, buttonY, this.modalNoX + buttonW, buttonY + buttonH, 0xFF332A20);
        gui.drawCenteredString(this.font, Component.translatable("gui.worldplayers.item_allowance.yes"),
            this.modalYesX + buttonW / 2, buttonY + 4, 0xFFFFFFFF);
        gui.drawCenteredString(this.font, Component.translatable("gui.worldplayers.item_allowance.no"),
            this.modalNoX + buttonW / 2, buttonY + 4, 0xFFFFFFFF);
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (this.modalOpen) {
            int buttonW = 56;
            int buttonH = 16;
            if (inside(mouseX, mouseY, this.modalYesX, this.modalYesY, buttonW, buttonH)) {
                this.modalOpen = false;
                this.playClick();
                this.saveAndReturn();
            } else if (inside(mouseX, mouseY, this.modalNoX, this.modalYesY, buttonW, buttonH)) {
                this.modalOpen = false;
                this.playClick();
            }
            return true;
        }
        if (inside(mouseX, mouseY, this.backX, this.backY, this.backW, this.backH)) {
            this.playClick();
            this.tryExit();
            return true;
        }
        for (int i = 0; i < 2; i++) {
            int x = this.tabX0 + i * (this.tabW + 4);
            if (inside(mouseX, mouseY, x, this.tabY, this.tabW, this.tabH)) {
                this.playClick();
                this.switchTab(i);
                return true;
            }
        }
        if (inside(mouseX, mouseY, this.modeX, this.modeY, this.modeW, this.modeH)) {
            this.whitelist[this.tab] = !this.whitelist[this.tab];
            this.playClick();
            return true;
        }
        if (inside(mouseX, mouseY, this.addX, this.addY, this.addW, this.addH)) {
            this.addSelected();
            return true;
        }
        if (this.dropdownOpen) {
            int left = this.resultLeft();
            int width = this.resultWidth();
            if (inside(mouseX, mouseY, left, this.dropY, width, this.listBottom - this.dropY)) {
                int rows = this.resultVisibleRows();
                int row = (int) ((mouseY - this.dropY - 1) / RESULT_ROW_H);
                int index = this.resultScroll + row;
                if (row >= 0 && row < rows && index >= 0 && index < this.results.size()) {
                    this.selectedResult = index;
                    this.playClick();
                }
                return true;
            }
        }
        List<String> list = this.currentList();
        if (inside(mouseX, mouseY, this.panelX, this.listTop, this.panelW,
                this.listBottom - this.listTop)) {
            int row = (int) ((mouseY - this.listTop) / ROW_H);
            int index = this.listScroll + row;
            int xX = this.panelX + this.panelW - 10 - 12;
            if (row >= 0 && index < list.size()
                    && inside(mouseX, mouseY, xX, this.listTop + row * ROW_H + 3, 12, 12)) {
                list.remove(index);
                this.playClick();
                return true;
            }
        }
        boolean onSearch = inside(mouseX, mouseY, this.searchX, this.searchY, this.searchW, this.searchH);
        boolean onResults = this.dropdownOpen && inside(mouseX, mouseY, this.resultLeft(), this.dropY,
            this.resultWidth(), this.listBottom - this.dropY);
        if (this.dropdownOpen && !onSearch && !onResults) {
            this.dropdownOpen = false;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.modalOpen) {
            return true;
        }
        if (this.dropdownOpen && inside(mouseX, mouseY, this.resultLeft(), this.dropY,
                this.resultWidth(), this.listBottom - this.dropY)) {
            int max = Math.max(0, this.results.size() - this.resultVisibleRows());
            if (max > 0) {
                this.resultScroll = Mth.clamp(
                    this.resultScroll - (int) Math.signum(scrollY), 0, max);
            }
            return true;
        }
        if (inside(mouseX, mouseY, this.panelX, this.listTop, this.panelW,
                this.listBottom - this.listTop)) {
            List<String> list = this.currentList();
            int max = Math.max(0, list.size() - this.visibleRows());
            if (max > 0) {
                this.listScroll = Mth.clamp(this.listScroll - (int) Math.signum(scrollY), 0, max);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.modalOpen) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                this.modalOpen = false;
                this.saveAndReturn();
            } else if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                this.modalOpen = false;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.tryExit();
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && this.searchBox != null && this.searchBox.isFocused()) {
            this.addSelected();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
