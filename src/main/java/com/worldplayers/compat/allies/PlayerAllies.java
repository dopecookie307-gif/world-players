package com.worldplayers.compat.allies;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.npc.Npc;
import net.minecraft.world.entity.player.Player;

/**
 * 「玩家友方单位」判定（F8 仇恨修正，2026-12-12）。
 *
 * <p><b>规则（主人 2026-12-12 定）：</b>玩家驯服的狗 / 猫 / 马 / 女仆、村民、家畜，
 * 以及任何 mod 的玩家友方单位，居民**不主动攻击、被打也不还手**；其他居民也不会「帮忙」去打。
 * 和铁傀儡对居民友善是同一种保护。</p>
 *
 * <p>判定顺序（优先通用接口，不认具体 mod id）：</p>
 * <ol>
 *   <li>{@link OwnableEntity} 的主人是玩家 —— 覆盖狗 / 猫 / 马 / 女仆 / 大多数 mod 宠物；</li>
 *   <li>{@link TamableAnimal#isTame()} —— 保险；</li>
 *   <li>{@link AbstractVillager} —— 村民 / 流浪商人；</li>
 *   <li>{@link Animal} —— 家畜与被动动物（牧场屠宰是工作系统，不走战斗筛选）；</li>
 *   <li>{@code #c:player_allies} 标签 —— 数据包 / 模组自己登记；</li>
 *   <li>车万女仆（Touhou Little Maid）—— 按类包名软识别，没装就永远 false。</li>
 * </ol>
 *
 * <p><b>注意</b>：这里是「战斗系统不选它」，不是「无害」。敌对生物（{@code Enemy}）不在此列，
 * 居民照常打。</p>
 */
public final class PlayerAllies {
    /** 通用友方标签（NeoForge 惯例：`c` 命名空间）。数据包可往这里加模组友方单位。 */
    public static final TagKey<EntityType<?>> PLAYER_ALLIES_TAG =
        TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("c", "player_allies"));

    /** 车万女仆的类包（不硬依赖：只用类名判断，没装模组时这段永远 false）。 */
    private static final String TOUHOU_MAID_PACKAGE = "com.github.tartaricacid.touhoulittlemaid";

    public static boolean isFriendly(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (entity instanceof Player) {
            return true;
        }
        if (entity instanceof OwnableEntity ownable && ownable.getOwner() instanceof Player) {
            return true;
        }
        if (entity instanceof TamableAnimal tame && tame.isTame()) {
            return true;
        }
        if (entity instanceof AbstractVillager) {
            return true;
        }
        if (entity instanceof Npc) {
            // 村民 / 流浪商人 / 居民（居民 implements Npc，见 ResidentEntity 类注释）
            return true;
        }
        if (entity instanceof Animal) {
            return true;
        }
        if (entity.getType().is(PLAYER_ALLIES_TAG)) {
            return true;
        }
        return isTouhouMaid(entity);
    }

    private static boolean isTouhouMaid(Entity entity) {
        return entity.getClass().getName().startsWith(TOUHOU_MAID_PACKAGE);
    }

    private PlayerAllies() {
    }
}
