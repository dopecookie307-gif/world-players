package com.worldplayers.resident;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * 居民击杀 = **像玩家击杀**（0.3.3alpha3 经验，alpha4 连掉落一起）。
 *
 * <p>先说实话：24 号原来设想的 {@code victim.setLastHurtByPlayer(resident)} **编译不过**。
 * 1.21.1 的 {@code LivingEntity#setLastHurtByPlayer} 只接受 {@link net.minecraft.world.entity.player.Player}，
 * 而居民不是玩家 —— 原版「击杀经验 + {@code killed_by_player} 掉落」都读 {@code lastHurtByPlayer}，
 * 居民自己刷不上这个值。</p>
 *
 * <p><b>做法（alpha4）</b>：在 {@link LivingDeathEvent}（它 fire 在 {@code LivingEntity#die} 的**最开头**，
 * 早于 {@code dropAllDeathLoot}）里，如果击杀功劳属于居民，就**借最近的玩家**当「最后一击者」：
 * 调 {@code dead.setLastHurtByPlayer(witness)}。原版随后的掉落结算会看到
 * {@code lastHurtByPlayerTime > 0 && lastHurtByPlayer != null}，于是：</p>
 * <ul>
 *   <li>掉落表按「玩家击杀」跑 → {@code killed_by_player} 的条目（头颅、少数装备）**照掉**；</li>
 *   <li>{@code killed_by_player} 之外的「玩家击杀概率更高」的额外掉落也一并生效；</li>
 *   <li>经验由原版照常生成经验球（落在死亡点，玩家可捡）。</li>
 * </ul>
 *
 * <p>一个玩家都借不到（同维度 128 格内没有人）时，退化为只补经验：
 * 按原版 {@code getExperienceReward(level, killer)} 自己 {@code ExperienceOrb.award}。</p>
 *
 * <p>不会和玩家重复：{@code getKillCredit()} 优先返回 {@code lastHurtByPlayer}，
 * 玩家真的参与过击杀时功劳本来就在玩家头上，这个事件直接跳过。</p>
 */
public final class ResidentKillReward {
    /** 借人当「最后一击者」的搜索半径（格）。 */
    private static final double WITNESS_RANGE = 128.0D;

    private ResidentKillReward() {
    }

    /** 生物死亡：击杀功劳属于居民就按玩家击杀结算。 */
    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel level)) {
            return;
        }
        if (dead.wasExperienceConsumed()) {
            return;
        }
        ResidentEntity killer = creditOf(dead, event);
        if (killer == null) {
            return;
        }
        // 借最近的玩家当「最后一击者」：原版掉落表 / 经验都会按玩家击杀走
        Player witness = level.getNearestPlayer(dead, WITNESS_RANGE);
        if (witness != null) {
            dead.setLastHurtByPlayer(witness);
            return;
        }
        // 没玩家可借：至少把经验补上（掉落里的 killed_by_player 条目这次就没了）
        if (!dead.shouldDropExperience()) {
            return;
        }
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) {
            return;
        }
        int xp = dead.getExperienceReward(level, killer);
        if (xp > 0) {
            ExperienceOrb.award(level, dead.position(), xp);
        }
    }

    /** 这次击杀算谁的：先看原版功劳簿，再看「箭 / 烟花是谁射的」。 */
    private static ResidentEntity creditOf(LivingEntity dead, LivingDeathEvent event) {
        LivingEntity credit = dead.getKillCredit();
        if (credit instanceof ResidentEntity resident) {
            return resident;
        }
        // 箭矢 / 烟花造成的最后一击：原版不把投射物算进 lastHurtByMob，得看 owner
        if (event.getSource().getDirectEntity() instanceof Projectile projectile
                && projectile.getOwner() instanceof ResidentEntity resident) {
            return resident;
        }
        if (event.getSource().getEntity() instanceof Projectile projectile
                && projectile.getOwner() instanceof ResidentEntity resident) {
            return resident;
        }
        return null;
    }
}
