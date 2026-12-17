package com.worldplayers.resident.ai;

import com.worldplayers.WorldPlayers;
import com.worldplayers.resident.ResidentChat;
import com.worldplayers.resident.ResidentChatPool;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentInventory;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.ZoneType;
import com.worldplayers.resident.tree.TreeFarmIndex;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.level.pathfinder.Path;

/**
 * 工作模式（主人 2026-11-20）：绑定了工作区、且处于「闲逛」状态的居民，闲逛会被这个 goal 取代。
 *
 * <p>状态：</p>
 * <ul>
 *   <li>不在工作区域里 → **通勤**，浮窗/Jade 底下显示工作区名字，一路走过去；</li>
 *   <li>在工作区域里 → 对应工种（农田 / 树场 / 牧场 / 渔场 / 挖掘填充 / 自订区域）。</li>
 * </ul>
 *
 * <p>各工种实现分别在 {@link FarmingWork}、{@link LumberWork}、{@link ProjectWork}、
 * {@link CustomWork}，进区与落脚点在 {@link ZoneEnter}；本类只管生命周期、共享冷却 / 黑名单与分派。</p>
 */
public class ResidentWorkGoal extends Goal {
    /**
     * 劳作冷却：**心情和体力各算一档，取更慢的那一档**（主人 2026-11-21 定）。
     *
     * <p>心情：红脸 3 秒 / 黄脸 2 秒 / 绿脸 1 秒；体力：绿（&ge;75）20 tick / 黄（&ge;50）40 tick / 红（&lt;50）60 tick。
     * 两个数值不一样时**取更高的冷却**（= 更慢），不会因为心情好就无视体力见底。</p>
     */
    static int laborCooldown(ResidentEntity resident) {
        int base = Math.max(vitalityCooldown(resident.mood()), vitalityCooldown(resident.stamina()));
        // 效率倍率（2026-12-12 主人要的独立乘区）：只改冷却，体力仍按次数消耗
        float multiplier = com.worldplayers.config.WPServerConfig.workSpeedMultiplier();
        base = Math.max(1, Math.round(base / Math.max(0.1F, multiplier)));
        // 数值定稿：体力 >75 **且** 心情 >75 → 工作速度 ×2（间隔减半）
        if (doubleSpeed(resident)) {
            return Math.max(1, base / 2);
        }
        return base;
    }

    /** 工作速度奖励的判定：**体力和心情都 ≥75**。 */
    static boolean doubleSpeed(ResidentEntity resident) {
        return resident.mood() >= 75.0F && resident.stamina() >= 75.0F;
    }

    /** 一次劳动实际扣的体力：加倍速时**减半**（不是翻倍）。 */
    static float staminaCost(ResidentEntity resident, float base) {
        return doubleSpeed(resident) ? base * 0.5F : base;
    }

    /**
     * 扣一次工具耐久：工作 ×2 奖励时**损耗减半**（2026-11-23 主人定）。
     *
     * <p>用「50% 概率这次不扣」实现，长期平均正好减半；不引入额外的耐久计数状态。</p>
     */
    static void hurtTool(ResidentEntity resident, ItemStack tool) {
        if (tool.isEmpty()) {
            return;
        }
        if (doubleSpeed(resident) && resident.getRandom().nextInt(2) == 0) {
            return;
        }
        tool.hurtAndBreak(1, resident, EquipmentSlot.MAINHAND);
    }

    /** 单个数值（心情 / 体力，0..100）→ 冷却 tick。 */
    private static int vitalityCooldown(float value) {
        if (value >= 75.0F) {
            return 20;
        }
        if (value >= 50.0F) {
            return 40;
        }
        return 60;
    }

    /** 操作范围：4.5 格。 */
    static final double RANGE = 4.5D;
    /** 搜索目标的最大距离（区域内）。 */
    static final double SEARCH_RANGE = 32.0D;
    /** 每次劳作消耗的体力（采收 / 耕地 / 播种都算一次，各 −0.1）。 */
    static final float STAMINA_PER_LABOR = 0.1F;
    /** 扫描节流：没目标时每 20~40 tick 才扫一次区域（T10 第 4 条）。 */
    static final int SCAN_COOLDOWN_MIN = 20;
    static final int SCAN_COOLDOWN_MAX = 40;
    /** 工具搜寻冷却：30 秒（所有工具共用）。 */
    static final int TOOL_SEARCH_CD = 20 * 30;
    /** 背包满探测间隔：5 秒（规则 32）。 */
    static final int BAG_CHECK_CD = 100;
    /** 不可达黑名单的有效期：60 秒（地形变化后自己恢复，不用玩家切换状态）。 */
    private static final int UNREACHABLE_TTL = 20 * 60;
    /** 数据包可加的「模组种子」逃生口（T11）。 */
    public static final TagKey<Item> PLANTABLE_SEEDS_TAG =
        TagKey.create(Registries.ITEM, WorldPlayers.id("plantable_seeds"));

    final ResidentEntity resident;
    @Nullable
    WorkZone zone;

    /** 下一次重新选点的倒计时（踱步用，在 {@link WorkMovement} 里）。 */
    private int doorTicks;
    /** 劳动冷却（农田 / 树场 / 工程共用）。 */
    int laborCooldown;
    /** 不可达目标黑名单（T10 第 3 条）：寻路验证过到不了的格子，一段时间内不再试。 */
    final Set<BlockPos> unreachable = new HashSet<>();
    /**
     * 黑名单的年龄：以前只在 {@code start()} 清空，树场被树叶 / 树苗塞满时「紧邻没有可站格」
     * 会把所有树一次一次全判成不可达，员工从此只在外圈踱步。现在每 {@link #UNREACHABLE_TTL} tick 清空一次。
     */
    private int unreachableAge;
    /** 扫描节流倒计时（T10 第 4 条；农田 / 树场共用）。 */
    int scanCooldown;
    /** 工具搜寻冷却：每次真的翻背包找工具后，30 秒内不再翻（无论有没有）。 */
    int toolSearchCd;
    /** 上次翻背包找的工具种类与结果（冷却期间直接用）。 */
    @Nullable
    ToolNeed toolCachedType;
    boolean toolCachedResult;
    /** 上一次设置的状态（只在变化时写同步数据）。 */
    private String lastMode = "";

    /** 通用背包满暂停（农田 / 树场 / 工程共用）。 */
    boolean bagPaused;
    int bagCheckCd;

    // ---- 各工种委托 ----
    final FarmingWork farming;
    final LumberWork lumber;
    final ProjectWork project;
    final CustomWork custom;
    final ZoneEnter zoneEnter;
    /** 共享工具寻找 / 可达性 / 背包判断。 */
    final WorkTools tools;
    /** 走位（踱步 / 自己发起的寻路 / 出区保护）。 */
    final WorkMovement movement;

    // ---- 牧场（v0.3.0）：动作在 RanchWork 里，循环在区域级 RanchCycle 里 ----
    final RanchWork ranch;

    // ---- 渔场（v0.3.0）：动作 / 状态机在 FisheryWork 里 ----
    final FisheryWork fishery;

    /** 工作需要的工具种类。 */
    enum ToolNeed {
        HOE(ResidentChatPool.Kind.TOOL_HOE, stack -> stack.getItem() instanceof HoeItem),
        AXE(ResidentChatPool.Kind.TOOL_AXE,
            stack -> stack.getItem() instanceof net.minecraft.world.item.AxeItem);

        final ResidentChatPool.Kind chatKind;
        private final java.util.function.Predicate<ItemStack> matcher;

        ToolNeed(ResidentChatPool.Kind chatKind, java.util.function.Predicate<ItemStack> matcher) {
            this.chatKind = chatKind;
            this.matcher = matcher;
        }

        boolean matches(ItemStack stack) {
            return this.matcher.test(stack);
        }
    }

    public ResidentWorkGoal(ResidentEntity resident) {
        this.resident = resident;
        this.farming = new FarmingWork(this);
        this.lumber = new LumberWork(this);
        this.project = new ProjectWork(this);
        this.custom = new CustomWork(this);
        this.zoneEnter = new ZoneEnter(this);
        this.tools = new WorkTools(this);
        this.movement = new WorkMovement(this);
        this.ranch = new RanchWork(this, resident);
        this.fishery = new FisheryWork(this, resident);
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        // 显式通勤指令（调试棒，以后是日程）优先：有目标就让位，别用"农作"把它压回去。
        if (this.resident.commuteTarget() != null) {
            return false;
        }
        // 体力见底（≤10%）：累瘫了，先回床，不干活；但「打断 30 秒都回不到床」已经放弃这轮睡觉时，照常回去工作。
        if (this.resident.stamina() <= ResidentEntity.EXHAUSTED_STAMINA_THRESHOLD
                && !this.resident.bedReturnGivenUp()) {
            return false;
        }
        if (!ResidentEntity.JOB_IDLE.equals(this.resident.jobKey()) || this.resident.isInCombat()) {
            return false;
        }
        // 日程门控：只有工作阶段才上班；自由时间里居民该去游荡 / 娱乐。
        if (!this.resident.schedule().isWorkPhase()) {
            return false;
        }
        this.zone = WorkZoneData.get(level).findByEmployee(this.resident.getUUID().toString());
        // 道路 / 禁行区域不算"工作场所"（道路不需要员工）
        if (this.zone != null && (ZoneType.ROAD.equals(ZoneType.of(this.zone.type()))
                || ZoneType.FORBIDDEN.equals(ZoneType.of(this.zone.type())))) {
            this.zone = null;
        }
        // 工程区没在跑 / 填充还没选方块 → 不干活，回游荡（规格 5.3）
        if (this.zone != null && this.zone.isProject()
                && (!this.zone.projectRunning()
                    || (this.zone.isFill() && this.zone.projectBlock().isEmpty()))) {
            this.zone = null;
        }
        // 0.3.4alpha12：工程刚点开始（或新绑工作）→ 先等工具检查 / 去基地取工具，别先跑到工地挖一格
        if (this.zone != null && this.resident.toolCheckRequested()) {
            return false;
        }
        return this.zone != null;
    }

    /**
     * 工程区被暂停 / 完工删掉时，本 goal 要主动结束（否则会一直占着 MOVE 站着）。
     *
     * <p>顺便把区域刷成存档里的最新版本：工程状态由服务端说了算。</p>
     */
    @Override
    public boolean canContinueToUse() {
        if (this.zone == null || !(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        // 日程到点（工作时间满 / 员工被撤 / 工作区被删）→ 立刻收工
        if (!this.resident.schedule().isWorkPhase()) {
            return false;
        }
        WorkZone current = WorkZoneData.get(level).findByKey(this.zone.key());
        if (current == null) {
            return false;
        }
        if (current.isProject()) {
            this.zone = current;
            return current.hasEmployee(this.resident.getUUID().toString())
                && current.projectRunning()
                && (!current.isFill() || !current.projectBlock().isEmpty());
        }
        // 其它类型照旧走原来的判断（员工被撤、体力见底、通勤指令等都不受影响）
        return super.canContinueToUse();
    }

    @Override
    public void start() {
        this.doorTicks = 0;
        this.laborCooldown = 0;
        this.lastMode = "";
        this.scanCooldown = 0;
        this.movement.reset();
        // 每次进入工作重新验一次可达性（地形可能变了）
        this.unreachable.clear();
        this.unreachableAge = 0;
        this.farming.reset();
        this.lumber.reset();
        this.project.reset();
        this.custom.reset();
        this.zoneEnter.reset();
        this.ranch.reset();
        this.fishery.reset();
        this.bagPaused = false;
        this.bagCheckCd = 0;
        if (this.zone != null && this.zone.isTreeFarm()) {
            TreeFarmIndex.get(this.zone).forceRescan();
        }
        // 渔场（规则 2.2 第 6 条）：员工上班时重建钓点缓存（水可能被动过）
        if (this.zone != null && this.zone.isFishery()) {
            com.worldplayers.resident.fishery.FisheryCache.invalidate(this.zone.key());
        }
    }

    @Override
    public void tick() {
        if (!(this.resident.level() instanceof ServerLevel level) || this.zone == null) {
            return;
        }
        if (--this.doorTicks <= 0) {
            this.doorTicks = 10;
            // 栅栏门统一在 ResidentEntity#tick 里处理（任何状态都会开），这里不用再管
        }
        if (this.laborCooldown > 0) {
            this.laborCooldown--;
        }
        this.movement.decayOwnMove();
        // 黑名单老化：60 秒后重试一遍（树被砍掉 / 树叶消失 / 玩家整理过地形后能自己恢复工作）
        if (++this.unreachableAge >= UNREACHABLE_TTL) {
            this.unreachableAge = 0;
            this.unreachable.clear();
        }

        // 卡方块自救（2026-11-22 主人反馈：砍树时被树叶/原木蒙住脑袋就停工）：
        // 身体两格被占住 / IN_WALL → 先挪到安全落脚点，本 tick 的临时目标全部作废重来。
        // 正在砍的那棵树保留领取（通常人还在区域内），由下一 tick 的 inside 判定决定去留。
        if (this.resident.unstickFromBlocks(level)) {
            this.lumber.clearPending();
            this.project.resetStance();
            this.fishery.reset();
            return;
        }

        // 挖掘 / 填充：员工站在区域**外面**干活（规格 5，不走「进入区域」那套）
        if (this.zone.isProject()) {
            this.project.tick(level);
            return;
        }

        boolean inside = this.zone.inWorkRangeBody(this.resident);
        if (!inside) {
            // 离开工作区域：树场正在砍的那棵树立刻失效（规则 22）
            this.lumber.abandonIfClaimed();
            this.lumber.clearPending();
            // 还没到工作地点 → 通勤状态（底下显示工作区名字）
            this.applyMode(ResidentJobs.COMMUTE, this.zone.name());
            // 2026-12-09：顶到墙也算「这一步走完了」——单格区域 / 1 格宽门口时原版常常走到格子边缘
            // 就 isDone，以前只等 isDone，结果人卡在区域外一格反复重发同一份走不到的路。
            if (this.resident.getNavigation().isDone()
                    || (this.resident.horizontalCollision && this.resident.tickCount % 10 == 0)) {
                // 2026-11-23 修：以前直接走包围盒中心，区域只有一层时中心在地面方块里 → 走不进去、
                // 只能在边缘来回蹭。改成走区域内的安全落脚点。
                this.zoneEnter.walkIntoZone(level);
            }
            this.zoneEnter.tickStuck(level);
            return;
        }
        // 已经进区：清掉进区兜底的计时
        this.zoneEnter.onInside();

        // 在工作区域里 → 「农作」等状态，底下不显示地点名字
        // 自订区域：工作状态显示详情页里写下的文字（空 → 「工作」）
        String job = ResidentJobs.workJobFor(this.zone.type());
        if (this.zone.isCustom()) {
            job = this.zone.statusText().isBlank()
                ? ResidentJobs.CUSTOM : ResidentJobs.literal(this.zone.statusText());
        }
        this.applyMode(job, "");
        // 进区之后恢复「日常基础移速」：通勤阶段的心情档加速只属于赶路，别带进区域内的踱步 / 干活
        if (this.resident.tickCount % 20 == 0) {
            this.resident.applyMovementSpeed(ResidentEntity.BASE_MOVEMENT_SPEED);
        }

        // 2026-11-23 三修（主人：工作期间员工必须待在工作区）：寻路终点跑到区域外就立刻取消。
        if (this.movement.guardInside(level)) {
            return;
        }

        if (ZoneType.FARM.equals(ZoneType.of(this.zone.type()))) {
            this.farming.tick(level);
        } else if (this.zone.isTreeFarm()) {
            this.lumber.tick(level);
        } else if (this.zone.isRanch()) {
            this.ranch.tick(level, this.zone);
        } else if (this.zone.isFishery()) {
            this.fishery.tick(level, this.zone);
        } else if (this.zone.isCustom()) {
            this.custom.tick(level);
        } else {
            this.wander(level);
        }
    }

    @Override
    public void stop() {
        this.resident.getNavigation().stop();
        // 清掉"去上班"这个状态；但**有外部通勤目标时不许动**——那是调试棒/日程下的指令，
        // clearCommute() 会把目标一起清掉，等于把主人的命令吞了。
        if (this.resident.commuteTarget() == null
                && ResidentJobs.COMMUTE.equals(this.resident.activityKey())) {
            this.resident.clearCommute();
        }
        this.resident.clearWorkActivity();
        // 树场：结束工作立刻放掉正在砍的那棵树（规则 22）
        this.lumber.abandonIfClaimed();
        this.lumber.reset();
        this.project.releaseAll();
        this.project.reset();
        this.farming.reset();
        this.custom.reset();
        this.zoneEnter.reset();
        this.bagPaused = false;
        this.lastMode = "";
        this.ranch.reset();
        this.fishery.reset();
        this.zone = null;
    }

    /** 只在状态真的变化时写同步数据（避免每 tick 刷 entityData）。 */
    void applyMode(String job, String place) {
        String key = job + "|" + place;
        // 2026-11-23 三修：不能只看 lastMode —— 社交 / 娱乐等 goal 会在工作途中把 activity 清掉或改成别的，
        // 这时 lastMode 没变（还是「农作」），以前就再也不写回去了，玩家看到工作期间的员工显示「游荡」。
        if (key.equals(this.lastMode)
                && job.equals(this.resident.activityKey())
                && place.equals(this.resident.destinationKey())) {
            return;
        }
        this.lastMode = key;
        this.resident.setWorkActivity(job, place);
    }

    // ------------------------------------------------------------------
    // 通用背包满 / 缺资源暂停（12 号规格 §5.8 阶段 B，2026-11-22）
    // ------------------------------------------------------------------

    /**
     * 所有工作区统一的「满背包 / 缺资源」暂停：**原地站着等**，每 100 tick（5 秒）探一次，
     * 有空间 / 有资源就清暂停、视为一次开工复工（农田 / 树场 / 挖掘 / 填充共用）。
     *
     * <p><b>扩展点</b>：以后做仓库类行动（去仓库 / 整理 / 丢东西）时**只改这个方法**——
     * 把「站着等」换成「进入 {@link ResidentJobs#HANDLING_BAG} 行为」即可。5 秒探测作为兜底保留。</p>
     */
    void handleBagFull(String pausedJob) {
        this.resident.getNavigation().stop();
        this.applyMode(pausedJob, "");
    }

    /** 暂停中的 5 秒探测。返回 true = 资源回来了，调用方清 {@code bagPaused} 并当作一次开工复工。 */
    boolean tickBagPause(java.util.function.BooleanSupplier hasRoom) {
        if (--this.bagCheckCd > 0) {
            return false;
        }
        this.bagCheckCd = BAG_CHECK_CD;
        return hasRoom.getAsBoolean();
    }

    // ------------------------------------------------------------------
    // 共享工具寻找 / 可达性 / 背包判断（实现在 WorkTools）
    // ------------------------------------------------------------------

    boolean ensureTool(ToolNeed need, ServerLevel level) {
        return this.tools.ensureTool(need, level);
    }

    boolean isReachable(BlockPos pos) {
        return this.tools.isReachable(pos);
    }

    boolean canAcceptAll(List<ItemStack> drops) {
        return this.tools.canAcceptAll(drops);
    }

    // ------------------------------------------------------------------
    // 移动 / 踱步 / 出区保护（实现在 WorkMovement）
    // ------------------------------------------------------------------

    boolean moveTo(double x, double y, double z, double speed) {
        return this.movement.moveTo(x, y, z, speed);
    }

    void hardStop() {
        this.movement.hardStop();
    }

    void wander(ServerLevel level) {
        this.movement.wander(level);
    }

    // ------------------------------------------------------------------
    // 诊断 / 静态入口（外部共用）
    // ------------------------------------------------------------------

    /**
     * 一行诊断（2026-12-12 T1）：给 {@code /worldplayers diag} 用。
     *
     * <p>看「上班卡在墙外 / 落脚点挑不到 / 进区兜底有没有启动」。</p>
     */
    public String diagnose() {
        StringBuilder out = new StringBuilder("work");
        out.append(" zone=").append(this.zone == null ? "-" : this.zone.name());
        if (this.zone != null) {
            out.append(" inside=").append(this.zone.inWorkRangeBody(this.resident));
        }
        out.append(" spot=").append(this.zoneEnter.commuteSpot() == null
                ? "-" : this.zoneEnter.commuteSpot().toShortString())
            .append(" spotAge=").append(this.zoneEnter.commuteSpotAge())
            .append(" retryCd=").append(this.zoneEnter.commuteRetryCd())
            .append(" entryStuck=").append(this.zoneEnter.entryStuckTicks())
            .append(" rescued=").append(this.zoneEnter.entryNudged());
        if (this.farming.target() != null) {
            out.append(" target=").append(this.farming.target().toShortString());
        }
        return out.toString();
    }

    /** 上班 / 娱乐路的「抵达格」（路网共用）。 */
    public static BlockPos zoneArrivalTarget(ServerLevel level, WorkZone work) {
        return ZoneEnter.zoneArrivalTarget(level, work);
    }

    /** 区域内离 {@code near} 最近的能站格子（牧场等共用）。 */
    static BlockPos findStandSpotNear(ServerLevel level, WorkZone work, BlockPos near) {
        return ZoneEnter.findStandSpotNear(level, work, near);
    }
}
