package com.worldplayers.domain.service;

import com.worldplayers.data.BaseData;
import com.worldplayers.resident.WorkZone;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 基地容器 / 工作方块的**位置扫描与取放底层实现**（基地阶段 3，2026-12-15）。
 *
 * <p>对外唯一入口仍然是 {@link BaseService} 的同名方法；这个类只藏细节，
 * 让 {@code BaseService} 不继续膨胀（维护规则：普通类软上限 300 行）。</p>
 */
final class BaseContainerAccess {

    static List<BlockPos> containers(ServerLevel level, WorkZone zone) {
        if (zone == null || !zone.isBase() || zone.volume() > BaseService.MAX_SCAN_VOLUME) {
            return List.of();
        }
        List<BlockPos> out = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = zone.min().getX(); x <= zone.max().getX(); x++) {
            for (int y = zone.min().getY(); y <= zone.max().getY(); y++) {
                for (int z = zone.min().getZ(); z <= zone.max().getZ(); z++) {
                    pos.set(x, y, z);
                    if (!level.hasChunkAt(pos)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }
                    if (BaseService.isContainerBlock(level, pos, state)) {
                        out.add(pos.immutable());
                    }
                }
            }
        }
        return out;
    }

    static List<BlockPos> waterCauldrons(ServerLevel level, WorkZone zone) {
        if (zone == null || !zone.isBase() || zone.volume() > BaseService.MAX_SCAN_VOLUME) {
            return List.of();
        }
        List<BlockPos> out = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = zone.min().getX(); x <= zone.max().getX(); x++) {
            for (int y = zone.min().getY(); y <= zone.max().getY(); y++) {
                for (int z = zone.min().getZ(); z <= zone.max().getZ(); z++) {
                    pos.set(x, y, z);
                    if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(Blocks.WATER_CAULDRON)) {
                        continue;
                    }
                    out.add(pos.immutable());
                }
            }
        }
        return out;
    }

    /** 基地区域内 + 已登记的独立合成台（基地阶段 3：找工作台 = 基地内任意合成台或独立登记）。 */
    static List<BlockPos> craftingStations(ServerLevel level, WorkZone zone) {
        List<BlockPos> out = new ArrayList<>();
        if (zone != null && zone.isBase() && zone.volume() <= BaseService.MAX_SCAN_VOLUME) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int x = zone.min().getX(); x <= zone.max().getX(); x++) {
                for (int y = zone.min().getY(); y <= zone.max().getY(); y++) {
                    for (int z = zone.min().getZ(); z <= zone.max().getZ(); z++) {
                        pos.set(x, y, z);
                        if (!level.hasChunkAt(pos)) {
                            continue;
                        }
                        if (level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) {
                            out.add(pos.immutable());
                        }
                    }
                }
            }
        }
        BaseData data = BaseData.get(level);
        for (Map.Entry<Long, String> entry : data.standalone().entrySet()) {
            ResourceLocation id = ResourceLocation.tryParse(entry.getValue());
            if (id == null || !"minecraft".equals(id.getNamespace())
                    || !"crafting_table".equals(id.getPath())) {
                continue;
            }
            BlockPos pos = BlockPos.of(entry.getKey());
            if (level.isLoaded(pos) && level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) {
                out.add(pos);
            }
        }
        return out;
    }

    static Container containerAt(ServerLevel level, BlockPos pos) {
        if (pos == null || !level.isLoaded(pos)) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !BaseService.isContainerBlock(level, pos, state)) {
            return null;
        }
        BlockEntity entity = level.getBlockEntity(pos);
        return entity instanceof Container container ? container : null;
    }

    /** 往容器里放：先合并同类堆叠，再找空格；返回没放下的部分。 */
    static ItemStack put(Container container, ItemStack offered) {
        if (container == null || offered.isEmpty()) {
            return offered;
        }
        ItemStack rest = offered.copy();
        int size = container.getContainerSize();
        for (int slot = 0; slot < size && !rest.isEmpty(); slot++) {
            ItemStack current = container.getItem(slot);
            if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, rest)) {
                continue;
            }
            int limit = Math.min(container.getMaxStackSize(), current.getMaxStackSize());
            int space = limit - current.getCount();
            if (space <= 0) {
                continue;
            }
            int moved = Math.min(space, rest.getCount());
            current.grow(moved);
            rest.shrink(moved);
            container.setItem(slot, current);
            container.setChanged();
        }
        for (int slot = 0; slot < size && !rest.isEmpty(); slot++) {
            if (!container.getItem(slot).isEmpty()) {
                continue;
            }
            int limit = container.getMaxStackSize(rest);
            int moved = Math.min(rest.getCount(), limit);
            container.setItem(slot, rest.copyWithCount(moved));
            rest.shrink(moved);
            container.setChanged();
        }
        return rest;
    }

    /** 从容器里拿：按槽位顺序取符合条件的最多 {@code maxCount} 个（不同物品 / 不同组件不混在一堆）。 */
    static ItemStack take(Container container, Predicate<ItemStack> filter, int maxCount) {
        if (container == null || maxCount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack out = ItemStack.EMPTY;
        int remaining = maxCount;
        int size = container.getContainerSize();
        for (int slot = 0; slot < size && remaining > 0; slot++) {
            ItemStack current = container.getItem(slot);
            if (current.isEmpty() || !filter.test(current)) {
                continue;
            }
            if (!out.isEmpty() && !ItemStack.isSameItemSameComponents(out, current)) {
                continue;
            }
            int limit = out.isEmpty() ? current.getMaxStackSize() : out.getMaxStackSize();
            int room = Math.max(0, limit - out.getCount());
            int taken = Math.min(Math.min(remaining, room), current.getCount());
            if (taken <= 0) {
                continue;
            }
            if (out.isEmpty()) {
                out = current.copyWithCount(taken);
            } else {
                out.grow(taken);
            }
            ItemStack left = current.copyWithCount(current.getCount() - taken);
            if (left.isEmpty()) {
                container.setItem(slot, ItemStack.EMPTY);
            } else {
                container.setItem(slot, left);
            }
            container.setChanged();
            remaining -= taken;
        }
        return out;
    }

    private BaseContainerAccess() {
    }
}
