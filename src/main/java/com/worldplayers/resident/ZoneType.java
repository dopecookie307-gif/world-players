package com.worldplayers.resident;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 工作区域类型的元数据表（E3，2026-12-12）。
 *
 * <p>这一张表是「一个类型长什么样 / 能不能上班 / 几个员工栏 / 站位外扩多少 / 岗位是什么」的
 * <b>唯一来源</b>：UI 的图标、显示名、颜色、类型说明，服务端的「算不算工作场所」，岗位 id 全部查这里。</p>
 *
 * <p><b>加一种区域类型 = 在 {@link #register(ZoneType)} 的初始化块里加一条 + 语言文件加两条</b>
 * （类型名和预览说明），不用再去 11 个文件里改 switch。专属行为（树场 2×2、牧场剪毛、渔场找水、
 * 工程队列）不在表里，仍留在各自的行为类。</p>
 *
 * <p>图标是 {@link Supplier}：表在类加载期只登记「怎么造」，真正 {@code new ItemStack} / 碰物品注册表
 * 发生在 UI 第一次画的时候（服务端加载本类时不会碰 registry）。</p>
 *
 * <p>未知 / 旧存档里的类型：{@link #of(String)} 返回 {@link #DEFAULT}，绝不抛异常。</p>
 *
 * @param id            存档 / 网络里的类型字符串（= {@code WorkZone.TYPE_ROAD} 等，**不许改**）
 * @param nameKey       GUI 显示名语言键
 * @param icon          图标（懒取）
 * @param color         规划时区域线框颜色（RGB，与旧 {@code RegionPlanner#zoneColor} 一致）
 * @param tooltipKey    类型列表悬浮说明语言键（null = 不显示；渔场说明只出现在选择屏，单独留在那边）
 * @param workplace     算不算「工作场所」（道路 / 禁行 / 娱乐不算 → 不计工时、不上班）
 * @param employeeSlots 员工栏数（渔场 1，其它 5）
 * @param workMargin    站立 / 通勤范围外扩格数（树场 3，其它 0）
 * @param deployable    有没有员工栏（栅栏门归属 / 详情页员工区都看它）
 * @param jobId         岗位 id（{@link ResidentJobs} 的状态 id；null = 兜底 {@link ResidentJobs#FARMING}）
 */
public record ZoneType(String id, String nameKey, Supplier<ItemStack> icon, int color,
                       String tooltipKey, boolean workplace, int employeeSlots, int workMargin,
                       boolean deployable, String jobId) {

    /** 道路：不算工作场所、没有员工栏，但居民通勤偏爱走。 */
    public static final ZoneType ROAD = new ZoneType(WorkZone.TYPE_ROAD,
        "gui.worldplayers.zone.type.road", () -> new ItemStack(Items.STONE_BRICKS), 0x55FF55,
        null, false, WorkZone.MAX_EMPLOYEES, 0, false, ResidentJobs.ROADWORK);

    /** 挖掘工程：员工站在区域外把方块挖空。 */
    public static final ZoneType MINE = new ZoneType(WorkZone.TYPE_MINE,
        "gui.worldplayers.zone.type.mine", () -> new ItemStack(Items.IRON_SHOVEL), 0x55FF55,
        "gui.worldplayers.zone.type.mine.tooltip", true, WorkZone.MAX_EMPLOYEES, 0, true,
        ResidentJobs.MINER);

    /** 填充工程：用指定方块把区域填满。 */
    public static final ZoneType FILL = new ZoneType(WorkZone.TYPE_FILL,
        "gui.worldplayers.zone.type.fill", () -> new ItemStack(Items.DIRT), 0x55FF55,
        "gui.worldplayers.zone.type.fill.tooltip", true, WorkZone.MAX_EMPLOYEES, 0, true,
        ResidentJobs.FILLER);

    /** 农田：收 / 耕 / 种（不种水稻，13 号规格）。 */
    public static final ZoneType FARM = new ZoneType(WorkZone.TYPE_FARM,
        "gui.worldplayers.zone.type.farm", () -> new ItemStack(Items.IRON_HOE), 0xFFA44A,
        "gui.worldplayers.zone.type.farm.tooltip", true, WorkZone.MAX_EMPLOYEES, 0, true,
        ResidentJobs.FARMING);

    /** 树场：砍树 + 种树；站立 / 通勤范围外扩 3 格（10 号文件）。 */
    public static final ZoneType TREE_FARM = new ZoneType(WorkZone.TYPE_TREE_FARM,
        "gui.worldplayers.zone.type.tree_farm", () -> new ItemStack(Items.OAK_SAPLING), 0xFFA44A,
        null, true, WorkZone.MAX_EMPLOYEES, WorkZone.TREE_FARM_MARGIN, true, ResidentJobs.LUMBER);

    /** 牧场：剪毛 / 繁殖 / 屠宰（v0.3.0）。 */
    public static final ZoneType RANCH = new ZoneType(WorkZone.TYPE_RANCH,
        "gui.worldplayers.zone.type.ranch", () -> new ItemStack(Items.LEATHER), 0xFFA44A,
        null, true, WorkZone.MAX_EMPLOYEES, 0, true, ResidentJobs.RANCHING);

    /** 渔场：框只标站位，水在框外找；只允许 1 名员工（15 号规则）。 */
    public static final ZoneType FISHERY = new ZoneType(WorkZone.TYPE_FISHERY,
        "gui.worldplayers.zone.type.fishery", () -> new ItemStack(Items.FISHING_ROD), 0xFFA44A,
        null, true, 1, 0, true, ResidentJobs.FISHING);

    /** 娱乐区域：自由时间恢复心情，没有员工栏（14 号文档）。 */
    public static final ZoneType ENTERTAINMENT = new ZoneType(WorkZone.TYPE_ENTERTAINMENT,
        "gui.worldplayers.zone.type.entertainment", () -> new ItemStack(Items.MUSIC_DISC_CAT), 0xAA00AA,
        "gui.worldplayers.zone.type.entertainment.tooltip", false, WorkZone.MAX_EMPLOYEES, 0, false, null);

    /** 自订区域：白纸、可部署员工但没有固定工作内容（2026-11-25）。 */
    public static final ZoneType CUSTOM = new ZoneType(WorkZone.TYPE_CUSTOM,
        "gui.worldplayers.zone.type.custom", () -> new ItemStack(Items.PAPER), 0xFFF6E0,
        "gui.worldplayers.zone.type.custom.tooltip", true, WorkZone.MAX_EMPLOYEES, 0, true,
        ResidentJobs.CUSTOM);

    /**
     * 基地（2026-12-14，23 号 / 25 号文档）：存东西 + 加工 + 员工的区域。
     * 框选后里面的容器 / 工作方块自动登记；容器里的物品汇总进「殖民地物品」。
     */
    public static final ZoneType BASE = new ZoneType(WorkZone.TYPE_BASE,
        "gui.worldplayers.zone.type.base", () -> new ItemStack(Items.CHEST), 0xD9A441,
        "gui.worldplayers.zone.type.base.tooltip", true, WorkZone.MAX_EMPLOYEES, 0, true,
        ResidentJobs.BASE);

    /**
     * 蓝图（2026-12-14，27 号文档）：**不是工作区域**，保存时只在玩家本机写
     * {@code schematics/<名>.nbt}；没有员工栏、不算工作场所、手册类型清单里不列它。
     */
    public static final ZoneType BLUEPRINT = new ZoneType(WorkZone.TYPE_BLUEPRINT,
        "gui.worldplayers.zone.type.blueprint", () -> new ItemStack(Items.FILLED_MAP), 0x66CCFF,
        "gui.worldplayers.zone.type.blueprint.tooltip", false, 0, 0, false, null);

    /** 禁行区域：居民通勤 / 游荡都绕开，永远排在类型列表最底部。 */
    public static final ZoneType FORBIDDEN = new ZoneType(WorkZone.TYPE_FORBIDDEN,
        "gui.worldplayers.zone.type.forbidden", () -> new ItemStack(Items.BARRIER), 0xFF4444,
        "gui.worldplayers.zone.type.forbidden.tooltip", false, WorkZone.MAX_EMPLOYEES, 0, false, null);

    /** 注册表（顺序 = 类型列表顺序：基地第一、道路第二、挖掘第三、填充第四、禁行最后）。 */
    private static final Map<String, ZoneType> REGISTRY = new LinkedHashMap<>();

    static {
        register(BASE);
        register(ROAD);
        register(MINE);
        register(FILL);
        register(FARM);
        register(TREE_FARM);
        register(RANCH);
        register(FISHERY);
        register(ENTERTAINMENT);
        register(CUSTOM);
        register(BLUEPRINT);
        register(FORBIDDEN);
    }

    /**
     * 未知 / 旧存档类型的兜底：与改造前完全一致——
     * 图标石砖、颜色绿色、名称用道路键、算工作场所、5 个员工栏、不外扩、可部署、岗位兜底 FARMING。
     */
    public static final ZoneType DEFAULT = new ZoneType("unknown",
        "gui.worldplayers.zone.type.road", () -> new ItemStack(Items.STONE_BRICKS), 0x55FF55,
        null, true, WorkZone.MAX_EMPLOYEES, 0, true, null);

    /** 登记一种类型（重复 id 覆盖，方便以后的功能包追加类型）。 */
    public static void register(ZoneType type) {
        REGISTRY.put(type.id(), type);
    }

    /** 按存档 / 网络里的类型字符串取元数据；未知（含 null）返回 {@link #DEFAULT}，绝不抛异常。 */
    public static ZoneType of(@javax.annotation.Nullable String type) {
        if (type == null) {
            return DEFAULT;
        }
        ZoneType found = REGISTRY.get(type);
        return found == null ? DEFAULT : found;
    }

    /** 全部已登记的类型 id，顺序就是 GUI 里的类型顺序。 */
    public static List<String> ids() {
        return List.copyOf(REGISTRY.keySet());
    }
}
