package com.worldplayers.domain.service;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import java.util.Comparator;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;

/**
 * 拾取目标筛选的唯一入口（E2 服务壳，2026-12-11；0.4 F3 规则 2026-12-11 晚定稿）。
 *
 * <p><b>这是「捡不捡、捡哪个」的唯一判定入口。</b>
 * 主动走过去捡（{@code ResidentPickupGoal}）、脚边拾取、0.4 的「捡垃圾」按钮，
 * 都必须问这里，不许各自复制「工作范围 / 树场外扩 / 工作区归属」的判断。</p>
 *
 * <p>四条口径（主人 2026-12-11 晚定稿）：</p>
 * <ol>
 *   <li><b>别人的工作区</b>：里面的掉落物**谁都不主动去捡**（不要随便走进别人地盘）；</li>
 *   <li><b>自己的工作区</b>：只在**工作时间**捡自己区域里的东西，自由时间不捡；</li>
 *   <li><b>工作阶段</b>且物品不在任何工作区：只捡自己工作范围（树场外扩 {@code inWorkRange}）里的，
 *       防止被区域外一格的小麦牵着走出工作区（旧 bug 的方向已修正）；</li>
 *   <li>其余情况（自由 / 无业）：5 格内都捡；道路 / 娱乐区 / 工程区不算工作区，自由捡。</li>
 * </ol>
 *
 * <p>脚边拾取（{@code ResidentEntity#pickUpAtFeet}）不走这里，任何时候都照捡——
 * 它只在「已经站在那」时才发生，不存在「被引走」的问题。</p>
 */
public final class PickupService {
    /** 主动走过去捡的搜索半径（格）：19 号 F3 定稿，不再调。 */
    public static final double SEARCH_RADIUS = 5.0D;
    /** 走到多近算「到了」（1.6 格）。 */
    private static final double REACH_SQR = 1.6D * 1.6D;

    /**
     * 找一个可以主动走过去捡的目标（最近的一个）；没有返回 null。
     *
     * <p>只有「自由活动」且没有战斗目标时才主动走（与现有 goal 的 canUse 一致）；
     * 脚边拾取不经过这里，任何时候都允许。</p>
     */
    @Nullable
    public static ItemEntity findTarget(ResidentEntity resident) {
        if (!ResidentJobs.IDLE.equals(resident.jobKey()) || resident.getTarget() != null) {
            return null;
        }
        // 半径由实体给（跟随 = 0，其它 5 格）；这里不再叠加
        double radius = resident.pickupRadius();
        if (radius <= 0.0D) {
            return null;
        }
        return resident.level()
            .getEntitiesOfClass(ItemEntity.class, resident.getBoundingBox().inflate(radius),
                item -> canPickup(resident, item))
            .stream()
            .min(Comparator.comparingDouble(resident::distanceToSqr))
            .orElse(null);
    }

    /**
     * 这一件掉落物现在能不能捡（不看距离）。
     *
     * <p>顺序：活着 → 落地 0.5 秒 → 居民当前允许捡（距离）→ 背包放得下 → 工作区归属与阶段规则。</p>
     */
    public static boolean canPickup(ResidentEntity resident, ItemEntity item) {
        return item != null
            && item.isAlive()
            && item.getAge() >= ResidentEntity.PICKUP_DELAY_TICKS
            && !item.hasPickUpDelay()
            && resident.canPickupNow(item)
            && resident.inventory().canAccept(item.getItem())
            && pickupAllowedNow(resident, item);
    }

    /**
     * 工作区归属 + 日程阶段的拾取规则（2026-12-11 晚主人定，四条口径见类注释）。
     */
    public static boolean pickupAllowedNow(ResidentEntity resident, ItemEntity item) {
        if (!(resident.level() instanceof ServerLevel level)) {
            return true;
        }
        boolean workPhase = resident.schedule().isWorkPhase();
        WorkZone owner = ownWorkZone(level, resident);
        WorkZone occupant = workZoneAt(level, item.blockPosition());
        if (occupant != null) {
            // 别人的工作区：不管谁什么阶段，都不主动进去捡
            if (owner == null || !occupant.key().equals(owner.key())) {
                return false;
            }
            // 自己的区域：只有工作时间才捡（自由时间连自己区域里的都不碰）
            return workPhase;
        }
        if (workPhase && owner != null) {
            // 工作阶段：只认自己工作范围（树场外扩 3 格），别被区域外的东西引走
            return owner.inWorkRange(item.blockPosition())
                || owner.inWorkRange(item.blockPosition().below());
        }
        return true;
    }

    /** 这个居民所属的工作区；工程 / 娱乐不算（它们不限制拾取）。 */
    @Nullable
    private static WorkZone ownWorkZone(ServerLevel level, ResidentEntity resident) {
        WorkZone zone = WorkZoneData.get(level).findByEmployee(resident.getUUID().toString());
        if (zone == null || zone.isProject() || zone.isEntertainment()) {
            return null;
        }
        return zone;
    }

    /** 这个方块落在哪个工作区里；道路 / 禁行 / 娱乐 / 工程都不算工作区。 */
    @Nullable
    private static WorkZone workZoneAt(ServerLevel level, BlockPos pos) {
        for (WorkZone zone : WorkZoneData.get(level).zones()) {
            if (!zone.hasEmployeeSlots() || zone.isProject()) {
                continue;
            }
            if (zone.containsBlock(pos)) {
                return zone;
            }
        }
        return null;
    }

    /** 距离够不够得着（脚边拾取用，1.6 格）。 */
    public static boolean inReach(ResidentEntity resident, ItemEntity item) {
        return resident.distanceToSqr(item) <= REACH_SQR;
    }

    /**
     * 主动接近中的目标还算不算数（goal 的 canContinueToUse）：
     * 没打架、还活着、没被捡走、没跑出搜索半径。
     */
    public static boolean canContinue(ResidentEntity resident, @Nullable ItemEntity item) {
        if (resident.getTarget() != null || item == null || !item.isAlive()) {
            return false;
        }
        double reach = SEARCH_RADIUS + 1.0D;
        return resident.distanceToSqr(item) <= reach * reach;
    }

    private PickupService() {
    }
}
