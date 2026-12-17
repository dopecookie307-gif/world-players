package com.worldplayers.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.worldplayers.WorldPlayers;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentHunger;
import com.worldplayers.resident.ai.ResidentCraftingGoal;
import java.util.Comparator;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * 调试命令。
 *
 * <ul>
 *   <li>{@code /worldplayers mood <0-100>}：改最近居民的心情值（现场看黄/红心情球）；</li>
 *   <li>{@code /worldplayers stamina <0-100>}：改最近居民的体力值（主人 2026-11-21 要的调试口子）；</li>
 *   <li>{@code /worldplayers hunger <0-100>}：改最近居民的饥饿值（百分比，100% = 20 点）；</li>
 *   <li>{@code /worldplayers craft}：把最近居民的「手工/插火把」触发条件逐条打出来，
 *       卡在哪一步一眼就能看见（同时写进服务端日志）；</li>
 *   <li>{@code /worldplayers instructions <text>}：给最近居民写一段自然语言指令（只存不执行，铺存档格式）。</li>
 * </ul>
 */
public final class WPCommands {
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("worldplayers")
            .then(Commands.literal("mood")
                .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, 100.0D))
                    .executes(ctx -> setMood(ctx, DoubleArgumentType.getDouble(ctx, "value")))))
            .then(Commands.literal("hunger")
                .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, 100.0D))
                    .executes(ctx -> setHunger(ctx, DoubleArgumentType.getDouble(ctx, "value")))))
            .then(Commands.literal("stamina")
                .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, 100.0D))
                    .executes(ctx -> setStamina(ctx, DoubleArgumentType.getDouble(ctx, "value")))))
            .then(Commands.literal("craft")
                // 不带参数 = 旧的手工/插火把诊断；带物品参数 = 让「离玩家最近的居民」合成（alpha3 改格式）
                .executes(WPCommands::diagnoseCraft)
                .then(Commands.literal("plan")
                    .then(Commands.argument("item", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                        .suggests(WPCraftCommand.ITEM_SUGGESTIONS)
                        .executes(WPCraftCommand::planOnly)))
                .then(Commands.argument("item", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                    .suggests(WPCraftCommand.ITEM_SUGGESTIONS)
                    .executes(ctx -> WPCraftCommand.start(ctx, 1))
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                        .executes(ctx -> WPCraftCommand.start(ctx, IntegerArgumentType.getInteger(ctx, "count"))))))
            .then(Commands.literal("base")
                .then(Commands.literal("access")
                    .executes(WPBaseCommand::forceAccess)))
            .then(Commands.literal("diag")
                .executes(WPCommands::diagnoseResidents))
            .then(Commands.literal("instructions")
                .then(Commands.argument("text", StringArgumentType.greedyString())
                    .executes(ctx -> setInstructions(ctx, StringArgumentType.getString(ctx, "text"))))));
    }

    private static int setHunger(CommandContext<CommandSourceStack> ctx, double value) {
        ResidentEntity target = nearestResident(ctx);
        if (target == null) {
            return 0;
        }
        target.hungerSystem().setPercent((float) value);
        // 顺手把走路距离重新起算，避免"刚设完又被传送/位移"误扣
        target.hungerSystem().resetPosition();
        int points = Math.round((float) value / ResidentHunger.PERCENT_PER_POINT);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.worldplayers.hunger.set",
            target.getDisplayName(), (int) value, points), true);
        return 1;
    }

    private static int setMood(CommandContext<CommandSourceStack> ctx, double value) {
        ResidentEntity target = nearestResident(ctx);
        if (target == null) {
            return 0;
        }
        target.setMood((float) value);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.worldplayers.mood.set",
            target.getDisplayName(), (int) value), true);
        return 1;
    }

    /** 调试：直接改体力值（0..100）。体力影响劳动冷却（和工作心情取更慢档），所以改完立刻能看到节奏变化。 */
    private static int setStamina(CommandContext<CommandSourceStack> ctx, double value) {
        ResidentEntity target = nearestResident(ctx);
        if (target == null) {
            return 0;
        }
        target.setStamina((float) value);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.worldplayers.stamina.set",
            target.getDisplayName(), (int) Math.round(target.stamina())), true);
        return 1;
    }

    /**
     * 设置居民的自然语言指令（v0.3.0，主人 2026-11-21）。
     *
     * <p>目前**只存不执行**：写进 NBT + 同步给客户端，为未来的「任务规划层」铺存档格式。
     * 空字符串 = 清空。</p>
     */
    private static int setInstructions(CommandContext<CommandSourceStack> ctx, String text) {
        ResidentEntity target = nearestResident(ctx);
        if (target == null) {
            return 0;
        }
        target.setInstructions(text);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.worldplayers.instructions.set",
            target.getDisplayName(), target.instructions()), true);
        return 1;
    }

    private static int diagnoseCraft(CommandContext<CommandSourceStack> ctx) {
        ResidentEntity target = nearestResident(ctx);
        if (target == null) {
            return 0;
        }
        for (String line : ResidentCraftingGoal.diagnose(target)) {
            WorldPlayers.LOGGER.info("[craft] {}", line);
            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    /**
     * 现场诊断（2026-11-23 加）：32 格内每个居民一行——位置 / 工作 / 活动 / 日程阶段 / 寻路状态 /
     * 当前真正在跑的 AI goal。用来抓「员工在工作区里抽搐 / 被弹出去」到底是谁在抢 MOVE。
     *
     * <p>2026-12-12 主人要的：结果底部加一行**绿色可点击文字**，点一下把这次输出的整段文本
     * 复制到系统剪贴板（原版 `ClickEvent.CopyToClipboard`），方便直接把现场贴回来。</p>
     */
    private static int diagnoseResidents(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getEntity() instanceof Player player)) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.mood.no_player"));
            return 0;
        }
        java.util.List<ResidentEntity> residents = player.level().getEntitiesOfClass(
            ResidentEntity.class, player.getBoundingBox().inflate(32.0D), ResidentEntity::isAlive);
        if (residents.isEmpty()) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.mood.not_found"));
            return 0;
        }
        java.util.List<String> lines = new java.util.ArrayList<>(residents.size());
        for (ResidentEntity resident : residents) {
            StringBuilder line = new StringBuilder();
            line.append(resident.getName().getString())
                .append(" pos=").append(resident.blockPosition().toShortString())
                .append(" job=").append(resident.jobKey())
                .append(" act=").append(resident.activityKey())
                .append(" dest=").append(resident.destinationKey())
                .append(" phase=").append(resident.schedule().phase())
                .append(" stamina=").append(Math.round(resident.stamina()))
                // 2026-12-16：进食排查用的现场字段（熟牛排不吃那条）
                .append(" hunger=").append(Math.round(resident.hunger()))
                .append(" hp=").append(Float.toString(Math.round(resident.getHealth() * 10.0F) / 10.0F))
                .append("/").append(Float.toString(resident.getMaxHealth()))
                .append(" eat=").append(resident.isEatingFood())
                .append(" use=").append(resident.isUsingItem()
                    ? resident.getUseItem().getItem().toString() : "-")
                .append(" combat=").append(resident.isInCombat())
                .append(" sleep=").append(resident.isSleeping())
                .append(" hcd=").append(resident.hungerSystem().hurtEatCooldownTicks())
                .append(" foodSlot=").append(resident.hungerSystem().foodSlotIndex())
                .append(" navDone=").append(resident.getNavigation().isDone());
            var path = resident.getNavigation().getPath();
            if (path != null && path.getEndNode() != null) {
                line.append(" pathEnd=").append(path.getEndNode().asBlockPos().toShortString());
            }
            line.append(" goals=").append(runningGoals(resident));
            // 2026-12-12 U0：救援兜底用没用力（rescue=n/2 since=卡了多久）
            String rescue = com.worldplayers.domain.service.PathRescue.describe(resident);
            if (!rescue.isEmpty()) {
                line.append(" ").append(rescue);
            }
            // 2026-12-12 T1：正在跑的寻路 / 工作 goal 一行细节（route / 节点 / 距离 / 卡住 / 兜底状态）
            String routeDiag = routeDiag(resident);
            if (!routeDiag.isEmpty()) {
                line.append(" [").append(routeDiag).append(']');
            }
            String text = line.toString();
            WorldPlayers.LOGGER.info("[diag] {}", text);
            lines.add(text);
        }
        // 逐行发（保持原来的聊天观感）
        for (String text : lines) {
            ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        }
        // 最后一行：绿色可点击 → 整段复制进剪贴板（2026-12-12 主人要的）
        String report = String.join("\n", lines);
        ctx.getSource().sendSuccess(() -> Component
            .translatable("command.worldplayers.diag.copy", lines.size())
            .withStyle(style -> style
                .withColor(net.minecraft.ChatFormatting.GREEN)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                    net.minecraft.network.chat.ClickEvent.Action.COPY_TO_CLIPBOARD, report))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                    net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                    Component.translatable("command.worldplayers.diag.copy.hover")))), false);
        return residents.size();
    }

    /**
     * 正在跑的寻路 / 工作 goal 的细节（2026-12-12 T1）。
     *
     * <p>卡在门框 / 贴墙时，光看 `goals=` 只知道谁在跑，看不出「卡在哪一步」；
     * 这里把路网 goal 的当前节点 / 距离 / 重试 / 放弃状态，和工作 goal 的落脚点 / 进区兜底状态一起打出来。</p>
     */
    private static String routeDiag(ResidentEntity resident) {
        StringBuilder out = new StringBuilder();
        try {
            java.lang.reflect.Field field = net.minecraft.world.entity.ai.goal.GoalSelector.class
                .getDeclaredField("availableGoals");
            field.setAccessible(true);
            java.util.Collection<?> goals = (java.util.Collection<?>) field.get(resident.goalSelector);
            for (Object entry : goals) {
                net.minecraft.world.entity.ai.goal.WrappedGoal wrapped =
                    (net.minecraft.world.entity.ai.goal.WrappedGoal) entry;
                if (!wrapped.isRunning()) {
                    continue;
                }
                if (wrapped.getGoal() instanceof com.worldplayers.resident.ai.ResidentPathNetGoal path) {
                    if (out.length() > 0) {
                        out.append(' ');
                    }
                    out.append(path.diagnose());
                } else if (wrapped.getGoal() instanceof com.worldplayers.resident.ai.ResidentWorkGoal work) {
                    if (out.length() > 0) {
                        out.append(' ');
                    }
                    out.append(work.diagnose());
                } else if (wrapped.getGoal() instanceof com.worldplayers.resident.ai.ResidentCombatGoal combat) {
                    // 2026-12-13：战斗细节（抓「射几发就呆立」）
                    if (out.length() > 0) {
                        out.append(' ');
                    }
                    out.append(combat.diagnose());
                }
            }
        } catch (Throwable ignored) {
            return "";
        }
        return out.toString();
    }

    /** 反射读 GoalSelector：列出所有正在运行的 goal（类名@优先级）。 */
    private static String runningGoals(ResidentEntity resident) {
        try {
            java.lang.reflect.Field field = net.minecraft.world.entity.ai.goal.GoalSelector.class
                .getDeclaredField("availableGoals");
            field.setAccessible(true);
            java.util.Collection<?> goals = (java.util.Collection<?>) field.get(resident.goalSelector);
            StringBuilder builder = new StringBuilder();
            for (Object entry : goals) {
                net.minecraft.world.entity.ai.goal.WrappedGoal wrapped =
                    (net.minecraft.world.entity.ai.goal.WrappedGoal) entry;
                if (!wrapped.isRunning()) {
                    continue;
                }
                if (builder.length() > 0) {
                    builder.append(',');
                }
                builder.append(wrapped.getGoal().getClass().getSimpleName())
                    .append('@').append(wrapped.getPriority());
            }
            return builder.toString();
        } catch (Throwable ignored) {
            return "?";
        }
    }

    /** 最近的居民（32 格内）；找不到时已经把失败消息发给命令来源。 */
    static ResidentEntity nearestResident(CommandContext<CommandSourceStack> ctx) {
        Entity source = ctx.getSource().getEntity();
        if (!(source instanceof Player player)) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.mood.no_player"));
            return null;
        }
        ResidentEntity target = player.level()
            .getEntitiesOfClass(ResidentEntity.class, player.getBoundingBox().inflate(32.0D), ResidentEntity::isAlive)
            .stream()
            .min(Comparator.comparingDouble(resident -> resident.distanceToSqr(player)))
            .orElse(null);
        if (target == null) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.mood.not_found"));
        }
        return target;
    }

    private WPCommands() {
    }
}
