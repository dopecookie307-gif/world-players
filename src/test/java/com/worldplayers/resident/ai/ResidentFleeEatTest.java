package com.worldplayers.resident.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** E5 回归：逃跑进食状态机（0.3.3alpha3，24 号 G）。 */
class ResidentFleeEatTest {
    /** 一格一格地走过去（直线 16 格 = 正好到达门槛）。 */
    private static void walk(ResidentFleeEat tracker, double x, double z, int blocks) {
        for (int i = 0; i < blocks; i++) {
            tracker.tickTravel(x + i + 1, z);
        }
    }

    @Test
    void reachesAfterSixteenBlocksOfOwnTravel() {
        ResidentFleeEat tracker = new ResidentFleeEat();
        tracker.beginFlee(0.0D, 0.0D);
        walk(tracker, 0.0D, 0.0D, 15);
        assertFalse(tracker.reached(), "15 格还差一点，不该开吃");
        tracker.tickTravel(16.0D, 0.0D);
        assertTrue(tracker.reached(), "累计位移够了 16 格就应该允许吃");
        assertEquals(16.0D, tracker.traveled(), 1.0E-6D);
    }

    /** 传送（单 tick 位移 >1 格）不算跑出去：救援 / 活塞把人挪走不该当成逃生进度。 */
    @Test
    void teleportDoesNotCountAsTravel() {
        ResidentFleeEat tracker = new ResidentFleeEat();
        tracker.beginFlee(0.0D, 0.0D);
        for (int i = 0; i < 15; i++) {
            tracker.tickTravel(5.0D + i * 5.0D, 0.0D);   // 每次都跳 5 格
        }
        // 15 次传送若按真实距离算早该满 16 格；按「单 tick 最多算 1 格」只累计 15 格
        assertFalse(tracker.reached(), "传送不算位移");
        assertEquals(15.0D, tracker.traveled(), 1.0E-6D);
    }

    @Test
    void eatStartsFiveSecondCooldownAndStopsFleeing() {
        ResidentFleeEat tracker = new ResidentFleeEat();
        tracker.beginFlee(0.0D, 0.0D);
        walk(tracker, 0.0D, 0.0D, 16);
        assertTrue(tracker.finishEat(), "跑够之后那一口算逃跑进食");
        assertFalse(tracker.reached(), "吃完后逃生状态清空");
        assertTrue(tracker.onCooldown(), "进入 5 秒冷却");
        for (int i = 0; i < ResidentFleeEat.COOLDOWN_TICKS; i++) {
            assertTrue(tracker.onCooldown() || i == ResidentFleeEat.COOLDOWN_TICKS - 1);
            tracker.tickCooldown();
        }
        assertFalse(tracker.onCooldown(), "冷却要能走完");
    }

    @Test
    void normalEatingDoesNotTouchCooldown() {
        ResidentFleeEat tracker = new ResidentFleeEat();
        assertFalse(tracker.finishEat(), "没在逃跑时吃东西不该算逃跑进食");
        assertFalse(tracker.onCooldown());
    }

    @Test
    void trackingSurvivesExtraBeginCalls() {
        ResidentFleeEat tracker = new ResidentFleeEat();
        tracker.beginFlee(0.0D, 0.0D);
        walk(tracker, 0.0D, 0.0D, 8);
        tracker.beginFlee(100.0D, 100.0D);   // 每 tick 都会调 beginFlee：不能把进度清零
        walk(tracker, 8.0D, 0.0D, 8);
        assertTrue(tracker.reached(), "beginFlee 重复调用不能重置进度");
    }
}
