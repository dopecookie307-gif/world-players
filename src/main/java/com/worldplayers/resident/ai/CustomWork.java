package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.WorkZone;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * 自订区域（2026-11-25）：没有活，只在区域里游荡 + 每 6 秒扣 0.1 体力点；
 * 区域里「可站格只有一格」时站进那一格。
 */
final class CustomWork {
    /** 每 6 秒扣 0.1 点体力（主人定）。 */
    private static final int CUSTOM_STAMINA_INTERVAL = 20 * 6;
    private static final float CUSTOM_STAMINA_COST = 0.1F;
    /** 「可站格只有一格」的扫描节流（5 秒）。 */
    private static final int CUSTOM_SCAN_INTERVAL = 100;
    /** 区域体积超过这个数就不做「只有一格」的全扫（按多格处理，直接游荡）。 */
    private static final long CUSTOM_SCAN_MAX_VOLUME = 32_768L;

    private final ResidentWorkGoal goal;
    private final ResidentEntity resident;

    /** 「可站格只有一格」的扫描节流倒计时。 */
    private int customScanCd;
    /** 已经扫过这一轮（避免刚上班时每 tick 重扫）。 */
    private boolean customOnlyKnown;
    /** 区域里唯一的可站格；null = 不止一格 / 太大没扫 / 没有可站格。 */
    @Nullable
    private BlockPos customOnlySpot;
    /** 扣体力的倒计时（6 秒）。 */
    private int customStaminaCd;

    CustomWork(ResidentWorkGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
    }

    void reset() {
        this.customScanCd = 0;
        this.customOnlyKnown = false;
        this.customOnlySpot = null;
        this.customStaminaCd = CUSTOM_STAMINA_INTERVAL;
    }

    /** 自订区域的工作内容：没有活，只在区域里游荡 + 定时扣体力。 */
    void tick(ServerLevel level) {
        if (--this.customStaminaCd <= 0) {
            this.customStaminaCd = CUSTOM_STAMINA_INTERVAL;
            this.resident.setStamina(this.resident.stamina() - CUSTOM_STAMINA_COST);
        }
        BlockPos only = this.customOnlyStandSpot(level);
        if (only == null) {
            this.goal.wander(level);
            return;
        }
        // 只有一个能站的地方：走进去待着（已经在附近就别再挪）
        if (this.resident.blockPosition().distSqr(only) > 4.0D) {
            this.goal.moveTo(only.getX() + 0.5D, only.getY(), only.getZ() + 0.5D, 0.9D);
        } else if (!this.resident.getNavigation().isDone()) {
            this.resident.getNavigation().stop();
        }
    }

    /** 区域里唯一的可站格（缓存 5 秒）；不止一格 / 太大 / 没有 → null。 */
    @Nullable
    private BlockPos customOnlyStandSpot(ServerLevel level) {
        if (this.goal.zone == null) {
            return null;
        }
        if (!this.customOnlyKnown || this.customScanCd-- <= 0) {
            this.customOnlyKnown = true;
            this.customScanCd = CUSTOM_SCAN_INTERVAL;
            this.customOnlySpot = findOnlyStandSpot(level, this.goal.zone);
        }
        return this.customOnlySpot;
    }

    /**
     * 扫整个区域找「可站的位置」：找到第二个就返回 null（= 不是只有一格）。
     *
     * <p>口径和 {@code wander} 一致：区域方块本身能站就站，否则试它上面一格
     * （区域只框了地面一层时，真正能站的是上面那一格）。</p>
     */
    @Nullable
    private static BlockPos findOnlyStandSpot(ServerLevel level, WorkZone work) {
        if (work.volume() > CUSTOM_SCAN_MAX_VOLUME) {
            return null;
        }
        BlockPos only = null;
        for (int x = work.min().getX(); x <= work.max().getX(); x++) {
            for (int z = work.min().getZ(); z <= work.max().getZ(); z++) {
                for (int y = work.max().getY() + 1; y >= work.min().getY(); y--) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockPos stand = ResidentEntity.isSafeStand(level, pos) ? pos
                        : ResidentEntity.isSafeStand(level, pos.above()) ? pos.above() : null;
                    if (stand == null
                            || !(work.inWorkRange(stand) || work.inWorkRange(stand.below()))) {
                        continue;
                    }
                    if (only != null) {
                        // 已经有一个了，又找到第二个 → 不是「只有一格」
                        return null;
                    }
                    only = stand.immutable();
                    break;
                }
            }
        }
        return only;
    }
}
