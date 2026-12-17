package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.AABB;

/**
 * 居民战斗的公共逻辑：找目标、判中立、挑武器、剑类横扫、视线判断。
 *
 * <p>伤害/附魔/额外触及距离全部走原版属性 —— 把武器放进主手后，
 * {@code getAttributeValue(ATTACK_DAMAGE)} 自动包含基础伤害与锋利等附魔。</p>
 */
public final class ResidentCombat {
    /** 原版玩家的横扫伤害系数（{@code Attributes.SWEEP_DAMAGE_RATIO} 默认 0.5）。 */
    private static final float SWEEP_RATIO = 0.5F;

    /** 主动巡逻半径：进入这个范围**且看得见**的敌对怪物一律优先击杀。 */
    private static final double AGGRESSIVE_RANGE = 8.0D;
    /** 帮忙半径：32 格内的居民会来支援"正在挨打的居民/玩家"。 */
    private static final double ASSIST_RANGE = 32.0D;


    /**
     * 中立生物白名单（数据包可扩）：默认装的是原版"被惹才动手"的那些。
     * 模组中立生物除了自己实现 {@link NeutralMob}，也可以往这个 tag 里加 id。
     */
    public static final TagKey<EntityType<?>> NEUTRAL_TAG =
        TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("worldplayers", "neutral"));
    /** 绝对不打名单（数据包可扩）：铁傀儡以及以后任何"居民永远不许还手"的生物。 */
    public static final TagKey<EntityType<?>> PROTECTED_TAG =
        TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("worldplayers", "protected"));

    /**
     * 中立 / 被动生物：居民**不主动**打它们，除非它们已经仇恨居民、仇恨附近玩家，或被玩家攻击。
     *
     * <p>原版末影人、僵尸猪灵、狼、蜜蜂、北极熊、羊驼这些都实现了 {@link NeutralMob}；
     * 另外再用 {@link #NEUTRAL_TAG} 留一个给模组和数据包的入口。</p>
     */
    public static boolean isNeutral(Entity entity) {
        if (entity instanceof NeutralMob) {
            return true;
        }
        // Modular Golems 的傀儡（v0.2.1）：按 mod id 兜底，以后新增的傀儡同样算中立
        if (com.worldplayers.compat.modulargolems.ModularGolemsCompat.isLoaded()
                && com.worldplayers.compat.modulargolems.ModularGolemsCompat.isGolem(entity)) {
            return true;
        }
        EntityType<?> type = entity.getType();
        return type.is(NEUTRAL_TAG)
            // 兜底：tag 被数据包覆盖掉时也不至于去打末影人/僵尸猪灵
            || type == EntityType.ENDERMAN
            || type == EntityType.ZOMBIFIED_PIGLIN
            || type == EntityType.WOLF
            || type == EntityType.BEE
            || type == EntityType.POLAR_BEAR
            || type == EntityType.LLAMA
            || type == EntityType.TRADER_LLAMA;
    }

    /**
     * 牧场里的**工作动物**（2026-11-23 主人报「屠宰时附近居民冲过来增援、动物全被杀光」）：
     * 居民不把它当战斗目标、不去援助、剑的横扫也不波及它。
     *
     * <p>屠宰用的是 {@code Animal#hurt(mobAttack)}，会把动物的 {@code lastHurtByMob} 记成员工，
     * 以前的援助判定会把这当成「它在打居民」→ 32 格内所有居民冲过来用剑砍 + 横扫，整群动物瞬间团灭。</p>
     *
     * <p>2026-11-23 第 9 轮（主人报「牧场居民依旧随机挑动物攻击、自动拿菜刀」）：</p>
     * <ul>
     *   <li>以前用 {@code findRanchAt(animal.blockPosition())} —— 只认**脚所在那一格**。
     *       牧场区域常常只框地面一层，动物站在地面方块上时脚在 {@code max.y + 1}，判定直接落空，
     *       于是居民把牧场里的动物当普通动物（玩家 / 员工一碰它们，全殖民地就冲过来帮忙砍）。</li>
     *   <li>现在与 {@code WorkZone#containsBody} 同一口径：脚所在格、脚下一格、脚上一格任一在牧场里就算。</li>
     *   <li>而且**不再要求动物类型与牧场设定一致**：牧场里养着的任何动物都不是居民的打架对象
     *       （类型不匹配的动物只是员工不会去剪 / 喂 / 宰，不该被居民当怪打）。</li>
     * </ul>
     */
    public static boolean isRanchWorkAnimal(LivingEntity entity) {
        if (!(entity instanceof net.minecraft.world.entity.animal.Animal)) {
            return false;
        }
        if (!(entity.level() instanceof ServerLevel level)) {
            return false;
        }
        net.minecraft.core.BlockPos feet = entity.blockPosition();
        com.worldplayers.resident.WorkZoneData data = com.worldplayers.resident.WorkZoneData.get(level);
        return isRanchAt(data, feet)
            || isRanchAt(data, feet.below())
            || isRanchAt(data, feet.above());
    }

    private static boolean isRanchAt(com.worldplayers.resident.WorkZoneData data,
                                     net.minecraft.core.BlockPos pos) {
        com.worldplayers.resident.WorkZone zone = data.findRanchAt(pos);
        return zone != null && zone.isRanch();
    }

    /**
     * 绝对不打：铁傀儡不论野生还是玩家造的，居民都绝不还手；铁傀儡也不会把居民当目标
     * （{@code ResidentHate} 里同一个判定）。
     *
     * <p>F8（2026-12-12）：玩家友方单位也进这份名单 —— 驯服的狗 / 猫 / 马、村民、家畜、
     * 其他 mod 的玩家友方（{@link com.worldplayers.compat.allies.PlayerAllies}）。
     * 居民不主动打、被打不还手，别的居民也不会来「帮忙」。</p>
     */
    public static boolean isProtected(Entity entity) {
        return entity instanceof IronGolem
            || entity instanceof ResidentEntity
            // F8：玩家友方单位（含车万女仆 / 数据包 tag / 家畜 / 村民）
            || com.worldplayers.compat.allies.PlayerAllies.isFriendly(entity)
            // Modular Golems（v0.2.1）：所有傀儡 —— 含未来新增的 —— 居民都绝不还手/绝不横扫
            || (com.worldplayers.compat.modulargolems.ModularGolemsCompat.isLoaded()
                && com.worldplayers.compat.modulargolems.ModularGolemsCompat.isGolem(entity))
            || entity.getType().is(PROTECTED_TAG);
    }

    /**
     * 找该打的目标。**不再透视**（v0.1.20）：眼睛看不到的怪，除非它先动手，否则不仇恨。
     *
     * <ul>
     *   <li>8 格内的敌对怪物（{@link Enemy}）——**必须在直接视野内**才主动击杀；</li>
     *   <li>正在攻击任何居民（含自己）的生物 —— 32 格内的居民都会过来帮忙；</li>
     *   <li>正在攻击附近玩家 / 被附近玩家打过的生物 —— 32 格内的居民都会过来帮忙；</li>
     *   <li>中立生物只在"被惹了"之后才算目标；</li>
     *   <li>居民之间永远互不仇恨；铁傀儡永远不打。</li>
     * </ul>
     *
     * <p>也就是说：未攻击任何居民 + 未攻击玩家 + 未被玩家攻击 + 看不见 → 不仇恨。</p>
     */
    public static LivingEntity findTarget(ResidentEntity resident) {
        Player owner = resident.nearestPlayer(ASSIST_RANGE);
        AABB box = resident.getBoundingBox().inflate(ASSIST_RANGE);
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Mob mob : resident.level().getEntitiesOfClass(Mob.class, box, m -> m != resident && m.isAlive())) {
            // isNeverTarget：点燃的苦力怕（必炸）谁都不选；闪电苦力怕只给弓弩手选
            if (isProtected(mob) || ResidentDanger.isNeverTarget(resident, mob) || !resident.canAttack(mob)) {
                continue;
            }
            // 2026-11-23：牧场里的工作动物永远不是战斗目标（屠宰/剪毛不是「被袭击」）
            if (isRanchWorkAnimal(mob)) {
                continue;
            }
            double distance = resident.distanceToSqr(mob);
            boolean attackingResident = mob.getTarget() == resident
                || mob.getTarget() instanceof ResidentEntity
                // 2026-11-23：只有**敌对生物**「最近打过居民」才算增援理由。
                // 被动动物被居民打过（屠宰 / 剪毛 / 喂食都可能）不再触发全殖民地冲过来增援。
                || (mob instanceof Enemy && mob.getLastHurtByMob() instanceof ResidentEntity);
            boolean attackingOwner = owner != null
                && (mob.getTarget() == owner || mob.getLastHurtByMob() == owner);
            boolean playerAttackedIt = owner != null && mob.getLastHurtByMob() == owner;
            boolean helping = attackingResident || attackingOwner || playerAttackedIt;

            boolean wanted;
            if (mob instanceof Enemy) {
                // 主动清怪：8 格内**且看得见**；帮忙则不限视线
                wanted = helping || (distance <= AGGRESSIVE_RANGE * AGGRESSIVE_RANGE
                    && hasLineOfSight(resident, mob));
            } else {
                wanted = helping;
            }
            if (!wanted) {
                continue;
            }
            // **谁最近先打谁**（主人要求：以离自己最近的怪物判断，别死咬尸群最后方那只）
            if (distance < bestScore) {
                bestScore = distance;
                best = mob;
            }
        }
        return best;
    }

    /**
     * 半径内的威胁清单，按距离由近到远。
     *
     * <p>"威胁"= 敌对怪物（{@link Enemy}）、已经仇恨居民/附近玩家的、被玩家打过的中立生物。
     * 用来判断"被几个怪同时围住了"，好让居民先脱离包围圈。</p>
     */
    public static java.util.List<Mob> threatsWithin(ResidentEntity resident, double radius) {
        Player owner = resident.nearestPlayer(64.0D);
        AABB box = resident.getBoundingBox().inflate(radius);
        java.util.List<Mob> found = new java.util.ArrayList<>();
        for (Mob mob : resident.level().getEntitiesOfClass(Mob.class, box, m -> m != resident && m.isAlive())) {
            if (isProtected(mob) || ResidentDanger.isNeverTarget(resident, mob) || !resident.canAttack(mob)) {
                continue;
            }
            // 2026-11-23：牧场工作动物不算「威胁」（屠宰时别的居民不会以为被围）
            if (isRanchWorkAnimal(mob)) {
                continue;
            }
            boolean hostile = mob instanceof Enemy
                || mob.getTarget() == resident
                || mob.getTarget() instanceof ResidentEntity
                // 只有敌对生物「最近打过居民 / 玩家」才算威胁：被动动物被居民打过不算
                || (mob instanceof Enemy && mob.getLastHurtByMob() == resident)
                || (owner != null && (mob.getTarget() == owner
                    || (mob instanceof Enemy && mob.getLastHurtByMob() == owner)));
            if (hostile) {
                found.add(mob);
            }
        }
        found.sort(java.util.Comparator.comparingDouble(resident::distanceToSqr));
        return found;
    }

    /** 居民脚下 3 格内有没有"会打人的东西"（上弩弦前先看这个）。 */
    public static boolean threatWithin(ResidentEntity resident, double radius) {
        AABB box = resident.getBoundingBox().inflate(radius);
        for (Mob mob : resident.level().getEntitiesOfClass(Mob.class, box, m -> m != resident && m.isAlive())) {
            if (isProtected(mob)) {
                continue;
            }
            if (mob instanceof Enemy || mob.getTarget() == resident) {
                return true;
            }
        }
        return false;
    }

    /** 视线：隔着墙不许打（带原版可见性缓存，够用且便宜）。 */
    public static boolean hasLineOfSight(ResidentEntity resident, LivingEntity target) {
        return resident.getSensing().hasLineOfSight(target);
    }

    // ------------------------------------------------------------------
    // 远程：找"射得到目标"的位置
    // ------------------------------------------------------------------

    /**
     * 射箭 / 弩（箭）时要瞄的点：**目标身体 1/3 高**（0.3.3alpha3，24 号 E）。
     *
     * <p>以前瞄的是身体中段（{@code bbHeight * 0.5}），和「视线判定」用的点也不一致；
     * 主人定稿改成 1/3 高，并且弹道与视线判定共用同一个点，远距离才不容易从怪头上飞过去。</p>
     */
    public static net.minecraft.world.phys.Vec3 aimPoint(LivingEntity target) {
        return new net.minecraft.world.phys.Vec3(
            target.getX(), target.getY(target.getBbHeight() / 3.0D), target.getZ());
    }

    /**
     * 解弹道（0.3.4alpha18）：给定箭的出生点、瞄点和初速，求发射方向，让箭在飞过水平距离时
     * 正好经过瞄点（而不是像旧版那样固定加「水平距离 × 0.2」的提前量）。
     *
     * <p>旧版照骷髅的 1.6 速度 + `水平 × 0.2` 提前量：1.6 的箭飞 10 格只掉 ~0.6 格，多抬的 ~1.3 格
     * 会让箭在平地都从目标头顶上方 ~1 格掠过（只有打高个子的躯干才偶尔命中，目标矮一点 / 低一点就全飞过头）。
     * 这里直接用和原版箭一致的离散物理（每 tick 位置 += 速度；速度 ×0.99；y -= 0.05）反解竖直分量，
     * 对水平距离 / 高低差都成立。</p>
     *
     * @return 发射方向向量（不需要归一化，`Projectile#shoot` 会自己归一化再乘速度）
     */
    public static net.minecraft.world.phys.Vec3 ballisticDirection(
            net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 aim, double velocity) {
        double dx = aim.x - from.x;
        double dy = aim.y - from.y;
        double dz = aim.z - from.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 1.0E-4D || velocity <= 0.0D) {
            return new net.minecraft.world.phys.Vec3(dx, dy, dz);
        }
        // 竖直分量越大，到达时高度越高（在可及范围内单调），二分求解
        double low = -horizontal - 1.0D;
        double high = horizontal + 1.0D;
        for (int i = 0; i < 32; i++) {
            double mid = (low + high) * 0.5D;
            if (arrivalHeight(horizontal, mid, velocity) < dy) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return new net.minecraft.world.phys.Vec3(dx, (low + high) * 0.5D, dz);
    }

    /** 从出生点出发、竖直方向分量 {@code vertical}、初速 {@code velocity} 的箭，飞完 {@code horizontal} 时的高度。 */
    private static double arrivalHeight(double horizontal, double vertical, double velocity) {
        double length = Math.sqrt(horizontal * horizontal + vertical * vertical);
        double vx = velocity * horizontal / length;
        double vy = velocity * vertical / length;
        double x = 0.0D;
        double y = 0.0D;
        for (int i = 0; i < 200; i++) {
            if (x + vx >= horizontal) {
                // 在「这一 tick 的位移线段」上插值取高度 —— 原版实体命中就是按这条线段判定的
                return y + vy * (horizontal - x) / vx;
            }
            x += vx;
            y += vy;
            vx *= 0.99D;
            vy = vy * 0.99D - 0.05D;
        }
        return y;
    }

    /** 从 {@code from} 到 {@code to} 之间有没有方块挡着（MISS = 通透）。 */
    public static boolean canSeeFrom(net.minecraft.world.level.Level level, Entity viewer,
                                     net.minecraft.world.phys.Vec3 from,
                                     net.minecraft.world.phys.Vec3 to) {
        return level.clip(new net.minecraft.world.level.ClipContext(from, to,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, viewer))
            .getType() == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    /**
     * 找一个"站得住、又射得到目标"的方块位置（远程居民视线被挡时用）。
     *
     * <p>思路和原版骷髅/掠夺者一样是"有视线才射"，但它们没有主动换位逻辑；
     * 这里补一层低成本的位置搜索：</p>
     * <ol>
     *   <li>先看是什么方块挡住了射线 —— 绕到它左/右各 2~3 格处试试（贴着障碍物绕）；</li>
     *   <li>再以自己为圆心环形采样（4.5 / 7.5 格各 8 个方向），应付厚墙和拐角；</li>
     *   <li>候选点必须：能站人、从那里的眼高能直视目标、到目标的水平距离在 3~14 格。</li>
     * </ol>
     *
     * <p>评分偏好"到目标 7 格左右、离自己近"的点 —— 就是弓/弩最舒服的射击距离。</p>
     *
     * @return 找不到返回 {@code null}（调用方就退回"朝目标走，靠寻路绕墙"）
     */
    public static net.minecraft.core.BlockPos findShootingSpot(ResidentEntity resident, LivingEntity target) {
        net.minecraft.world.level.Level level = resident.level();
        net.minecraft.world.phys.Vec3 eye = resident.getEyePosition();
        net.minecraft.world.phys.Vec3 aim = aimPoint(target);
        if (canSeeFrom(level, resident, eye, aim)) {
            return null;
        }

        net.minecraft.core.BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        // 1) 贴着挡视线的方块绕
        net.minecraft.world.phys.BlockHitResult hit = level.clip(
            new net.minecraft.world.level.ClipContext(eye, aim,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, resident));
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
            net.minecraft.core.BlockPos obstacle = hit.getBlockPos();
            double dx = aim.x - eye.x;
            double dz = aim.z - eye.z;
            double length = Math.sqrt(dx * dx + dz * dz);
            if (length > 1.0E-4D) {
                double perpX = -dz / length;
                double perpZ = dx / length;
                for (int sign = -1; sign <= 1; sign += 2) {
                    for (int step = 2; step <= 3; step++) {
                        net.minecraft.core.BlockPos around = obstacle.offset(
                            (int) Math.round(perpX * step * sign), 0,
                            (int) Math.round(perpZ * step * sign));
                        Double score = scoreShootingSpot(level, resident, target, around);
                        if (score < bestScore) {
                            bestScore = score;
                            best = standableNear(level, around);
                        }
                    }
                }
            }
        }
        if (best != null) {
            return best;
        }

        // 2) 环形兜底
        for (int ring = 0; ring < 2; ring++) {
            double radius = ring == 0 ? 4.5D : 7.5D;
            for (int i = 0; i < 8; i++) {
                double angle = Math.PI * 2.0D * i / 8.0D;
                net.minecraft.core.BlockPos around = net.minecraft.core.BlockPos.containing(
                    resident.getX() + Math.cos(angle) * radius,
                    resident.getY(),
                    resident.getZ() + Math.sin(angle) * radius);
                Double score = scoreShootingSpot(level, resident, target, around);
                if (score < bestScore) {
                    bestScore = score;
                    best = standableNear(level, around);
                }
            }
        }
        return best;
    }

    /** 候选点打分；{@code Double.MAX_VALUE} = 这个点不能用。 */
    private static Double scoreShootingSpot(net.minecraft.world.level.Level level, ResidentEntity resident,
                                            LivingEntity target, net.minecraft.core.BlockPos around) {
        net.minecraft.core.BlockPos stand = standableNear(level, around);
        if (stand == null) {
            return Double.MAX_VALUE;
        }
        net.minecraft.world.phys.Vec3 eye = new net.minecraft.world.phys.Vec3(
            stand.getX() + 0.5D, stand.getY() + resident.getEyeHeight(), stand.getZ() + 0.5D);
        net.minecraft.world.phys.Vec3 aim = aimPoint(target);
        double horizontal = Math.sqrt((aim.x - eye.x) * (aim.x - eye.x) + (aim.z - eye.z) * (aim.z - eye.z));
        if (horizontal < 3.0D || horizontal > 14.0D) {
            return Double.MAX_VALUE;
        }
        if (!canSeeFrom(level, resident, eye, aim)) {
            return Double.MAX_VALUE;
        }
        double away = Math.sqrt(resident.distanceToSqr(eye.x, eye.y, eye.z));
        return Math.abs(horizontal - 7.0D) + away * 0.4D;
    }

    /** 在给定位置上下 2 格内找一个安全可站的格子。 */
    private static net.minecraft.core.BlockPos standableNear(net.minecraft.world.level.Level level,
                                                              net.minecraft.core.BlockPos around) {
        for (int dy = 0; dy >= -2; dy--) {
            net.minecraft.core.BlockPos pos = around.offset(0, dy, 0);
            if (com.worldplayers.resident.ResidentEntity.isSafeStand(level, pos)) {
                return pos;
            }
        }
        for (int dy = 1; dy <= 2; dy++) {
            net.minecraft.core.BlockPos pos = around.offset(0, dy, 0);
            if (com.worldplayers.resident.ResidentEntity.isSafeStand(level, pos)) {
                return pos;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 武器
    // ------------------------------------------------------------------

    /**
     * 近战：**优先剑，其次攻击力最高的其它物品**（斧头伤害更高也只当没有剑时才用）。
     * 远程武器（弓/弩）不算近战。
     */
    public static int bestMeleeSlot(ResidentInventory inventory) {
        int bestSword = -1;
        double bestSwordDamage = -1.0D;
        int bestOther = -1;
        double bestOtherDamage = -1.0D;
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (!ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || stack.getItem() instanceof ProjectileWeaponItem
                    || com.worldplayers.resident.base.BaseItemRules.isKnife(stack)) {
                // 菜刀（#c:tools/knife）是工具，不进近战武器候选（0.3.4alpha12）
                continue;
            }
            double damage = attackDamage(stack);
            if (damage <= 0.0D) {
                continue;
            }
            if (isSword(stack)) {
                if (damage > bestSwordDamage) {
                    bestSwordDamage = damage;
                    bestSword = slot;
                }
            }
            if (damage > bestOtherDamage) {
                bestOtherDamage = damage;
                bestOther = slot;
            }
        }
        return bestSword >= 0 ? bestSword : bestOther;
    }

    public static boolean hasMeleeWeapon(ResidentInventory inventory) {
        return bestMeleeSlot(inventory) >= 0;
    }

    /**
     * 远程武器槽：**弓优先**，然后弩，最后才是其它模组远程武器；
     * 而且必须背包里有匹配的弹药才算数。
     */
    public static int bestRangedSlot(ResidentInventory inventory) {
        int bow = -1;
        int crossbow = -1;
        int other = -1;
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (!ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof ProjectileWeaponItem weapon)) {
                continue;
            }
            if (!hasAmmo(inventory, weapon, slot)) {
                continue;
            }
            if (stack.getItem() instanceof BowItem) {
                if (bow < 0) {
                    bow = slot;
                }
            } else if (stack.getItem() instanceof CrossbowItem) {
                if (crossbow < 0) {
                    crossbow = slot;
                }
            } else if (other < 0) {
                other = slot;
            }
        }
        if (bow >= 0) {
            return bow;
        }
        return crossbow >= 0 ? crossbow : other;
    }

    /**
     * 背包里第一把**空弩（还没上弦）且背包有可用弹药**的槽位（空闲装填用，跟弓谁优先无关）。
     *
     * <p>已经上弦的弩不算候选 —— 主人要求"把已上弦的弩视为普通物品"，
     * 不然居民会反复把它换到主手、再播一遍上弦音效。</p>
     *
     * <p>可用弹药 = {@link #findAmmoSlot} 的口径：先箭、后烟花火箭（0.3.3alpha2 B）。</p>
     */
    public static int findCrossbowSlot(ResidentInventory inventory) {
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (!ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof ProjectileWeaponItem weapon)
                    || !(stack.getItem() instanceof CrossbowItem)) {
                continue;
            }
            if (CrossbowItem.isCharged(stack)) {
                continue;
            }
            if (hasAmmo(inventory, weapon, slot)) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * 上弦完成：按原版「多重射击」的规则挑 N 发**一次**塞进弩里（C，0.3.3alpha2）。
     *
     * <p>以前这里写死 {@code ChargedProjectiles.of(ammo.copyWithCount(1))}，把多重射击挑出来的 3 发砍成 1 发。
     * 现在完全照抄 1.21.1 {@code ProjectileWeaponItem#draw(weapon, ammo, shooter)} 的流程：</p>
     * <ol>
     *   <li>{@code processProjectileCount} 定这一轮装几发（多重射击 → 3）；</li>
     *   <li>每发走 {@code processAmmoUse}：**和玩家一样，多重射击只消耗 1 支箭**，
     *       第 2 发起原版不扣（{@code useAmmo} 的 {@code isExtra} 分支），这里照搬；</li>
     *   <li>{@code ChargedProjectiles.of(list)} 一次塞进去；发射时原版 {@code shoot} 会自己按列表长度散布。</li>
     * </ol>
     *
     * <p>⚠ 多重射击对**烟花火箭**同样生效：玩家装烟花时弩里就是 3 发烟花，
     * 所以这里的弹药查找（{@link #findAmmoSlot}）先箭后烟花，装的既然是火箭，就按火箭数量挑。</p>
     */
    public static boolean finishCrossbowLoad(ResidentEntity resident, ItemStack weapon) {
        if (!(weapon.getItem() instanceof ProjectileWeaponItem weaponItem)) {
            return false;
        }
        if (!(resident.level() instanceof ServerLevel level)) {
            return false;
        }
        int ammoSlot = findAmmoSlot(resident.inventory(), weaponItem, ResidentInventory.MAIN_HAND);
        if (ammoSlot < 0) {
            return false;
        }
        List<ItemStack> loaded = drawProjectiles(level, resident, weapon, ammoSlot);
        if (loaded.isEmpty()) {
            return false;
        }
        weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(loaded));
        // 扣减后这堆空了：和原版玩家一样把槽清掉（否则会留一个 count=0 的空栈对象）
        if (resident.inventory().getItem(ammoSlot).isEmpty()) {
            resident.inventory().setItem(ammoSlot, ItemStack.EMPTY);
        }
        resident.level().playSound(null, resident.getX(), resident.getY(), resident.getZ(),
            SoundEvents.CROSSBOW_LOADING_END, SoundSource.NEUTRAL, 1.0F, 1.0F);
        return true;
    }

    /**
     * 一次装填挑几发 —— 镜像原版 1.21.1 {@code ProjectileWeaponItem#draw}（protected static，
     * 跨包调不到，所以照源码重写；API 调用与原版逐行对应，见 24 号 C 与 tech-log）。
     *
     * @return 每发都是已经**从背包扣掉**的堆叠（{@link ItemStack#split} 直接改真实栈）；空列表 = 装不上
     */
    private static List<ItemStack> drawProjectiles(ServerLevel level, ResidentEntity shooter,
                                                   ItemStack weapon, int ammoSlot) {
        ItemStack ammo = shooter.inventory().getItem(ammoSlot);
        if (ammo.isEmpty()) {
            return List.of();
        }
        int count = EnchantmentHelper.processProjectileCount(level, weapon, shooter, 1);
        if (count <= 0) {
            return List.of();
        }
        List<ItemStack> loaded = new ArrayList<>(count);
        // 原版：第一发用背包里的真实栈，后面几发用它的副本（副本 count 也不再减，因为 isExtra 不扣）
        ItemStack ammoCopy = ammo.copy();
        for (int i = 0; i < count; i++) {
            ItemStack each = useAmmo(level, weapon, i == 0 ? ammo : ammoCopy, shooter, i > 0);
            if (each.isEmpty()) {
                continue;
            }
            loaded.add(each);
        }
        return loaded;
    }

    /** 原版 {@code ProjectileWeaponItem#useAmmo} 的居民版：扣几支 / 无限箭的 INTANGIBLE 标记 / 不够就空手。 */
    private static ItemStack useAmmo(ServerLevel level, ItemStack weapon, ItemStack ammo,
                                     ResidentEntity shooter, boolean isExtra) {
        int use = (!isExtra && !shooter.hasInfiniteMaterials())
            ? EnchantmentHelper.processAmmoUse(level, weapon, ammo, 1)
            : 0;
        if (use > ammo.getCount()) {
            return ItemStack.EMPTY;
        }
        if (use == 0) {
            ItemStack one = ammo.copyWithCount(1);
            one.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
            return one;
        }
        return ammo.split(use);
    }

    /** 主手武器掉耐久（和玩家一样：1 次攻击/1 发箭扣 1 点，走原版附魔与保护）。 */
    public static void wearMainHand(ResidentEntity resident, int amount) {
        ItemStack main = resident.getMainHandItem();
        if (!main.isEmpty() && main.isDamageableItem()) {
            main.hurtAndBreak(amount, resident, EquipmentSlot.MAINHAND);
        }
    }

    /**
     * 战斗时把盾牌换到副手（非战斗时不主动碰它，当普通物品）。
     *
     * <p>副手已经有盾就不动；盾牌走 {@link ItemStack#hurtAndBreak} 所以耐久附魔照常生效。</p>
     */
    public static void equipShield(ResidentEntity resident) {
        ResidentInventory inventory = resident.inventory();
        if (inventory.getItem(ResidentInventory.OFFHAND).getItem() instanceof ShieldItem) {
            return;
        }
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (slot == ResidentInventory.OFFHAND || !ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (!(stack.getItem() instanceof ShieldItem)) {
                continue;
            }
            ItemStack previous = inventory.getItem(ResidentInventory.OFFHAND);
            inventory.setItem(ResidentInventory.OFFHAND, stack);
            inventory.setItem(slot, previous);
            return;
        }
    }

    /**
     * 背包里第一份能配这把武器用的弹药（跳过武器自己所在的槽）。
     *
     * <p><b>0.3.3alpha2（B）：弩单独一条查找 —— 先箭、后烟花火箭。</b>
     * 1.21.1 的 {@code CrossbowItem#getAllSupportedProjectiles()} 是 {@code ARROW_ONLY}
     * （{@code stack.is(ItemTags.ARROWS)}），用它找弹药会让「背包只有烟花火箭」的弩永远装不上；
     * 玩家那边 {@code Player#getProjectile} 走的是更宽的 {@code ARROW_OR_FIREWORK}。
     * 所以弩按主人定的顺序分两轮找：箭（含荧光箭）优先，没有箭才拿烟花火箭。</p>
     */
    public static ItemStack findAmmo(ResidentInventory inventory, ProjectileWeaponItem weapon, int weaponSlot) {
        int slot = findAmmoSlot(inventory, weapon, weaponSlot);
        return slot < 0 ? ItemStack.EMPTY : inventory.getItem(slot);
    }

    /** 可用弹药所在的槽位（-1 = 没有）。口径同 {@link #findAmmo}。 */
    public static int findAmmoSlot(ResidentInventory inventory, ProjectileWeaponItem weapon, int weaponSlot) {
        if (weapon instanceof CrossbowItem) {
            int arrow = firstMatching(inventory, weaponSlot, stack -> stack.is(ItemTags.ARROWS));
            if (arrow >= 0) {
                return arrow;
            }
            return firstMatching(inventory, weaponSlot, stack -> stack.is(Items.FIREWORK_ROCKET));
        }
        return firstMatching(inventory, weaponSlot, weapon.getAllSupportedProjectiles());
    }

    private static int firstMatching(ResidentInventory inventory, int skipSlot, Predicate<ItemStack> matcher) {
        for (int slot = 0; slot < ResidentInventory.SIZE; slot++) {
            if (slot == skipSlot || !ResidentInventory.isStorageSlot(slot)) {
                continue;
            }
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && matcher.test(stack)) {
                return slot;
            }
        }
        return -1;
    }

    public static boolean hasAmmo(ResidentInventory inventory, ProjectileWeaponItem weapon, int weaponSlot) {
        return !findAmmo(inventory, weapon, weaponSlot).isEmpty();
    }

    /**
     * 把某个槽位的物品换到主手（原主手的东西放回那个槽）。
     * 槽位 0 表示已经在主手，直接返回。
     */
    public static void equipSlot(ResidentEntity resident, int slot) {
        if (slot <= 0) {
            return;
        }
        ResidentInventory inventory = resident.inventory();
        ItemStack chosen = inventory.getItem(slot);
        if (chosen.isEmpty()) {
            return;
        }
        ItemStack previous = inventory.getItem(ResidentInventory.MAIN_HAND);
        inventory.setItem(ResidentInventory.MAIN_HAND, chosen);
        inventory.setItem(slot, previous);
    }

    /** 把近战武器换到主手（已经拿着非菜刀的近战武器就不动）。 */
    public static void equipMeleeWeapon(ResidentEntity resident) {
        ItemStack main = resident.getItemBySlot(EquipmentSlot.MAINHAND);
        if (!main.isEmpty() && !(main.getItem() instanceof ProjectileWeaponItem)
                && !com.worldplayers.resident.base.BaseItemRules.isKnife(main)
                && attackDamage(main) > 0.0D) {
            return;
        }
        equipSlot(resident, bestMeleeSlot(resident.inventory()));
    }

    /** 把背包里最强的近战武器换到主手（已有更好的也会换；装备升级用，0.3.4alpha12）。 */
    public static void equipBestMeleeWeapon(ResidentEntity resident) {
        equipSlot(resident, bestMeleeSlot(resident.inventory()));
    }

    /** 物品在主手时的攻击伤害（含附魔词条）。 */
    public static double attackDamage(ItemStack stack) {
        double damage = 0.0D;
        for (var entry : stack.getAttributeModifiers().modifiers()) {
            if (entry.attribute().value() == Attributes.ATTACK_DAMAGE.value()) {
                damage += entry.modifier().amount();
            }
        }
        return damage;
    }

    /** 剑类：触发横扫（菜刀即使是 #c:tools/sword 也不算剑，0.3.4alpha12）。 */
    public static boolean isSword(ItemStack stack) {
        return !com.worldplayers.resident.base.BaseItemRules.isKnife(stack) && stack.is(ItemTags.SWORDS);
    }

    // ------------------------------------------------------------------
    // 打击效果
    // ------------------------------------------------------------------

    /** 近战命中音效（原版玩家打人的 strong / weak 两档）。 */
    public static void playMeleeHitSound(ResidentEntity resident) {
        float pitch = 1.0F / (resident.getRandom().nextFloat() * 0.4F + 0.8F);
        boolean strong = attackDamage(resident.getMainHandItem()) >= 5.0D
            && resident.getRandom().nextFloat() < 0.7F;
        resident.level().playSound(null, resident.getX(), resident.getY(), resident.getZ(),
            strong ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.PLAYER_ATTACK_WEAK,
            SoundSource.PLAYERS, 1.0F, pitch);
    }

    /** 横扫：对目标周围的其他生物造成一半伤害并击退（和玩家一样，带音效和弧形粒子）。 */
    public static void sweep(ResidentEntity resident, LivingEntity mainTarget) {
        float damage = (float) (resident.getAttributeValue(Attributes.ATTACK_DAMAGE) * SWEEP_RATIO);
        AABB box = mainTarget.getBoundingBox().inflate(1.0D, 0.25D, 1.0D);
        for (LivingEntity other : resident.level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e != resident && e != mainTarget && e.isAlive() && e instanceof Mob)) {
            if (isProtected(other) || !resident.canAttack(other)) {
                continue;
            }
            // 2026-11-23：横扫不波及牧场的工作动物（屠宰时不小心把整群扫死）
            if (isRanchWorkAnimal(other)) {
                continue;
            }
            other.hurt(resident.damageSources().mobAttack(resident), damage);
            double dx = other.getX() - resident.getX();
            double dz = other.getZ() - resident.getZ();
            other.knockback(0.4D, -dx, -dz);
        }
        if (resident.level() instanceof ServerLevel serverLevel) {
            // 完全照原版 Player#sweepAttack / Player#attack：音效 + 身前那道弧
            serverLevel.playSound(null, resident.getX(), resident.getY(), resident.getZ(),
                SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0F, 1.0F);
            double dx = -Mth.sin(resident.getYRot() * (float) (Math.PI / 180.0));
            double dz = Mth.cos(resident.getYRot() * (float) (Math.PI / 180.0));
            serverLevel.sendParticles(ParticleTypes.SWEEP_ATTACK,
                resident.getX() + dx, resident.getY(0.5D), resident.getZ() + dz,
                0, dx, 0.0D, dz, 0.0D);
        }
    }

    private ResidentCombat() {
    }
}

