package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端 → 客户端：基地内容快照（基地阶段 2，0.3.4alpha4）。
 *
 * <p>包含每个基地的容器物品汇总（图标栈 + 总数量）、容器 / 工作方块统计、是否完整；
 * 以及独立工作方块登记表。打开手册 / 登记 / 破坏 / 区域保存后刷新。</p>
 */
public record BaseSyncPayload(List<ZoneSummary> zones, List<Standalone> standalone)
        implements CustomPacketPayload {

    public record ItemLine(ItemStack stack, int total) {
    }

    public record BlockLine(String blockId, int count) {
    }

    public record ZoneSummary(String zoneKey, List<ItemLine> items, List<BlockLine> containers,
                              List<BlockLine> works, boolean complete) {
    }

    public record Standalone(BlockPos pos, String blockId) {
    }

    public static final CustomPacketPayload.Type<BaseSyncPayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("base_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BaseSyncPayload> STREAM_CODEC =
        new StreamCodec<>() {
            @Override
            public BaseSyncPayload decode(RegistryFriendlyByteBuf buf) {
                int zoneCount = buf.readVarInt();
                List<ZoneSummary> zones = new ArrayList<>(zoneCount);
                for (int i = 0; i < zoneCount; i++) {
                    String zoneKey = buf.readUtf();
                    int itemCount = buf.readVarInt();
                    List<ItemLine> items = new ArrayList<>(itemCount);
                    for (int j = 0; j < itemCount; j++) {
                        ItemStack stack = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
                        items.add(new ItemLine(stack, buf.readVarInt()));
                    }
                    int containerCount = buf.readVarInt();
                    List<BlockLine> containers = new ArrayList<>(containerCount);
                    for (int j = 0; j < containerCount; j++) {
                        containers.add(new BlockLine(buf.readUtf(), buf.readVarInt()));
                    }
                    int workCount = buf.readVarInt();
                    List<BlockLine> works = new ArrayList<>(workCount);
                    for (int j = 0; j < workCount; j++) {
                        works.add(new BlockLine(buf.readUtf(), buf.readVarInt()));
                    }
                    zones.add(new ZoneSummary(zoneKey, items, containers, works, buf.readBoolean()));
                }
                int standaloneCount = buf.readVarInt();
                List<Standalone> standalone = new ArrayList<>(standaloneCount);
                for (int i = 0; i < standaloneCount; i++) {
                    standalone.add(new Standalone(BlockPos.STREAM_CODEC.decode(buf), buf.readUtf()));
                }
                return new BaseSyncPayload(zones, standalone);
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, BaseSyncPayload payload) {
                buf.writeVarInt(payload.zones().size());
                for (ZoneSummary zone : payload.zones()) {
                    buf.writeUtf(zone.zoneKey());
                    buf.writeVarInt(zone.items().size());
                    for (ItemLine line : zone.items()) {
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, line.stack().copyWithCount(1));
                        buf.writeVarInt(line.total());
                    }
                    buf.writeVarInt(zone.containers().size());
                    for (BlockLine line : zone.containers()) {
                        buf.writeUtf(line.blockId());
                        buf.writeVarInt(line.count());
                    }
                    buf.writeVarInt(zone.works().size());
                    for (BlockLine line : zone.works()) {
                        buf.writeUtf(line.blockId());
                        buf.writeVarInt(line.count());
                    }
                    buf.writeBoolean(zone.complete());
                }
                buf.writeVarInt(payload.standalone().size());
                for (Standalone entry : payload.standalone()) {
                    BlockPos.STREAM_CODEC.encode(buf, entry.pos());
                    buf.writeUtf(entry.blockId());
                }
            }
        };

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BaseSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> com.worldplayers.client.BaseStore.set(payload.zones(), payload.standalone()));
    }
}
