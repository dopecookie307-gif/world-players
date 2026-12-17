package com.worldplayers.server;

import com.worldplayers.data.BaseData;
import com.worldplayers.domain.service.BaseService;
import com.worldplayers.resident.ResidentChat;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * 独立工作方块的登记 / 取消登记 / 被破坏提示（基地阶段 1，0.3.4alpha4）。
 *
 * <p>登记表存 {@link BaseData}；变化后用 {@link BaseService#syncAll} 广播新快照。
 * 破坏提示走 {@link ResidentChat#announce}（全服系统消息，不是居民说话）。</p>
 */
public final class BaseActions {

    public static void handle(ServerPlayer player, int action, BlockPos pos) {
        if (pos == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        if (level != player.server.overworld()) {
            player.displayClientMessage(Component.translatable("chat.worldplayers.base.overworld_only")
                .withStyle(ChatFormatting.RED), false);
            return;
        }
        BaseData data = BaseData.get(level);
        if (action == com.worldplayers.network.BaseRegisterPayload.UNREGISTER) {
            String removed = data.remove(pos);
            if (removed != null) {
                player.displayClientMessage(Component.translatable("chat.worldplayers.base.unregistered",
                    blockName(removed)), false);
                BaseService.syncAll(player.server);
            }
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (!BaseService.isWorkBlock(state)) {
            player.displayClientMessage(Component.translatable("chat.worldplayers.base.not_work")
                .withStyle(ChatFormatting.RED), false);
            return;
        }
        WorkZone owner = baseAt(level, pos);
        if (owner != null) {
            player.displayClientMessage(Component.translatable("chat.worldplayers.base.in_base",
                owner.name()), false);
            return;
        }
        if (data.blockAt(pos) != null) {
            player.displayClientMessage(Component.translatable("chat.worldplayers.base.already"), false);
            return;
        }
        String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        data.register(pos, blockId);
        player.displayClientMessage(Component.translatable("chat.worldplayers.base.registered",
            blockName(blockId), pos.getX() + ", " + pos.getY() + ", " + pos.getZ()), false);
        BaseService.syncAll(player.server);
    }

    /** 已登记方块被破坏 → 全服提示（含坐标与方块名）。 */
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (level != level.getServer().overworld()) {
            return;
        }
        BaseData data = BaseData.get(level);
        String blockId = data.blockAt(event.getPos());
        if (blockId == null) {
            return;
        }
        data.remove(event.getPos());
        BlockPos pos = event.getPos();
        ResidentChat.announce(level, Component.translatable("chat.worldplayers.base.block_broken",
            pos.getX(), pos.getY(), pos.getZ(), blockName(blockId)));
        BaseService.syncAll(level.getServer());
    }

    private static WorkZone baseAt(ServerLevel level, BlockPos pos) {
        for (WorkZone zone : WorkZoneData.get(level).zones()) {
            if (zone.isBase() && zone.containsBlock(pos)) {
                return zone;
            }
        }
        return null;
    }

    private static Component blockName(String blockId) {
        Block block = BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.tryParse(blockId));
        if (block == null || block == net.minecraft.world.level.block.Blocks.AIR) {
            return Component.literal(blockId);
        }
        return new ItemStack(block).getHoverName();
    }

    private BaseActions() {
    }
}
