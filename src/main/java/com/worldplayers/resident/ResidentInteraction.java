package com.worldplayers.resident;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 居民的右键交互（从 {@code ResidentEntity} 原样拆出）：喂食、打开 0.4 互动 HUD、改名显示。
 */
final class ResidentInteraction {
    private final ResidentEntity entity;

    ResidentInteraction(ResidentEntity entity) {
        this.entity = entity;
    }

    /**
     * 右键：手持可喂食物品就喂，否则开互动 HUD。
     */
    InteractionResult mobInteract(Player player, InteractionHand hand) {
        // 手持「可喂食」物品（金苹果一类，tag 可扩展）→ 右键喂食，不打开背包
        ItemStack held = player.getItemInHand(hand);
        if (held.is(com.worldplayers.registry.WPItems.FEEDABLE_RESIDENT)
                && com.worldplayers.domain.service.ItemAllowanceService.isFoodAllowed(
                    this.entity.level(), held)) {
            return this.feedResident(player, held);
        }
        if (this.entity.level().isClientSide()) {
            return InteractionResult.sidedSuccess(true);
        }
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            // 0.4：右键先开互动 HUD（会话锁）；开不出来（别人正在交谈）就给一条提示
            if (com.worldplayers.domain.service.InteractSessionService.enter(this.entity, serverPlayer)) {
                com.worldplayers.network.InteractNetwork.open(serverPlayer, this.entity);
            } else {
                serverPlayer.displayClientMessage(
                    Component.translatable("gui.worldplayers.interact.busy"), true);
            }
        }
        return InteractionResult.sidedSuccess(false);
    }

    /**
     * 右键喂食（服务端）：补 20% 饥饿 + 播一次完食音效 + 给食物自带的全部增益效果，
     * 然后消耗 1 个物品（创造模式不消耗）。
     */
    private InteractionResult feedResident(Player player, ItemStack stack) {
        if (this.entity.level().isClientSide()) {
            return InteractionResult.sidedSuccess(true);
        }
        if (this.entity.isDeadOrDying() || !this.entity.isAlive()) {
            return InteractionResult.PASS;
        }
        // 饥饿没满才补（「补充 20% 饥饿值（若未满）」）
        if (this.entity.hunger() < 100.0F) {
            this.entity.addHunger(20.0F);
            this.entity.inventoryChanged();
        }
        // 金苹果 / 附魔金苹果自带的药水效果，照原版概率给
        net.minecraft.world.food.FoodProperties food =
            stack.get(net.minecraft.core.component.DataComponents.FOOD);
        if (food != null) {
            for (net.minecraft.world.food.FoodProperties.PossibleEffect possible : food.effects()) {
                if (this.entity.getRandom().nextFloat() < possible.probability()) {
                    this.entity.addEffect(
                        new net.minecraft.world.effect.MobEffectInstance(possible.effect()));
                }
            }
        }
        if (this.entity.level() instanceof ServerLevel level) {
            level.playSound(null, this.entity.getX(), this.entity.getY(), this.entity.getZ(),
                net.minecraft.sounds.SoundEvents.PLAYER_BURP, this.entity.getSoundSource(), 0.8F, 1.0F);
            level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(
                    net.minecraft.core.particles.ParticleTypes.ITEM, stack.copy()),
                this.entity.getX(), this.entity.getEyeY() - 0.2D, this.entity.getZ(),
                5, 0.08D, 0.08D, 0.08D, 0.0D);
        }
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        return InteractionResult.sidedSuccess(false);
    }

    /** 改名：空名字 = 去掉名字牌。 */
    void setDisplayName(String name) {
        if (name == null || name.isBlank()) {
            this.entity.setCustomName(null);
            this.entity.setCustomNameVisible(false);
        } else {
            this.entity.setCustomName(Component.literal(name));
            this.entity.setCustomNameVisible(true);
        }
    }
}
