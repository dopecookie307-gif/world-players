package com.worldplayers.resident;

/**
 * 纯逻辑：战斗中什么时候不该吃东西（0.3.4alpha12，从 {@link ResidentHunger} 拆出的无 MC 依赖判定）。
 *
 * <p>旧的 {@code recovering} 只看「血量 ≤75% 且没有恢复效果」，不判断是否真的在战斗；
 * 非战斗的低血居民会永远卡在「先跑够 16 格才允许吃」上（跑不了 → 饿到 0 也不吃）。
 * 现在：</p>
 * <ul>
 *   <li>战斗宽限期内（{@code isInCombat()}）但血 &gt; 75%：照旧禁止进食；</li>
 *   <li>低血 + 有真实目标（战斗 goal 正在跑、会累计逃跑位移）：必须跑够 16 格；</li>
 *   <li>低血 + 没有目标（只是受击后的宽限期 / 非战斗）：不挡，走普通补血进食。</li>
 * </ul>
 */
public final class EatCombatRule {
    /**
     * @param inCombat           isInCombat()（有目标或最近被打过的 30 秒宽限期）
     * @param needsCombatRecovery 血量 ≤75% 且没有生命恢复效果
     * @param fleeOnCooldown     逃跑进食的 5 秒冷却中
     * @param hasTarget          是否真的有战斗目标（没有目标就不会有人去累计逃跑距离）
     * @param fleeReached        是否已经累计跑够 16 格
     * @return true = 这一 tick 先别吃
     */
    public static boolean blockedFromEating(boolean inCombat, boolean needsCombatRecovery,
                                            boolean fleeOnCooldown, boolean hasTarget, boolean fleeReached) {
        boolean recovering = inCombat && needsCombatRecovery && !fleeOnCooldown;
        if (inCombat && !recovering) {
            return true;
        }
        return recovering && hasTarget && !fleeReached;
    }

    private EatCombatRule() {
    }
}
