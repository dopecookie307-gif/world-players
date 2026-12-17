package com.worldplayers.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.fml.loading.FMLPaths;

/**
 * 区域规划「蓝图」类型的导出器（2026-12-14，`纸上谈兵\27-蓝图导出任务清单`）。
 *
 * <p>选中「蓝图」并保存时**不建工作区域**，而是在玩家本机
 * {@code <GAMEDIR>/schematics/<名>.nbt} 写一张原版结构文件（机械动力蓝图桌读的就是它）。</p>
 *
 * <p><b>不依赖 Create</b>：Create 6.0.10 的导出本身就是
 * {@code new StructureTemplate().fillFromWorld(...) → save(tag) → NbtIo.writeCompressed(...)}，
 * 这里用同一套原版 API。</p>
 *
 * <p><b>为什么在客户端做</b>：文件要落在玩家自己的游戏目录，多人服务器上也一样；
 * {@code ClientLevel} 对未加载区块返回空气，不会请求服务器加载。</p>
 *
 * <p>纯逻辑（{@link #sanitizeName} / {@link #tooLarge} / {@link #uniqueFile}）不碰 MC，
 * 单测直接调用（`src/test/.../ZoneBlueprintNameTest`）。</p>
 */
public final class ZoneBlueprintExporter {
    /** 单边上限（格）：sizeX / sizeY / sizeZ 任一超过即「过大」。 */
    public static final int MAX_SIDE = 128;
    /** 文件名（不含扩展名）的字符上限。 */
    public static final int MAX_NAME_LENGTH = 64;
    /** 消毒后名字为空时的兜底文件名。 */
    public static final String FALLBACK_NAME = "_";
    /** 蓝图目录（相对游戏目录，Create 蓝图桌只扫这一层）。 */
    public static final String SCHEMATICS_DIR = "schematics";

    private ZoneBlueprintExporter() {
    }

    /**
     * 把选区导出成 {@code <GAMEDIR>/schematics/<名>.nbt}。
     *
     * @return true = 已写盘；false = 过大 / 读不到世界 / 写盘异常（提示已在聊天里发过）
     */
    public static boolean export(@Nullable Level level, String rawName, BlockPos min, BlockPos max) {
        Player player = player();
        Vec3i size = sizeOf(min, max);
        if (tooLarge(size)) {
            message(player, Component.translatable("chat.worldplayers.blueprint.too_large"));
            return false;
        }
        if (level == null) {
            message(player, Component.translatable("chat.worldplayers.blueprint.failed",
                "no client level"));
            return false;
        }
        String name = sanitizeName(rawName);
        try {
            Path dir = FMLPaths.GAMEDIR.get().resolve(SCHEMATICS_DIR);
            Files.createDirectories(dir);
            Path file = uniqueFile(dir, name);
            StructureTemplate template = new StructureTemplate();
            // false = 不录实体（玩家 / 居民 / 掉落物都不进蓝图）
            template.fillFromWorld(level, min, size, false, Blocks.AIR);
            CompoundTag tag = template.save(new CompoundTag());
            replaceStructureVoidWithAir(tag);
            net.minecraft.nbt.NbtIo.writeCompressed(tag, file);
            message(player, Component.translatable("chat.worldplayers.blueprint.saved",
                file.getFileName().toString(), size.getX(), size.getY(), size.getZ()));
            return true;
        } catch (IOException | RuntimeException e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            message(player, Component.translatable("chat.worldplayers.blueprint.failed", reason));
            return false;
        }
    }

    /** 选区的尺寸（含首尾两格，所以 +1；坐标反着写也能算对）。 */
    public static Vec3i sizeOf(BlockPos min, BlockPos max) {
        return new Vec3i(
            Math.abs(max.getX() - min.getX()) + 1,
            Math.abs(max.getY() - min.getY()) + 1,
            Math.abs(max.getZ() - min.getZ()) + 1);
    }

    /** 单边超过 {@link #MAX_SIDE} 就判「过大」。 */
    public static boolean tooLarge(Vec3i size) {
        return size.getX() > MAX_SIDE || size.getY() > MAX_SIDE || size.getZ() > MAX_SIDE;
    }

    /**
     * 把玩家输入的名字消毒成安全的文件名（不含扩展名）。
     *
     * <p>非法符号 {@code \ / : * ? " < > |} 与控制字符换成 {@code _}；连续 {@code _} 合并；
     * 去掉首尾空格和末尾的点；截到 {@link #MAX_NAME_LENGTH} 字符；结果为空用 {@link #FALLBACK_NAME}。
     * 中文、字母数字、空格、连字符、括号、下划线都保留。</p>
     */
    public static String sanitizeName(@Nullable String raw) {
        if (raw == null) {
            return FALLBACK_NAME;
        }
        StringBuilder sb = new StringBuilder(raw.strip().length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            boolean illegal = c < 0x20 || c == '\\' || c == '/' || c == ':' || c == '*'
                || c == '?' || c == '"' || c == '<' || c == '>' || c == '|';
            sb.append(illegal ? '_' : c);
        }
        String name = sb.toString().replaceAll("_+", "_");
        name = trimTrailingDotsAndSpaces(name.strip());
        if (name.length() > MAX_NAME_LENGTH) {
            name = trimTrailingDotsAndSpaces(name.substring(0, MAX_NAME_LENGTH).strip());
        }
        return name.isEmpty() ? FALLBACK_NAME : name;
    }

    /**
     * 目录里不重名的目标文件：{@code 名字.nbt} 已存在就依次试 {@code 名字 (1).nbt}、{@code 名字 (2).nbt}…
     * （后缀格式与 Create 一致）。
     */
    public static Path uniqueFile(Path dir, String name) {
        Path file = dir.resolve(name + ".nbt");
        int index = 1;
        while (Files.exists(file)) {
            file = dir.resolve(name + " (" + index + ").nbt");
            index++;
        }
        return file;
    }

    /**
     * palette 里的 {@code minecraft:structure_void} 换成 {@code minecraft:air}
     * （照 Create 的 {@code SchematicAndQuillItem.replaceStructureVoidWithAir}；顺带清掉 Properties）。
     */
    public static void replaceStructureVoidWithAir(CompoundTag tag) {
        for (Tag palette : paletteLists(tag)) {
            if (!(palette instanceof ListTag entries)) {
                continue;
            }
            for (Tag entry : entries) {
                if (!(entry instanceof CompoundTag state)) {
                    continue;
                }
                String blockId = state.getString("Name");
                if ("minecraft:structure_void".equals(blockId)) {
                    state.putString("Name", "minecraft:air");
                    state.remove("Properties");
                }
            }
        }
    }

    /** 单 palette（`palette`）与多 palette（`palettes`）两种写法都取出来。 */
    private static java.util.List<Tag> paletteLists(CompoundTag tag) {
        java.util.List<Tag> lists = new java.util.ArrayList<>(2);
        if (tag.contains("palette", Tag.TAG_LIST)) {
            lists.add(tag.get("palette"));
        }
        if (tag.contains("palettes", Tag.TAG_LIST)) {
            ListTag palettes = tag.getList("palettes", Tag.TAG_LIST);
            for (int i = 0; i < palettes.size(); i++) {
                lists.add(palettes.get(i));
            }
        }
        return lists;
    }

    private static String trimTrailingDotsAndSpaces(String name) {
        int end = name.length();
        while (end > 0 && (name.charAt(end - 1) == '.' || name.charAt(end - 1) == ' ')) {
            end--;
        }
        return name.substring(0, end);
    }

    @Nullable
    private static Player player() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null ? null : minecraft.player;
    }

    private static void message(@Nullable Player player, Component text) {
        if (player != null) {
            player.displayClientMessage(text, false);
        }
    }
}
