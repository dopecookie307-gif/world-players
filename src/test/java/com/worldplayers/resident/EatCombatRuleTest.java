package com.worldplayers.resident;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 0.3.4alpha12 回归：低血非战斗居民不能被 tickEat 的 recovering 永久挡住（熟牛排不吃）。 */
class EatCombatRuleTest {
    @Test
    void nonCombatLowHealthCanEat() {
        // 非战斗、血 ≤75%、没有恢复效果：旧代码 recovering=true 且 reached() 永远为假 → 不吃
        assertFalse(EatCombatRule.blockedFromEating(false, true, false, false, false),
            "非战斗低血居民要按普通补血进食");
    }

    @Test
    void combatGraceWithoutTargetCanEat() {
        // 只是「最近被谁打过」的 30 秒宽限期：isInCombat=true 但没有目标，不会有人去跑够 16 格
        assertFalse(EatCombatRule.blockedFromEating(true, true, false, false, false),
            "没有真实目标的低血居民不能被逃跑门槛饿死");
    }

    @Test
    void activeCombatLowHealthMustFleeFirst() {
        assertTrue(EatCombatRule.blockedFromEating(true, true, false, true, false),
            "有目标、低血、还没跑够 16 格：先别吃");
        assertFalse(EatCombatRule.blockedFromEating(true, true, false, true, true),
            "有目标、低血、跑够 16 格：可以停下来吃");
    }

    @Test
    void combatHighHealthStillCannotEat() {
        assertTrue(EatCombatRule.blockedFromEating(true, false, false, true, true),
            "战斗中血量够高时依旧禁止进食");
        assertTrue(EatCombatRule.blockedFromEating(true, true, true, true, true),
            "逃跑进食 5 秒冷却内按普通规则：战斗中禁止进食");
    }
}
