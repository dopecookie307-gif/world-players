package com.worldplayers.client.manual;

import com.worldplayers.client.ZoneStore;
import com.worldplayers.config.WPClientConfig;
import com.worldplayers.resident.WorkZone;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.worldplayers.client.manual.ManualLayout.*;

/**
 * 区域页的「滚动 + 顺序编辑」状态机：类型列表 / 区域清单各自的滚动、拖拽排序、
 * 编辑保存、当前进入的类型。页面本身只管画。
 */
final class ManualZoneOrder {
    private final ManualScreen host;

    /** 当前进入的工作区类型（null = 类型列表页）。 */
    private String currentType;

    // ---- 工作区清单：滚动 + 顺序编辑 ----
    private int scroll;
    private boolean editMode;
    private List<WorkZone> editList;
    private int dragIndex = -1;
    private int hoverIndex = -1;
    private boolean scrollDragging;

    // ---- 类型列表：滚动 + 顺序编辑 ----
    private boolean typeEditMode;
    private List<String> typeEditList;
    private int typeDragIndex = -1;
    private int typeHoverIndex = -1;
    private int typeScroll;
    private boolean typeScrollDragging;

    ManualZoneOrder(ManualScreen host) {
        this.host = host;
    }

    // ------------------------------------------------------------------
    // 状态读取
    // ------------------------------------------------------------------

    String currentType() {
        return this.currentType;
    }

    boolean isInSubPage() {
        return this.currentType != null;
    }

    void openType(String type) {
        this.currentType = type;
    }

    boolean isEditing() {
        return this.editMode;
    }

    boolean isTypeEditing() {
        return this.typeEditMode;
    }

    boolean dragActive() {
        return this.dragIndex >= 0 || this.typeDragIndex >= 0;
    }

    boolean typeDragActive() {
        return this.typeDragIndex >= 0;
    }

    int scroll() {
        return this.scroll;
    }

    int typeScroll() {
        return this.typeScroll;
    }

    int dragIndex() {
        return this.dragIndex;
    }

    int hoverIndex() {
        return this.hoverIndex;
    }

    int typeDragIndex() {
        return this.typeDragIndex;
    }

    int typeHoverIndex() {
        return this.typeHoverIndex;
    }

    void setScroll(int value) {
        this.scroll = value;
    }

    void setTypeScroll(int value) {
        this.typeScroll = value;
    }

    /** 子类里清单能显示几行。 */
    int visibleZoneRows() {
        return Math.max(1, (host.theme.pageHeight() - ZONE_LIST_TOP - 34) / ZONE_ROW);
    }

    /** 类型列表能显示几行。 */
    int visibleTypeRows() {
        return host.ui.visibleRowsFor(TYPE_LIST_TOP, TYPE_ROW);
    }

    /** 羽毛的位置随视图变：类型列表在规划按钮下面，子类在页面内顶部。 */
    int featherY() {
        return this.currentType == null ? FEATHER_Y : 10;
    }

    void resetDrag() {
        this.dragIndex = -1;
        this.hoverIndex = -1;
        this.scrollDragging = false;
        this.typeDragIndex = -1;
        this.typeHoverIndex = -1;
        this.typeScrollDragging = false;
    }

    // ------------------------------------------------------------------
    // 数据视图
    // ------------------------------------------------------------------

    /** 显示顺序：先按当前子类过滤，再按保存的顺序排（没记录过的保持服务端顺序）。 */
    List<WorkZone> zonesForDisplay() {
        if (this.editMode && this.editList != null) {
            return this.editList;
        }
        List<WorkZone> all = new ArrayList<>(ZoneStore.zones());
        if (this.currentType != null) {
            all.removeIf(zone -> !this.currentType.equals(zone.type()));
        }
        List<String> order = WPClientConfig.zoneOrderList();
        all.sort(Comparator.comparingInt(zone -> {
            int index = order.indexOf(zone.key());
            return index < 0 ? Integer.MAX_VALUE : index;
        }));
        return all;
    }

    /** 类型顺序：编辑中用本地副本，平时按保存的顺序排。 */
    List<String> orderedTypes() {
        if (this.typeEditMode && this.typeEditList != null) {
            return this.typeEditList;
        }
        List<String> canonical = WorkZone.types();
        List<String> all = new ArrayList<>(canonical);
        // 蓝图（2026-12-14）：不是工作区域，手册的类型清单里不出现（27 号文档 §2.5）
        all.remove(WorkZone.TYPE_BLUEPRINT);
        List<String> order = WPClientConfig.zoneTypeOrderList();
        // 配置里没列到的新类型（挖掘 / 填充等）用默认顺序的位次，而不是一律排到最后
        Map<String, Integer> rank = new HashMap<>();
        for (int i = 0; i < canonical.size(); i++) {
            rank.put(canonical.get(i), i + order.size());
        }
        all.sort(Comparator.comparingInt(type -> {
            int index = order.indexOf(type);
            return index >= 0 ? index : rank.getOrDefault(type, Integer.MAX_VALUE);
        }));
        // 2026-12-15 主人定：基地排在最顶端。旧配置里还没列到基地时，直接插到最前面。
        if (!order.contains(WorkZone.TYPE_BASE)) {
            all.remove(WorkZone.TYPE_BASE);
            all.add(0, WorkZone.TYPE_BASE);
        }
        return all;
    }

    // ------------------------------------------------------------------
    // 导航
    // ------------------------------------------------------------------

    /** 进入工作区类型子类页。 */
    void enterZoneType(String type) {
        host.playButtonClick();
        this.currentType = type;
        this.scroll = 0;
        this.editMode = false;
        this.editList = null;
        this.dragIndex = -1;
        this.hoverIndex = -1;
    }

    /** 从子类页回到类型列表（同时丢掉没保存的编辑状态）。 */
    void backToTypeList() {
        this.currentType = null;
        this.scroll = 0;
        this.editMode = false;
        this.editList = null;
        this.dragIndex = -1;
        this.hoverIndex = -1;
        this.typeEditMode = false;
        this.typeEditList = null;
        this.typeDragIndex = -1;
        this.typeHoverIndex = -1;
    }

    // ------------------------------------------------------------------
    // 命中
    // ------------------------------------------------------------------

    /** 鼠标所在的类型行（页面坐标）；不在任何行返回 -1。 */
    int typeIndexAt(float pageX, float pageY) {
        int buttonW = host.theme.pageWidth() - PLAN_MARGIN * 2;
        List<String> types = orderedTypes();
        int visible = visibleTypeRows();
        int start = Mth.clamp(this.typeScroll, 0, Math.max(0, types.size() - visible));
        int end = Math.min(types.size(), start + visible);
        for (int index = start; index < end; index++) {
            int y = TYPE_LIST_TOP + (index - start) * TYPE_ROW;
            if (ManualUi.inside(pageX, pageY, PLAN_MARGIN, y, buttonW, 20)) {
                return index;
            }
        }
        return -1;
    }

    /** 鼠标所在的清单行（页面坐标）；不在任何行返回 -1。 */
    int zoneIndexAt(float pageX, float pageY) {
        List<WorkZone> list = zonesForDisplay();
        if (list.isEmpty()) {
            return -1;
        }
        int visible = visibleZoneRows();
        int end = Math.min(list.size(), this.scroll + visible);
        for (int index = this.scroll; index < end; index++) {
            int y = ZONE_LIST_TOP + (index - this.scroll) * ZONE_ROW;
            if (ManualUi.inside(pageX, pageY, CONTENT_X - 2, y - 1,
                    host.theme.pageWidth() - CONTENT_X * 2 + 4, 18)) {
                return index;
            }
        }
        return -1;
    }

    /** 点到清单滚动条了吗。 */
    boolean scrollbarAt(float pageX, float pageY) {
        List<WorkZone> list = zonesForDisplay();
        int visible = visibleZoneRows();
        if (list.size() <= visible) {
            return false;
        }
        int x = host.theme.pageWidth() - ZONE_SCROLL_GAP - ZONE_SCROLL_W;
        int top = ZONE_LIST_TOP;
        int height = visible * ZONE_ROW - 2;
        return ManualUi.inside(pageX, pageY, x - 2, top, ZONE_SCROLL_W + 4, height);
    }

    private void updateScrollFromMouse(float pageY) {
        List<WorkZone> list = zonesForDisplay();
        int visible = visibleZoneRows();
        int max = Math.max(0, list.size() - visible);
        if (max <= 0) {
            this.scroll = 0;
            return;
        }
        int top = ZONE_LIST_TOP;
        int height = visible * ZONE_ROW - 2;
        int thumb = Math.max(12, height * visible / list.size());
        float ratio = (pageY - top - thumb / 2.0F) / Math.max(1, height - thumb);
        this.scroll = Mth.clamp(Math.round(ratio * max), 0, max);
    }

    // ------------------------------------------------------------------
    // 点击：编辑模式 / 滚动条
    // ------------------------------------------------------------------

    /** 编辑工作区 / 类型顺序时只认羽毛（保存）和清单拖拽，其它点击一律吞掉。 */
    boolean handleEditClick(float pageX, float pageY) {
        if (this.editMode) {
            if (ManualUi.inside(pageX, pageY, FEATHER_X, featherY(), FEATHER_SIZE, FEATHER_SIZE)) {
                host.playButtonClick();
                saveZoneOrderForType();
                this.editMode = false;
                this.editList = null;
                this.dragIndex = -1;
                this.hoverIndex = -1;
                return true;
            }
            int index = zoneIndexAt(pageX, pageY);
            if (index >= 0) {
                this.dragIndex = index;
                this.hoverIndex = index;
            }
            return true;
        }
        if (this.typeEditMode) {
            if (ManualUi.inside(pageX, pageY, FEATHER_X, featherY(), FEATHER_SIZE, FEATHER_SIZE)) {
                host.playButtonClick();
                saveTypeOrder();
                this.typeEditMode = false;
                this.typeEditList = null;
                this.typeDragIndex = -1;
                this.typeHoverIndex = -1;
                return true;
            }
            int index = typeIndexAt(pageX, pageY);
            if (index >= 0) {
                this.typeDragIndex = index;
                this.typeHoverIndex = index;
            }
            return true;
        }
        return false;
    }

    /** 羽毛：进入类型顺序 / 工作区顺序编辑。返回 true = 已处理。 */
    boolean startEdit(float pageX, float pageY) {
        if (!ManualUi.inside(pageX, pageY, FEATHER_X, featherY(), FEATHER_SIZE, FEATHER_SIZE)) {
            return false;
        }
        host.playButtonClick();
        if (this.currentType == null) {
            this.typeEditList = new ArrayList<>(orderedTypes());
            this.typeEditMode = true;
            this.typeDragIndex = -1;
            this.typeHoverIndex = -1;
        } else {
            this.editList = new ArrayList<>(zonesForDisplay());
            this.editMode = true;
            this.dragIndex = -1;
            this.hoverIndex = -1;
            this.scroll = 0;
        }
        return true;
    }

    /** 类型列表滚动条。返回 true = 已处理。 */
    boolean hitTypeScrollbar(float pageX, float pageY) {
        List<String> typeList = orderedTypes();
        int typeVisible = visibleTypeRows();
        if (!host.ui.listScrollbarAt(pageX, pageY, TYPE_LIST_TOP, TYPE_ROW,
                typeList.size(), typeVisible)) {
            return false;
        }
        this.typeScrollDragging = true;
        this.typeScroll = host.ui.listScrollFromMouse(pageY, TYPE_LIST_TOP, TYPE_ROW,
            typeList.size(), typeVisible);
        return true;
    }

    /** 子类清单滚动条。返回 true = 已处理。 */
    boolean hitZoneScrollbar(float pageX, float pageY) {
        if (!scrollbarAt(pageX, pageY)) {
            return false;
        }
        this.scrollDragging = true;
        updateScrollFromMouse(pageY);
        return true;
    }

    // ------------------------------------------------------------------
    // 滚轮 / 拖动 / 松手
    // ------------------------------------------------------------------

    boolean scrollTypeList(float pageX, float pageY, double scrollY) {
        if (this.currentType != null || scrollY == 0.0D) {
            return false;
        }
        int visible = visibleTypeRows();
        if (ManualUi.inside(pageX, pageY, PLAN_MARGIN - 2, TYPE_LIST_TOP - 2,
                host.theme.pageWidth() - PLAN_MARGIN * 2 + 4, visible * TYPE_ROW + 4)) {
            int max = Math.max(0, orderedTypes().size() - visible);
            this.typeScroll = Mth.clamp(this.typeScroll - (int) Math.signum(scrollY), 0, max);
            return true;
        }
        return false;
    }

    boolean scrollZoneList(float pageX, float pageY, double scrollY) {
        if (this.currentType == null || scrollY == 0.0D) {
            return false;
        }
        if (ManualUi.inside(pageX, pageY, CONTENT_X - 2, ZONE_LIST_TOP - 2,
                host.theme.pageWidth() - CONTENT_X * 2 + 4, host.theme.pageHeight() - ZONE_LIST_TOP)) {
            List<WorkZone> list = zonesForDisplay();
            int visible = visibleZoneRows();
            int max = Math.max(0, list.size() - visible);
            this.scroll = Mth.clamp(this.scroll - (int) Math.signum(scrollY), 0, max);
            return true;
        }
        return false;
    }

    /** 拖滚动条 / 拖类型行。返回 true = 已处理。 */
    boolean dragType(float pageX, float pageY) {
        if (this.typeScrollDragging) {
            this.typeScroll = host.ui.listScrollFromMouse(pageY, TYPE_LIST_TOP, TYPE_ROW,
                orderedTypes().size(), visibleTypeRows());
            return true;
        }
        if (this.typeDragIndex >= 0) {
            int index = typeIndexAt(pageX, pageY);
            if (index >= 0) {
                this.typeHoverIndex = index;
            }
            return true;
        }
        return false;
    }

    /** 拖滚动条 / 拖区域行。返回 true = 已处理。 */
    boolean dragZone(float pageX, float pageY) {
        if (this.scrollDragging) {
            updateScrollFromMouse(pageY);
            return true;
        }
        if (this.dragIndex >= 0) {
            int index = zoneIndexAt(pageX, pageY);
            if (index >= 0) {
                this.hoverIndex = index;
            }
            return true;
        }
        return false;
    }

    /** 松手（类型行 / 类型滚动条）。返回 true = 已处理。 */
    boolean releaseType(float pageX, float pageY) {
        if (this.typeScrollDragging) {
            this.typeScrollDragging = false;
            return true;
        }
        if (this.typeDragIndex >= 0) {
            int index = typeIndexAt(pageX, pageY);
            if (index >= 0 && index != this.typeDragIndex && this.typeEditList != null) {
                java.util.Collections.swap(this.typeEditList, this.typeDragIndex, index);
                host.playButtonClick();
            }
            this.typeDragIndex = -1;
            this.typeHoverIndex = -1;
            return true;
        }
        return false;
    }

    /** 松手（区域行 / 区域滚动条）。返回 true = 已处理。 */
    boolean releaseZone(float pageX, float pageY) {
        if (this.scrollDragging) {
            this.scrollDragging = false;
            return true;
        }
        if (this.dragIndex >= 0) {
            int index = zoneIndexAt(pageX, pageY);
            if (index >= 0 && index != this.dragIndex && this.editList != null) {
                java.util.Collections.swap(this.editList, this.dragIndex, index);
                host.playButtonClick();
            }
            this.dragIndex = -1;
            this.hoverIndex = -1;
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 保存顺序
    // ------------------------------------------------------------------

    /**
     * 子类里编辑的顺序：合并回全局 zoneOrder（其他类型的位置不动，只重排当前类型那一段）。
     */
    private void saveZoneOrderForType() {
        if (this.editList == null) {
            return;
        }
        List<String> keys = new ArrayList<>();
        for (WorkZone zone : this.editList) {
            keys.add(zone.key());
        }
        List<String> order = new ArrayList<>(WPClientConfig.zoneOrderList());
        int insert = order.size();
        for (int i = 0; i < order.size(); i++) {
            if (keys.contains(order.get(i))) {
                insert = i;
                break;
            }
        }
        order.removeAll(keys);
        insert = Math.min(insert, order.size());
        order.addAll(insert, keys);
        WPClientConfig.setZoneOrder(order);
        WPClientConfig.save();
    }

    /** 保存类型顺序（区域选择页的羽毛 ✓）。 */
    private void saveTypeOrder() {
        if (this.typeEditList == null) {
            return;
        }
        WPClientConfig.setZoneTypeOrder(this.typeEditList);
        WPClientConfig.save();
    }
}
