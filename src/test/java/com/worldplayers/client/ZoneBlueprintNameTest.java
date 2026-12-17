package com.worldplayers.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 蓝图导出器（27 号文档）的纯逻辑单测：名字消毒 / 空名兜底 / 重名后缀 / 128 格体积边界。
 *
 * <p>只调静态方法，不启动游戏、不碰 {@code Minecraft}；{@link ZoneBlueprintExporter#export} 本身不测。</p>
 */
class ZoneBlueprintNameTest {

    @Test
    void illegalCharactersBecomeUnderscore() {
        assertEquals("a_b_c", ZoneBlueprintExporter.sanitizeName("a/b:c"));
        assertEquals("a_b_c_d", ZoneBlueprintExporter.sanitizeName("a\\b*c?d"));
        assertEquals("a_b_c_d", ZoneBlueprintExporter.sanitizeName("a\"b<c>d"));
        assertEquals("a_b", ZoneBlueprintExporter.sanitizeName("a|b"));
        assertEquals("a_b", ZoneBlueprintExporter.sanitizeName("a\u0001b"));
    }

    @Test
    void chineseAndFriendlyCharactersKept() {
        assertEquals("中文名字", ZoneBlueprintExporter.sanitizeName("中文名字"));
        assertEquals("房子 (1)", ZoneBlueprintExporter.sanitizeName("房子 (1)"));
        assertEquals("my-house_v2", ZoneBlueprintExporter.sanitizeName("my-house_v2"));
    }

    @Test
    void emptyOrNullOrAllIllegalFallsBackToUnderscore() {
        assertEquals("_", ZoneBlueprintExporter.sanitizeName(null));
        assertEquals("_", ZoneBlueprintExporter.sanitizeName(""));
        assertEquals("_", ZoneBlueprintExporter.sanitizeName("   "));
        assertEquals("_", ZoneBlueprintExporter.sanitizeName("///"));
    }

    @Test
    void trailingDotsAndSpacesRemovedAndUnderscoresCollapsed() {
        assertEquals("名字", ZoneBlueprintExporter.sanitizeName("名字. "));
        assertEquals("a_b", ZoneBlueprintExporter.sanitizeName("a___b"));
        assertEquals("名字", ZoneBlueprintExporter.sanitizeName("  名字  "));
    }

    @Test
    void lengthCappedAt64() {
        String raw = "a".repeat(100);
        assertEquals(64, ZoneBlueprintExporter.sanitizeName(raw).length());
    }

    @Test
    void sizeBoundary128Accepted129Rejected() {
        BlockPos origin = new BlockPos(0, 0, 0);
        assertEquals(new Vec3i(128, 128, 128),
            ZoneBlueprintExporter.sizeOf(origin, new BlockPos(127, 127, 127)));
        assertFalse(ZoneBlueprintExporter.tooLarge(
            ZoneBlueprintExporter.sizeOf(origin, new BlockPos(127, 127, 127))));
        assertTrue(ZoneBlueprintExporter.tooLarge(
            ZoneBlueprintExporter.sizeOf(origin, new BlockPos(128, 0, 0))));
        // 坐标反着写也算得对
        assertEquals(128, ZoneBlueprintExporter.sizeOf(new BlockPos(127, 0, 0), origin).getX());
    }

    @Test
    void duplicateNamesGetCreateStyleSuffix(@TempDir Path dir) throws Exception {
        Path target = ZoneBlueprintExporter.uniqueFile(dir, "房子");
        assertEquals("房子.nbt", target.getFileName().toString());
        Files.createFile(target);
        assertEquals("房子 (1).nbt",
            ZoneBlueprintExporter.uniqueFile(dir, "房子").getFileName().toString());
        Files.createFile(dir.resolve("房子 (1).nbt"));
        assertEquals("房子 (2).nbt",
            ZoneBlueprintExporter.uniqueFile(dir, "房子").getFileName().toString());
    }
}
