package com.worldplayers.resident;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * E5：类型元数据表（E3）的完整性测试 —— 纯 JVM，不启动游戏。
 *
 * <p>守住 10 个类型的字段与「未知类型兜底 = 旧行为」两件事：
 * 以后谁加类型忘了填字段、或把渔场槽位 / 树场外扩改错，这条会先红。</p>
 */
class ZoneTypeTest {
    /** 类型顺序 = WorkZone.types()（基地第一、禁行最后；蓝图在自订区域之后、禁行之前）。 */
    @Test
    void allTypesRegisteredInListOrder() {
        assertEquals(List.of("base", "road", "mine", "fill", "farm", "tree_farm", "ranch", "fishery",
            "entertainment", "custom", "blueprint", "forbidden"), ZoneType.ids());
    }

    @Test
    void fisheryHasSingleSlotBlueprintNoneOthersFive() {
        assertEquals(1, ZoneType.of("fishery").employeeSlots());
        assertEquals(0, ZoneType.of("blueprint").employeeSlots());
        for (String id : ZoneType.ids()) {
            if (!id.equals("fishery") && !id.equals("blueprint")) {
                assertEquals(5, ZoneType.of(id).employeeSlots(), id);
            }
        }
    }

    @Test
    void treeFarmMarginOnlyOnTreeFarm() {
        assertEquals(3, ZoneType.of("tree_farm").workMargin());
        for (String id : ZoneType.ids()) {
            if (!id.equals("tree_farm")) {
                assertEquals(0, ZoneType.of(id).workMargin(), id);
            }
        }
    }

    @Test
    void colorsMatchLegacyValues() {
        assertEquals(0xFFA44A, ZoneType.of("farm").color());
        assertEquals(0xFFA44A, ZoneType.of("tree_farm").color());
        assertEquals(0xFFA44A, ZoneType.of("ranch").color());
        assertEquals(0xFFA44A, ZoneType.of("fishery").color());
        assertEquals(0x55FF55, ZoneType.of("mine").color());
        assertEquals(0x55FF55, ZoneType.of("fill").color());
        assertEquals(0x55FF55, ZoneType.of("road").color());
        assertEquals(0xFF4444, ZoneType.of("forbidden").color());
        assertEquals(0xAA00AA, ZoneType.of("entertainment").color());
        assertEquals(0xFFF6E0, ZoneType.of("custom").color());
        assertEquals(0x66CCFF, ZoneType.of("blueprint").color());
        assertEquals(0xD9A441, ZoneType.of("base").color());
    }

    @Test
    void workplaceAndDeployableFlags() {
        for (String id : List.of("road", "forbidden", "entertainment", "blueprint")) {
            assertFalse(ZoneType.of(id).workplace(), id);
            assertFalse(ZoneType.of(id).deployable(), id);
        }
        for (String id : List.of("farm", "mine", "fill", "tree_farm", "ranch", "fishery", "custom", "base")) {
            assertTrue(ZoneType.of(id).workplace(), id);
            assertTrue(ZoneType.of(id).deployable(), id);
        }
    }

    @Test
    void nameKeysAreFilled() {
        for (String id : ZoneType.ids()) {
            String key = ZoneType.of(id).nameKey();
            assertNotNull(key, id);
            assertTrue(key.startsWith("gui.worldplayers.zone.type."), id + " -> " + key);
        }
    }

    /** 图标必须是懒 Supplier：这里只检查非空，不调用 get()（类加载期不许构造 ItemStack / 碰 registry）。 */
    @Test
    void iconsAreLazySuppliers() {
        for (String id : ZoneType.ids()) {
            assertNotNull(ZoneType.of(id).icon(), id);
        }
        assertNotNull(ZoneType.DEFAULT.icon());
    }

    /** 未知 / 旧存档类型兜底 = 改造前的默认行为，绝不抛异常。 */
    @Test
    void unknownAndNullFallBackToDefault() {
        assertSame(ZoneType.DEFAULT, ZoneType.of("no_such_type"));
        assertSame(ZoneType.DEFAULT, ZoneType.of(null));
        assertTrue(ZoneType.DEFAULT.workplace());
        assertEquals(5, ZoneType.DEFAULT.employeeSlots());
        assertEquals(0, ZoneType.DEFAULT.workMargin());
        assertTrue(ZoneType.DEFAULT.deployable());
        assertEquals(0x55FF55, ZoneType.DEFAULT.color());
        assertEquals(ResidentJobs.FARMING, ResidentJobs.workJobFor("no_such_type"));
        assertEquals(ResidentJobs.FARMING, ResidentJobs.workJobFor(null));
    }
}
