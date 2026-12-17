package com.worldplayers.network;

import com.worldplayers.WorldPlayers;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 服务端 → 客户端：物品允许策略快照（登录 / 打开页面 / 有人保存后广播）。 */
public record ItemAllowanceSyncPayload(boolean itemWhitelist, List<String> itemIds,
                                       boolean foodWhitelist, List<String> foodIds)
        implements CustomPacketPayload {

    public ItemAllowanceSyncPayload {
        itemIds = List.copyOf(itemIds);
        foodIds = List.copyOf(foodIds);
    }

    public static final CustomPacketPayload.Type<ItemAllowanceSyncPayload> TYPE =
        new CustomPacketPayload.Type<>(WorldPlayers.id("item_allowance_sync"));

    public static final StreamCodec<FriendlyByteBuf, ItemAllowanceSyncPayload> STREAM_CODEC =
        new StreamCodec<>() {
            @Override
            public ItemAllowanceSyncPayload decode(FriendlyByteBuf buf) {
                boolean itemWhitelist = buf.readBoolean();
                List<String> itemIds = readIds(buf);
                boolean foodWhitelist = buf.readBoolean();
                List<String> foodIds = readIds(buf);
                return new ItemAllowanceSyncPayload(itemWhitelist, itemIds, foodWhitelist, foodIds);
            }

            @Override
            public void encode(FriendlyByteBuf buf, ItemAllowanceSyncPayload payload) {
                buf.writeBoolean(payload.itemWhitelist());
                writeIds(buf, payload.itemIds());
                buf.writeBoolean(payload.foodWhitelist());
                writeIds(buf, payload.foodIds());
            }
        };

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static List<String> readIds(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        List<String> out = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            out.add(buf.readUtf());
        }
        return out;
    }

    static void writeIds(FriendlyByteBuf buf, List<String> ids) {
        buf.writeVarInt(ids.size());
        for (String id : ids) {
            buf.writeUtf(id);
        }
    }

    public static void handle(ItemAllowanceSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> com.worldplayers.client.ItemAllowanceStore.set(
            payload.itemWhitelist(), payload.itemIds(), payload.foodWhitelist(), payload.foodIds()));
    }
}
