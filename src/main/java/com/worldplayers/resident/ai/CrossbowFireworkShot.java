package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;

/**
 * 弩装**烟花火箭**时的直线瞄准射击（0.3.3alpha3，主人 2026-12-13 要求）。
 *
 * <p>原版 {@code CrossbowItem#performShooting} 对每一发都按「目标 1/3 高 + 水平距离 × 0.2」补下坠，
 * 那是给**箭**算的。烟花火箭不受重力，照箭的口径补下坠反而会从目标上方飞过去 ——
 * 所以主人要求：射烟花时换一种瞄准方式，**直线瞄**。</p>
 *
 * <p>这里完全自己发（不走 performShooting），其余参数照原版对齐：</p>
 * <ul>
 *   <li>起点：眼睛高度 − 0.15（和 {@code CrossbowItem#createProjectile} 一样）；</li>
 *   <li>初速：烟花的 1.6F（不是箭的 3.15F）；</li>
 *   <li>方向：起点 → 瞄准点（身体 1/3 高）的直线，**不补任何下坠**；</li>
 *   <li>多重射击：按原版 {@code processProjectileSpread} 的散布角把 N 发分开（和箭的多重射击同一套算法）；</li>
 *   <li>耐久：每发扣 3 点（原版 {@code getDurabilityUse} 对烟花就是 3）。</li>
 * </ul>
 */
public final class CrossbowFireworkShot {
    /** 原版烟花从弩射出的初速。 */
    private static final float POWER = 1.6F;
    /** 直线瞄的散布（比原版弩的 1.0 小得多：既然要"瞄直线"，就别让火箭乱飘）。 */
    private static final float INACCURACY = 0.1F;
    /** 原版烟花每发的耐久消耗。 */
    private static final int DURABILITY_USE = 3;

    private CrossbowFireworkShot() {
    }

    /**
     * 如果弩里装的确实是烟花火箭，就把它们全部按直线瞄射出去。
     *
     * @return true = 已经由本类发射完（调用方**不要**再走 {@code performShooting}）；
     *         false = 不是烟花 / 没装 / 没目标 → 交回原版箭的路径
     */
    public static boolean fire(ResidentEntity resident, ItemStack weapon, @Nullable LivingEntity target) {
        if (target == null || !(resident.level() instanceof ServerLevel level)) {
            return false;
        }
        ChargedProjectiles charged = weapon.get(DataComponents.CHARGED_PROJECTILES);
        if (charged == null || charged.isEmpty()) {
            return false;
        }
        List<ItemStack> loaded = charged.getItems();
        boolean anyFirework = false;
        for (ItemStack ammo : loaded) {
            if (!ammo.isEmpty() && ammo.is(Items.FIREWORK_ROCKET)) {
                anyFirework = true;
                break;
            }
        }
        if (!anyFirework) {
            return false;
        }
        // 取走弹药（原版 performShooting 也是先把 CHARGED_PROJECTILES 清空再发）
        weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);

        Vec3 aim = ResidentCombat.aimPoint(target);
        double startY = resident.getEyeY() - 0.15D;
        double dx = aim.x - resident.getX();
        double dy = aim.y - startY;      // 直线：不补下坠，也不乘任何系数
        double dz = aim.z - resident.getZ();

        // 多重射击的散布角：和原版 ProjectileWeaponItem#shoot 完全同一套算法
        float spread = EnchantmentHelper.processProjectileSpread(level, weapon, resident, 0.0F);
        float step = loaded.size() == 1 ? 0.0F : 2.0F * spread / (float) (loaded.size() - 1);
        float start = (float) ((loaded.size() - 1) % 2) * step / 2.0F;
        float sign = 1.0F;
        for (int i = 0; i < loaded.size(); i++) {
            ItemStack ammo = loaded.get(i);
            if (ammo.isEmpty()) {
                continue;
            }
            float angle = start + sign * (float) ((i + 1) / 2) * step;
            sign = -sign;
            // 绕竖直轴旋转（原版 getProjectileShotVector 就是把方向绕 up 轴转散布角）
            double radians = Math.toRadians(angle);
            double cos = Math.cos(radians);
            double sin = Math.sin(radians);
            double dirX = dx * cos - dz * sin;
            double dirZ = dx * sin + dz * cos;

            FireworkRocketEntity rocket = new FireworkRocketEntity(level, ammo, resident,
                resident.getX(), startY, resident.getZ(), true);
            rocket.shoot(dirX, dy, dirZ, POWER, INACCURACY);
            level.addFreshEntity(rocket);
            weapon.hurtAndBreak(DURABILITY_USE, resident, EquipmentSlot.MAINHAND);
            if (weapon.isEmpty()) {
                break;
            }
        }

        level.playSound(null, resident.getX(), resident.getY(), resident.getZ(),
            SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 1.0F, 1.0F);
        return true;
    }
}
