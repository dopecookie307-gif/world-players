package com.worldplayers.resident;

import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;

/**
 * 居民存档的读写（从 {@code ResidentEntity} 原样拆出）。
 *
 * <p><b>NBT 键名一个都不能改</b>：{@code Items} / {@code Skin} / {@code Model} / {@code Experience} /
 * {@code Hunger} / {@code Stamina} / {@code Mood} / {@code Job} / {@code WorkSite} / {@code Bed} /
 * {@code YsmModel} / {@code Instructions} / {@code StandHome} / {@code StrollAnchor} /
 * {@code LeftHanded} / {@code Duty}。</p>
 */
final class ResidentSaveData {
    private static final String TAG_INVENTORY = "Items";
    private static final String TAG_SKIN = "Skin";
    private static final String TAG_MODEL = "Model";
    private static final String TAG_EXPERIENCE = "Experience";
    private static final String TAG_HUNGER = "Hunger";
    private static final String TAG_STAMINA = "Stamina";
    private static final String TAG_MOOD = "Mood";
    private static final String TAG_JOB = "Job";
    /** 固定工作场所（预留：切回「闲逛」就解绑）。 */
    private static final String TAG_WORK_SITE = "WorkSite";
    /** 绑定的床（头或脚那一格）；流浪居民没有这个键。 */
    private static final String TAG_BED = "Bed";

    private ResidentSaveData() {
    }

    static void save(ResidentEntity entity, CompoundTag tag) {
        // 冻结是"临时的 GUI 状态"，不要写进存档（否则重进世界后居民永远不动）
        boolean frozen = !entity.canLookAround();
        if (frozen) {
            entity.setNoAi(false);
        }
        entity.superSave(tag);
        if (frozen) {
            entity.setNoAi(true);
        }
        NonNullList<ItemStack> list =
            NonNullList.withSize(ResidentInventory.BACKPACK_START + 27, ItemStack.EMPTY);
        for (int slot = 0; slot < list.size(); slot++) {
            list.set(slot, entity.inventory().getItem(slot));
        }
        ContainerHelper.saveAllItems(tag, list, entity.registryAccess());
        tag.putString(TAG_SKIN, entity.skinName());
        tag.putInt(TAG_MODEL, entity.modelType());
        tag.putString("YsmModel", entity.ysmModel());
        tag.putInt(TAG_EXPERIENCE, entity.experiencePoints());
        tag.putFloat(TAG_HUNGER, entity.hunger());
        tag.putFloat(TAG_STAMINA, entity.stamina());
        tag.putFloat(TAG_MOOD, entity.mood());
        tag.putString(TAG_JOB, entity.jobKey());
        tag.putString("Instructions", entity.instructions());
        if (entity.workSite() != null) {
            tag.putLong(TAG_WORK_SITE, entity.workSite().asLong());
        }
        if (entity.standHome() != null) {
            tag.putLong("StandHome", entity.standHome().asLong());
        }
        if (entity.strollAnchor() != null) {
            tag.putLong("StrollAnchor", entity.strollAnchor().asLong());
        }
        if (entity.bedPos() != null) {
            tag.putLong(TAG_BED, entity.bedPos().asLong());
        }
        tag.putBoolean("LeftHanded", entity.isLeftHanded());
        tag.putInt("Duty", entity.pickupDuty().ordinal());
        entity.schedule().save(tag);
    }

    static void load(ResidentEntity entity, CompoundTag tag) {
        entity.superLoad(tag);
        if (tag.contains(TAG_INVENTORY)) {
            NonNullList<ItemStack> list =
                NonNullList.withSize(ResidentInventory.BACKPACK_START + 27, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(tag, list, entity.registryAccess());
            for (int slot = 0; slot < list.size(); slot++) {
                entity.inventory().setItem(slot, list.get(slot));
            }
        }
        entity.setSkinName(tag.getString(TAG_SKIN));
        entity.setModelType(tag.contains(TAG_MODEL) ? tag.getInt(TAG_MODEL) : ResidentEntity.MODEL_WIDE);
        entity.setYsmModel(tag.contains("YsmModel") ? tag.getString("YsmModel") : "");
        entity.setExperiencePoints(tag.getInt(TAG_EXPERIENCE));
        if (tag.contains(TAG_HUNGER)) {
            entity.setHunger(tag.getFloat(TAG_HUNGER));
        }
        if (tag.contains(TAG_STAMINA)) {
            entity.setStamina(tag.getFloat(TAG_STAMINA));
        }
        if (tag.contains(TAG_MOOD, net.minecraft.nbt.Tag.TAG_FLOAT)) {
            // 旧存档里 Mood 是字符串状态（content/happy/…），类型不对就直接用默认值
            entity.setMood(tag.getFloat(TAG_MOOD));
        }
        if (tag.contains(TAG_JOB)) {
            entity.setJobKey(tag.getString(TAG_JOB));
        }
        entity.setInstructions(tag.getString("Instructions"));
        entity.setWorkSite(tag.contains(TAG_WORK_SITE)
            ? net.minecraft.core.BlockPos.of(tag.getLong(TAG_WORK_SITE))
            : null);
        // 站岗点：NBT 里的优先（setJobKey 已经读过一次，这里覆盖）
        entity.setStandHome(tag.contains("StandHome", net.minecraft.nbt.Tag.TAG_LONG)
            ? net.minecraft.core.BlockPos.of(tag.getLong("StandHome"))
            : (ResidentJobs.STAND.equals(entity.jobKey()) ? entity.blockPosition() : null));
        entity.setStrollAnchor(tag.contains("StrollAnchor", net.minecraft.nbt.Tag.TAG_LONG)
            ? net.minecraft.core.BlockPos.of(tag.getLong("StrollAnchor"))
            : null);
        entity.setBedPos(tag.contains(TAG_BED, net.minecraft.nbt.Tag.TAG_LONG)
            ? net.minecraft.core.BlockPos.of(tag.getLong(TAG_BED))
            : null);
        entity.setLeftHanded(tag.getBoolean("LeftHanded"));
        int duty = tag.getInt("Duty");
        ResidentEntity.PickupDuty[] duties = ResidentEntity.PickupDuty.values();
        entity.setPickupDuty(duties[Math.max(0, Math.min(duties.length - 1, duty))]);
        entity.schedule().load(tag);
    }
}
