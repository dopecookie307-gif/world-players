package com.worldplayers.domain.service;

import com.worldplayers.data.BaseData;
import com.worldplayers.network.BaseSyncPayload;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 「基地」区域的内容扫描与汇总（基地阶段 2，0.3.4alpha4）。
 *
 * <h3>规则（25 号任务单 / 23 号设定）</h3>
 * <ul>
 *   <li>框选区域**自动收录**里面的容器与工作方块（不入库，按 {@code WorkZone} 边界现扫）；</li>
 *   <li>容器白名单：箱子 / 陷阱箱 / 木桶 / **模组容器**（非原版方块 + 方块接口是 {@code Container}）；
 *       **末影箱不算**；大箱子按实际方块数算（两格 = 2）；</li>
 *   <li>工作方块白名单：合成台、熔炉、高炉、烟熏炉、切石机、堆肥桶、**点燃的**营火；</li>
 *   <li>「基地内容」= 容器里的物品；**工作方块里的东西不算**（熔炉产物留给员工工作内容）；</li>
 *   <li>未加载的区块 **跳过** 并把结果标成「未完整」；</li>
 *   <li>全部基地的容器物品合计 = 「殖民地物品」。</li>
 * </ul>
 */
public final class BaseService {
    /** 一次扫描最多看多少格（超大的框选直接判「未完整」，防卡服务器）。 */
    public static final long MAX_SCAN_VOLUME = 1_000_000L;

    /** 基地详情里的一行方块统计（方块 × 数量）。 */
    public record BlockLine(Block block, int count) {
    }

    /** 汇总后的物品：图标栈（数量恒为 1）+ 总数量。 */
    public record ItemTotal(ItemStack stack, int total) {
    }

    /** 一次扫描的结果。{@code complete = false} 表示有区块未加载 / 体积过大。 */
    public record Contents(List<ItemTotal> items, List<BlockLine> containers,
                           List<BlockLine> works, boolean complete) {
    }

    // ------------------------------------------------------------------
    // 白名单判定
    // ------------------------------------------------------------------

    /** 工作方块白名单（25 号任务单定稿）。 */
    public static boolean isWorkBlock(BlockState state) {
        return state.is(Blocks.CRAFTING_TABLE)
            || state.is(Blocks.FURNACE)
            || state.is(Blocks.BLAST_FURNACE)
            || state.is(Blocks.SMOKER)
            || state.is(Blocks.STONECUTTER)
            || state.is(Blocks.COMPOSTER)
            || (state.is(Blocks.CAMPFIRE) && state.getValue(CampfireBlock.LIT));
    }

    /**
     * 容器白名单：箱子 / 陷阱箱 / 木桶 / 模组容器；**末影箱不算**。
     *
     * <p>模组容器走「非原版方块 + 方块接口是 {@code Container}」；原版的漏斗等不算（不在白名单里）。</p>
     */
    public static boolean isContainerBlock(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.is(Blocks.ENDER_CHEST) || isWorkBlock(state)) {
            return false;
        }
        if (state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST) || state.is(Blocks.BARREL)) {
            return true;
        }
        if (!"minecraft".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())) {
            return level.getBlockEntity(pos) instanceof Container;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 扫描
    // ------------------------------------------------------------------

    /** 扫一个基地区域：容器物品汇总 + 容器方块统计 + 工作方块统计。 */
    public static Contents scan(ServerLevel level, WorkZone zone) {
        if (zone == null || !zone.isBase()) {
            return new Contents(List.of(), List.of(), List.of(), true);
        }
        if (zone.volume() > MAX_SCAN_VOLUME) {
            return new Contents(List.of(), List.of(), List.of(), false);
        }
        Map<Block, Integer> containerCounts = new LinkedHashMap<>();
        Map<Block, Integer> workCounts = new LinkedHashMap<>();
        List<ItemStack> stacks = new ArrayList<>();
        boolean complete = true;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = zone.min().getX(); x <= zone.max().getX(); x++) {
            for (int y = zone.min().getY(); y <= zone.max().getY(); y++) {
                for (int z = zone.min().getZ(); z <= zone.max().getZ(); z++) {
                    pos.set(x, y, z);
                    if (!level.hasChunkAt(pos)) {
                        complete = false;
                        continue;
                    }
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }
                    if (isWorkBlock(state)) {
                        workCounts.merge(state.getBlock(), 1, Integer::sum);
                        continue;
                    }
                    if (isContainerBlock(level, pos, state)) {
                        containerCounts.merge(state.getBlock(), 1, Integer::sum);
                        BlockEntity entity = level.getBlockEntity(pos);
                        if (entity instanceof Container container) {
                            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                                ItemStack stack = container.getItem(slot);
                                if (!stack.isEmpty()) {
                                    stacks.add(stack.copy());
                                }
                            }
                        }
                    }
                }
            }
        }
        return new Contents(aggregate(stacks), lines(containerCounts), lines(workCounts), complete);
    }

    /** 殖民地物品 = 所有基地容器物品合计（工作方块内容物不算）。 */
    public static List<ItemTotal> colonyItems(ServerLevel level) {
        List<ItemStack> stacks = new ArrayList<>();
        for (WorkZone zone : WorkZoneData.get(level).zones()) {
            if (!zone.isBase()) {
                continue;
            }
            Contents contents = scan(level, zone);
            for (ItemTotal total : contents.items()) {
                ItemStack stack = total.stack().copy();
                stack.setCount(total.total());
                stacks.add(stack);
            }
        }
        return aggregate(stacks);
    }

    private static List<ItemTotal> aggregate(List<ItemStack> stacks) {
        List<ItemTotal> out = new ArrayList<>();
        for (ItemStack stack : stacks) {
            boolean merged = false;
            for (int i = 0; i < out.size(); i++) {
                ItemTotal total = out.get(i);
                if (ItemStack.isSameItemSameComponents(total.stack(), stack)) {
                    out.set(i, new ItemTotal(total.stack(), total.total() + stack.getCount()));
                    merged = true;
                    break;
                }
            }
            if (!merged) {
                out.add(new ItemTotal(stack.copyWithCount(1), stack.getCount()));
            }
        }
        out.sort((a, b) -> Integer.compare(b.total(), a.total()));
        return out;
    }

    private static List<BlockLine> lines(Map<Block, Integer> counts) {
        List<BlockLine> out = new ArrayList<>(counts.size());
        for (Map.Entry<Block, Integer> entry : counts.entrySet()) {
            out.add(new BlockLine(entry.getKey(), entry.getValue()));
        }
        out.sort((a, b) -> Integer.compare(b.count(), a.count()));
        return out;
    }

    // ------------------------------------------------------------------
    // 取放接口（基地阶段 3，2026-12-15）—— 唯一对外入口
    // ------------------------------------------------------------------

    /** 基地区域内的容器坐标（已加载区块；末影箱 / 工作方块不算）。 */
    public static List<BlockPos> containerPositions(ServerLevel level, WorkZone zone) {
        return BaseContainerAccess.containers(level, zone);
    }

    /** 基地区域内装满水的炼药锅坐标。 */
    public static List<BlockPos> waterCauldronPositions(ServerLevel level, WorkZone zone) {
        return BaseContainerAccess.waterCauldrons(level, zone);
    }

    /** 可用于 3×3 合成的合成台：基地内任意合成台 + 已登记的独立合成台。 */
    public static List<BlockPos> craftingStationPositions(ServerLevel level, WorkZone zone) {
        return BaseContainerAccess.craftingStations(level, zone);
    }

    /** 某个坐标上的容器（不是白名单容器 / 未加载 → null）。 */
    public static Container containerAt(ServerLevel level, BlockPos pos) {
        return BaseContainerAccess.containerAt(level, pos);
    }

    /** 往容器里放，返回放不下的部分。 */
    public static ItemStack put(Container container, ItemStack offered) {
        return BaseContainerAccess.put(container, offered);
    }

    /** 从容器里取符合条件的最多 {@code maxCount} 个；取不到 → 空栈。 */
    public static ItemStack take(Container container, java.util.function.Predicate<ItemStack> filter,
                                 int maxCount) {
        return BaseContainerAccess.take(container, filter, maxCount);
    }

    // ------------------------------------------------------------------
    // 同步给客户端
    // ------------------------------------------------------------------

    /** 组装并发送一次完整快照给某个玩家（打开手册 / 登记 / 破坏 / 区域变更后调）。 */
    public static void syncTo(ServerPlayer player) {
        ServerLevel level = player.server.overworld();
        List<BaseSyncPayload.ZoneSummary> zones = new ArrayList<>();
        for (WorkZone zone : WorkZoneData.get(level).zones()) {
            if (!zone.isBase()) {
                continue;
            }
            Contents contents = scan(level, zone);
            List<BaseSyncPayload.ItemLine> items = new ArrayList<>(contents.items().size());
            for (ItemTotal total : contents.items()) {
                items.add(new BaseSyncPayload.ItemLine(total.stack(), total.total()));
            }
            zones.add(new BaseSyncPayload.ZoneSummary(zone.key(), items,
                blockLines(contents.containers()), blockLines(contents.works()), contents.complete()));
        }
        BaseData data = BaseData.get(level);
        List<BaseSyncPayload.Standalone> standalone = new ArrayList<>(data.standalone().size());
        for (Map.Entry<Long, String> entry : data.standalone().entrySet()) {
            standalone.add(new BaseSyncPayload.Standalone(BlockPos.of(entry.getKey()), entry.getValue()));
        }
        PacketDistributor.sendToPlayer(player, new BaseSyncPayload(zones, standalone));
    }

    /** 广播给所有在线玩家。 */
    public static void syncAll(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            syncTo(player);
        }
    }

    private static List<BaseSyncPayload.BlockLine> blockLines(List<BlockLine> lines) {
        List<BaseSyncPayload.BlockLine> out = new ArrayList<>(lines.size());
        for (BlockLine line : lines) {
            out.add(new BaseSyncPayload.BlockLine(BuiltInRegistries.BLOCK.getKey(line.block()).toString(),
                line.count()));
        }
        return out;
    }

    private BaseService() {
    }
}
