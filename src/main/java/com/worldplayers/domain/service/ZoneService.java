package com.worldplayers.domain.service;

import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * 工作区的唯一增删改 / 员工指派入口（E2 服务壳，2026-12-11）。
 *
 * <p><b>这是区域增删改、员工指派、按员工查区域、抢人规则的唯一入口。</b>
 * 手册的「保存 / 删除 / 改名 / 员工栏」，区域详情页的设定，以后的互动菜单，
 * 都只调这里，不许各自去拿 {@link WorkZoneData} 改 list。</p>
 *
 * <p><b>抢人规则（2026-11-22 主人定）：后选的区域独占员工。</b>
 * {@link #assignEmployee} 内部先 {@code detachFromOtherZones}，再写本区，顺序不能反。</p>
 *
 * <p>E2 阶段是对 {@link WorkZoneData} 的纯委托，行为与现有网络包完全一致。</p>
 */
public final class ZoneService {
    /** 所有已保存的区域（副本，改它不会影响存档）。 */
    public static List<WorkZone> zones(ServerLevel level) {
        return WorkZoneData.get(level).zones();
    }

    /** 按唯一键（名字 + 第一选择点）找区域。 */
    @Nullable
    public static WorkZone findByKey(ServerLevel level, String key) {
        return WorkZoneData.get(level).findByKey(key);
    }

    /** 这个居民在哪个工作区当员工（找不到 = null）。 */
    @Nullable
    public static WorkZone findByEmployee(ServerLevel level, String residentId) {
        return WorkZoneData.get(level).findByEmployee(residentId);
    }

    /**
     * 这个方块落在哪个「有员工栏」的工作区域里（栅栏门归属 / 门禁判定用）。
     * 道路 / 禁行 / 娱乐不算工作区域。
     */
    @Nullable
    public static WorkZone findWorkAreaAt(ServerLevel level, BlockPos pos) {
        return WorkZoneData.get(level).findWorkAreaAt(pos);
    }

    /**
     * 新增或覆盖一个区域。
     *
     * <p>完全相同的「名字 + 第一选择点」会覆盖旧记录；同名不同位置各自独立。</p>
     */
    public static void add(ServerLevel level, WorkZone zone) {
        Objects.requireNonNull(zone, "zone");
        WorkZoneData.get(level).add(zone);
    }

    /** 按「名字 + 第一选择点」删除。同名但不同位置的区域不受影响。 */
    public static boolean remove(ServerLevel level, String name, BlockPos origin) {
        return WorkZoneData.get(level).remove(name, origin);
    }

    /**
     * 改名（其余字段、员工、范围都不变）。
     *
     * <p>记录的唯一键含名字，所以做法是「删旧键 → 加新键」；失败（找不到旧区域 / 空名）返回 false。</p>
     */
    public static boolean rename(ServerLevel level, WorkZone zone, String newName) {
        Objects.requireNonNull(zone, "zone");
        String name = newName == null ? "" : newName.strip();
        if (name.isEmpty()) {
            return false;
        }
        WorkZoneData data = WorkZoneData.get(level);
        WorkZone current = data.findByKey(zone.key());
        if (current == null) {
            return false;
        }
        if (name.equals(current.name())) {
            return true;
        }
        data.remove(current.name(), current.origin());
        data.add(current.withName(name));
        return true;
    }

    /**
     * 把居民指派到区域的某个空员工栏（唯一入口，含抢人规则）。
     *
     * <p>已经在本区 = 直接成功；区域员工栏满 / 居民 id 为空 = false。
     * 成功时会把该居民从其它区域的员工栏里清掉（后选区域独占）。</p>
     */
    public static boolean assignEmployee(ServerLevel level, WorkZone zone, String residentId) {
        Objects.requireNonNull(zone, "zone");
        if (residentId == null || residentId.isBlank()) {
            return false;
        }
        if (zone.hasEmployee(residentId)) {
            return true;
        }
        List<String> employees = new ArrayList<>(zone.employees());
        int slots = zone.employeeSlots();
        while (employees.size() < slots) {
            employees.add("");
        }
        int slot = employees.indexOf("");
        if (slot < 0 || slot >= slots) {
            return false;
        }
        employees.set(slot, residentId);
        WorkZoneData data = WorkZoneData.get(level);
        // 先抢人、再写本区：顺序反了会把刚写进去的自己又清掉
        data.detachFromOtherZones(residentId, zone.key());
        data.add(zone.withEmployees(employees));
        return true;
    }

    /** 把居民从本区员工栏清掉（不碰其它区域）；不在本区返回 false。 */
    public static boolean clearEmployee(ServerLevel level, WorkZone zone, String residentId) {
        Objects.requireNonNull(zone, "zone");
        if (residentId == null || !zone.hasEmployee(residentId)) {
            return false;
        }
        List<String> employees = new ArrayList<>(zone.employees());
        employees.replaceAll(id -> residentId.equals(id) ? "" : id);
        WorkZoneData.get(level).add(zone.withEmployees(employees));
        return true;
    }

    /** 这个区域现在有几名员工（只数非空槽位）。 */
    public static int employeeCount(WorkZone zone) {
        int count = 0;
        for (String id : zone.employees()) {
            if (id != null && !id.isEmpty()) {
                count++;
            }
        }
        return count;
    }

    /** 这个区域还有没有空员工栏（渔场只有 1 格）。 */
    public static boolean hasFreeSlot(WorkZone zone) {
        return employeeCount(zone) < zone.employeeSlots();
    }

    /** 区域能有几个员工栏（渔场 1、其它 5）。 */
    public static int employeeSlots(WorkZone zone) {
        return zone.employeeSlots();
    }

    private ZoneService() {
    }
}
