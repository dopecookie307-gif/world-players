package com.worldplayers.resident.ai;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 0.3.4alpha18：真弹道解验证 —— 用和原版箭一致的离散物理（每 tick 位置 += 速度；速度 ×0.99；y -= 0.05），
 * 解出来的发射方向要能在各种距离 / 高低差下经过瞄点。
 */
class ResidentCombatBallisticsTest {

    private static final double GRAVITY = 0.05D;
    private static final double DRAG = 0.99D;

    /** 模拟到飞完水平距离时的高度（瞄点在目标处，所以只看 y 即可）。 */
    private static double arrivalY(Vec3 from, Vec3 aim, Vec3 direction, double velocity) {
        double horizontal = Math.sqrt(
            (aim.x - from.x) * (aim.x - from.x) + (aim.z - from.z) * (aim.z - from.z));
        double len = Math.sqrt(direction.x * direction.x + direction.y * direction.y
            + direction.z * direction.z);
        double vx = velocity * direction.x / len;
        double vy = velocity * direction.y / len;
        double vz = velocity * direction.z / len;
        double x = from.x;
        double y = from.y;
        double z = from.z;
        for (int i = 0; i < 400; i++) {
            if (x + vx >= aim.x) {
                // 原版实体命中按「本 tick 的位移线段」判定：在跨过瞄点的线段上插值
                return y + vy * (aim.x - x) / vx;
            }
            x += vx;
            y += vy;
            z += vz;
            vx *= DRAG;
            vy = vy * DRAG - GRAVITY;
            vz *= DRAG;
        }
        return y;
    }

    private void assertHits(double distance, double targetY, double velocity) {
        Vec3 from = new Vec3(0.0D, 1.43D, 0.0D);
        Vec3 aim = new Vec3(distance, targetY, 0.0D);
        Vec3 dir = ResidentCombat.ballisticDirection(from, aim, velocity);
        double y = arrivalY(from, aim, dir, velocity);
        // 允许 ±0.05 格：原版离散飞行是逐 tick 推进，交叉点可能落在两 tick 之间
        assertEquals(aim.y, y, 0.05D,
            "distance=" + distance + " targetY=" + targetY + " velocity=" + velocity);
    }

    @Test
    void bowHitsAimPointAtFlatGround() {
        for (double d : new double[] {4.0D, 6.0D, 9.7D, 12.0D}) {
            assertHits(d, 0.65D, 1.6D * 1.0F);
        }
    }

    @Test
    void bowHitsWhenTargetIsLowerOrHigher() {
        assertHits(9.7D, -1.35D, 1.6D);
        assertHits(9.7D, 2.65D, 1.6D);
        assertHits(6.0D, -1.35D, 1.6D);
    }

    @Test
    void partialDrawStillHits() {
        assertHits(7.0D, 0.65D, 1.6D * 0.6F);
    }
}
