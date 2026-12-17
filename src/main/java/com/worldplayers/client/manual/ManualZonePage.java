package com.worldplayers.client.manual;

import com.worldplayers.client.RegionPlanner;
import com.worldplayers.client.WorkZoneDetailScreen;
import com.worldplayers.client.ZoneUi;
import com.worldplayers.resident.ZoneType;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.ui.widget.WpPaintedButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.List;

import static com.worldplayers.client.manual.ManualLayout.*;

/**
 * 手册「区域选择」页：类型列表 / 类型子类的区域清单 / 删除确认入口。
 *
 * <p>滚动与排序状态在 {@link ManualZoneOrder}，行绘制在 {@link ManualZoneRows}；
 * 本类只管画与点击。绘制、坐标与命中口径与 0.3.3alpha7 一致。</p>
 */
final class ManualZonePage {
    private final ManualScreen host;
    final ManualZoneOrder order;
    private final ManualDeleteDialog dialog;

    /** 正在等确认删除的区域（null = 没弹窗）。用对象而不是名字：同名区域要各自独立。 */
    private WorkZone pendingDelete;

    ManualZonePage(ManualScreen host) {
        this.host = host;
        this.order = new ManualZoneOrder(host);
        this.dialog = new ManualDeleteDialog(host, this);
    }

    // ------------------------------------------------------------------
    // 状态转发
    // ------------------------------------------------------------------

    boolean isInSubPage() {
        return this.order.isInSubPage();
    }

    boolean isEditingZoneOrder() {
        return this.order.isEditing();
    }

    boolean dragActive() {
        return this.order.dragActive();
    }

    boolean typeDragActive() {
        return this.order.typeDragActive();
    }

    void resetDrag() {
        this.order.resetDrag();
    }

    void openType(String type) {
        this.order.openType(type);
    }

    WorkZone pendingDelete() {
        return this.pendingDelete;
    }

    void clearPendingDelete() {
        this.pendingDelete = null;
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    void render(GuiGraphics guiGraphics, float pageX, float pageY) {
        if (this.order.currentType() == null) {
            renderTypeList(guiGraphics, pageX, pageY);
        } else {
            renderSubList(guiGraphics, pageX, pageY);
        }
    }

    /** 类型列表：规划区域按钮 → 类型顺序羽毛 → 每个类型一行（图标 + 名称 + &gt;）。 */
    private void renderTypeList(GuiGraphics guiGraphics, float pageX, float pageY) {
        int buttonW = host.theme.pageWidth() - PLAN_MARGIN * 2;
        boolean hovered = ManualUi.inside(pageX, pageY, PLAN_MARGIN, PLAN_BUTTON_TOP,
            buttonW, PLAN_BUTTON_H);
        Component label = Component.translatable("gui.worldplayers.manual.plan_region");
        WpPaintedButton.sprite(guiGraphics, host.font(), PLAN_MARGIN, PLAN_BUTTON_TOP,
            buttonW, PLAN_BUTTON_H, label, hovered);

        host.ui.renderFeather(guiGraphics, pageX, pageY, this.order.featherY(),
            this.order.isTypeEditing());

        List<String> types = this.order.orderedTypes();
        int visible = this.order.visibleTypeRows();
        this.order.setTypeScroll(Mth.clamp(this.order.typeScroll(), 0,
            Math.max(0, types.size() - visible)));
        int scroll = this.order.typeScroll();
        int end = Math.min(types.size(), scroll + visible);
        for (int index = scroll; index < end; index++) {
            String type = types.get(index);
            int y = TYPE_LIST_TOP + (index - scroll) * TYPE_ROW;
            boolean rowHover = ManualUi.inside(pageX, pageY, PLAN_MARGIN, y, buttonW, 20);
            if (this.order.isTypeEditing() && this.order.typeDragIndex() >= 0
                    && (index == this.order.typeDragIndex() || index == this.order.typeHoverIndex())) {
                host.ui.drawEmptySlot(guiGraphics, PLAN_MARGIN, y, buttonW, 20);
                // 源位置显示"被悬浮类型"的半透明影像（同侧边栏观感）
                if (index == this.order.typeDragIndex() && this.order.typeHoverIndex() >= 0
                        && this.order.typeHoverIndex() != this.order.typeDragIndex()) {
                    ManualZoneRows.drawTypeRow(host, guiGraphics, types.get(this.order.typeHoverIndex()),
                        PLAN_MARGIN, y, buttonW, false, 0.45F);
                }
                continue;
            }
            ManualZoneRows.drawTypeRow(host, guiGraphics, type, PLAN_MARGIN, y, buttonW,
                rowHover && !this.order.isTypeEditing(), 1.0F);
        }
        host.ui.renderListScrollbar(guiGraphics, TYPE_LIST_TOP, TYPE_ROW, types.size(),
            visible, scroll);
    }

    /** 子类：羽毛（工作区顺序）+ 该类型的工作区清单 + 滚动条。 */
    private void renderSubList(GuiGraphics guiGraphics, float pageX, float pageY) {
        host.ui.renderFeather(guiGraphics, pageX, pageY, this.order.featherY(), this.order.isEditing());

        List<WorkZone> list = this.order.zonesForDisplay();
        if (list.isEmpty()) {
            guiGraphics.drawString(host.font(),
                Component.translatable("gui.worldplayers.manual.zone_empty"),
                CONTENT_X, ZONE_LIST_TOP, host.theme.inkMutedColor(), false);
            if (this.pendingDelete != null) {
                this.dialog.render(guiGraphics, this.pendingDelete, pageX, pageY);
            }
            return;
        }
        int visible = this.order.visibleZoneRows();
        this.order.setScroll(Mth.clamp(this.order.scroll(), 0, Math.max(0, list.size() - visible)));
        int scroll = this.order.scroll();
        int end = Math.min(list.size(), scroll + visible);
        for (int index = scroll; index < end; index++) {
            WorkZone zone = list.get(index);
            int y = ZONE_LIST_TOP + (index - scroll) * ZONE_ROW;
            if (this.order.isEditing()) {
                renderEditRow(guiGraphics, index, y, list);
            } else {
                ManualZoneRows.drawZoneRow(host, guiGraphics, zone, y, pageX, pageY);
            }
        }
        if (list.size() > visible) {
            ManualZoneRows.renderScrollbar(host, guiGraphics, list.size(), visible, scroll);
        }

        // 删除确认小窗
        if (this.pendingDelete != null) {
            this.dialog.render(guiGraphics, this.pendingDelete, pageX, pageY);
        }
    }

    /** 编辑顺序时的一行：拖拽中的源行/悬浮行画成空槽（和侧边栏编辑一个观感）。 */
    private void renderEditRow(GuiGraphics guiGraphics, int index, int y, List<WorkZone> list) {
        boolean dragging = this.order.dragIndex() >= 0;
        boolean emptied = dragging
            && (index == this.order.dragIndex() || index == this.order.hoverIndex());
        if (emptied) {
            host.ui.drawEmptySlot(guiGraphics, CONTENT_X - 2, y - 1,
                host.theme.pageWidth() - CONTENT_X * 2 + 4, 18);
            if (index == this.order.dragIndex() && this.order.hoverIndex() >= 0
                    && this.order.hoverIndex() != this.order.dragIndex()) {
                // 源位置显示"被悬浮行"的半透明影像（同侧边栏）
                ManualZoneRows.drawZoneRow(host, guiGraphics, list.get(this.order.hoverIndex()),
                    y, -1.0F, -1.0F);
            }
            return;
        }
        ManualZoneRows.drawZoneRow(host, guiGraphics, list.get(index), y, -1.0F, -1.0F);
    }

    /** 拖拽中的类型行跟着鼠标走（画在最上层）。 */
    void renderDragGhost(GuiGraphics guiGraphics, float pageX, float pageY) {
        if (this.order.typeDragIndex() < 0) {
            return;
        }
        List<String> types = this.order.orderedTypes();
        if (this.order.typeDragIndex() < types.size()) {
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(0.0F, 0.0F, 400.0F);
            int width = host.theme.pageWidth() - PLAN_MARGIN * 2;
            int x = Math.round(pageX - width / 2.0F);
            int y = Math.round(pageY - 10.0F);
            ManualZoneRows.drawTypeRow(host, guiGraphics, types.get(this.order.typeDragIndex()),
                x, y, width, false, 0.85F);
            guiGraphics.pose().popPose();
        }
    }

    // ------------------------------------------------------------------
    // 悬浮提示
    // ------------------------------------------------------------------

    /** 区域选择页的羽毛（类型顺序 / 工作区顺序，按当前视图区分）。 */
    boolean featherTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY, float pageX, float pageY) {
        if (host.currentTab != TAB_REGION
                || !ManualUi.inside(pageX, pageY, FEATHER_X, this.order.featherY(),
                    FEATHER_SIZE, FEATHER_SIZE)) {
            return false;
        }
        boolean typeView = this.order.currentType() == null;
        boolean editing = typeView ? this.order.isTypeEditing() : this.order.isEditing();
        String key;
        if (typeView) {
            key = editing ? "gui.worldplayers.manual.zone_type_save_hint"
                : "gui.worldplayers.manual.zone_type_edit_hint";
        } else {
            key = editing ? "gui.worldplayers.manual.zone_save_hint"
                : "gui.worldplayers.manual.zone_edit_hint";
        }
        guiGraphics.renderTooltip(host.font(), Component.translatable(key), mouseX, mouseY);
        return true;
    }

    /** 类型列表：每种类型自己的说明（农田 / 禁行 / 挖掘 / 填充 / 娱乐）。 */
    boolean typeTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY, float pageX, float pageY) {
        if (host.currentTab != TAB_REGION || this.order.currentType() != null
                || this.order.isTypeEditing() || this.order.isEditing()) {
            return false;
        }
        int typeRowWidth = host.theme.pageWidth() - PLAN_MARGIN * 2;
        List<String> types = this.order.orderedTypes();
        int visibleRows = this.order.visibleTypeRows();
        int scroll = this.order.typeScroll();
        int start = Mth.clamp(scroll, 0, Math.max(0, types.size() - visibleRows));
        int end = Math.min(types.size(), start + visibleRows);
        for (int index = start; index < end; index++) {
            String type = types.get(index);
            int rowY = TYPE_LIST_TOP + (index - start) * TYPE_ROW;
            if (!ManualUi.inside(pageX, pageY, PLAN_MARGIN, rowY, typeRowWidth, 20)) {
                continue;
            }
            String key = ZoneType.of(type).tooltipKey();
            if (key != null) {
                guiGraphics.renderTooltip(host.font(), Component.translatable(key), mouseX, mouseY);
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    boolean handleEditClick(float pageX, float pageY) {
        return this.order.handleEditClick(pageX, pageY);
    }

    /** 区域页的点击（不含编辑模式与侧边栏）。返回 true = 已处理。 */
    boolean handleClick(float pageX, float pageY) {
        if (this.pendingDelete != null) {
            return this.dialog.click(pageX, pageY);
        }
        if (this.order.currentType() == null) {
            // 规划区域按钮
            int buttonW = host.theme.pageWidth() - PLAN_MARGIN * 2;
            if (ManualUi.inside(pageX, pageY, PLAN_MARGIN, PLAN_BUTTON_TOP, buttonW, PLAN_BUTTON_H)) {
                host.playButtonClick();
                RegionPlanner.begin();
                host.onClose();
                return true;
            }
            // 羽毛 → 编辑类型顺序
            if (this.order.startEdit(pageX, pageY)) {
                return true;
            }
            // 类型列表滚动条（类型会越来越多）
            if (this.order.hitTypeScrollbar(pageX, pageY)) {
                return true;
            }
            // 类型行 → 进入子类
            int typeIndex = this.order.typeIndexAt(pageX, pageY);
            if (typeIndex >= 0) {
                this.order.enterZoneType(this.order.orderedTypes().get(typeIndex));
                return true;
            }
            return false;
        }
        // 子类：羽毛 → 编辑工作区顺序
        if (this.order.startEdit(pageX, pageY)) {
            return true;
        }
        // 滚动条
        if (this.order.hitZoneScrollbar(pageX, pageY)) {
            return true;
        }
        // 清单行
        List<WorkZone> list = this.order.zonesForDisplay();
        int visible = this.order.visibleZoneRows();
        this.order.setScroll(Mth.clamp(this.order.scroll(), 0, Math.max(0, list.size() - visible)));
        int scroll = this.order.scroll();
        int end = Math.min(list.size(), scroll + visible);
        for (int index = scroll; index < end; index++) {
            WorkZone zone = list.get(index);
            int y = ZONE_LIST_TOP + (index - scroll) * ZONE_ROW;
            // 图标 → 工作区域详情页（按钮音效）
            if (ManualUi.inside(pageX, pageY, CONTENT_X - 1, y - 1, 18, 18)) {
                openDetail(zone);
                return true;
            }
            // X 按钮
            if (ManualUi.inside(pageX, pageY, host.theme.pageWidth() - CONTENT_X - ZONE_X_SIZE,
                    y + 2, ZONE_X_SIZE, ZONE_X_SIZE)) {
                ZoneUi.click();
                this.pendingDelete = zone;
                return true;
            }
            // 坐标栏 → 高亮 20 秒 + 聊天文本 + 关手册
            int[] coord = host.ui.coordBounds(zone);
            if (ManualUi.inside(pageX, pageY, coord[0], y - 1, coord[1], 18)) {
                locateZone(zone);
                return true;
            }
            // 图标 + 名称 = 同一个可点击框 → 工作区域详情页（改名已搬到详情页）
            int nameBoxW = coord[0] - 4 - (CONTENT_X - 1);
            if (ManualUi.inside(pageX, pageY, CONTENT_X - 1, y - 1, nameBoxW, 18)) {
                openDetail(zone);
                return true;
            }
        }
        return false;
    }

    private void openDetail(WorkZone zone) {
        host.playButtonClick();
        if (host.minecraft() != null) {
            host.minecraft().setScreen(new WorkZoneDetailScreen(zone,
                host.regionBackToStorage() ? WorkZoneDetailScreen.FROM_SUBTYPE_STORAGE
                    : WorkZoneDetailScreen.FROM_SUBTYPE,
                this.order.currentType()));
        }
    }

    /** 点了清单里的坐标：播按钮音、发聊天文本、白框高亮 20 秒、关掉手册回世界。 */
    private void locateZone(WorkZone zone) {
        host.playButtonClick();
        if (host.minecraft() != null && host.minecraft().player != null) {
            var first = zone.origin();
            Component line = ZoneType.ROAD.equals(ZoneType.of(zone.type()))
                ? Component.translatable("chat.worldplayers.zone.locate_road",
                    zone.name(), first.getX(), first.getY(), first.getZ())
                : Component.translatable("chat.worldplayers.zone.locate_work",
                    Component.translatable(ManualUi.zoneTypeKey(zone.type())),
                    zone.name(), first.getX(), first.getY(), first.getZ());
            host.minecraft().player.displayClientMessage(line, false);
        }
        RegionPlanner.highlight(zone);
        if (host.minecraft() != null) {
            host.minecraft().setScreen(null);
        }
    }

    void enterZoneType(String type) {
        this.order.enterZoneType(type);
    }

    void backToTypeList() {
        this.order.backToTypeList();
    }

    boolean scrollTypeList(float pageX, float pageY, double scrollY) {
        return this.order.scrollTypeList(pageX, pageY, scrollY);
    }

    boolean scrollZoneList(float pageX, float pageY, double scrollY) {
        return this.order.scrollZoneList(pageX, pageY, scrollY);
    }

    boolean dragType(float pageX, float pageY) {
        return this.order.dragType(pageX, pageY);
    }

    boolean dragZone(float pageX, float pageY) {
        return this.order.dragZone(pageX, pageY);
    }

    boolean releaseType(float pageX, float pageY) {
        return this.order.releaseType(pageX, pageY);
    }

    boolean releaseZone(float pageX, float pageY) {
        return this.order.releaseZone(pageX, pageY);
    }
}
