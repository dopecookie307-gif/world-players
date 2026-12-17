package com.worldplayers.command;

import com.mojang.brigadier.context.CommandContext;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.ai.ResidentBaseAccessGoal;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * {@code /worldplayers base access}（基地阶段 3，2026-12-15）。
 *
 * <p>把离玩家最近的 1 个居民**强行送入一次存取日程**：优先用他绑定的基地，
 * 没有绑定就选离他最近的基地；跑的是正常「先存再取」流程（30 秒冷却对外部触发生效，
 * 调试命令不受冷却限制）。前往基地走正常通勤寻路进区，走不到会聊天提示，不传送。
 * 提示走系统消息。</p>
 */
public final class WPBaseCommand {

    static int forceAccess(CommandContext<CommandSourceStack> ctx) {
        ResidentEntity resident = WPCommands.nearestResident(ctx);
        if (resident == null) {
            return 0;
        }
        if (!(resident.level() instanceof ServerLevel level)) {
            return 0;
        }
        WorkZone base = WorkZoneData.get(level).findByEmployee(resident.getUUID().toString());
        if (base == null || !base.isBase()) {
            base = nearestBase(level, resident);
        }
        if (base == null) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.base.no_base"));
            return 0;
        }
        ResidentBaseAccessGoal goal = ResidentBaseAccessGoal.find(resident);
        if (goal == null) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.base.no_goal",
                resident.getDisplayName()));
            return 0;
        }
        WorkZone target = base;
        if (!goal.request(target, true)) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.base.busy",
                resident.getDisplayName()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.translatable("command.worldplayers.base.started",
            resident.getDisplayName(), target.name()), true);
        return 1;
    }

    private static WorkZone nearestBase(ServerLevel level, ResidentEntity resident) {
        WorkZone best = null;
        double bestDistance = Double.MAX_VALUE;
        for (WorkZone zone : WorkZoneData.get(level).zones()) {
            if (!zone.isBase()) {
                continue;
            }
            double distance = resident.distanceToSqr(zone.box().getCenter());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = zone;
            }
        }
        return best;
    }

    private WPBaseCommand() {
    }
}
