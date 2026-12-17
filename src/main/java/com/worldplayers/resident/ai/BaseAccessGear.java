package com.worldplayers.resident.ai;

import com.worldplayers.domain.service.BaseService;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.base.BaseItemRules;
import com.worldplayers.resident.base.WeaponRules;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * 基地存取里的「装备升级」助手（0.3.4alpha12）：从容器里找比身上更好的盔甲 / 剑 / 同类别远程武器，
 * 并把换下来的旧装备直接放回刚开着的容器。
 *
 * <p>从 {@code BaseAccessTake} 拆出（维护规则：普通类硬上限 500 行）。</p>
 */
final class BaseAccessGear {
    private final ResidentBaseAccessGoal goal;
    private final BaseAccessOps ops;

    BaseAccessGear(ResidentBaseAccessGoal goal, BaseAccessOps ops) {
        this.goal = goal;
        this.ops = ops;
    }

    /**
     * 装备升级换下来的旧装备：现在一定在背包（主手 / 快捷栏 / 主背包）里，
     * 直接放回刚开着的那个容器；放不下的留在背包，下次存取再存。
     */
    void storeOldGear(ServerLevel level, ItemStack old) {
        if (old.isEmpty()) {
            return;
        }
        ResidentInventory inventory = this.goal.resident.inventory();
        int slot = -1;
        for (int i = 0; i < ResidentInventory.BACKPACK_START + 27; i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, old)) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            return;
        }
        ItemStack stack = inventory.getItem(slot);
        ItemStack rest = this.ops.putIntoOpenContainer(level, stack.copy());
        int moved = stack.getCount() - rest.getCount();
        if (moved <= 0) {
            return;
        }
        stack.shrink(moved);
        if (stack.isEmpty()) {
            inventory.setItem(slot, ItemStack.EMPTY);
        } else {
            inventory.setChanged();
        }
    }

    /** 容器里这个槽位最好的盔甲（按 {@link ResidentInventory#gearScore}；没有 → null）。 */
    @Nullable
    ItemStack findBestArmor(ServerLevel level, EquipmentSlot slot) {
        ItemStack best = null;
        double bestScore = -1.0D;
        for (BlockPos pos : this.goal.containers) {
            if (this.goal.blocked.contains(pos)) {
                continue;
            }
            Container container = BaseService.containerAt(level, pos);
            if (container == null) {
                continue;
            }
            for (int i = 0; i < container.getContainerSize(); i++) {
                ItemStack stack = container.getItem(i);
                if (stack.isEmpty() || !BaseItemRules.isTakeAllowed(level, stack)) {
                    continue;
                }
                if (BaseItemRules.armorSlot(stack) != slot) {
                    continue;
                }
                double score = ResidentInventory.gearScore(stack);
                if (score > 0.0D && score > bestScore) {
                    bestScore = score;
                    best = stack.copy();
                }
            }
        }
        return best;
    }

    /** 仓库里比身上 {@code current} 更好的剑（没有 → null）。 */
    @Nullable
    ItemStack findBestSword(ServerLevel level, ItemStack current) {
        ItemStack best = null;
        for (BlockPos pos : this.goal.containers) {
            if (this.goal.blocked.contains(pos)) {
                continue;
            }
            Container container = BaseService.containerAt(level, pos);
            if (container == null) {
                continue;
            }
            for (int i = 0; i < container.getContainerSize(); i++) {
                ItemStack stack = container.getItem(i);
                if (stack.isEmpty() || !BaseItemRules.isTakeAllowed(level, stack)) {
                    continue;
                }
                if (BaseItemRules.toolCategory(stack) != BaseItemRules.ToolCategory.SWORD
                        || !WeaponRules.betterWeapon(stack, current)) {
                    continue;
                }
                if (best == null || WeaponRules.betterWeapon(stack, best)) {
                    best = stack.copy();
                }
            }
        }
        return best;
    }

    /** 仓库里比 {@code current} 更好的、同类别远程武器（没有 → null）。 */
    @Nullable
    ItemStack findBestRanged(ServerLevel level, BaseItemRules.ToolCategory kind, ItemStack current) {
        ItemStack best = null;
        for (BlockPos pos : this.goal.containers) {
            if (this.goal.blocked.contains(pos)) {
                continue;
            }
            Container container = BaseService.containerAt(level, pos);
            if (container == null) {
                continue;
            }
            for (int i = 0; i < container.getContainerSize(); i++) {
                ItemStack stack = container.getItem(i);
                if (stack.isEmpty() || !BaseItemRules.isTakeAllowed(level, stack)) {
                    continue;
                }
                if (BaseItemRules.toolCategory(stack) != kind || !WeaponRules.betterWeapon(stack, current)) {
                    continue;
                }
                if (best == null || WeaponRules.betterWeapon(stack, best)) {
                    best = stack.copy();
                }
            }
        }
        return best;
    }
}
