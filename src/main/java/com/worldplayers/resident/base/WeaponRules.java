package com.worldplayers.resident.base;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * 武器强弱比较（基地装备升级用，0.3.4alpha12）。
 *
 * <p>从 {@code BaseItemRules} 拆出，避免那个规则类继续膨胀；口径：</p>
 * <ul>
 *   <li>攻击伤害（含附魔属性修饰）优先；</li>
 *   <li>打平看附魔总等级（弓 / 弩这类没有攻击伤害属性的武器靠它区分）；</li>
 *   <li>再打平看剩余耐久。</li>
 * </ul>
 */
public final class WeaponRules {
    /** 物品在主手时的攻击伤害（含附魔词条）；和 {@code ResidentCombat#attackDamage} 同一口径。 */
    public static double attackDamage(ItemStack stack) {
        double damage = 0.0D;
        for (var entry : stack.getAttributeModifiers().modifiers()) {
            if (entry.attribute().value() == Attributes.ATTACK_DAMAGE.value()) {
                damage += entry.modifier().amount();
            }
        }
        return damage;
    }

    /** 附魔总等级（弓弩这类没有攻击伤害属性的武器靠它区分）。 */
    public static int enchantmentLevels(ItemStack stack) {
        int total = 0;
        for (var entry : stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).entrySet()) {
            total += entry.getIntValue();
        }
        return total;
    }

    /** a 是否比 b 更值得当武器（同种类之间比较：剑比剑、弓比弓、弩比弩）。 */
    public static boolean betterWeapon(ItemStack a, ItemStack b) {
        double da = attackDamage(a);
        double db = attackDamage(b);
        if (da != db) {
            return da > db;
        }
        int ea = enchantmentLevels(a);
        int eb = enchantmentLevels(b);
        if (ea != eb) {
            return ea > eb;
        }
        return BaseItemRules.remainingDurability(a) > BaseItemRules.remainingDurability(b);
    }

    private WeaponRules() {
    }
}
