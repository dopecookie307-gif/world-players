package com.worldplayers.client.manual;

import net.minecraft.resources.ResourceLocation;

/**
 * 手册页面的布局常量（纸张内坐标；渲染时整体按 pageScale 缩放）。
 *
 * <p>数值全部是 0.3.3alpha7 的原值，拆分只为让各页面文件能独立阅读。</p>
 */
public final class ManualLayout {
    private ManualLayout() {
    }

    public static final int CLOSE_SIZE = 12;
    public static final int CLOSE_GAP = 3;

    // ---- 侧边栏（在纸张**外面**，所以 x 是负的） ----
    public static final int SIDEBAR_W = 76;
    public static final int SIDEBAR_GAP = 6;
    public static final int PEN_X = -SIDEBAR_W - SIDEBAR_GAP;
    public static final int PEN_Y = 0;
    public static final int PEN_SIZE = 18;

    public static final int TAB_X = PEN_X;
    public static final int TAB_TOP = 26;
    public static final int TAB_W = SIDEBAR_W;
    public static final int TAB_H = 24;
    public static final int TAB_GAP = 5;

    public static final int CONTENT_X = 18;
    public static final int CHECK_TOP = 44;
    public static final int CHECK_ROW = 22;
    /** 清单里「工作区域类型」名字的最大显示宽度：超出截断 + 悬浮滚动。 */
    public static final int TYPE_LABEL_MAX_W = 64;
    public static final int CHECK_SIZE = 11;

    /** 「区域选择」页：顶端规划按钮 + 排序羽毛 + 已储存区域列表。 */
    public static final int PLAN_BUTTON_TOP = 10;
    public static final int PLAN_BUTTON_H = 22;
    public static final int PLAN_MARGIN = 12;
    /** 工作区顺序编辑羽毛：跟工作区图标同一个 x、同样 16×16。 */
    public static final int FEATHER_X = CONTENT_X;
    public static final int FEATHER_Y = 34;
    public static final int FEATHER_SIZE = 16;
    /** 成员列表页的行高 + 列表顶端（招募按钮下面）。 */
    public static final int MEMBER_ROW = 20;
    /** 成员页：招募按钮下面的羽毛 + 清单起点。 */
    public static final int MEMBER_LIST_TOP = 54;
    /** 一行里「成员框 / 工作框 / 床框」之间的间隔。 */
    public static final int MEMBER_GAP = 3;
    public static final int MEMBER_BOX_H = 18;
    /** 区域选择页的类型列表（规划按钮 + 羽毛下面）。 */
    public static final int TYPE_LIST_TOP = 54;
    public static final int TYPE_ROW = 24;
    /** 工作区子类清单（子类页只有羽毛 + 清单）。 */
    public static final int ZONE_LIST_TOP = 34;
    public static final int ZONE_ROW = 20;
    public static final int ZONE_X_SIZE = 12;
    /** 清单滚动条：细条贴在页面右边缘。 */
    public static final int ZONE_SCROLL_W = 3;
    public static final int ZONE_SCROLL_GAP = 4;
    /** 勾选项 / 类型列表共用的滚动条宽度。 */
    public static final int LIST_SCROLL_W = 3;
    public static final int LIST_SCROLL_GAP = 4;
    /** 列表底部预留（保证最后一行不贴在纸张边缘）。 */
    public static final int LIST_BOTTOM_PAD = 20;

    public static final int TAB_REGION = 0;
    public static final int TAB_RENDER = 1;
    /** 成员列表：招募新成员 + 已招募居民清单。 */
    public static final int TAB_MEMBERS = 2;
    /** 基地仓储：殖民地物品 / 基地 / 独立工作方块（基地阶段 1，0.3.4alpha4）。 */
    public static final int TAB_STORAGE = 3;
    public static final int TAB_COUNT = 4;

    public static final String[] TAB_IDS = {"region", "render", "members", "storage"};
    /** 侧边栏栏位名：走语言文件（zh_cn / en_us）。 */
    public static final String[] TAB_KEYS = {
        "gui.worldplayers.manual.tab.region",
        "gui.worldplayers.manual.tab.render",
        "gui.worldplayers.manual.tab.members",
        "gui.worldplayers.manual.tab.storage"
    };
    public static final ResourceLocation[] TAB_ICONS = {
        ResourceLocation.withDefaultNamespace("textures/item/map.png"),
        ResourceLocation.withDefaultNamespace("textures/item/writable_book.png"),
        // 成员列表：图标画的是玩家头颅**物品**（不用死贴图路径），材质包换头颅模型时跟着变
        ResourceLocation.withDefaultNamespace("textures/item/player_head.png"),
        // 基地仓储：图标画箱子物品（同样走物品渲染，见 ManualSidebar#drawTab）
        ResourceLocation.withDefaultNamespace("textures/block/chest.png")
    };
    /**
     * 侧边栏默认顺序（主人 2026-12-13 定）：**基地仓储默认排第二**。
     * 旧配置里没有 storage 时按这个顺序插位，不把玩家改过的顺序打乱。
     */
    public static final int[] TAB_DEFAULT_ORDER = {TAB_REGION, TAB_STORAGE, TAB_RENDER, TAB_MEMBERS};

    // ---- 「基地仓储」页（基地阶段 1） ----
    /** 页顶三块大按钮：全宽、居左文字、纵向排列。 */
    public static final int STORAGE_MARGIN = 12;
    public static final int STORAGE_BUTTON_TOP = 10;
    public static final int STORAGE_BUTTON_H = 22;
    public static final int STORAGE_BUTTON_GAP = 4;
    /** 按钮下方的内容区起点（3 块按钮 + 间距 + 8 留白）。 */
    public static final int STORAGE_LIST_TOP =
        STORAGE_BUTTON_TOP + 3 * STORAGE_BUTTON_H + 2 * STORAGE_BUTTON_GAP + 8;
    public static final int STORAGE_ROW = 20;
    /** 「登记工作方块」按钮（独立工作方块子页顶端）。 */
    public static final int STORAGE_ACTION_H = 20;
    public static final ResourceLocation ICON_PEN =
        ResourceLocation.withDefaultNamespace("textures/item/feather.png");

    /** 手册渲染勾选项的文字：走语言文件。 */
    public static final String[] RENDER_KEYS = {
        "gui.worldplayers.manual.render.status_card",
        "gui.worldplayers.manual.render.city_road",
        "gui.worldplayers.manual.render.work_area",
        "gui.worldplayers.manual.render.building_schematic",
        "gui.worldplayers.manual.render.bed_binding",
        "gui.worldplayers.manual.render.forbidden",
        // 14 号文档 1.4：娱乐区域独立勾选（默认开），不跟「工作区域」走
        "gui.worldplayers.manual.render.entertainment"
    };
}
