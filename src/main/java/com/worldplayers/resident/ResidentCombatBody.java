package com.worldplayers.resident;

import com.worldplayers.resident.ai.ResidentCombat;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * 居民的战斗辅助逻辑（从 {@code ResidentEntity} 原样拆出）：举盾、攻击充能、弩的装填、
 * 环境伤害逃生、卡方块自救、击杀心情、图腾。
 *
 * <p>真正的 {@code hurt} / 格挡 / 死亡 override 仍留在实体类里（它们要调父类实现、碰受保护字段），
 * 这里只放不依赖 `super` 的部分。</p>
 */
final class ResidentCombatBody {
    /** 0.3.4alpha15：挥出攻击后盾牌保持降下的 tick 数（约一次挥击动画，6 tick）。 */
    private static final int SHIELD_LOWER_TICKS = 6;

    private final ResidentEntity entity;

    ResidentCombatBody(ResidentEntity entity) {
        this.entity = entity;
    }

    /**
     * 战斗举盾：副手有盾、手上没拿着弓弩、有战斗目标时把盾举起来。
     *
     * <p>举盾走原版 `startUsingItem(OFF_HAND)`，于是原版的格挡减伤、耐久消耗、附魔、被斧破盾全都自动生效；
     * 破盾后实体上的计时让居民歇 5 秒（和玩家一样）。</p>
     */
    void tickShield() {
        if (this.entity.shieldDisabledTicks > 0) {
            this.entity.shieldDisabledTicks--;
        }
        if (this.entity.shieldLoweredTicks > 0) {
            this.entity.shieldLoweredTicks--;
        }
        boolean shieldInOffhand = this.entity.getOffhandItem().getItem()
            instanceof net.minecraft.world.item.ShieldItem;
        boolean rangedInHand = this.entity.getMainHandItem().getItem()
            instanceof net.minecraft.world.item.ProjectileWeaponItem;
        // 进食中不许举盾/格挡（副手被食物占着；吃完立刻恢复）
        boolean want = shieldInOffhand && !rangedInHand && this.entity.getTarget() != null
            && this.entity.shieldDisabledTicks <= 0 && this.entity.shieldLoweredTicks <= 0
            && this.entity.isAlive()
            && !this.entity.isDeadOrDying() && !this.entity.isEatingFood();
        if (want) {
            if (!this.entity.isUsingItem()) {
                this.entity.startUsingItem(InteractionHand.OFF_HAND);
            }
        } else if (this.entity.isUsingItem()
                && this.entity.getUseItem().getItem() instanceof net.minecraft.world.item.ShieldItem) {
            this.entity.stopUsingItem();
        }
    }

    /**
     * 0.3.4alpha15：居民挥出攻击的瞬间把盾降下（约一次挥击时间），不再一边砍人一边保持绝对防御。
     * 只放下正在用的盾，不会误停进食 / 弩等其他使用中的物品。
     */
    void lowerShieldForAttack() {
        if (this.entity.isUsingItem()
                && this.entity.getUseItem().getItem() instanceof net.minecraft.world.item.ShieldItem) {
            this.entity.stopUsingItem();
        }
        this.entity.shieldLoweredTicks = SHIELD_LOWER_TICKS;
    }

    /** 0.3.4alpha15：盾牌只挡面前 180°（攻击者在正面 ±90° 内 → 方向点积 &lt; 0）。 */
    static boolean blocksFromFront(double dot) {
        return dot < 0.0D;
    }

    /** 距离下一次"满力挥击"还需要几 tick（武器攻速越高越短）。 */
    double attackStrengthDelay() {
        double speed = this.entity.getAttributeValue(Attributes.ATTACK_SPEED);
        return 20.0D / Math.max(0.1D, speed);
    }

    /** 是不是已经"充能满"可以挥了（玩家那种白条回满的感觉）。 */
    boolean hasFullAttackStrength() {
        return this.entity.attackStrengthTicker >= Math.ceil(this.attackStrengthDelay()) - 1.0D;
    }

    /** 打到人（或挥空）之后清零，重新开始充能。 */
    void resetAttackStrengthTicker() {
        this.entity.attackStrengthTicker = 0;
    }

    /** 每 tick 推进攻击充能（aiStep 里调用）。 */
    void tickAttackStrength() {
        if (this.entity.attackStrengthTicker < 1000) {
            this.entity.attackStrengthTicker++;
        }
    }

    /**
     * 弩的装填。
     *
     * <p>正在上弦且计时到了 → 收尾（挂箭 + 完成音）；**不管有没有敌人都先把弦上完**。</p>
     * <p>没有仇恨时：只要背包里有弩和可用弹药（先箭后烟花）就永远优先上弦。</p>
     *
     * <p>0.3.3alpha3（24 号 A3 排查 1/2）两处加固：</p>
     * <ul>
     *   <li>「正在上弦」必须确认**手上正在用的就是这把弩**（{@code getUseItem() == main}）——
     *       副手举盾 / 主手吃别的东西时 {@code isUsingItem()} 也是 true；</li>
     *   <li>充能计时卡住 / 附魔改了时长时强制收尾（{@code 3×时长 + 40}），绝不把 {@code isUsingItem} 一直挂着。</li>
     * </ul>
     */
    void tickReload() {
        ItemStack main = this.entity.getItemBySlot(EquipmentSlot.MAINHAND);
        boolean reloading = this.entity.isUsingItem()
            && this.entity.getUseItem() == main
            && main.getItem() instanceof net.minecraft.world.item.CrossbowItem
            && !net.minecraft.world.item.CrossbowItem.isCharged(main);
        if (reloading) {
            int charge = net.minecraft.world.item.CrossbowItem.getChargeDuration(main, this.entity);
            if (this.entity.getTicksUsingItem() >= charge) {
                this.entity.stopUsingItem();
                ResidentCombat.finishCrossbowLoad(this.entity, main);
            } else if (this.entity.getTicksUsingItem() > charge * 3 + 40) {
                // 防卡死：计时明显超过充能时长 → 强制收尾（下个 10 tick 的检查会重新起弦）
                this.entity.stopUsingItem();
            }
            return;
        }
        // 空闲（没有仇恨、手里也没在干别的）才主动上弦
        if (this.entity.getTarget() != null || this.entity.isUsingItem()
                || this.entity.tickCount % 10 != 0) {
            return;
        }
        // 已经上好弦的弩 = 普通物品：不换、不重复上弦、不播音效
        if (main.getItem() instanceof net.minecraft.world.item.CrossbowItem
                && net.minecraft.world.item.CrossbowItem.isCharged(main)) {
            return;
        }
        if (main.getItem() instanceof net.minecraft.world.item.CrossbowItem
                && !net.minecraft.world.item.CrossbowItem.isCharged(main)) {
            if (ResidentCombat.hasAmmo(this.entity.inventory(),
                    (net.minecraft.world.item.ProjectileWeaponItem) main.getItem(),
                    ResidentInventory.MAIN_HAND)) {
                this.entity.startUsingItem(InteractionHand.MAIN_HAND);
            }
            return;
        }
        int crossbowSlot = ResidentCombat.findCrossbowSlot(this.entity.inventory());
        if (crossbowSlot >= 0) {
            ResidentCombat.equipSlot(this.entity, crossbowSlot);
            this.entity.startUsingItem(InteractionHand.MAIN_HAND);
        }
    }

    /** 在 2~6 格内找一个能站人、且脚下/脚下方块都不危险的位置，走（或立刻传）过去。 */
    void fleeToSafety(ServerLevel level) {
        net.minecraft.core.BlockPos origin = this.entity.blockPosition();
        for (int radius = 2; radius <= 6; radius++) {
            for (net.minecraft.core.BlockPos pos : net.minecraft.core.BlockPos.betweenClosed(
                    origin.offset(-radius, -1, -radius), origin.offset(radius, 1, radius))) {
                if (!ResidentEntity.isSafeStand(level, pos)) {
                    continue;
                }
                if (this.entity.getNavigation().moveTo(
                        pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 1.0D)) {
                    return;
                }
            }
        }
    }

    /**
     * 窒息（`DamageTypes.IN_WALL`）兜底：找安全落脚点**直接传送**过去。
     *
     * <p>窒息是环境伤害，本来就会进 {@link #fleeToSafety}；但实体卡在方块里时
     * {@code navigation.moveTo} 往往找不到路（起点不可通行），于是站在墙里一直掉血。</p>
     */
    void escapeSuffocation(ServerLevel level) {
        unstickFromBlocks(level);
    }

    /**
     * 工作时自救：身体所在的两格被方块占住、或者已经 {@code IN_WALL} → 在 1~8 格内找安全落脚点直接挪过去，
     * 返回 true（调用方应当作废这一 tick 的目标重来）。
     *
     * <p>只检查**身体空间**，不会因为站在地毯/雪片这类没有碰撞的方块上而误触发；
     * 这是「树场停工」和以后任何卡方块问题的统一兜底。</p>
     */
    boolean unstickFromBlocks(ServerLevel level) {
        net.minecraft.core.BlockPos origin = this.entity.blockPosition();
        // 只认「真的卡在方块里」（碰撞箱相交）。站进作物 / 地毯 / 雪片不该被传送走。
        if (!this.entity.isInWall()) {
            return false;
        }
        // 0.3.4alpha12：基地存取期间不允许任何传送（卡方块自救也不例外）
        if (this.entity.isInBaseAccess()) {
            return false;
        }
        // 按**距离由近到远**找落脚点，别按包围盒遍历顺序随便挑一个。
        net.minecraft.core.BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        int radius = 4;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    if (dx == 0 && dz == 0 && dy == 0) {
                        continue;
                    }
                    net.minecraft.core.BlockPos pos = origin.offset(dx, dy, dz);
                    if (!ResidentEntity.isSafeStand(level, pos)) {
                        continue;
                    }
                    // 不往禁行区里塞（居民会自己走出来，但没必要主动送进去）
                    if (WorkZoneData.get(level).isForbidden(pos)) {
                        continue;
                    }
                    // 同层最优先，其次水平近，最后才考虑上下层
                    double score = dx * dx + dz * dz + dy * dy * 6.0D;
                    if (score < bestScore) {
                        bestScore = score;
                        best = pos;
                    }
                }
            }
        }
        if (best == null) {
            return false;
        }
        this.entity.teleportTo(best.getX() + 0.5D, best.getY(), best.getZ() + 0.5D);
        this.entity.getNavigation().stop();
        return true;
    }

    /**
     * 战斗低血量逃跑：朝「远离所有威胁质心」的方向，找 8~12 格外的安全落点跑。
     * 先**脱离包围圈**再谈吃饭，不是站在敌人面前边抖边啃面包。
     */
    void fleeFromCombat(java.util.List<? extends net.minecraft.world.entity.LivingEntity> threats) {
        if (!(this.entity.level() instanceof ServerLevel level)) {
            return;
        }
        double centerX = this.entity.getX();
        double centerZ = this.entity.getZ();
        if (threats != null && !threats.isEmpty()) {
            centerX = 0.0D;
            centerZ = 0.0D;
            for (net.minecraft.world.entity.LivingEntity threat : threats) {
                centerX += threat.getX();
                centerZ += threat.getZ();
            }
            centerX /= threats.size();
            centerZ /= threats.size();
        }
        double dx = this.entity.getX() - centerX;
        double dz = this.entity.getZ() - centerZ;
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4D) {
            dx = 0.0D;
            dz = 1.0D;
        } else {
            dx /= length;
            dz /= length;
        }
        for (double radius = 24.0D; radius >= 8.0D; radius -= 4.0D) {
            net.minecraft.core.BlockPos base = net.minecraft.core.BlockPos.containing(
                this.entity.getX() + dx * radius, this.entity.getY() + 1.0D,
                this.entity.getZ() + dz * radius);
            for (int dy = -3; dy <= 2; dy++) {
                net.minecraft.core.BlockPos pos = base.offset(0, dy, 0);
                if (ResidentEntity.isSafeStand(level, pos)) {
                    this.entity.getNavigation().moveTo(
                        pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 1.15D);
                    return;
                }
            }
        }
        // 找不到安全点：直接朝反方向冲（和躲 TNT 一样，跑够远再说）
        this.entity.getNavigation().moveTo(
            this.entity.getX() + dx * 20.0D, this.entity.getY(),
            this.entity.getZ() + dz * 20.0D, 1.15D);
    }

    /** 居民像玩家一样发一条聊天：<名字> 受击台词（1 秒最多一句）。 */
    void broadcastHitTest(ServerLevel level, DamageSource source) {
        if (!(source.getEntity() instanceof Player)) {
            return;
        }
        if (this.entity.tickCount - this.entity.lastHitChatTick < 20) {
            return;
        }
        this.entity.lastHitChatTick = this.entity.tickCount;
        // 统一走 ResidentChat：自动加名字 + 聊天头像标记，文本从对白池里随机挑
        ResidentChat.say(level, this.entity, ResidentChatPool.pick(
            ResidentChatPool.Kind.HIT, this.entity.getRandom()));
    }

    /**
     * 被玩家打中：心情 -5%，头上冒村民那种生气粒子。
     *
     * <p>两个效果共用一个 1 秒冷却，所以连打也不会瞬间把心情打空，但持续挨打会明显掉心情。</p>
     */
    void hurtMood(ServerLevel level) {
        if (this.entity.tickCount - this.entity.lastMoodHurtTick < 20) {
            return;
        }
        this.entity.lastMoodHurtTick = this.entity.tickCount;
        this.entity.setMood(this.entity.mood() - 5.0F);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.ANGRY_VILLAGER,
            this.entity.getX(), this.entity.getY() + this.entity.getBbHeight() + 0.35D,
            this.entity.getZ(), 1, 0.25D, 0.1D, 0.25D, 0.0D);
    }

    /** 从物品栏（含装备槽）里拿走一个不死图腾；没有就返回空。 */
    ItemStack takeTotem() {
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            ItemStack stack = this.entity.inventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(Items.TOTEM_OF_UNDYING)) {
                ItemStack one = stack.copyWithCount(1);
                this.entity.inventory().removeItem(slot, 1);
                return one;
            }
        }
        return ItemStack.EMPTY;
    }

    /**
     * 死亡不掉落开着、且这个居民有床 → 物品不掉、跟随复活留在背包里。
     * 流浪居民不受这条影响：必定掉落全部物品。
     */
    boolean keepsInventoryOnDeath() {
        return this.entity.bedPos() != null && this.entity.level() instanceof ServerLevel level
            && level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY);
    }
}
