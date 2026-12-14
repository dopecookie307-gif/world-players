package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.tree.TreeSpecies;
import net.minecraft.world.item.ItemStack;

/**
 * 树场的背包容量 / 树苗数量判定（规则 32、27）。
 */
final class TreeBags {
    private TreeBags() {
    }

    /** 背包还有没有地方放下原木 / 树叶 / 树苗（规则 32）。 */
    static boolean hasBagRoom(ResidentEntity resident, TreeSpecies species) {
        ResidentInventory inventory = resident.inventory();
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                return true;
            }
        }
        if (species.logBlock() != null && inventory.canAccept(new ItemStack(species.logBlock()))) {
            return true;
        }
        if (species.saplingItem() != null && inventory.canAccept(new ItemStack(species.saplingItem()))) {
            return true;
        }
        return species.leavesBlock() != null && inventory.canAccept(new ItemStack(species.leavesBlock()));
    }

    /** 背包里有没有这个树种的树苗。 */
    static boolean hasSapling(ResidentEntity resident, TreeSpecies species) {
        if (species.saplingItem() == null) {
            return false;
        }
        ResidentInventory inventory = resident.inventory();
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.is(species.saplingItem())) {
                return true;
            }
        }
        return false;
    }
}
