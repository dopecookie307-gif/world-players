package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentChat;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.project.ProjectQueue;
import com.worldplayers.resident.project.ProjectRules;
import com.worldplayers.resident.project.ProjectStance;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 挖掘 / 填充工程（从 {@code ResidentWorkGoal} 原样拆出）：站在区域**外**的站位点上开工，
 * 按队列逐格挖 / 填，背包满或没方块就原地等。所有工程状态都在这里。
 */
final class ProjectWork {
    /** 工程站位查找失败后的重试间隔（tick）：每次查找要试几十条 createPath。 */
    private static final int PROJECT_STANCE_RETRY_TICKS = 20;

    private final ResidentWorkGoal goal;
    private final ResidentEntity resident;

    /** 工程站位点（区域外环的安全格，规格 5.2）。 */
    @Nullable
    private BlockPos projectStance;
    /** 这一轮是否已经「开工」：到达站位 / 中断返回后要重建队列。 */
    private boolean workStarted;
    /** 工程喊话冷却（缺工具 / 缺方块 / 没站位共用 30 秒）。 */
    private int projectChatCd;
    /** 工程站位查找冷却（每次要试几十条 createPath，失败后 1 秒再试，别每 tick 全扫）。 */
    private int projectStanceCd;
    /** 上一次推进度包的游戏时间（节流 5 秒）。 */
    private long lastProgressTick;
    /** 队列暂时没格可领（被同区域别人领了）时的重试倒计时，别每 tick 全扫一遍。 */
    private int projectRetryCd;

    ProjectWork(ResidentWorkGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
    }

    void reset() {
        this.projectStance = null;
        this.workStarted = false;
        this.projectChatCd = 0;
        this.projectStanceCd = 0;
        this.lastProgressTick = 0L;
        // projectRetryCd 原 start() 不清（保留上一次的值），这里同样不动
    }

    /** 卡方块自救：本 tick 的站位作废（下一 tick 重新找）。 */
    void resetStance() {
        this.projectStance = null;
    }

    /** 停止工作：放掉领取的格子，下一轮重新排队（规格 5.6）。 */
    void releaseAll() {
        if (this.goal.zone != null && this.goal.zone.isProject()) {
            ProjectQueue.get(this.goal.zone).releaseAll(this.resident.getUUID());
        }
        this.projectStance = null;
        this.workStarted = false;
    }

    /**
     * 工程主流程：**站在区域外**的站位点上、够得着里面每一格（规格 5.2、5.3）。
     *
     * <p>到站位 = 一次开工（重建队列 + 重扫进度）；没在跑 / 没方块时 goal 会被结束。</p>
     */
    void tick(ServerLevel level) {
        WorkZone zone = this.goal.zone;
        if (zone == null) {
            return;
        }
        if (this.goal.toolSearchCd > 0) {
            this.goal.toolSearchCd--;
        }
        if (this.projectChatCd > 0) {
            this.projectChatCd--;
        }
        if (this.projectRetryCd > 0) {
            this.projectRetryCd--;
        }

        // 员工被划进区域里 / 站在区域顶面 / 被别的东西带进施工区：先送出到外圈安全站位
        // （2026-12-12 主人要求：挖掘 / 填充员工至少停在外围 1 格，不许踩进施工区）
        if (zone.containsBody(this.resident) || zone.isOnTopOf(this.resident)) {
            BlockPos out = ProjectStance.find(level, zone, this.resident,
                this.takenStances(level, zone));
            if (out != null) {
                this.goal.hardStop();
                this.resident.teleportTo(out.getX() + 0.5D, out.getY(), out.getZ() + 0.5D);
                this.resident.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                this.projectStance = out;
                this.projectStanceCd = 0;
                this.workStarted = false;
                this.goal.applyMode(ResidentJobs.workJobFor(zone.type()), "");
                return;
            }
        }

        // 站位丢了（被打断 / 被占 / 地形变了）就重找。查找要试几十条 createPath：
        // 失败后等 1 秒再试，避免每 tick 全扫（2026-12-13 主人实测卡顿 / 站在锚点不动）。
        boolean stanceLost = this.projectStance == null
            || !ResidentEntity.isSafeStand(level, this.projectStance);
        if (stanceLost && this.projectStanceCd > 0) {
            this.projectStanceCd--;
            this.projectStance = null;
            this.goal.applyMode(ResidentJobs.workJobFor(zone.type()), "");
            return;
        }
        if (stanceLost) {
            this.projectStanceCd = PROJECT_STANCE_RETRY_TICKS;
            this.projectStance = ProjectStance.find(level, zone, this.resident,
                this.takenStances(level, zone));
            if (this.projectStance == null) {
                this.goal.hardStop();
                this.goal.applyMode(ResidentJobs.workJobFor(zone.type()), "");
                if (this.projectChatCd <= 0) {
                    this.projectChatCd = ResidentWorkGoal.TOOL_SEARCH_CD;
                    ResidentChat.say(level, this.resident,
                        Component.translatable("chat.worldplayers.project.no_stand"));
                }
                return;
            }
            this.projectStanceCd = 0;
            this.workStarted = false;
        }

        BlockPos stance = this.projectStance;
        double distance = this.resident.distanceToSqr(
            stance.getX() + 0.5D, stance.getY(), stance.getZ() + 0.5D);
        if (distance > 2.25D) {
            // 还没到站位：显示「通勤 + 区域名」、走心情 / 体力档速度
            // （2026-12-13 主人：去远处挖掘区时显示「挖掘工」且悠哉，像没在上班）
            this.resident.applyTravelSpeed();
            this.goal.applyMode(ResidentJobs.COMMUTE, zone.name());
            if (this.resident.getNavigation().isDone()) {
                this.goal.moveTo(
                    stance.getX() + 0.5D, stance.getY(), stance.getZ() + 0.5D, 1.0D);
            }
            return;
        }
        // 已经找到安全落脚点 = 已经在上班：工程区本身是禁行区，员工**永远站在区域外**，
        // 以前走到站位之前一路显示「通勤 + 区域名」，看起来像没开工（2026-11-22 主人要求改）。
        this.goal.applyMode(ResidentJobs.workJobFor(zone.type()), "");
        this.goal.hardStop();

        ProjectQueue queue = ProjectQueue.get(zone);
        if (!this.workStarted) {
            // 抵达站位 / 从任何中断返回 / 换到新工具 / 处理掉最后一格 → 视为一次开工
            queue.rebuild(level, zone);
            this.workStarted = true;
            this.goal.bagPaused = false;
            this.goal.bagCheckCd = 0;
            this.pushProgress(level, zone, queue, true);
        }
        if (zone.isMine()) {
            this.tickMine(level);
        } else {
            this.tickFill(level);
        }
    }

    /** 同区域其他员工的脚下方块（站位避让用）。 */
    private java.util.Set<BlockPos> takenStances(ServerLevel level, WorkZone zone) {
        java.util.Set<BlockPos> taken = new java.util.HashSet<>();
        for (String id : zone.employees()) {
            if (id == null || id.isEmpty() || id.equals(this.resident.getUUID().toString())) {
                continue;
            }
            try {
                if (level.getEntity(java.util.UUID.fromString(id)) instanceof ResidentEntity other
                        && !other.isRemoved()) {
                    taken.add(other.blockPosition());
                }
            } catch (IllegalArgumentException ignored) {
                // 坏的 UUID 直接跳过
            }
        }
        return taken;
    }

    /**
     * 挖掘主循环（规格 5.4）：按队列逐格挖，掉落直接进背包；
     * **背包满用树场同款局部暂停**。
     */
    private void tickMine(ServerLevel level) {
        WorkZone zone = this.goal.zone;
        ProjectQueue queue = ProjectQueue.get(zone);

        if (this.goal.bagPaused) {
            this.goal.handleBagFull(ResidentJobs.MINER_BAG_FULL);
            if (--this.goal.bagCheckCd <= 0) {
                this.goal.bagCheckCd = ResidentWorkGoal.BAG_CHECK_CD;
                BlockPos next = queue.nextFor(this.resident.getUUID());
                if (next == null) {
                    queue.releaseAll(this.resident.getUUID());
                    if (!ProjectQueue.anyLeft(level, zone)) {
                        this.completeProject(level, zone);
                        return;
                    }
                    queue.forceRebuild(level, zone);
                } else if (this.hasRoomFor(level, next)) {
                    queue.release(next);
                    this.goal.bagPaused = false;
                    this.workStarted = false;
                } else {
                    queue.release(next);
                }
            }
            return;
        }

        if (this.goal.laborCooldown > 0) {
            return;
        }
        BlockPos pos = queue.nextFor(this.resident.getUUID());
        if (pos == null) {
            this.finishOrWait(level, zone, queue);
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (!ProjectRules.isDiggable(level, pos)) {
            // 已经被别人挖了 / 是空气或液体：这格算过
            queue.markDone(pos);
            return;
        }

        ProjectRules.ToolKind kind = ProjectRules.toolFor(state);
        boolean hasTool = kind != ProjectRules.ToolKind.NONE && this.hasProjectTool(kind);
        if (ProjectRules.required(kind) && !hasTool) {
            // 没工具：停下喊话（30 秒 CD），不跳过、不卡死
            queue.release(pos);
            this.goal.applyMode(ResidentJobs.MINER_PAUSED, "");
            if (this.projectChatCd <= 0) {
                this.projectChatCd = ResidentWorkGoal.TOOL_SEARCH_CD;
                ResidentChat.say(level, this.resident,
                    Component.translatable(ProjectRules.missingToolKey(kind),
                        state.getBlock().getName()));
            }
            return;
        }
        if (hasTool) {
            this.resident.inventory().holdInMainHand(ProjectRules.matcher(kind));
        }
        ItemStack tool = this.resident.getMainHandItem();
        List<ItemStack> drops = Block.getDrops(state, level, pos, null, this.resident, tool);
        if (!this.goal.canAcceptAll(drops)) {
            // 背包满：放掉这一格、原地站着，5 秒探一次
            queue.release(pos);
            this.goal.bagPaused = true;
            this.goal.bagCheckCd = ResidentWorkGoal.BAG_CHECK_CD;
            this.goal.handleBagFull(ResidentJobs.MINER_BAG_FULL);
            if (this.projectChatCd <= 0) {
                this.projectChatCd = ResidentWorkGoal.TOOL_SEARCH_CD;
                ResidentChat.say(level, this.resident,
                    Component.translatable("chat.worldplayers.project.bag_full",
                        state.getBlock().getName()));
            }
            return;
        }

        // 方块实体的内容物直接掉地上（规格 5.4），方块本体掉落进背包
        if (level.getBlockEntity(pos) instanceof net.minecraft.world.Container container) {
            net.minecraft.world.Containers.dropContents(level, pos, container);
        }
        this.resident.swing(InteractionHand.MAIN_HAND, true);
        level.playSound(null, pos, state.getSoundType().getBreakSound(), SoundSource.BLOCKS,
            1.0F, 1.0F);
        level.levelEvent(2001, pos, Block.getId(state));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        for (ItemStack drop : drops) {
            if (drop.isEmpty()) {
                continue;
            }
            ItemStack rest = this.resident.inventory().addItem(drop);
            if (!rest.isEmpty()) {
                this.resident.spawnAtLocation(rest);
            }
        }
        this.resident.setStamina(this.resident.stamina()
            - ResidentWorkGoal.staminaCost(this.resident, ResidentWorkGoal.STAMINA_PER_LABOR));
        if (hasTool) {
            ResidentWorkGoal.hurtTool(this.resident, tool);
        }
        int cooldown = ResidentWorkGoal.laborCooldown(this.resident);
        // 泥沙类有铲 → 2 倍速（冷却减半）
        if (kind == ProjectRules.ToolKind.SHOVEL && hasTool) {
            cooldown = Math.max(1, cooldown / 2);
        }
        this.goal.laborCooldown = cooldown;
        queue.markDone(pos);
        this.pushProgress(level, zone, queue, false);
    }

    /** 填充主循环（规格 5.5）：从背包取方块，逐格填；缺方块停下喊话。 */
    private void tickFill(ServerLevel level) {
        WorkZone zone = this.goal.zone;
        Block target = ProjectRules.blockById(zone.projectBlock());
        BlockItem item = ProjectRules.blockItemOf(target);
        ProjectQueue queue = ProjectQueue.get(zone);
        if (target == null || item == null) {
            return;
        }
        if (this.goal.laborCooldown > 0) {
            return;
        }
        // 通用「缺方块」暂停（阶段 B）：原地站着，每 100 tick 看一次背包里有没有方块
        if (this.goal.bagPaused) {
            this.goal.handleBagFull(ResidentJobs.FILLER_PAUSED);
            if (--this.goal.bagCheckCd <= 0) {
                this.goal.bagCheckCd = ResidentWorkGoal.BAG_CHECK_CD;
                if (this.countItem(item) >= 1) {
                    this.goal.bagPaused = false;
                    // 视为一次开工：重扫队列（地形可能被玩家改过）
                    this.workStarted = false;
                } else if (!ProjectQueue.anyLeft(level, zone)) {
                    this.completeProject(level, zone);
                }
            }
            return;
        }
        BlockPos pos = queue.nextFor(this.resident.getUUID());
        // 2026-11-22 修：**先看队列还有没有格**。以前先判「背包里没有目标方块」，
        // 最后一块填完、方块正好用完时就会一直挂在「填充工（缺少方块）」上，永远走不到完工删区。
        if (pos == null) {
            this.finishOrWait(level, zone, queue);
            return;
        }
        if (this.countItem(item) < 1) {
            queue.release(pos);
            this.goal.bagPaused = true;
            this.goal.bagCheckCd = ResidentWorkGoal.BAG_CHECK_CD;
            this.goal.handleBagFull(ResidentJobs.FILLER_PAUSED);
            if (this.projectChatCd <= 0) {
                this.projectChatCd = ResidentWorkGoal.TOOL_SEARCH_CD;
                ResidentChat.say(level, this.resident,
                    Component.translatable("chat.worldplayers.project.out_of_block",
                        target.getName()));
            }
            return;
        }
        if (!ProjectRules.isFillable(level, pos, target)) {
            queue.markDone(pos);
            return;
        }
        BlockState placement = target.defaultBlockState();
        if (!placement.canSurvive(level, pos)) {
            // 摆不上去（花需要泥土、门需要支撑…）：跳过这一格
            queue.markDone(pos);
            com.worldplayers.WorldPlayers.LOGGER.debug(
                "fill target {} cannot survive at {}", target, pos);
            return;
        }
        if (!this.resident.inventory().holdInMainHand(stack -> stack.is(item))) {
            queue.release(pos);
            this.goal.handleBagFull(ResidentJobs.FILLER_PAUSED);
            return;
        }
        this.resident.swing(InteractionHand.MAIN_HAND, true);
        level.setBlock(pos, placement, 3);
        level.playSound(null, pos, placement.getSoundType().getPlaceSound(), SoundSource.BLOCKS,
            1.0F, 1.0F);
        this.resident.getMainHandItem().shrink(1);
        this.resident.inventory().setChanged();
        this.resident.setStamina(this.resident.stamina()
            - ResidentWorkGoal.staminaCost(this.resident, ResidentWorkGoal.STAMINA_PER_LABOR));
        this.goal.laborCooldown = ResidentWorkGoal.laborCooldown(this.resident);
        queue.markDone(pos);
        this.pushProgress(level, zone, queue, false);
    }

    /** 队列干了：有剩下的就重扫（水流 / 玩家改动 / 别人正领着），全清完就完工。 */
    private void finishOrWait(ServerLevel level, WorkZone zone, ProjectQueue queue) {
        if (ProjectQueue.anyLeft(level, zone)) {
            // 别人正领着剩下的格子时别每 tick 全扫一遍
            if (this.projectRetryCd > 0) {
                return;
            }
            this.projectRetryCd = 40;
            queue.forceRebuild(level, zone);
            this.workStarted = true;
            this.pushProgress(level, zone, queue, true);
            return;
        }
        this.completeProject(level, zone);
    }

    /** 背包里有没有这种工具（主手 + 快捷栏 + 主背包）。 */
    private boolean hasProjectTool(ProjectRules.ToolKind kind) {
        ResidentInventory inventory = this.resident.inventory();
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            if (ProjectRules.matcher(kind).test(inventory.getItem(slot))) {
                return true;
            }
        }
        return false;
    }

    /** 背包里这种物品的总数量。 */
    private int countItem(Item item) {
        ResidentInventory inventory = this.resident.inventory();
        int count = 0;
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /** 这一格挖出来的东西塞不塞得下（背包满探测用）。 */
    private boolean hasRoomFor(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!ProjectRules.isDiggable(level, pos)) {
            return true;
        }
        return this.goal.canAcceptAll(Block.getDrops(state, level, pos, null, this.resident,
            this.resident.getMainHandItem()));
    }

    /**
     * 完工（规格 7）：删区域 + 广播 + 正中心顶部一枚烟花 + 第一个在场员工说一句。
     *
     * <p>删除是原子的：多人同时处理最后一格时，后到者发现区域没了直接退出。</p>
     */
    private void completeProject(ServerLevel level, WorkZone zone) {
        WorkZoneData data = WorkZoneData.get(level);
        WorkZone current = data.findByKey(zone.key());
        if (current == null || !current.isProject()) {
            return;
        }
        data.remove(current.name(), current.origin());
        ProjectQueue.invalidate(current.key());
        for (net.minecraft.server.level.ServerPlayer online
                : level.getServer().getPlayerList().getPlayers()) {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(online,
                new com.worldplayers.network.ZoneListPayload(data.zones()));
        }
        this.spawnFirework(level, current);
        ResidentEntity speaker = this.firstOnlineEmployee(level, current);
        Component typeName = Component.translatable("gui.worldplayers.zone.type." + current.type());
        // 2026-12-12 主人：完工播报里带上玩家给区域起的名字（「的」后面、类型前面）
        ResidentChat.say(level, speaker == null ? this.resident : speaker,
            Component.translatable("chat.worldplayers.project.finished",
                current.origin().getX(), current.origin().getY(), current.origin().getZ(),
                current.name(), typeName));
        // 0.3.4alpha9 阶段 4：挖掘工完工后追加一次「前往仓库存取」的日程（强制的，区域已经删了）
        if (current.isMine()) {
            ResidentBaseAccessGoal access = ResidentBaseAccessGoal.find(this.resident);
            WorkZone base = com.worldplayers.domain.service.BaseAccessTracker.nearestBase(level, current);
            if (access != null && base != null) {
                access.request(base, true);
            }
        }
        this.projectStance = null;
        this.workStarted = false;
        this.goal.bagPaused = false;
    }

    /** 正中心顶部放一枚烟花（随机颜色，不带伤害要求）。 */
    private void spawnFirework(ServerLevel level, WorkZone zone) {
        double x = (zone.min().getX() + zone.max().getX()) / 2.0D + 0.5D;
        double z = (zone.min().getZ() + zone.max().getZ()) / 2.0D + 0.5D;
        double y = zone.max().getY() + 1.0D;
        ItemStack rocket = new ItemStack(net.minecraft.world.item.Items.FIREWORK_ROCKET);
        int color = this.resident.getRandom().nextInt(0x1000000);
        net.minecraft.world.item.component.FireworkExplosion.Shape[] shapes =
            net.minecraft.world.item.component.FireworkExplosion.Shape.values();
        net.minecraft.world.item.component.FireworkExplosion explosion =
            new net.minecraft.world.item.component.FireworkExplosion(
                shapes[this.resident.getRandom().nextInt(shapes.length)],
                it.unimi.dsi.fastutil.ints.IntList.of(color),
                it.unimi.dsi.fastutil.ints.IntList.of(),
                true, true);
        rocket.set(net.minecraft.core.component.DataComponents.FIREWORKS,
            new net.minecraft.world.item.component.Fireworks(1, List.of(explosion)));
        level.addFreshEntity(new net.minecraft.world.entity.projectile.FireworkRocketEntity(
            level, x, y, z, rocket));
    }

    /** 区域员工里第一个在线的（完工喊话的人）；都不在线 → null。 */
    @Nullable
    private ResidentEntity firstOnlineEmployee(ServerLevel level, WorkZone zone) {
        for (String id : zone.employees()) {
            if (id == null || id.isEmpty()) {
                continue;
            }
            try {
                if (level.getEntity(java.util.UUID.fromString(id)) instanceof ResidentEntity resident) {
                    return resident;
                }
            } catch (IllegalArgumentException ignored) {
                // 坏的 UUID 直接跳过
            }
        }
        return null;
    }

    /** 进度包：5 秒节流（规格 6），顺手把 done 写回存档（重启后进度还在）。 */
    private void pushProgress(ServerLevel level, WorkZone zone, ProjectQueue queue, boolean force) {
        long now = level.getGameTime();
        if (!force && now - this.lastProgressTick < 5L) {
            return;
        }
        this.lastProgressTick = now;
        int done = (int) Math.min(Integer.MAX_VALUE, queue.done());
        WorkZoneData data = WorkZoneData.get(level);
        WorkZone current = data.findByKey(zone.key());
        if (current != null && current.projectDone() != done) {
            data.add(current.withProjectDone(done));
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToAllPlayers(
            new com.worldplayers.network.ZoneProjectProgressPayload(
                zone.key(), queue.done(), queue.total()));
    }
}
