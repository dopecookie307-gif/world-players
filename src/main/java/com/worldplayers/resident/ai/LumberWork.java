package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.tree.TreeFarmGrid;
import com.worldplayers.resident.tree.TreeFarmIndex;
import com.worldplayers.resident.tree.TreeSpecies;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;

/**
 * 树场工作（从 {@code ResidentWorkGoal} 原样拆出）：有原木就砍、没有就种 / 清违规苗、都没有就踱步。
 * 本轮所有临时状态（领取 / 破坏节奏 / 待办目标 / 站位缓存）都在这里；黑名单与工具缓存在 goal。
 */
final class LumberWork {
    /** 原木每格的破坏间隔（规则 23）。 */
    private static final int LOG_BREAK_TICKS = 12;
    /** 树叶每格的破坏间隔（规则 23）。 */
    private static final int LEAF_BREAK_TICKS = 5;
    /** 砍一格原木扣的体力（规则 24，对得上「砍 16 组木头力竭」）。 */
    private static final float STAMINA_PER_LOG = 0.1F;
    /** 找不到树之后的重新扫描间隔（tick）。 */
    private static final int TREE_RETRY_CD = 20;
    /** 走到目标的时间上限（200 tick 还没到就放弃，换下一个）。 */
    private static final int WALK_TIMEOUT = 200;

    private final ResidentWorkGoal goal;
    private final ResidentEntity resident;
    private final TreeStands stands;

    /** 正在砍的那棵树：树干底 + 共享领取（多人平摊同一份剩余方块）。 */
    @Nullable
    private TreeFarmIndex.Claim lumberClaim;
    /** 每格破坏的间隔倒计时（原木 12 tick / 树叶 5 tick，规则 23）。 */
    private int breakCooldown;
    /** 当前要清掉的违规树苗。 */
    @Nullable
    private BlockPos pendingSapling;
    /** 当前要砍的树干底（走过去之前）。 */
    @Nullable
    private BlockPos pendingTree;
    /** 树干 / 树苗的站位缓存（第 9 轮：树场外扩找站位的中间结果）。 */
    @Nullable
    private BlockPos pendingStand;
    /** 站位缓存对应的目标方块（目标换了就重算）。 */
    @Nullable
    private BlockPos pendingStandFor;
    /** 当前要种的槽位（单株）或 2×2 组锚点。 */
    @Nullable
    private BlockPos pendingPlant;
    /** 走到目标已经花了多少 tick。 */
    private int pendingTicks;

    LumberWork(ResidentWorkGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
        this.stands = new TreeStands(goal);
    }

    /** 每次上班清掉上一轮的临时状态（领取由 stop / 离开区域单独释放）。 */
    void reset() {
        this.lumberClaim = null;
        this.breakCooldown = 0;
        this.pendingSapling = null;
        this.pendingTree = null;
        this.pendingStand = null;
        this.pendingStandFor = null;
        this.pendingPlant = null;
        this.pendingTicks = 0;
        this.treeRetryCd = 0;
    }

    /** 放掉所有临时目标（卡方块自救时用）。 */
    void clearPending() {
        this.pendingTree = null;
        this.pendingPlant = null;
        this.pendingSapling = null;
        this.pendingTicks = 0;
    }

    /** 放掉正在砍的树（离开区域 / 停止工作时用）。 */
    void abandonIfClaimed() {
        if (this.lumberClaim != null && this.goal.zone != null) {
            TreeFarmIndex.get(this.goal.zone).abandon(this.lumberClaim, this.resident.getUUID());
        }
        this.lumberClaim = null;
    }

    /**
     * 树场主循环（规则 18）：**有目标原木 → 砍；没有 → 种；都没有 → 踱步**。
     *
     * <p>每次只做一件事，做完重新判定（规则 18「一次只砍一棵，砍完重新判定」）。</p>
     */
    void tick(ServerLevel level) {
        TreeSpecies species = this.goal.zone.species();
        if (species == TreeSpecies.NONE) {
            // 树种 = 「无」：员工只在区域内踱步（规则 1）
            this.goal.wander(level);
            return;
        }
        TreeFarmIndex index = TreeFarmIndex.get(this.goal.zone);
        long now = level.getGameTime();
        index.tick(level, this.goal.zone, now);
        index.pruneClaims(now);

        // 背包满（规则 32）：停止工作、原地站立；状态仍是「伐木工」+ 暂停标记，每 5 秒探一次
        if (this.goal.bagPaused) {
            this.goal.handleBagFull(ResidentJobs.LUMBER_PAUSED);
            if (this.goal.tickBagPause(() -> TreeBags.hasBagRoom(this.resident, species))) {
                this.goal.bagPaused = false;
                // 视为一次开工：重扫一轮槽位/树清单，复工后按最新地形继续
                index.forceRescan();
            }
            return;
        }
        if (!TreeBags.hasBagRoom(this.resident, species)) {
            this.goal.bagPaused = true;
            this.goal.bagCheckCd = ResidentWorkGoal.BAG_CHECK_CD;
            this.goal.handleBagFull(ResidentJobs.LUMBER_PAUSED);
            this.abandonLumber(index);
            return;
        }

        // 正在砍一棵树 → 无限触及（规则 22），只按 12/5 tick 逐格破坏
        if (this.lumberClaim != null) {
            // 规则 25：必须持斧；动手前先确认（否则会把队列里的方块白白消耗掉）
            if (!this.resident.inventory().holdInMainHand(
                    stack -> stack.getItem() instanceof net.minecraft.world.item.AxeItem)) {
                this.abandonLumber(index);
                this.goal.ensureTool(ResidentWorkGoal.ToolNeed.AXE, level);
                return;
            }
            if (this.breakCooldown > 0) {
                this.breakCooldown--;
                return;
            }
            BlockPos next = index.nextBlock(this.lumberClaim, now);
            if (next == null) {
                this.finishLumber(level, index, species);
                return;
            }
            this.breakBlock(level, next, species);
            return;
        }

        if (this.goal.toolSearchCd > 0) {
            this.goal.toolSearchCd--;
        }
        // 违规树苗扫描节流（规则 16：区域级共享一份结果，这里只是「取」）
        if (this.pendingSapling == null) {
            if (this.goal.scanCooldown > 0) {
                this.goal.scanCooldown--;
            } else {
                this.goal.scanCooldown = ResidentWorkGoal.SCAN_COOLDOWN_MIN
                    + this.resident.getRandom().nextInt(
                        ResidentWorkGoal.SCAN_COOLDOWN_MAX - ResidentWorkGoal.SCAN_COOLDOWN_MIN + 1);
                this.pendingSapling = this.findViolation(index);
            }
        }

        // 1) 违规树苗先清（规则 16、17）
        if (this.pendingSapling != null) {
            if (!this.isStillSaplingTarget(level, this.pendingSapling, species)) {
                this.pendingSapling = null;
                return;
            }
            if (this.nearEnough(level, this.pendingSapling)) {
                this.clearSapling(level, this.pendingSapling, species);
                this.pendingSapling = null;
            } else {
                this.walkOrGiveUp(level, this.pendingSapling, true, () -> this.pendingSapling = null);
            }
            return;
        }

        // 2) 有目标原木 → 砍（原木由低到高由 TreeFarmGrid 排序保证）
        //
        // 树场**不再走到树干脚下**，站在工作区域（外扩 3 格）里就砍。
        // 砍树本来就是无限触及（规则 22），以前要求「走到树旁 + 4.5 格 + 视线」会：
        // ① 被树冠 / 树叶挡住时永远判定「没到」；② 为了贴近树干而钻进树叶里卡头。
        // 现在直接领取整棵树 → 从低到高逐格破坏，砍完（含树叶）再换下一棵。
        BlockPos treeBase = this.pendingTree != null ? this.pendingTree : this.findTreeBase(index, now);
        if (treeBase != null) {
            this.pendingTree = null;
            this.pendingTicks = 0;
            TreeFarmGrid.TreeBody body = TreeFarmGrid.findTree(level, species, treeBase);
            if (body == null) {
                this.goal.unreachable.add(treeBase);
                return;
            }
            TreeFarmIndex.Claim claim = index.claim(treeBase, body, now, this.resident.getUUID());
            if (claim == null) {
                // 别人 3 秒前就领走了，这棵不插队（规则 30），本 tick 换下一棵
                return;
            }
            this.resident.getNavigation().stop();
            this.lumberClaim = claim;
            this.breakCooldown = 0;
            return;
        }

        // 3) 没有原木 → 种（附近空槽位）
        if (this.pendingPlant != null || TreeBags.hasSapling(this.resident, species)) {
            BlockPos plant = this.pendingPlant != null
                ? this.pendingPlant : this.findPlantSlot(level, index, species);
            if (plant != null) {
                if (this.pendingPlant != null && this.pendingTicks > WALK_TIMEOUT) {
                    this.goal.unreachable.add(plant);
                    this.pendingPlant = null;
                    this.pendingTicks = 0;
                    return;
                }
                if (!this.nearEnough(level, plant)) {
                    this.pendingPlant = plant;
                    // 槽位本身是地面方块（不可站）：导航目标换成槽位**上方**那一格，
                    // 否则 createPath 直接把槽位判成不可达（和树干/树苗同一个坑）
                    this.walkOrGiveUp(level, plant.above(), false, () -> {
                        this.pendingPlant = null;
                        this.pendingTicks = 0;
                    });
                    return;
                }
                this.pendingPlant = null;
                this.pendingTicks = 0;
                this.resident.getNavigation().stop();
                if (this.goal.laborCooldown <= 0) {
                    this.plantTrees(level, plant, species);
                    this.goal.laborCooldown = ResidentWorkGoal.laborCooldown(this.resident);
                }
                return;
            }
        }

        // 4) 都没了 → 区域内踱步
        this.goal.wander(level);
    }

    /**
     * 走不到就放弃（超时 → 回调清目标）。{@code besideOnly} = 目标是不可站的方块（树干 / 树苗）。
     *
     * <p>第 9 轮：树干 / 树苗的站位从「紧邻 8 格」扩到 {@link #treeStandSpot}
     * —— 树场被树叶 / 树苗塞满时，紧邻格全部不可站，以前会直接把整片树场判成不可达。</p>
     */
    private void walkOrGiveUp(ServerLevel level, BlockPos pos, boolean besideOnly, Runnable onGiveUp) {
        if (besideOnly) {
            if (this.goal.unreachable.contains(pos)) {
                onGiveUp.run();
                return;
            }
            BlockPos stand = this.pendingStand;
            // 站位缓存：目标方块没变、格里还能站、还在工作范围里就继续用，别每 tick 重扫候选格
            if (stand != null && pos.equals(this.pendingStandFor)
                    && (this.goal.zone == null
                        || this.goal.zone.inWorkRange(stand) || this.goal.zone.inWorkRange(stand.below()))
                    && ResidentEntity.isSafeStand(level, stand)) {
                // 直接沿用
            } else {
                stand = this.stands.spot(pos);
                this.pendingStand = stand;
                this.pendingStandFor = stand == null ? null : pos.immutable();
            }
            if (stand == null) {
                this.goal.unreachable.add(pos.immutable());
                onGiveUp.run();
                return;
            }
            this.pendingTicks++;
            if (this.resident.getNavigation().isDone()) {
                this.goal.moveTo(
                    stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D, 0.9D);
            }
            return;
        }
        if (!this.goal.isReachable(pos)) {
            onGiveUp.run();
            return;
        }
        this.pendingTicks++;
        if (this.resident.getNavigation().isDone()) {
            this.goal.moveTo(
                pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.9D);
        }
    }

    /** 距离 ≤ 4.5 格就算「到脚下了」——树场的砍 / 种 / 清苗都**不再要求直线视野**（树叶会挡视线）。 */
    private boolean nearEnough(ServerLevel level, BlockPos pos) {
        double distance = this.resident.distanceToSqr(
            pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        return distance <= ResidentWorkGoal.RANGE * ResidentWorkGoal.RANGE;
    }

    /**
     * 最近一棵可以砍的树（未被黑名单、没被别人占着、32 格内、能走到旁边）。
     *
     * <p>第 9 轮：以前只验「最近的那一棵」，它不可达就整 tick 返回 null ——
     * 树场被树塞满时每 tick 只黑掉一棵，最后所有树都进黑名单，员工永远只踱步。
     * 现在按距离由近到远依次验前几棵，并且扫不到就歇 {@link #TREE_RETRY_CD} tick。</p>
     */
    @Nullable
    private BlockPos findTreeBase(TreeFarmIndex index, long now) {
        if (this.treeRetryCd > 0) {
            this.treeRetryCd--;
            return null;
        }
        BlockPos self = this.resident.blockPosition();
        BlockPos best = null;
        double bestDistance = ResidentWorkGoal.SEARCH_RANGE * ResidentWorkGoal.SEARCH_RANGE;
        for (BlockPos base : index.treeBases()) {
            if (this.goal.unreachable.contains(base)
                    || index.isBusyElsewhere(base, now, this.resident.getUUID())) {
                continue;
            }
            double distance = self.distSqr(base);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = base;
            }
        }
        if (best == null) {
            // 没树可砍（或全在别人手里）：20 tick 后再看，别每 tick 扫一遍清单
            this.treeRetryCd = TREE_RETRY_CD;
        }
        return best;
    }

    /** 树场找树的节流（跨 tick 保存）。 */
    private int treeRetryCd;

    /** 最近的空槽位（上方是空气）+ 可达；2×2 时返回组锚点。 */
    @Nullable
    private BlockPos findPlantSlot(ServerLevel level, TreeFarmIndex index, TreeSpecies species) {
        BlockPos self = this.resident.blockPosition();
        BlockPos best = null;
        double bestDistance = ResidentWorkGoal.SEARCH_RANGE * ResidentWorkGoal.SEARCH_RANGE;
        for (BlockPos slot : index.slots()) {
            if (this.goal.unreachable.contains(slot) || !this.isFreeSpot(level, slot, species)) {
                continue;
            }
            double distance = self.distSqr(slot);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = slot;
            }
        }
        return best != null && this.isReachableSpot(best) ? best : null;
    }

    /**
     * 种植槽位可走性：槽位本身是**地面方块**（泥土 / 草），不能当寻路终点——
     * 必须验它**上方那一格**能不能站、走不走得到（和树干 / 树苗「本身不可站」是同一个坑）。
     */
    private boolean isReachableSpot(BlockPos slot) {
        if (this.goal.unreachable.contains(slot)) {
            return false;
        }
        BlockPos stand = slot.above();
        if (!ResidentEntity.isSafeStand(this.resident.level(), stand)) {
            this.goal.unreachable.add(slot.immutable());
            return false;
        }
        Path path = this.resident.getNavigation().createPath(stand, 1);
        if (path == null || !path.canReach()) {
            this.goal.unreachable.add(slot.immutable());
            return false;
        }
        return true;
    }

    /**
     * 这个槽位现在是不是空着可以种：上方是空气，底下还是泥土类。
     * 2×2 时要求这组 4 格里有至少一格能种（缺苗有几棵种几棵，规则 28）。
     *
     * <p>树场外围**只给站立 / 通勤用**，不许在区域外种苗 —— 所以这里
     * 用 {@code containsBlock}（严格区域内），不是 {@code inWorkRange}。</p>
     */
    private boolean isFreeSpot(ServerLevel level, BlockPos slot, TreeSpecies species) {
        if (this.goal.zone.isTwoByTwo()) {
            for (BlockPos spot : TreeFarmIndex.twoByTwoSpots(slot)) {
                if (this.goal.zone.containsBlock(spot)
                        && TreeFarmGrid.isSoil(level.getBlockState(spot))
                        && level.getBlockState(spot.above()).isAir()) {
                    return true;
                }
            }
            return false;
        }
        return TreeFarmGrid.isSoil(level.getBlockState(slot))
            && level.getBlockState(slot.above()).isAir();
    }

    /** 最近的违规树苗（规则 16）。 */
    @Nullable
    private BlockPos findViolation(TreeFarmIndex index) {
        BlockPos self = this.resident.blockPosition();
        BlockPos best = null;
        double bestDistance = ResidentWorkGoal.SEARCH_RANGE * ResidentWorkGoal.SEARCH_RANGE;
        for (BlockPos pos : index.violations()) {
            if (this.goal.unreachable.contains(pos)) {
                continue;
            }
            double distance = self.distSqr(pos);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos;
            }
        }
        return best != null && this.stands.reachableNear(best) ? best : null;
    }

    /** 这格还是不是「该清掉的树苗」（不是本树种，或者违规）。 */
    private boolean isStillSaplingTarget(ServerLevel level, BlockPos pos, TreeSpecies species) {
        BlockState state = level.getBlockState(pos);
        if (!TreeSpecies.isAnySapling(state)) {
            return false;
        }
        return !species.isOwnSapling(state)
            || TreeFarmGrid.isViolation(level, species, pos, this.goal.zone.isTwoByTwo());
    }

    /** 破坏一格（原木 / 树叶），掉落直接进背包（规则 26）。 */
    private void breakBlock(ServerLevel level, BlockPos pos, TreeSpecies species) {
        BlockState state = level.getBlockState(pos);
        boolean log = species.isTargetLog(state);
        boolean leaf = species.isOwnLeaves(state);
        if (!log && !leaf) {
            // 已经被别人砍掉了：这格跳过，保持节奏
            this.breakCooldown = 1;
            return;
        }
        // 规则 25：必须持斧；树叶也照着手上的斧砍，但**树叶不减耐久**
        if (!this.resident.inventory().holdInMainHand(
                stack -> stack.getItem() instanceof net.minecraft.world.item.AxeItem)) {
            // 保底：claim 分支已经查过持斧，这里真走不到就停手等下一轮（不吞掉队列里的方块）
            this.breakCooldown = 20;
            return;
        }
        ItemStack tool = this.resident.getMainHandItem();
        List<ItemStack> drops = Block.getDrops(state, level, pos, null, this.resident, tool);
        this.resident.swing(InteractionHand.MAIN_HAND, true);
        level.playSound(null, pos, state.getSoundType().getBreakSound(), SoundSource.BLOCKS,
            1.0F, 1.0F);
        level.levelEvent(2001, pos, Block.getId(state));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        // 树叶：玩家手放的装饰叶（persistent=true）不掉产物（规则 8）；永远不生成掉落实体（规则 37）
        if (log || TreeFarmGrid.leavesDrop(state)) {
            for (ItemStack drop : drops) {
                if (drop.isEmpty()) {
                    continue;
                }
                ItemStack rest = this.resident.inventory().addItem(drop);
                if (!rest.isEmpty()) {
                    this.resident.spawnAtLocation(rest);
                }
            }
        }
        if (log) {
            this.resident.setStamina(this.resident.stamina()
                - ResidentWorkGoal.staminaCost(this.resident, STAMINA_PER_LOG));
            ResidentWorkGoal.hurtTool(this.resident, tool);
            this.breakCooldown = ResidentWorkGoal.doubleSpeed(this.resident)
                ? LOG_BREAK_TICKS / 2 : LOG_BREAK_TICKS;
        } else {
            this.breakCooldown = LEAF_BREAK_TICKS;
        }
    }

    /** 砍完一棵：给树苗（2×2 大树 4 个、普通树 1 个，规则 27），释放领取。 */
    private void finishLumber(ServerLevel level, TreeFarmIndex index, TreeSpecies species) {
        TreeFarmIndex.Claim claim = this.lumberClaim;
        this.lumberClaim = null;
        this.breakCooldown = 0;
        if (claim == null) {
            return;
        }
        index.release(claim);
        if (species.saplingItem() == null) {
            return;
        }
        ItemStack reward = new ItemStack(species.saplingItem(), claim.saplingReward());
        ItemStack rest = this.resident.inventory().addItem(reward);
        if (!rest.isEmpty()) {
            this.resident.spawnAtLocation(rest);
        }
        this.goal.laborCooldown = ResidentWorkGoal.laborCooldown(this.resident);
    }

    /** 放掉正在砍的树（背包满 / 离开区域 / 没斧头）。 */
    private void abandonLumber(TreeFarmIndex index) {
        if (this.lumberClaim != null) {
            index.abandon(this.lumberClaim, this.resident.getUUID());
            this.lumberClaim = null;
        }
        this.breakCooldown = 0;
    }

    /**
     * 种树：单株种 1 棵；2×2 一次种 4 棵、**缺苗有几棵种几棵**（规则 28）。
     */
    private void plantTrees(ServerLevel level, BlockPos anchor, TreeSpecies species) {
        Block sapling = species.saplingBlock();
        if (sapling == null) {
            return;
        }
        List<BlockPos> spots = this.goal.zone.isTwoByTwo()
            ? TreeFarmIndex.twoByTwoSpots(anchor) : List.of(anchor);
        for (BlockPos spot : spots) {
            // 只种**区域内**的土（外围格子只用于站立 / 通勤）
            if (!this.goal.zone.containsBlock(spot)
                    || !TreeFarmGrid.isSoil(level.getBlockState(spot))) {
                continue;
            }
            BlockPos above = spot.above();
            if (!level.getBlockState(above).isAir()) {
                continue;
            }
            BlockState saplingState = sapling.defaultBlockState();
            if (!saplingState.canSurvive(level, above)) {
                continue;
            }
            if (!this.resident.inventory().holdInMainHand(stack -> stack.is(species.saplingItem()))) {
                // 苗用完了，剩下的位置留给下一次
                return;
            }
            this.resident.swing(InteractionHand.MAIN_HAND, true);
            level.setBlock(above, saplingState, 3);
            level.playSound(null, above, saplingState.getSoundType().getPlaceSound(),
                SoundSource.BLOCKS, 1.0F, 1.0F);
            this.resident.getMainHandItem().shrink(1);
            this.resident.inventory().setChanged();
        }
    }

    /** 清掉一棵苗（违规 / 不是新树种）：破坏 + 掉落直接进背包（规则 16、4）。 */
    private void clearSapling(ServerLevel level, BlockPos pos, TreeSpecies species) {
        BlockState state = level.getBlockState(pos);
        if (!TreeSpecies.isAnySapling(state)) {
            return;
        }
        List<ItemStack> drops = Block.getDrops(state, level, pos, null, this.resident,
            this.resident.getMainHandItem());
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
        this.goal.laborCooldown = ResidentWorkGoal.laborCooldown(this.resident);
    }
}
