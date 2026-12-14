package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentChat;
import com.worldplayers.resident.ResidentChatPool;
import com.worldplayers.resident.ResidentInventory;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.pathfinder.Path;

import java.util.List;

/**
 * 工作 goal 的共享工具 / 可达性 / 背包判断：翻背包找工具、寻路验可达、掉落能否全塞下。
 * 状态（冷却与结果缓存、不可达黑名单）仍由 {@code ResidentWorkGoal} 持有。
 */
final class WorkTools {
    private final ResidentWorkGoal goal;

    WorkTools(ResidentWorkGoal goal) {
        this.goal = goal;
    }

    /**
     * 共享的「找工具」逻辑（主人 2026-11-21）：锄头、斧头都走这里。
     *
     * <ul>
     *   <li>**每次真正翻背包**（无论有没有工具）都会进入 {@link ResidentWorkGoal#TOOL_SEARCH_CD} 冷却；</li>
     *   <li>冷却期间直接返回上次结果，不再扫背包；</li>
     *   <li>没有工具就发一句随机台词（对白池 {@code TOOL_HOE} / {@code TOOL_AXE}）。</li>
     * </ul>
     */
    boolean ensureTool(ResidentWorkGoal.ToolNeed need, ServerLevel level) {
        if (this.goal.toolSearchCd > 0) {
            return this.goal.toolCachedType == need && this.goal.toolCachedResult;
        }
        this.goal.toolSearchCd = ResidentWorkGoal.TOOL_SEARCH_CD;
        this.goal.toolCachedType = need;
        this.goal.toolCachedResult = this.hasTool(need);
        if (!this.goal.toolCachedResult) {
            ResidentChat.say(level, this.goal.resident,
                ResidentChatPool.pick(need.chatKind, this.goal.resident.getRandom()));
        }
        return this.goal.toolCachedResult;
    }

    /** 背包（主手 + 快捷栏 + 主背包）里有没有这个工具。 */
    private boolean hasTool(ResidentWorkGoal.ToolNeed need) {
        ResidentInventory inventory = this.goal.resident.inventory();
        for (int slot = 0; slot < ResidentInventory.BACKPACK_START + 27; slot++) {
            if (need.matches(inventory.getItem(slot))) {
                return true;
            }
        }
        return false;
    }

    /** T10-3：先用寻路验一次目标可达；不可达就进黑名单，本次工作不再试它。 */
    boolean isReachable(BlockPos pos) {
        if (this.goal.unreachable.contains(pos)) {
            return false;
        }
        Path path = this.goal.resident.getNavigation().createPath(pos, 1);
        if (path == null || !path.canReach()) {
            this.goal.unreachable.add(pos.immutable());
            return false;
        }
        return true;
    }

    /** 这些掉落能不能全塞进背包（一件塞不下就返回 false → 暂停）。 */
    boolean canAcceptAll(List<ItemStack> drops) {
        for (ItemStack drop : drops) {
            if (!drop.isEmpty() && !this.goal.resident.inventory().canAccept(drop)) {
                return false;
            }
        }
        return true;
    }
}
