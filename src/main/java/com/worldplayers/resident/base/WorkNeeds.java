package com.worldplayers.resident.base;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.project.ProjectQueue;
import com.worldplayers.resident.project.ProjectRules;
import com.worldplayers.resident.tree.TreeSpecies;
import java.util.List;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/**
 * 工作区工具 / 材料需求检查（基地阶段 4 工具检查链，0.3.4alpha9）。
 *
 * <p>只回答「居民身上现在缺不缺东西」（不看仓库有没有）；缺 → 由
 * {@code BaseAccessTracker} 安排一次去基地的存取，基地也拿不出来时照旧到工作区侦测喊话。</p>
 *
 * <p>与 {@link BaseItemRules#requiredTools} / {@link BaseItemRules#ranchFeed} 同一份口径。</p>
 */
public final class WorkNeeds {
    /** 居民身上是否已经满足这个工作区的工具与工作材料需求。 */
    public static boolean satisfied(ResidentEntity resident, WorkZone zone) {
        if (zone == null) {
            return true;
        }
        ResidentInventory inventory = resident.inventory();
        for (BaseItemRules.ToolCategory category : BaseItemRules.requiredTools(zone)) {
            if (!hasTool(inventory, category)) {
                return false;
            }
        }
        // 牧场菜刀只拿不合成，算「想要」但不算硬性——缺的话由基地存取顺手取一把
        if (BaseItemRules.ranchWantsKnife(zone)
                && !hasTool(inventory, BaseItemRules.ToolCategory.KNIFE)) {
            return false;
        }
        if (zone.isTreeFarm()) {
            TreeSpecies species = zone.species();
            Item sapling = species == null ? null : species.saplingItem();
            if (sapling != null && count(inventory, stack -> stack.is(sapling)) < 1) {
                return false;
            }
        }
        if (zone.isRanch()) {
            List<Item> feed = BaseItemRules.ranchFeed(zone);
            if (!feed.isEmpty() && count(inventory, stack -> feed.stream().anyMatch(stack::is)) < 1) {
                return false;
            }
        }
        if (zone.isFill()) {
            Block block = ProjectRules.blockById(zone.projectBlock());
            ItemStack sample = ProjectRules.itemOf(block);
            if (!sample.isEmpty()) {
                long remaining = ProjectQueue.get(zone).remaining();
                if (remaining > 0
                        && count(inventory, stack -> stack.is(sample.getItem())) < Math.min(remaining, 64L)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean hasTool(ResidentInventory inventory,
                                   BaseItemRules.ToolCategory category) {
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (!ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && BaseItemRules.toolCategory(stack) == category) {
                return true;
            }
        }
        return false;
    }

    private static int count(ResidentInventory inventory,
                             java.util.function.Predicate<ItemStack> filter) {
        int total = 0;
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (!ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && filter.test(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private WorkNeeds() {
    }
}
