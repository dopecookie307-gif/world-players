package com.worldplayers.resident;

import com.worldplayers.resident.base.BaseItemRules;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/**
 * 居民随身水桶的两种应急用法（0.3.4alpha12）：
 * <ul>
 *   <li><b>自燃倒水</b>：自己着火了 → 往脚下倒水、灭火，几 tick 后把水收回来（水桶回到背包，地面不留水）；</li>
 *   <li><b>摔落倒水</b>：即将受到坠落伤害时 → 往脚下倒水并收回，抵消这次坠落伤害。</li>
 * </ul>
 *
 * <p>只对「身上带着水桶」的居民生效；倒水位置优先脚所在格，其次脚下一格（必须是可替换的方块）。
 * 水只存在几个 tick（{@link #RECLAIM_TICKS}），收回时改回空气并把水桶还回原槽位。</p>
 *
 * <p>末影珍珠传送不属于这条：原版传送会 {@code resetFallDistance()}，不会进入坠落伤害；
 * 我们只在 {@code causeFallDamage} 里拦截，所以珍珠传送不会被当成「坠落」而拿去倒水。</p>
 */
final class ResidentWaterBucket {
    /** 倒出的水留几个 tick 就收回（快速收回，别把水漏在地上）。 */
    private static final int RECLAIM_TICKS = 4;
    /** 两次倒水之间的冷却。 */
    private static final int COOLDOWN_TICKS = 20;
    /** 原版安全坠落距离：超过它才会有坠落伤害。 */
    private static final float SAFE_FALL_DISTANCE = 3.0F;
    /** 0.3.4alpha15：坠落超过这么多格就提前把水桶拿到主手（不用等踩地瞬间）。 */
    private static final float FALL_HOLD_DISTANCE = 4.0F;

    private final ResidentEntity resident;
    private int cooldown;
    @Nullable
    private BlockPos reclaimPos;
    private int reclaimTicks;

    ResidentWaterBucket(ResidentEntity resident) {
        this.resident = resident;
    }

    /** 每 tick 调一次（服务端）：自燃倒水 + 到期收回。 */
    void tick(ServerLevel level) {
        if (this.cooldown > 0) {
            this.cooldown--;
        }
        if (this.reclaimPos != null && --this.reclaimTicks <= 0) {
            this.reclaim(level);
        }
        if (this.cooldown > 0 || this.reclaimPos != null || !this.resident.isAlive()
                || this.resident.isDeadOrDying()) {
            return;
        }
        // 0.3.4alpha15：坠落超过 4 格就提前把水桶拿到主手
        this.holdBucketWhileFalling();
        if (!this.resident.isOnFire() || this.resident.isInWater()) {
            return;
        }
        if (this.pour(level, false) != null) {
            // 水到了脚下：火直接灭掉（不等原版水判定，表现更干脆）
            this.resident.clearFire();
            this.cooldown = COOLDOWN_TICKS;
        }
    }

    /**
     * 即将受到坠落伤害时调用（{@code ResidentEntity#causeFallDamage}）：
     * 有灭水桶就倒水 + 收回，并让这次坠落伤害不生效。
     *
     * @return true = 已经用水桶规避（调用方不要再去吃坠落伤害）
     */
    boolean softenFall(ServerLevel level, float fallDistance) {
        if (fallDistance <= SAFE_FALL_DISTANCE || this.cooldown > 0 || this.reclaimPos != null) {
            return false;
        }
        if (this.resident.isDeadOrDying() || this.resident.isInWater()) {
            return false;
        }
        BlockPos poured = this.pour(level, true);
        if (poured == null) {
            return false;
        }
        this.resident.clearFire();
        this.cooldown = COOLDOWN_TICKS;
        return true;
    }

    private int findWaterBucketSlot() {
        ResidentInventory inventory = this.resident.inventory();
        for (int slot : new int[]{ResidentInventory.MAIN_HAND, ResidentInventory.OFFHAND}) {
            if (BaseItemRules.isWaterBucket(inventory.getItem(slot))) {
                return slot;
            }
        }
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            if (slot == ResidentInventory.MAIN_HAND) {
                continue;
            }
            if (BaseItemRules.isWaterBucket(inventory.getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * 倒一瓢水。
     *
     * @param falling true = 摔落保护（优先脚下一格，避免脚下已经有东西）；false = 自燃（优先脚所在格）
     * @return 倒水的位置；没倒成 → null
     */
    @Nullable
    private BlockPos pour(ServerLevel level, boolean falling) {
        int slot = this.findWaterBucketSlot();
        if (slot < 0) {
            return null;
        }
        BlockPos feet = this.resident.blockPosition();
        BlockPos below = feet.below();
        BlockPos target = null;
        BlockPos first = falling ? below : feet;
        BlockPos second = falling ? feet : below;
        if (level.getBlockState(first).canBeReplaced() && level.getFluidState(first).isEmpty()) {
            target = first;
        } else if (level.getBlockState(second).canBeReplaced() && level.getFluidState(second).isEmpty()) {
            target = second;
        }
        if (target == null) {
            return null;
        }
        ResidentInventory inventory = this.resident.inventory();
        // 0.3.4alpha15：实际把水桶拿到主手再倒（原主手物品留在水桶原来的槽位，以后不自动换回）
        if (slot != ResidentInventory.MAIN_HAND) {
            this.swapBucketToMainHand(inventory, slot);
        }
        ItemStack taken = inventory.removeItem(ResidentInventory.MAIN_HAND, 1);
        if (taken.isEmpty()) {
            return null;
        }
        level.setBlockAndUpdate(target, Blocks.WATER.defaultBlockState());
        level.playSound(null, target, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0F, 1.0F);
        this.resident.swing(InteractionHand.MAIN_HAND);
        this.reclaimPos = target.immutable();
        this.reclaimTicks = RECLAIM_TICKS;
        return this.reclaimPos;
    }

    /** 快速收回：水改回空气（只动还是水的格子），水桶回到主手（滞留规则）。 */
    private void reclaim(ServerLevel level) {
        BlockPos pos = this.reclaimPos;
        this.reclaimPos = null;
        if (pos == null) {
            return;
        }
        if (level.getFluidState(pos).is(FluidTags.WATER)) {
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 1.0F, 1.0F);
        }
        ResidentInventory inventory = this.resident.inventory();
        ItemStack bucket = new ItemStack(Items.WATER_BUCKET);
        // 0.3.4alpha15：用完水桶留在主手（主手空 → 直接放回主手；主手还是水桶 → 也放回主手）；
        // 主手已经被别的行动换成别的物品（打架 / 填充 / 工作等）才收回背包。
        ItemStack main = inventory.getItem(ResidentInventory.MAIN_HAND);
        if (main.isEmpty()) {
            inventory.setItem(ResidentInventory.MAIN_HAND, bucket);
        } else if (BaseItemRules.isWaterBucket(main)) {
            // 水桶在生存模式里最多叠 1 个；这里是防模组 / 数据包改大堆叠时的兜底
            if (main.getCount() < main.getMaxStackSize()) {
                main.grow(1);
                inventory.setChanged();
            } else {
                this.addToBagOrDrop(inventory, bucket);
            }
        } else {
            this.addToBagOrDrop(inventory, bucket);
        }
    }

    /** 0.3.4alpha15：坠落超过 4 格时把水桶提前拿到主手（没拿着才换）。 */
    private void holdBucketWhileFalling() {
        if (this.resident.onGround() || this.resident.isInWater()
                || this.resident.fallDistance <= FALL_HOLD_DISTANCE) {
            return;
        }
        ResidentInventory inventory = this.resident.inventory();
        if (BaseItemRules.isWaterBucket(inventory.getItem(ResidentInventory.MAIN_HAND))) {
            return;
        }
        // 正在用主手物品（吃东西等）时不抢主手
        if (this.resident.isUsingItem()
                && this.resident.getUsedItemHand() == InteractionHand.MAIN_HAND) {
            return;
        }
        int slot = this.findWaterBucketSlot();
        if (slot >= 0 && slot != ResidentInventory.MAIN_HAND) {
            this.swapBucketToMainHand(inventory, slot);
        }
    }

    /**
     * 把水桶那一整叠换到主手，原主手物品暂放到水桶原来的槽位（不丢弃、不立刻换回）。
     */
    private void swapBucketToMainHand(ResidentInventory inventory, int bucketSlot) {
        ItemStack main = inventory.getItem(ResidentInventory.MAIN_HAND);
        ItemStack bucket = inventory.getItem(bucketSlot);
        inventory.setItem(bucketSlot, main);
        inventory.setItem(ResidentInventory.MAIN_HAND, bucket);
    }

    private void addToBagOrDrop(ResidentInventory inventory, ItemStack stack) {
        ItemStack rest = inventory.addItem(stack);
        if (!rest.isEmpty()) {
            this.resident.spawnAtLocation(rest);
        }
    }
}
