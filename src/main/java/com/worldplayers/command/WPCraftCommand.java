package com.worldplayers.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.worldplayers.resident.ResidentCrafting;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ai.ResidentCraftTaskGoal;
import com.worldplayers.resident.craft.CraftShortfall;
import com.worldplayers.resident.craft.CraftStation;
import java.util.List;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * {@code /worldplayers craft ...}（基地阶段 0，0.3.4alpha2；alpha3 改格式）。
 *
 * <ul>
 *   <li>{@code craft}（不带参数）= 旧的手工/插火把诊断（{@code ResidentCraftingGoal.diagnose}）；</li>
 *   <li>{@code craft <物品id> [数量]} = 让**离玩家最近的居民**做一次合成，成品进背包；</li>
 *   <li>{@code craft plan <物品id>} = 只打印步骤表与材料缺口，不动背包。</li>
 * </ul>
 *
 * <p>物品参数带 **tab 补全**（原版 + 模组的物品 / 方块 id）。提示一律走**系统提示**。</p>
 *
 * <p>材料来源：现在只按**居民背包**算（基地容器材料要等阶段 2/3 的 BaseService 接线）。</p>
 */
public final class WPCraftCommand {

    /** 居民查找范围（和 {@code /worldplayers diag} 一致）。 */
    private static final double SEARCH_RANGE = 32.0D;

    /** 物品 / 方块 id 的 tab 补全（原版 + 模组，全部带命名空间）。 */
    static final SuggestionProvider<CommandSourceStack> ITEM_SUGGESTIONS = (ctx, builder) ->
        SharedSuggestionProvider.suggest(
            BuiltInRegistries.ITEM.keySet().stream()
                .map(ResourceLocation::toString)
                .sorted()
                .collect(Collectors.toList()),
            builder);

    /** 下达合成任务（居民 = 离玩家最近的那个）。返回 1 = 成功下达。 */
    static int start(CommandContext<CommandSourceStack> ctx, int count) {
        ResidentEntity resident = nearestResident(ctx);
        if (resident == null) {
            return 0;
        }
        Item item = item(ctx);
        if (item == null) {
            return 0;
        }
        ResidentCraftTaskGoal goal = ResidentCraftTaskGoal.find(resident);
        if (goal == null) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.craft.no_goal"));
            return 0;
        }
        if (goal.hasTask()) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.craft.busy",
                resident.getDisplayName()));
            return 0;
        }
        ServerPlayer requester = ctx.getSource().getPlayer();
        goal.request(item, count, requester);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.worldplayers.craft.started",
            resident.getDisplayName(), new ItemStack(item).getHoverName(), count), true);
        return 1;
    }

    /** 只推演不执行：打印步骤表 + 材料缺口。 */
    static int planOnly(CommandContext<CommandSourceStack> ctx) {
        ResidentEntity resident = nearestResident(ctx);
        if (resident == null) {
            return 0;
        }
        Item item = item(ctx);
        if (item == null) {
            return 0;
        }
        if (!(resident.level() instanceof ServerLevel level)) {
            return 0;
        }
        Component name = new ItemStack(item).getHoverName();
        List<ResidentCrafting.Step> plan = ResidentCrafting.plan(level, resident,
            stack -> stack.is(item), 1, ResidentCrafting.DEFAULT_DEPTH, ResidentCrafting.GRID_WORKBENCH);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.worldplayers.craft.plan.header",
            resident.getDisplayName(), name), false);
        if (plan.isEmpty()) {
            List<CraftShortfall.Missing> missing = CraftShortfall.of(level, resident, item, 1,
                ResidentCrafting.GRID_WORKBENCH);
            if (missing.isEmpty()) {
                ctx.getSource().sendSuccess(() -> Component.translatable(
                    "command.worldplayers.craft.no_recipe", resident.getDisplayName(), name), false);
            } else {
                StringBuilder builder = new StringBuilder();
                for (CraftShortfall.Missing entry : missing) {
                    if (builder.length() > 0) {
                        builder.append("、");
                    }
                    builder.append(new ItemStack(entry.item()).getHoverName().getString())
                        .append(" ×").append(entry.count());
                }
                String text = builder.toString();
                ctx.getSource().sendSuccess(() -> Component.translatable(
                    "command.worldplayers.craft.fail_missing", resident.getDisplayName(),
                    Component.literal(text)), false);
            }
            return 0;
        }
        for (int i = 0; i < plan.size(); i++) {
            final int number = i + 1;
            ResidentCrafting.Step step = plan.get(i);
            String line = number + ". " + step.recipe().id() + " -> "
                + step.result().getHoverName().getString() + " ×" + step.result().getCount()
                + (step.needsWorkbench() ? " [3x3]" : "");
            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        ctx.getSource().sendSuccess(() -> Component.translatable("command.worldplayers.craft.plan.station",
            ResidentCrafting.needsWorkbench(plan)
                ? Component.translatable("command.worldplayers.craft.plan.station.yes")
                : Component.translatable("command.worldplayers.craft.plan.station.no"),
            CraftStation.REACH_BLOCKS), false);
        return plan.size();
    }

    // ------------------------------------------------------------------

    private static ResidentEntity nearestResident(CommandContext<CommandSourceStack> ctx) {
        Entity source = ctx.getSource().getEntity();
        if (!(source instanceof Player player)) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.mood.no_player"));
            return null;
        }
        ResidentEntity target = player.level()
            .getEntitiesOfClass(ResidentEntity.class, player.getBoundingBox().inflate(SEARCH_RANGE),
                ResidentEntity::isAlive)
            .stream()
            .min(java.util.Comparator.comparingDouble(resident -> resident.distanceToSqr(player)))
            .orElse(null);
        if (target == null) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.craft.resident_not_found"));
        }
        return target;
    }

    private static Item item(CommandContext<CommandSourceStack> ctx) {
        ResourceLocation id = ResourceLocationArgument.getId(ctx, "item");
        if (!BuiltInRegistries.ITEM.containsKey(id)) {
            ctx.getSource().sendFailure(Component.translatable("command.worldplayers.craft.item_unknown", id.toString()));
            return null;
        }
        return BuiltInRegistries.ITEM.get(id);
    }

    private WPCraftCommand() {
    }
}
