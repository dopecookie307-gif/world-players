package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 农田工作（从 {@code ResidentWorkGoal} 原样拆出）：收成熟作物 → 有锄就耕地 → 有空耕地就播种，
 * 都没有就区域内踱步。状态只有当前目标；冷却 / 黑名单 / 工具缓存仍由 goal 持有。
 */
final class FarmingWork {
    private final ResidentWorkGoal goal;
    private final com.worldplayers.resident.ResidentEntity resident;

    /** 当前要操作 / 走向的方块（作物或泥土）。 */
    @Nullable
    private BlockPos target;

    FarmingWork(ResidentWorkGoal goal) {
        this.goal = goal;
        this.resident = goal.resident;
    }

    @Nullable
    BlockPos target() {
        return this.target;
    }

    void clearTarget() {
        this.target = null;
    }

    void reset() {
        this.target = null;
    }

    /** 农田主循环（每次劳作按心情 / 体力档冷却，操作范围 4.5 格 + 直线视野）。 */
    void tick(ServerLevel level) {
        if (this.goal.toolSearchCd > 0) {
            this.goal.toolSearchCd--;
        }
        // 通用背包满暂停（阶段 B）：采收失败塞不下时原地站着，每 100 tick 探一次
        if (this.goal.bagPaused) {
            this.goal.handleBagFull(ResidentJobs.FARMING_PAUSED);
            if (this.goal.tickBagPause(() -> this.resident.inventory().hasRoomForAnything())) {
                this.goal.bagPaused = false;
                this.goal.scanCooldown = 0;
            }
            return;
        }
        // 有目标：先走过去，到位再干活
        if (this.target != null) {
            BlockState state = level.getBlockState(this.target);
            boolean harvest = isMatureCrop(state);
            boolean till = isTillable(state);
            boolean plant = !harvest && !till && this.hasSeeds() && isPlantSpot(level, this.target, state);
            if (!harvest && !till && !plant) {
                this.target = null;
                return;
            }
            double distance = this.resident.distanceToSqr(
                this.target.getX() + 0.5D, this.target.getY() + 0.5D, this.target.getZ() + 0.5D);
            if (distance <= ResidentWorkGoal.RANGE * ResidentWorkGoal.RANGE
                    && this.hasLineOfSight(level, this.target)) {
                if (this.goal.laborCooldown <= 0) {
                    // 阶段 B：采收前先算掉落，塞不下就暂停（不再把塞不下的种子掉一地）
                    if (harvest && !this.goal.canAcceptAll(Block.getDrops(state, level, this.target,
                            null, this.resident, this.resident.getMainHandItem()))) {
                        this.goal.bagPaused = true;
                        this.goal.bagCheckCd = ResidentWorkGoal.BAG_CHECK_CD;
                        this.target = null;
                        this.goal.handleBagFull(ResidentJobs.FARMING_PAUSED);
                        return;
                    }
                    boolean worked = harvest
                        ? this.harvest(level, this.target, state)
                        : till ? this.till(level, this.target) : this.plant(level, this.target);
                    if (worked) {
                        // 三种农活同属「一次劳动」：同一套劳动冷却（心情/体力取更慢档）、同样扣 0.1 体力
                        this.goal.laborCooldown = ResidentWorkGoal.laborCooldown(this.resident);
                        this.resident.setStamina(this.resident.stamina()
                            - ResidentWorkGoal.staminaCost(this.resident,
                                ResidentWorkGoal.STAMINA_PER_LABOR));
                        this.target = null;
                    } else if (till) {
                        // 锄头没了 / 不在背包：目标作废，回到扫描（工具 CD 在扫描阶段处理）
                        this.target = null;
                    } else if (plant) {
                        // 这块地没有能种的种子（例如模组稻米只认水田）：标记跳过，别反复跑
                        this.goal.unreachable.add(this.target);
                        this.target = null;
                    }
                }
                return;
            }
            if (this.resident.getNavigation().isDone()) {
                this.goal.moveTo(
                    this.target.getX() + 0.5D, this.target.getY(), this.target.getZ() + 0.5D, 0.9D);
            }
            return;
        }

        // 找目标：先采收成熟的 → 再耕地（有锄才耕）→ 最后播种空耕地
        // T10-4：没目标时 20~40 tick 才扫一次区域，别每 tick 全量扫大农田
        if (this.goal.scanCooldown > 0) {
            this.goal.scanCooldown--;
            this.goal.wander(level);
            return;
        }
        this.goal.scanCooldown = ResidentWorkGoal.SCAN_COOLDOWN_MIN
            + this.resident.getRandom().nextInt(
                ResidentWorkGoal.SCAN_COOLDOWN_MAX - ResidentWorkGoal.SCAN_COOLDOWN_MIN + 1);
        BlockPos crop = this.findMatureCrop(level);
        if (crop != null && this.goal.isReachable(crop)) {
            this.target = crop;
            return;
        }
        // 耕地需要锄头：找不到就吆喝一声，30 秒内不再翻背包；
        // CD 期间**照样**继续找作物 / 空耕地播种，不会完全停工
        BlockPos dirt = this.findTillable(level);
        if (dirt != null && this.goal.ensureTool(ResidentWorkGoal.ToolNeed.HOE, level)
                && this.goal.isReachable(dirt)) {
            this.target = dirt;
            return;
        }
        BlockPos empty = this.findEmptyFarmland(level);
        if (empty != null && this.goal.isReachable(empty)) {
            this.target = empty;
            return;
        }
        this.goal.wander(level);
    }

    /** 区域里最近的成熟作物（优先）。 */
    @Nullable
    private BlockPos findMatureCrop(ServerLevel level) {
        WorkZone work = this.goal.zone;
        if (work == null) {
            return null;
        }
        BlockPos self = this.resident.blockPosition();
        BlockPos best = null;
        double bestDistance = ResidentWorkGoal.SEARCH_RANGE * ResidentWorkGoal.SEARCH_RANGE;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (BlockPos pos : BlockPos.betweenClosed(work.min(), work.max())) {
            probe.set(pos);
            BlockState state = level.getBlockState(probe);
            if (!isMatureCrop(state) || this.goal.unreachable.contains(probe)) {
                continue;
            }
            double distance = self.distSqr(probe);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = probe.immutable();
            }
        }
        return best;
    }

    /** 区域里最近的可耕地（上方是空气）。 */
    @Nullable
    private BlockPos findTillable(ServerLevel level) {
        WorkZone work = this.goal.zone;
        if (work == null) {
            return null;
        }
        BlockPos self = this.resident.blockPosition();
        BlockPos best = null;
        double bestDistance = ResidentWorkGoal.SEARCH_RANGE * ResidentWorkGoal.SEARCH_RANGE;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (BlockPos pos : BlockPos.betweenClosed(work.min(), work.max())) {
            probe.set(pos);
            if (!isTillable(level.getBlockState(probe)) || !level.getBlockState(probe.above()).isAir()
                    || this.goal.unreachable.contains(probe)) {
                continue;
            }
            double distance = self.distSqr(probe);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = probe.immutable();
            }
        }
        return best;
    }

    /** 区域里最近的空耕地（耕地 + 上方空气），只在背包里真有种子时才找。 */
    @Nullable
    private BlockPos findEmptyFarmland(ServerLevel level) {
        WorkZone work = this.goal.zone;
        if (work == null || !this.hasSeeds()) {
            return null;
        }
        BlockPos self = this.resident.blockPosition();
        BlockPos best = null;
        double bestDistance = ResidentWorkGoal.SEARCH_RANGE * ResidentWorkGoal.SEARCH_RANGE;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (BlockPos pos : BlockPos.betweenClosed(work.min(), work.max())) {
            probe.set(pos);
            if (!isPlantSpot(level, probe, level.getBlockState(probe))
                    || this.goal.unreachable.contains(probe)) {
                continue;
            }
            double distance = self.distSqr(probe);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = probe.immutable();
            }
        }
        return best;
    }

    /** 空耕地 = 耕地方块 + 上方是空气。 */
    private static boolean isPlantSpot(ServerLevel level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof FarmBlock && level.getBlockState(pos.above()).isAir();
    }

    /** 播种（T11）：主手换成「能种在这格耕地上」的种子 → 挥手 → 上方长出作物 → 消耗 1 颗。 */
    private boolean plant(ServerLevel level, BlockPos pos) {
        BlockPos above = pos.above();
        if (!this.resident.inventory().holdInMainHand(
                stack -> looksLikeSeed(stack) && canPlantHere(stack, level, above))) {
            return false;
        }
        ItemStack seed = this.resident.getMainHandItem();
        if (!(seed.getItem() instanceof BlockItem item)) {
            return false;
        }
        BlockState crop = item.getBlock().defaultBlockState();
        if (!crop.canSurvive(level, above)) {
            return false;
        }
        this.resident.swing(InteractionHand.MAIN_HAND, true);
        level.setBlock(above, crop, 3);
        level.playSound(null, pos, crop.getSoundType().getPlaceSound(), SoundSource.BLOCKS,
            1.0F, 1.0F);
        seed.shrink(1);
        this.resident.inventory().setChanged();
        return true;
    }

    /** 背包（主手 + 快捷栏 + 主背包）里有没有能种的种子。 */
    private boolean hasSeeds() {
        ResidentInventory inventory = this.resident.inventory();
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            if (looksLikeSeed(inventory.getItem(slot))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 看起来像种子（T11：模组作物兼容）。
     *
     * <p>判定顺序：`#worldplayers:plantable_seeds` 逃生口 → **原版 `#minecraft:villager_plantable_seeds`**
     * （村民能种的都在这里，Farmer's Delight 的稻米/番茄也靠它）→ 原版 {@link CropBlock} / {@link StemBlock}。
     * **不再接受「任何 BlockItem」**——那会把南瓜/西瓜方块直接种进地里。</p>
     */
    private static boolean looksLikeSeed(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem item)) {
            return false;
        }
        if (stack.is(ResidentWorkGoal.PLANTABLE_SEEDS_TAG)
                || stack.is(ItemTags.VILLAGER_PLANTABLE_SEEDS)) {
            return true;
        }
        Block block = item.getBlock();
        return block instanceof CropBlock || block instanceof StemBlock;
    }

    /** 这颗种子真的能种在这一格上方的空气里（模组作物靠这个判定）。 */
    private static boolean canPlantHere(ItemStack stack, ServerLevel level, BlockPos above) {
        if (!(stack.getItem() instanceof BlockItem item)) {
            return false;
        }
        return item.getBlock().defaultBlockState().canSurvive(level, above);
    }

    /** 采收：产物进背包（少一个种子）、重置生长、破坏音效与粒子、挥手。 */
    private boolean harvest(ServerLevel level, BlockPos pos, BlockState state) {
        List<ItemStack> drops = Block.getDrops(state, level, pos, null, this.resident,
            this.resident.getMainHandItem());
        // 「产物（种子数量 -1）」：去掉一份种子
        boolean removedSeed = false;
        for (ItemStack drop : drops) {
            if (!removedSeed && drop.getItem() instanceof net.minecraft.world.item.ItemNameBlockItem) {
                drop.shrink(1);
                removedSeed = true;
            }
        }
        this.resident.swing(InteractionHand.MAIN_HAND, true);
        level.playSound(null, pos, state.getSoundType().getBreakSound(), SoundSource.BLOCKS,
            1.0F, 1.0F);
        level.levelEvent(2001, pos, Block.getId(state));
        // 作物回到 0% 生长；瓜类果实直接摘掉
        if (state.getBlock() instanceof CropBlock crop) {
            level.setBlock(pos, crop.getStateForAge(0), 3);
        } else {
            level.removeBlock(pos, false);
        }
        for (ItemStack drop : drops) {
            if (drop.isEmpty()) {
                continue;
            }
            ItemStack rest = this.resident.inventory().addItem(drop);
            if (!rest.isEmpty()) {
                this.resident.spawnAtLocation(rest);
            }
        }
        return true;
    }

    /** 耕地：主手必须是锄；换成耕地、音效、耐久 -1（附魔耐久自动生效）。 */
    private boolean till(ServerLevel level, BlockPos pos) {
        this.resident.inventory().holdInMainHand(
            stack -> stack.getItem() instanceof HoeItem);
        ItemStack tool = this.resident.getMainHandItem();
        if (!(tool.getItem() instanceof HoeItem)) {
            return false;
        }
        this.resident.swing(InteractionHand.MAIN_HAND, true);
        level.setBlock(pos, Blocks.FARMLAND.defaultBlockState(), 11);
        level.playSound(null, pos, SoundEvents.HOE_TILL, SoundSource.BLOCKS, 1.0F, 1.0F);
        ResidentWorkGoal.hurtTool(this.resident, tool);
        return true;
    }

    /** 距离 + 直线视野（不看穿方块）。 */
    private boolean hasLineOfSight(ServerLevel level, BlockPos pos) {
        Vec3 eye = this.resident.getEyePosition();
        Vec3 center = Vec3.atCenterOf(pos);
        BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(
            eye, center, net.minecraft.world.level.ClipContext.Block.COLLIDER,
            net.minecraft.world.level.ClipContext.Fluid.NONE, this.resident));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
    }

    private static boolean isMatureCrop(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof CropBlock crop) {
            return crop.isMaxAge(state);
        }
        return block == Blocks.MELON || block == Blocks.PUMPKIN;
    }

    private static boolean isTillable(BlockState state) {
        return state.is(BlockTags.DIRT) && !(state.getBlock() instanceof FarmBlock);
    }
}
