package com.worldplayers.data;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 基地的「独立工作方块」登记表（基地阶段 1 / 2，0.3.4alpha4）。
 *
 * <p>独立方块 = 不进任何基地、单独保存的一列工作方块（合成台 / 熔炉 / 高炉 / 烟熏炉 /
 * 切石机 / 堆肥桶 / 点燃的营火）。坐标 → 方块 id；破坏时按坐标查表、全图提示。</p>
 *
 * <p>基地区域里的容器 / 工作方块**不入库**：它们由 {@code WorkZone} 边界 + 扫描得出
 * （见 {@code BaseService#scan}），这样区域改框选后清单自动跟着变。</p>
 */
public class BaseData extends SavedData {
    private static final String DATA_NAME = "worldplayers_base";
    private static final String TAG_STANDALONE = "Standalone";
    private static final String TAG_POS = "Pos";
    private static final String TAG_BLOCK = "Block";

    /** 坐标（{@link BlockPos#asLong()}）→ 方块 id。 */
    private final Map<Long, String> standalone = new LinkedHashMap<>();

    public BaseData() {
    }

    /** 存主世界；任何维度的 ServerLevel 都拿同一份。 */
    public static BaseData get(ServerLevel anyLevel) {
        ServerLevel overworld = anyLevel.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(BaseData::new, BaseData::load), DATA_NAME);
    }

    public Map<Long, String> standalone() {
        return Collections.unmodifiableMap(this.standalone);
    }

    @Nullable
    public String blockAt(BlockPos pos) {
        return this.standalone.get(pos.asLong());
    }

    public boolean register(BlockPos pos, String blockId) {
        if (blockId == null || blockId.isBlank()) {
            return false;
        }
        String previous = this.standalone.put(pos.asLong(), blockId);
        if (blockId.equals(previous)) {
            return false;
        }
        this.setDirty();
        return true;
    }

    /** @return 原来登记的方块 id（没有 → null） */
    @Nullable
    public String remove(BlockPos pos) {
        String previous = this.standalone.remove(pos.asLong());
        if (previous != null) {
            this.setDirty();
        }
        return previous;
    }

    public static BaseData load(CompoundTag tag, HolderLookup.Provider registries) {
        BaseData data = new BaseData();
        ListTag list = tag.getList(TAG_STANDALONE, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            if (entry.contains(TAG_POS, Tag.TAG_LONG) && entry.contains(TAG_BLOCK, Tag.TAG_STRING)) {
                data.standalone.put(entry.getLong(TAG_POS), entry.getString(TAG_BLOCK));
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<Long, String> entry : this.standalone.entrySet()) {
            CompoundTag item = new CompoundTag();
            item.putLong(TAG_POS, entry.getKey());
            item.putString(TAG_BLOCK, entry.getValue());
            list.add(item);
        }
        tag.put(TAG_STANDALONE, list);
        return tag;
    }
}
