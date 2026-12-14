package com.worldplayers.resident.ai;

/**
 * 「逃跑 → 跑够就吃一口 → 回战斗」的状态机（0.3.3alpha3，24 号 G）。
 *
 * <p>主人的新规则（2026-12-13 v2）：</p>
 * <ol>
 *   <li>那条「离威胁 ≥16 格才能吃」的门槛**删掉** —— 慢速追击者下永远吃不上；</li>
 *   <li>改成**自身累计位移 ≥16 格**就停下来吃（怪物还在追，所以不按离威胁的距离算）；</li>
 *   <li>吃完一口 → **5 秒内不再触发「逃跑吃饭」**，这段时间照常战斗。</li>
 * </ol>
 *
 * <p>两个使用者：{@link ResidentCombatGoal} 负责进入 / 推进（每 tick 累计位移），
 * {@link com.worldplayers.resident.ResidentHunger} 负责读「跑够了没」并决定要不要举食物。
 * 状态只存内存（不进存档）：一场战斗里的逃生进度，存档没意义。</p>
 */
public final class ResidentFleeEat {
    /** 要跑出去的累计位移（格，主人定 16）。 */
    public static final double FLEE_DISTANCE = 16.0D;
    /** 吃完后的冷却（tick，5 秒）。 */
    public static final int COOLDOWN_TICKS = 100;

    private boolean tracking;
    private double lastX;
    private double lastZ;
    private double traveled;
    private boolean reached;
    private int cooldown;

    /** 冷却中（冷却内即使血仍 ≤75% 也不再进逃生分支，直接回战斗）。 */
    public boolean onCooldown() {
        return this.cooldown > 0;
    }

    /** 每 tick 调一次（由饥饿系统推进，它在任何难度下都会先被 tick 到）。 */
    public void tickCooldown() {
        if (this.cooldown > 0) {
            this.cooldown--;
        }
    }

    /** 进入逃生：只在第一次调用时记起点（后续 tick 不会把进度清零）。 */
    public void beginFlee(double x, double z) {
        if (this.tracking) {
            return;
        }
        this.tracking = true;
        this.reached = false;
        this.traveled = 0.0D;
        this.lastX = x;
        this.lastZ = z;
    }

    /**
     * 逃生中累计位移。
     *
     * <p>单 tick 位移超过 1 格视为传送 / 被活塞推 / 救援（U0 会传 5 格），
     * 和 {@code ResidentHunger#tickWalk} 同一口径，不把传送算成「跑出去 16 格」。</p>
     */
    public void tickTravel(double x, double z) {
        if (!this.tracking) {
            return;
        }
        double dx = x - this.lastX;
        double dz = z - this.lastZ;
        this.lastX = x;
        this.lastZ = z;
        double moved = Math.min(Math.hypot(dx, dz), 1.0D);
        if (moved <= 1.0E-4D) {
            return;
        }
        this.traveled += moved;
        if (this.traveled >= FLEE_DISTANCE) {
            this.reached = true;
        }
    }

    /** 已经跑够 16 格：可以停下来吃。 */
    public boolean reached() {
        return this.tracking && this.reached;
    }

    /** 本次逃生累计跑了多远（调试 / diag 用）。 */
    public double traveled() {
        return this.traveled;
    }

    /** 退出逃生状态（战斗结束 / 血量回上来 / 不再需要）。 */
    public void reset() {
        this.tracking = false;
        this.reached = false;
        this.traveled = 0.0D;
    }

    /**
     * 放弃这次逃生。
     *
     * <p>用在「跑够了、但背包里没有能吃的」——站在原地等饭只会白挨打，
     * 所以直接进 5 秒冷却、回战斗（0.3.3alpha5，主人报的「逃跑后呆立被杀」）。</p>
     */
    public void abort() {
        this.reset();
        this.cooldown = COOLDOWN_TICKS;
    }

    /**
     * 吃完一口。
     *
     * @return true = 这一口算「逃跑进食」，已经进入 5 秒冷却；false = 普通进食，不动冷却
     */
    public boolean finishEat() {
        if (!this.tracking) {
            return false;
        }
        this.reset();
        this.cooldown = COOLDOWN_TICKS;
        return true;
    }
}
