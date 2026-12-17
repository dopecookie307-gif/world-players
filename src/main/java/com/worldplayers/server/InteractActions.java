package com.worldplayers.server;

import com.worldplayers.domain.service.InteractSessionService;
import com.worldplayers.domain.service.ResidentModeService;
import com.worldplayers.domain.service.ScheduleService;
import com.worldplayers.network.InteractNetwork;
import com.worldplayers.network.ResidentInteractActionPayload.Action;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.schedule.ResidentSchedule;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;

/**
 * 互动 HUD 动作的服务端执行（R2，2026-12-11）。
 *
 * <p>只允许会话所有者操作；动作本身全部委托给 E2 的服务（模式 / 日程）或现有界面，
 * 这里不重复写业务规则。</p>
 */
public final class InteractActions {
    /** 会话距离上限（格，平方）：走出去就自动关界面。 */
    private static final double MAX_DISTANCE_SQ = 8.0D * 8.0D;

    public static void perform(ServerPlayer player, UUID residentId, Action action) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(action, "action");
        if (!(player.serverLevel().getEntity(residentId) instanceof ResidentEntity resident)) {
            return;
        }
        // 只认会话所有者：别人（或没有会话）发来的动作一律丢弃
        if (!player.getUUID().equals(InteractSessionService.owner(resident))) {
            return;
        }
        if (resident.distanceToSqr(player) > MAX_DISTANCE_SQ) {
            InteractSessionService.exit(resident, player);
            InteractNetwork.close(player, resident);
            return;
        }
        switch (action) {
            case FOLLOW -> ResidentModeService.setMode(resident, ResidentModeService.Mode.FOLLOW);
            case STAND -> ResidentModeService.setMode(resident, ResidentModeService.Mode.STAND);
            case IDLE -> freeTime(resident);
            case WORK -> work(resident);
            case SLEEP -> sleep(resident);
            case INVENTORY -> {
                openInventory(player, resident);
                return;
            }
            case BIND_BED -> {
                // 客户端已经进入 BedBindMode 并自己发了绑床请求；这里只把会话关掉
                InteractSessionService.exit(resident, player);
                return;
            }
            case CHAT -> chat(player, resident);
            case SUPPLY -> {
                supply(player, resident);
                return;
            }
            default -> {
            }
        }
        // 动作后立刻回一份新状态，客户端按钮的「已按下 / 倒计时」不用等 1 秒
        InteractNetwork.state(player, resident);
    }

    /** 自由活动：切回自由活动模式，并且**真正进入自由阶段**（重置自由计时）。 */
    private static void freeTime(ResidentEntity resident) {
        ResidentModeService.setMode(resident, ResidentModeService.Mode.IDLE);
        ScheduleService.forcePhase(resident, ResidentSchedule.Phase.FREE);
    }

    /** 去工作：切回自由活动模式 + 强制工作阶段（清今日工作累计，主人 2026-12-11 定）。 */
    private static void work(ResidentEntity resident) {
        if (!ScheduleService.hasWork(resident)) {
            return;
        }
        ResidentModeService.setMode(resident, ResidentModeService.Mode.IDLE);
        ScheduleService.forcePhase(resident, ResidentSchedule.Phase.WORK);
    }

    /** 回家休息：有床才有效（客户端也会置灰，这里再挡一次）。 */
    private static void sleep(ResidentEntity resident) {
        if (resident.bedPos() == null) {
            return;
        }
        ResidentModeService.setMode(resident, ResidentModeService.Mode.IDLE);
        ScheduleService.forcePhase(resident, ResidentSchedule.Phase.SLEEP);
    }

    /** 打开现有居民界面（原逻辑：直接 openMenu，服务端先放掉 HUD 会话）。 */
    private static void openInventory(ServerPlayer player, ResidentEntity resident) {
        InteractSessionService.exit(resident, player);
        player.openMenu(
            new SimpleMenuProvider(
                (containerId, playerInventory, openingPlayer) ->
                    new com.worldplayers.menu.ResidentMenu(containerId, playerInventory, resident),
                resident.getDisplayName()),
            buffer -> {
                buffer.writeVarInt(resident.getId());
                buffer.writeBoolean(false);
            });
    }

    /** 分配床铺：客户端已经进入绑定模式；这里不再重复调服务端绑定。 */

    /** 聊天：先随机一句测试文本，走现有 {@link ResidentChat} 通道（R5 再接正式台词池）。 */
    private static void chat(ServerPlayer player, ResidentEntity resident) {
        int index = resident.getRandom().nextInt(5) + 1;
        com.worldplayers.resident.ResidentChat.say(
            player.serverLevel(), resident,
            net.minecraft.network.chat.Component.translatable("chat.worldplayers.test." + index));
    }

    /**
     * 基地补给（0.3.4alpha11，29 号单步骤 5）：强制居民去最近的「已加载基地」存取一次。
     *
     * <ul>
     *   <li>跟随 / 站立 / 工作都先切回自由活动，再无视日程 / 绑定 / 30 秒冷却强制进入存取；</li>
     *   <li>睡眠 / 战斗中不起效（主人拍板默认口径）；</li>
     *   <li>基地搜索范围 = 按下按钮的玩家的整个已加载范围（不限距离，只认区块已加载的基地）；</li>
     *   <li>有基地 → 发「基地补给：有基地」聊天池（带基地名）；没有 → 发「没有基地」聊天池。</li>
     * </ul>
     */
    private static void supply(ServerPlayer player, ResidentEntity resident) {
        if (resident.isSleeping() || resident.isInCombat()
                || resident.isDeadOrDying() || !resident.isAlive()) {
            return;
        }
        net.minecraft.server.level.ServerLevel level = player.serverLevel();
        ResidentModeService.setMode(resident, ResidentModeService.Mode.IDLE);
        com.worldplayers.resident.WorkZone base = nearestLoadedBase(level, resident);
        if (base == null) {
            com.worldplayers.resident.ResidentChat.say(level, resident,
                com.worldplayers.resident.ResidentChatPool.pick(
                    com.worldplayers.resident.ResidentChatPool.Kind.SUPPLY_NONE,
                    resident.getRandom()));
            return;
        }
        com.worldplayers.resident.ResidentChat.say(level, resident,
            com.worldplayers.resident.ResidentChatPool.pick(
                com.worldplayers.resident.ResidentChatPool.Kind.SUPPLY_OK,
                resident.getRandom(),
                net.minecraft.network.chat.Component.literal(base.name())));
        com.worldplayers.resident.ai.ResidentBaseAccessGoal goal =
            com.worldplayers.resident.ai.ResidentBaseAccessGoal.find(resident);
        if (goal != null) {
            // forced = true：无视日程 / 绑定 / 冷却，目的地就是这个基地
            goal.request(base, true);
        }
    }

    @javax.annotation.Nullable
    private static com.worldplayers.resident.WorkZone nearestLoadedBase(
            net.minecraft.server.level.ServerLevel level, ResidentEntity resident) {
        com.worldplayers.resident.WorkZone best = null;
        double bestDistance = Double.MAX_VALUE;
        for (com.worldplayers.resident.WorkZone zone
                : com.worldplayers.resident.WorkZoneData.get(level).zones()) {
            if (!zone.isBase()) {
                continue;
            }
            // 只找已加载区块里的基地（玩家整个已加载范围，不限距离）
            if (!level.hasChunkAt(zone.min()) || !level.hasChunkAt(zone.max())
                    || !level.hasChunkAt(net.minecraft.core.BlockPos.containing(
                        zone.box().getCenter()))) {
                continue;
            }
            double distance = zone.box().distanceToSqr(resident.position());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = zone;
            }
        }
        return best;
    }

    private InteractActions() {
    }
}
