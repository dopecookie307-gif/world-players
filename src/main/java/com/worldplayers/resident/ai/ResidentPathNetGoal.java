package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentJobs;
import com.worldplayers.resident.WorkZone;
import com.worldplayers.resident.WorkZoneData;
import com.worldplayers.resident.path.PathAction;
import com.worldplayers.resident.path.PathNetworkData;
import com.worldplayers.resident.path.PathNode;
import com.worldplayers.resident.path.PathRoute;
import com.worldplayers.resident.path.PathTraffic;
import java.util.EnumSet;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * 居民执行路网（第二轮，`0.3.1-alpha.4`；`0.3.1-alpha.5/6` 修实机问题）。
 *
 * <p>主人要的验收：**在广东楼画一条楼梯路，居民能从四层走下来**。原版寻路走不通跨楼层，所以：</p>
 * <ol>
 *   <li>谁要去远处（调试棒通勤 / 上班 / 去娱乐区），而且直线距离超过 {@link PathRoute#MIN_TRIP_DISTANCE}；</li>
 *   <li>{@link PathRoute#plan} 在路网上找一条「入口点 → …（逐段）… → 出口点」的路线；</li>
 *   <li>这里逐点走过去（每点按它自己的动作：走 / 跳 / 爬梯 / 传送），**到了出口点就算赶路结束**；</li>
 *   <li>最后几格交回原版寻路（原来的工作 / 娱乐 / 通勤 goal 自己接着走）。</li>
 * </ol>
 *
 * <p>优先级 2，和通勤 goal 同级 → 两边共用 {@link #handlesTrip()} 判定，通勤 goal 主动让路（alpha.5）。</p>
 *
 * <p>状态显示沿用已有的**通勤 + 目的地**，速度用居民平时的走路速度。</p>
 */
public class ResidentPathNetGoal extends Goal {
    /** 路网规划用的最小距离（= 起点 / 终点离路网节点的容差，见 {@link PathRoute#plan}）。 */
    private static final double MIN_TRIP_DISTANCE = PathRoute.MIN_TRIP_DISTANCE;
    /** 到达一个点的判定：水平 1.5 格内、垂直 1.5 格内。 */
    private static final double NODE_ARRIVE_HORIZONTAL_SQ = 1.5D * 1.5D;
    /** 点本身落在方块里（画的时候被堵）→ 放宽到 2.5 格，路过就算到过。 */
    private static final double BLOCKED_NODE_ARRIVE_SQ = 2.5D * 2.5D;
    /**
     * 原版路径已经走完、离点只剩这么近（2.2 格）就直接算到点（2026-12-13 主人报回床龟速跳）。
     *
     * <p>回床时经常出现 `d=2.00 navBusy=0`：原版路径走完但离节点还差 2 格，于是每 10 tick
     * 重发同一小段，表现就是「走两步停一下 + 偶尔跳」。只在「原版没在走」时放宽，不影响正常寻路。</p>
     */
    private static final double NODE_ARRIVE_NEAR_SQ = 2.2D * 2.2D;
    private static final double NODE_ARRIVE_VERTICAL = 1.5D;
    /**
     * 楼梯专用到点口径（T2'，2026-12-12）：高差 ≤ 1.5 且水平 ≤ 1.0 就算到。
     *
     * <p>现场：`dy=1.50` 卡在 0.75 容差外 → 楼梯上永远判不到点 → 每 10 tick 重发、每 2 秒跳、
     * 直推在台阶上龟速。台阶每级 0.5，两层台阶差 1.0~1.5，但水平仍在 1 格内；
     * 一层楼至少 3~4 格，所以 1.5 不会误判楼层。</p>
     */
    private static final double NODE_ARRIVE_STAIRS_VERTICAL = 1.5D;
    private static final double NODE_ARRIVE_STAIRS_HORIZONTAL_SQ = 1.0D * 1.0D;
    /** 重新寻路的间隔。 */
    private static final int REPATH_INTERVAL = 10;
    /**
     * 沿路网走的时候的速度倍率：1.0 —— **属性走心情 / 体力档**（{@link ResidentEntity#applyTravelSpeed()}），
     * 和通勤 goal 用的是同一套（2026-11-24 主人定稿，方案 A）。
     */
    private static final double TRIP_SPEED = 1.0D;
    /** 走完路网后「最后几格」的追赶时间（10 秒）：追不到就交回原来的 goal。 */
    private static final int HANDOFF_TICKS = 20 * 10;
    /** 最后一个节点到目的地的距离（格）之内就算到了。 */
    private static final double HANDOFF_ARRIVE = 3.0D;
    /** 整趟赶路的超时（2 分钟）。 */
    private static final int TRIP_TIMEOUT_TICKS = 20 * 120;
    /** 算不出路线后的重试间隔（别每 tick 跑一次 Dijkstra）。 */
    private static final int PLAN_RETRY_TICKS = 40;
    /** 规划结果缓存多久（通勤 goal 每 tick 都会问 {@link #handlesTrip()}）。 */
    private static final int PLAN_CACHE_TICKS = 20;
    /** 这一趟走不通（点走不到 / 超时）后，同一目的地多少 tick 内交还原版寻路。 */
    private static final int GIVE_UP_TICKS = 20 * 30;

    /** 判定「原地不动」的位移阈值（格，平方）。 */
    private static final double STALL_MOVE_SQ = 0.0025D;
    /** 原地不动多少 tick 就试着跳一下 + 重新寻路（2 秒）。 */
    private static final int STALL_JUMP_TICKS = 40;
    /** 原地不动多少 tick 就放弃这个点、直接跳下一个点（6 秒）。 */
    private static final int STALL_SKIP_TICKS = 120;
    /** 「已经越过这个点」的判定：到下一个点的水平距离比到当前点近 2 格以上。 */
    private static final double PASSED_NODE_MARGIN_SQ = 4.0D;
    /** 排队时多少 tick 重试一次进段。 */
    private static final int WAIT_RECHECK_TICKS = 10;
    /** 排队超过这么久（100 tick = 5 秒）就认为撞上死锁，直接送过这一段。 */
    private static final int DEADLOCK_WAIT_TICKS = 100;

    /** 这次要去的地方。 */
    private record Destination(BlockPos pos, String name, String key) {
    }

    /** 一次规划结果：目的地 + 要依次走过的点。 */
    private record Trip(Destination destination, List<PathNode> route) {
    }

    private final ResidentEntity resident;
    private String destinationKey = "";
    /** 这一趟的最终目的地（走完路网后「最后几格」追它用）。 */
    @Nullable
    private BlockPos destinationPos;
    @Nullable
    private List<PathNode> route;
    private int index;
    private int navTicks;
    private int tripTicks;
    /** 路网走完了、正在追最后几格。 */
    private boolean handingOff;
    private int handoffTicks;
    /** 原地不动的累计 tick（楼梯卡住的检测，2026-11-24 主人报）。 */
    private int stallTicks;
    private double lastX;
    private double lastY;
    private double lastZ;

    // ---- 路网第三轮：排队 / 迎面避让（`0.3.1-alpha.11`，2026-11-24）----

    /** 这一趟正在占着的段（两个点 id）；-1 = 没占（不在段上 / 已经到点释放了）。 */
    private int segmentFrom = -1;
    private int segmentTo = -1;
    /** 正在用 {@code MoveControl} 直推的节点 id（-1 = 没有）—— 别每 10 tick 重发同一个目标。 */
    private int nudgedId = -1;
    /** 正在段口的节点上排队等通行。 */
    private boolean waiting;
    private int waitTicks;

    /** 规划缓存（通勤 goal 每 tick 都会问，别每次都跑 Dijkstra）。 */
    @Nullable
    private Trip cachedTrip;
    private String cachedKey = "";
    private int cachedAtTick = Integer.MIN_VALUE;
    /** 工程区外圈站位的规划缓存（避免每 tick 跑几十条 createPath）。 */
    @Nullable
    private BlockPos cachedProjectStance;
    private String cachedProjectZoneKey = "";
    private int cachedProjectAtTick = Integer.MIN_VALUE;
    /** 算不出路线的目的地 key 与解禁时间。 */
    private String failedKey = "";
    private int retryAfterTick;
    /** 走不通之后「交还原版」的截止时间（这段时间通勤 goal 照常跑）。 */
    private String giveUpKey = "";
    private int giveUpUntil;
    /**
     * 「走到这个出口、但最后几格走不到目的地」的出口节点 id（2026-12-12）。
     *
     * <p>主人现场「打掉门框还在原地旋转」：出口选在二楼锚点，`beginHandoff` 追目的地失败 →
     * `finish()` 干净收工 → 下一 tick 又规划出同一条路线 → 每 tick 的起步 / 到点 / 收工循环。
     * 现在记下这个出口，下一次规划把它排除，**自动换下一个出口**（比如楼下骑楼那个）。</p>
     */
    private int badExitId = -1;
    /** 上面的出口是给哪个目的地记的；换目的地就重新试所有出口。 */
    private String badExitDestKey = "";
    /** 同一趟已经换掉几个「走不通的出口」；换到 3 个就放弃这一趟（30 秒冷却）。 */
    private int badExitCount;
    /**
     * 当前节点实际要走向的站位（节点落在台阶方块里 / 不在顶面时，换成旁边真正能站的格子，0.3.4alpha13）。
     * 逻辑在 {@link PathNodeWalkTargets}（小文件，避免本类继续膨胀）。
     */
    private final PathNodeWalkTargets walkTargets = new PathNodeWalkTargets();

    public ResidentPathNetGoal(ResidentEntity resident) {
        this.resident = resident;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    /**
     * 「这一趟该不该由路网来走」——**通勤 goal 与本 goal 共用同一个判定**，保证两边不会互相卡死。
     *
     * @return true = 有可用路线，通勤 goal 应该让位
     */
    public boolean handlesTrip() {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        return basicAllowed() && planTrip(level) != null;
    }

    /** 共用的前置条件（两个 goal 都要求这些）。 */
    private boolean basicAllowed() {
        if (!this.resident.isAlive() || this.resident.isDeadOrDying() || this.resident.isSleeping()) {
            return false;
        }
        // 跟随 / 站立永远最高优先级：一切自动赶路都让位（主人 2026-11-24）
        if (!ResidentJobs.IDLE.equals(this.resident.jobKey())) {
            return false;
        }
        // 2026-12-09：正在社交（已经配对）时不许被「上班 / 娱乐」的赶路抢走 ——
        // 社交 goal 要自己借路网绕到对方身边（隔墙时尤其需要）。
        if (this.resident.socialSystem().partner() != null) {
            return false;
        }
        if (this.resident.isInCombat() || !this.resident.canLookAround()) {
            return false;
        }
        // 注意：**不能**用「体力见底就不准走路网」来挡 —— 累瘫回床正是最需要路网的一趟。
        return true;
    }

    @Override
    public boolean canUse() {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        if (!basicAllowed()) {
            return false;
        }
        Trip trip = planTrip(level);
        if (trip == null) {
            return false;
        }
        this.route = trip.route();
        this.destinationKey = trip.destination().key();
        this.destinationPos = trip.destination().pos();
        return true;
    }

    /**
     * 规划这一趟（带缓存）。目的地来源（不新开指令）：
     * 调试棒 / 回床的 {@code commuteTarget} → 上班路上的工作区 → 日程挑好的娱乐区。
     */
    @Nullable
    private Trip planTrip(ServerLevel level) {
        Destination target = pickDestination(level);
        if (target == null) {
            return null;
        }
        int now = this.resident.tickCount;
        if (target.key().equals(this.giveUpKey) && now < this.giveUpUntil) {
            return null;
        }
        if (target.key().equals(this.failedKey) && now < this.retryAfterTick) {
            return null;
        }
        if (this.cachedTrip != null && target.key().equals(this.cachedKey)
                && now - this.cachedAtTick < PLAN_CACHE_TICKS) {
            return this.cachedTrip;
        }
        if (!target.key().equals(this.cachedKey)) {
            // 换目的地：重新试所有出口，清掉「走不通出口」的记忆（2026-12-12）
            this.badExitId = -1;
            this.badExitDestKey = "";
            this.badExitCount = 0;
        }
        this.cachedKey = target.key();
        this.cachedAtTick = now;
        if (this.resident.blockPosition().distSqr(target.pos())
                < MIN_TRIP_DISTANCE * MIN_TRIP_DISTANCE) {
            this.cachedTrip = null;
            return null;
        }
        // 入口点要验「原版寻路走得到」：最近的入口被墙挡住时换成同层下一个入口
        // （2026-11-24 主人报「只能把居民拖到楼梯上才肯走」）
        List<PathNode> planned = PathRoute.plan(level, this.resident.blockPosition(), target.pos(),
            MIN_TRIP_DISTANCE, this::entryReachable, this::endAllowed);
        if (planned == null || planned.size() < 2) {
            this.failedKey = target.key();
            this.retryAfterTick = now + PLAN_RETRY_TICKS;
            this.cachedTrip = null;
            return null;
        }
        this.cachedTrip = new Trip(target, planned);
        return this.cachedTrip;
    }

    /** 居民能不能用原版寻路走到这个入口点。 */
    private boolean entryReachable(PathNode node) {
        net.minecraft.world.level.pathfinder.Path path =
            this.resident.getNavigation().createPath(node.pos(), 1);
        return path != null && path.canReach();
    }

    /**
     * 这个出口现在允不允许用（2026-12-12）。
     *
     * <p>只排除「上一次走到它、却追不到目的地」的那一个出口；换目的地就全部重新允许。</p>
     */
    private boolean endAllowed(PathNode node) {
        if (this.badExitId == -1) {
            return true;
        }
        if (!this.cachedKey.equals(this.badExitDestKey)) {
            return true;
        }
        return node.id() != this.badExitId;
    }

    @Nullable
    private Destination pickDestination(ServerLevel level) {
        // 1）调试棒 / 回床：已经有明确的通勤目标
        BlockPos commute = this.resident.commuteTarget();
        if (commute != null) {
            // 2026-12-14（0.3.4alpha3）主人现场「进房间 → 退回走廊锚点 → 再回房间」：
            // 床离她只有 4 格，路网却非要她先回到**入口点**再走一遍完整路线，走完手一交（handoff 到床）
            // 就把人拉回房间，下一 tick 又规划同一趟 —— 来回拉锯。
            // 这里和「上班 / 娱乐」用同一条口径：直线 ≤ DIRECT_WALK_DISTANCE 就直接走原版寻路，不绕路网。
            if (this.directWalk(commute)) {
                return null;
            }
            return new Destination(commute, this.resident.destinationText().getString(),
                "commute:" + commute.asLong());
        }
        // 累瘫 + 有床：这时候**只能去睡**，不许把居民带去上班 / 娱乐再折返
        // （2026-11-24 主人报「回到房间又立刻去树场、到楼梯又回房间」的死循环：
        //  工作 goal 自己会因体力拒绝上班，但路网 goal 以前不看体力，照样把它带到工作区，
        //  到了以后工作 goal 不启动、回床目标又回来 → 来回拉锯）
        if (exhaustedWithBed()) {
            return null;
        }
        // 2）上班路上（工作阶段、还没走进工作区）
        if (this.resident.schedule().isWorkPhase()) {
            WorkZone zone = WorkZoneData.get(level)
                .findByEmployee(this.resident.getUUID().toString());
            if (zone != null) {
                if (zone.isProject()) {
                    // 工程区也走路网，但目的地是**外圈站位**；key 带上站位坐标：
                    // 以前 key 只有区名，站位随员工位置变化时路网仍按旧地址走，
                    // 结果人被带到锚点、站定喊「没有我能站的地方」（2026-12-13 主人实测）。
                    BlockPos stance = this.projectStanceFor(level, zone);
                    if (stance == null) {
                        return null;
                    }
                    return new Destination(stance, zone.name(),
                        "work:" + zone.key() + "@" + stance.asLong());
                }
                if (!zone.inWorkRangeBody(this.resident)) {
                    BlockPos arrival = ResidentWorkGoal.zoneArrivalTarget(level, zone);
                    if (this.directWalk(arrival)) {
                        return null;
                    }
                    return new Destination(arrival, zone.name(), "work:" + zone.key());
                }
            }
        }
        // 3）自由时间外出的路上（0.3.4alpha9：自订 / 娱乐 / 基地区）
        if (this.resident.schedule().isFree()) {
            WorkZone planned = this.resident.schedule().outingTarget();
            if (planned != null) {
                BlockPos arrival = ResidentWorkGoal.zoneArrivalTarget(level, planned);
                if (arrival != null && !this.directWalk(arrival)) {
                    return new Destination(arrival, planned.name(), "fun:" + planned.key());
                }
            }
        }
        return null;
    }

    /**
     * 目的地就在旁边（直线 ≤ {@link PathRoute#DIRECT_WALK_DISTANCE} 格）**且同层**：
     * 直接走原版寻路，不绕路网。
     *
     * <p>2026-12-12 主人：「距离预定工作区更近的时候，居民舍近求远的先到路网，再下来走到工作区」。</p>
     * <p>0.3.4alpha13（ari 卡一楼）：以前只看 3D 直线距离，床在二楼时走到楼下（水平 5 格 / 垂直 4 格）
     * 就被判「够近」→ 路网中途收工 → 原版爬不上最后一段楼梯 → 永久卡住。
     * 现在跨层的目标一律继续走路网（{@link PathRoute#directWalkAllowed}）。</p>
     */
    private boolean directWalk(BlockPos target) {
        return PathRoute.directWalkAllowed(this.resident.blockPosition(), target);
    }

    /** 工程区外圈站位（缓存 {@link #PLAN_CACHE_TICKS}；找不到 = 这次不走路网，交给工作 goal 自己走）。 */
    @Nullable
    private BlockPos projectStanceFor(ServerLevel level, WorkZone zone) {
        int now = this.resident.tickCount;
        if (this.cachedProjectStance != null && zone.key().equals(this.cachedProjectZoneKey)
                && now - this.cachedProjectAtTick < PLAN_CACHE_TICKS) {
            return this.cachedProjectStance;
        }
        this.cachedProjectStance = com.worldplayers.resident.project.ProjectStance.find(
            level, zone, this.resident, java.util.Set.of());
        this.cachedProjectZoneKey = zone.key();
        this.cachedProjectAtTick = now;
        return this.cachedProjectStance;
    }

    /**
     * 体力见底（≤10%）又有床 —— 这时候路网只负责「回床」，**不接上班 / 娱乐**。
     *
     * <p>不跟着 `bedReturnGivenUp` 松口：那会让「放弃这轮睡觉」的 60 秒里居民又被网络带去工作区，
     * 然后回床目标一来又往回走，来回拉锯（主人 2026-11-24 报的树场 / 房间死循环）。
     * 真放弃了睡觉的居民，上班走路交回原版寻路即可。</p>
     */
    private boolean exhaustedWithBed() {
        return this.resident.stamina() <= ResidentEntity.EXHAUSTED_STAMINA_THRESHOLD
            && this.resident.bedPos() != null;
    }

    @Override
    public void start() {
        this.index = 0;
        this.navTicks = 0;
        this.stallTicks = 0;
        this.tripTicks = 0;
        this.waiting = false;
        this.waitTicks = 0;
        this.segmentFrom = -1;
        this.segmentTo = -1;
        this.nudgedId = -1;
        this.lastX = this.resident.getX();
        this.lastY = this.resident.getY();
        this.lastZ = this.resident.getZ();
        this.resident.setPathTripActive(true);
        // 状态显示：沿用已有的「通勤 + 目的地」（主人 2026-11-24：不要单独的「赶路」状态）
        this.applyTripStatus(ResidentJobs.COMMUTE);
        // 速度：走 WP 已有的移速系统（心情档 + 体力/饥饿封顶），和通勤 goal 完全一致
        this.applyTripSpeed();
        this.walkToCurrentNode(true);
    }

    /**
     * 写这一趟的状态显示（「通勤 + 目的地」／排队时「等待通行 + 目的地」）。
     *
     * <p>2026-11-24 第三轮新增「等待通行」：底下那行仍然是目的地，玩家一眼看出「他在等路」。</p>
     */
    private void applyTripStatus(String jobId) {
        String name = this.destinationName();
        if (name.isEmpty() && this.resident.commuteTarget() != null) {
            name = this.resident.destinationKey();
        }
        this.resident.setWorkActivity(jobId, name);
    }

    /** 每 20 tick 重新套一次速度（心情 / 体力变化立刻生效，口径 = 心情·体力档）。 */
    private void applyTripSpeed() {
        this.resident.applyTravelSpeed();
    }

    private String destinationName() {
        Trip trip = this.cachedTrip;
        return trip == null ? "" : trip.destination().name();
    }

    @Override
    public boolean canContinueToUse() {
        if (!basicAllowed()) {
            return false;
        }
        if (this.tripTicks >= TRIP_TIMEOUT_TICKS) {
            return false;
        }
        // 目的地没了（区域被删 / 指令被清 / 日程改主意）→ 收工
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        Destination current = pickDestination(level);
        if (current == null || !current.key().equals(this.destinationKey)) {
            return false;
        }
        // 「追最后几格」阶段：路线已经清空，但这一趟还没结束
        if (this.handingOff) {
            return this.handoffTicks <= HANDOFF_TICKS;
        }
        return this.route != null && this.index < this.route.size();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        this.tripTicks++;
        this.trackProgress();
        if (this.resident.tickCount % 20 == 0) {
            this.applyTripSpeed();
        }
        // 段占用每 10 tick 刷新一次（实体被卸载 / goal 异常结束由 PathTraffic 的老化兜底）
        if (this.resident.tickCount % 10 == 0) {
            this.touchSegment();
        }
        // 在段口排队等通行：别的什么都不做（stallTicks 由 tickWaiting 清零，别误判成「卡住」）
        if (this.waiting) {
            this.tickWaiting();
            return;
        }
        // 路网走完了：追最后几格（以前直接交还原版，结果站在出口锚点上不动）
        if (this.handingOff) {
            this.tickHandoff();
            return;
        }
        if (this.route == null || this.index >= this.route.size()) {
            return;
        }
        PathNode node = this.route.get(this.index);

        // 1）已经越过这个点（楼梯上点太密 / 点落在方块里）：到下一个点更近就直接算过点
        if (this.index + 1 < this.route.size()
                && passedNext(this.route.get(this.index + 1), node)) {
            this.advance(false);
            return;
        }
        // 2）正常到点
        if (this.atNode(node)) {
            this.advance(true);
            return;
        }
        // 3）还没到：原版路径还在走就让它走完（T2'），别每 10 tick 重新下发把直推 / 移动打断。
        //    以前是「到期就重发」，楼梯上原版路径每次都很短、很快 isDone，于是每 10 tick 重算一次，
        //    玩家看到的就是台阶上「缓慢走 + 跳」。
        if (this.navigationBusy()) {
            this.navTicks = REPATH_INTERVAL;
        } else if (--this.navTicks <= 0) {
            this.navTicks = REPATH_INTERVAL;
            this.walkToCurrentNode(false);
        }
        // 4）原地不动（楼梯卡住）：先跳一下、重算路；还不动就放弃这一趟
        //    T2'：原版路径还在走时只给一个跳（爬台阶），**不重下发**——force 重发会打断正在走的移动，
        //    楼梯上就表现成「缓慢走 + 跳」。真卡住（4 秒仍未推进）才允许抢回控制权。
        if (this.stallTicks == STALL_JUMP_TICKS) {
            this.resident.getJumpControl().jump();
            if (!this.navigationBusy()) {
                // 给原版寻路一次重试机会（可能是临时被实体 / 方块堵住，不一定是点画坏了）
                this.nudgedId = -1;
                this.walkToCurrentNode(true);
            }
        } else if (this.stallTicks == STALL_JUMP_TICKS * 2) {
            this.resident.getJumpControl().jump();
            this.nudgedId = -1;
            this.walkToCurrentNode(true);
        } else if (this.stallTicks > STALL_SKIP_TICKS) {
            // 这个点走不到（点悬空 / 点被方块埋 / 楼梯太窄）：结束这一趟，交给原版寻路兜底
            this.giveUp();
        }
    }

    /** 走完路网后的「最后几格」：能走就走到目的地附近，走不动 / 超时就把控制权还给原来的 goal。 */
    private void tickHandoff() {
        if (++this.handoffTicks > HANDOFF_TICKS || this.destinationPos == null) {
            this.finish();
            return;
        }
        if (this.resident.blockPosition().distSqr(this.destinationPos)
                <= HANDOFF_ARRIVE * HANDOFF_ARRIVE) {
            this.finish();
            return;
        }
        // 2026-12-14（0.3.4alpha3）修「进房间 / 出走廊来回」：
        // moveTo 只是**下发指令**，原版寻路要到下一 tick 才算出来，刚下发的瞬间 isDone() 仍是 true。
        // 以前这里见到 isDone 就 finish() —— 人一步都没走，这一趟就被判「走完了」，下一 tick 又规划同一趟，
        // 表现出来就是「走进房间 → 退回走廊锚点 → 又走进去」。现在改成按节流重发，只有**真卡住**才结束。
        if (--this.navTicks > 0) {
            if (this.stallTicks > STALL_SKIP_TICKS) {
                this.finish();
            }
            return;
        }
        this.navTicks = REPATH_INTERVAL;
        this.resident.getNavigation().moveTo(
            this.destinationPos.getX() + 0.5D, this.destinationPos.getY(),
            this.destinationPos.getZ() + 0.5D, TRIP_SPEED);
    }

    /**
     * 开始「追最后几格」：目的地能用原版走过去才追，否则直接交回给原来的 goal。
     *
     * <p>2026-12-12（主人现场「打掉门框还在原地旋转」）：以前出口走到、最后几格走不到就
     * `finish()` 干净收工，下一 tick 又能规划出同一条路线 → 每 tick「起步 → 到点 → 收工」循环，
     * 玩家看到的就是在原地旋转。现在把**这个走不通的出口**记下来，下一次规划排除它、
     * 自动换下一个出口；所有出口都试过还不行，才会进入 30 秒的 `giveUp` 冷却。</p>
     */
    private void beginHandoff() {
        int exitId = this.route == null || this.route.isEmpty()
            ? -1 : this.route.get(this.route.size() - 1).id();
        this.route = null;
        this.index = 0;
        if (this.destinationPos == null
                || this.resident.blockPosition().distSqr(this.destinationPos)
                    <= HANDOFF_ARRIVE * HANDOFF_ARRIVE) {
            this.finish();
            return;
        }
        if (!this.canReach(this.destinationPos)) {
            this.badExitId = exitId;
            this.badExitDestKey = this.destinationKey;
            if (++this.badExitCount >= 3) {
                // 换了 3 个出口都追不到目的地：判这一趟走不通，30 秒交还原版
                this.giveUp();
                return;
            }
            this.finish();
            return;
        }
        this.handingOff = true;
        this.handoffTicks = 0;
        this.stallTicks = 0;
        this.navTicks = REPATH_INTERVAL;
        this.resident.getNavigation().moveTo(
            this.destinationPos.getX() + 0.5D, this.destinationPos.getY(),
            this.destinationPos.getZ() + 0.5D, TRIP_SPEED);
    }

    /** 原版寻路能不能走到这个方块（用来跳过画歪 / 被埋的点）。 */
    private boolean canReach(BlockPos pos) {
        net.minecraft.world.level.pathfinder.Path path =
            this.resident.getNavigation().createPath(pos, 1);
        return path != null && path.canReach();
    }

    /** 记录「有没有真的在走」（`navDone` 只是说原版路径走完了，不代表人在动）。 */
    private void trackProgress() {
        double movedSq = this.resident.position()
            .distanceToSqr(this.lastX, this.lastY, this.lastZ);
        if (movedSq > STALL_MOVE_SQ) {
            this.stallTicks = 0;
            this.lastX = this.resident.getX();
            this.lastY = this.resident.getY();
            this.lastZ = this.resident.getZ();
        } else {
            this.stallTicks++;
        }
    }

    /** 到下一个点的水平距离比到当前点近 {@link #PASSED_NODE_MARGIN_SQ} 格² 以上 = 已经越过当前点。 */
    private boolean passedNext(PathNode next, PathNode current) {
        double toNext = horizontalDistSq(next);
        double toCurrent = horizontalDistSq(current);
        return toNext + PASSED_NODE_MARGIN_SQ < toCurrent;
    }

    /** 到下一个点（或结束这一趟）。 */
    private void advance(boolean performAction) {
        PathNode node = this.route == null ? null : this.route.get(this.index);
        if (node != null) {
            this.performAction(node);
        }
        // 到点了：把刚走完的那一段的通行权还回去（别人可以接着走）
        this.releaseSegment();
        this.index++;
        this.stallTicks = 0;
        this.navTicks = 0;
        this.nudgedId = -1;
        this.lastX = this.resident.getX();
        this.lastY = this.resident.getY();
        this.lastZ = this.resident.getZ();
        if (this.route == null || this.index >= this.route.size()) {
            // 到出口点了：接「最后几格」（能走就走过去，走不到再交还原版）
            this.beginHandoff();
            return;
        }
        // 下一段：先占段，占不到就在这个节点上排队（「等待通行」）
        if (!this.beginNextSegment()) {
            return;
        }
        // 不在到点瞬间强制重发：原版路径还在走时让它走完（下楼时每层一个节点，
        // 强制重发会让居民每层「停一下 / 跳一下」——2026-12-13 主人实测）。
        this.walkToCurrentNode(false);
    }

    // ------------------------------------------------------------------
    // 第三轮：段的预约 / 排队 / 死锁兜底（`0.3.1-alpha.11`，2026-11-24）
    // ------------------------------------------------------------------

    /** 走向 {@code route[index]} 之前，先预约「上一个点 → 这个点」这一段。 */
    private boolean beginNextSegment() {
        if (this.route == null || this.index <= 0 || this.index >= this.route.size()) {
            return true;
        }
        PathNode from = this.route.get(this.index - 1);
        PathNode to = this.route.get(this.index);
        if (this.tryEnterSegment(from, to)) {
            return true;
        }
        this.startWaiting();
        return false;
    }

    /** 段容量 = 两端点宽度取小；没有被路网记录成段的位置直接放行。 */
    private boolean tryEnterSegment(PathNode from, PathNode to) {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return true;
        }
        if (from.id() == to.id()) {
            return true;
        }
        PathNetworkData data = PathNetworkData.get(level);
        if (!data.hasSegment(from.id(), to.id())) {
            this.segmentFrom = from.id();
            this.segmentTo = to.id();
            return true;
        }
        int capacity = Math.max(1, Math.min(from.width(), to.width()));
        PathTraffic.Enter enter = PathTraffic.of(level).tryEnter(from.id(), to.id(),
            this.resident.getUUID(), capacity, level.getGameTime());
        if (enter == PathTraffic.Enter.FULL) {
            return false;
        }
        this.segmentFrom = from.id();
        this.segmentTo = to.id();
        return true;
    }

    private void releaseSegment() {
        if (this.segmentFrom < 0) {
            return;
        }
        if (this.resident.level() instanceof ServerLevel level) {
            PathTraffic.of(level).release(this.segmentFrom, this.segmentTo,
                this.resident.getUUID());
        }
        this.segmentFrom = -1;
        this.segmentTo = -1;
    }

    private void touchSegment() {
        if (this.segmentFrom < 0 || this.segmentTo < 0) {
            return;
        }
        if (this.resident.level() instanceof ServerLevel level) {
            PathTraffic.of(level).touch(this.segmentFrom, this.segmentTo,
                this.resident.getUUID(), level.getGameTime());
        }
    }

    /** 段口排队：停下脚步、状态改成「等待通行」，并尽量侧身让开节点。 */
    private void startWaiting() {
        if (this.waiting) {
            return;
        }
        this.waiting = true;
        this.waitTicks = 0;
        this.stallTicks = 0;
        this.resident.getNavigation().stop();
        this.applyTripStatus(ResidentJobs.WAITING);
        this.stepAside();
    }

    /** 排队等待中：每 {@link #WAIT_RECHECK_TICKS} tick 试一次进段；等太久就死锁兜底。 */
    private void tickWaiting() {
        this.waitTicks++;
        this.stallTicks = 0;
        // 等久了：对面可能卡在段上。先把这一趟的居民直接送到下一节点（主人：保证每个人都能走过去）
        if (this.waitTicks > DEADLOCK_WAIT_TICKS && this.teleportPastSegment()) {
            return;
        }
        if (this.waitTicks % WAIT_RECHECK_TICKS != 0) {
            return;
        }
        if (this.route == null || this.index <= 0 || this.index >= this.route.size()) {
            this.waiting = false;
            return;
        }
        PathNode from = this.route.get(this.index - 1);
        PathNode to = this.route.get(this.index);
        if (!this.tryEnterSegment(from, to)) {
            return;
        }
        this.waiting = false;
        this.waitTicks = 0;
        this.applyTripStatus(ResidentJobs.COMMUTE);
        this.walkToCurrentNode(true);
    }

    /**
     * 死锁兜底：排队太久，直接把居民送到下一个节点（算走到、继续走），别人也能过去。
     *
     * @return true = 已经处理过（这一趟继续往前），false = 没法传送（交给调用方继续等）
     */
    private boolean teleportPastSegment() {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        if (this.route == null || this.index <= 0 || this.index >= this.route.size()) {
            return false;
        }
        PathNode to = this.route.get(this.index);
        // 0.3.4alpha13：节点在台阶方块里时落到它上方真的能站的位置（之前的 isSafeStand 会拒绝）
        BlockPos dest = this.walkTarget(to);
        if (!this.resident.isClearStand(level, dest)) {
            // 点被方块埋住 / 悬空：传送会卡进去。直接强行进段（双方都过，物理上推挤一下就好）
            this.waiting = false;
            this.waitTicks = 0;
            this.applyTripStatus(ResidentJobs.COMMUTE);
            this.walkToCurrentNode(true);
            return true;
        }
        this.releaseSegment();
        this.resident.teleportTo(dest.getX() + 0.5D, dest.getY(), dest.getZ() + 0.5D);
        this.resident.getNavigation().stop();
        this.waiting = false;
        this.waitTicks = 0;
        this.applyTripStatus(ResidentJobs.COMMUTE);
        this.index++; // 已经到 to 了
        this.stallTicks = 0;
        this.navTicks = 0;
        this.lastX = this.resident.getX();
        this.lastY = this.resident.getY();
        this.lastZ = this.resident.getZ();
        if (this.index >= this.route.size()) {
            this.beginHandoff();
            return true;
        }
        if (this.beginNextSegment()) {
            this.walkToCurrentNode(true);
        }
        return true;
    }

    /**
     * 排队时侧身让开节点：在所在节点周围找一个能站、离自己最近的邻格站过去，
     * 别挡在路口（路网段本来就窄，站着不动就是堵门）。
     */
    private void stepAside() {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return;
        }
        if (this.route == null || this.index <= 0 || this.index >= this.route.size()) {
            return;
        }
        BlockPos base = this.route.get(this.index - 1).pos();
        BlockPos current = this.resident.blockPosition();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                BlockPos candidate = base.offset(dx, 0, dz);
                if (!ResidentEntity.isSafeStand(level, candidate)) {
                    continue;
                }
                if (candidate.equals(current)) {
                    continue;
                }
                double distance = candidate.distSqr(current);
                if (distance < bestDist) {
                    bestDist = distance;
                    best = candidate;
                }
            }
        }
        if (best == null || bestDist > 4.0D) {
            return;
        }
        this.resident.getNavigation().moveTo(best.getX() + 0.5D, best.getY(),
            best.getZ() + 0.5D, TRIP_SPEED);
    }

    private double horizontalDistSq(PathNode node) {
        return this.horizontalDistSq(node.pos());
    }

    private double horizontalDistSq(BlockPos pos) {
        double dx = this.resident.getX() - (pos.getX() + 0.5D);
        double dz = this.resident.getZ() - (pos.getZ() + 0.5D);
        return dx * dx + dz * dz;
    }

    /**
     * 原版寻路当前是否**正在走一条没走完的路径**（T2'）。
     *
     * <p>用来区分「原版还在走」和「原版已经走完 / 根本没路」：前者别重下发目标，
     * 否则每 10 tick 重算一次路径会把正在进行的移动（含 {@code MoveControl} 直推）打断。</p>
     */
    private boolean navigationBusy() {
        net.minecraft.world.level.pathfinder.Path path = this.resident.getNavigation().getPath();
        return path != null && !this.resident.getNavigation().isDone();
    }

    private void walkToCurrentNode(boolean force) {
        if (this.route == null || this.index >= this.route.size()) {
            return;
        }
        PathNode node = this.route.get(this.index);
        if (!force && this.resident.getNavigation().getPath() != null
                && !this.resident.getNavigation().isDone()) {
            return;
        }
        if (this.nudgedId == node.id()) {
            // 已经在用 MoveControl 直推这个点：千万别再让原版寻路接管（那会把直推覆盖掉）
            return;
        }
        // 0.3.4alpha13：节点在台阶方块里 / 不在顶面时，走「实际能站的格子」而不是方块中心
        BlockPos target = this.walkTarget(node);
        if (this.navigateTo(node, target)) {
            return;
        }
        // 2026-12-09：原版给不出路（Create 装饰方块 / 一格宽楼梯 / 被埋的点）→ 直接朝节点迈步。
        // 以前会每 10 tick 重发同一份「走不到的路」，玩家看到的就是站在原地抽搐旋转。
        if (this.nudgeTo(node, target)) {
            return;
        }
        // 这个点原版走不到（画歪 / 被方块埋 / 隔着一层楼）：往后看 1~2 个点，能走到就直接跳过
        for (int ahead = 1; ahead <= 2 && this.index + ahead < this.route.size(); ahead++) {
            PathNode candidate = this.route.get(this.index + ahead);
            BlockPos aheadTarget = this.walkTarget(candidate);
            if (!this.canReach(aheadTarget)) {
                continue;
            }
            this.index += ahead;
            this.stallTicks = 0;
            this.navTicks = 0;
            // 跳过一个走不到的点 = 抄近路绕过它：原来那一段的占用先留着，
            // 等真的到下一个点（advance）再一起还回去，别人不会从后面挤上来。
            this.navigateTo(candidate, aheadTarget);
            return;
        }
    }

    /** 节点的实际站位（一般就是节点本身；台阶 / 薄平台 / 被埋的点会换到旁边能站的格子）。 */
    private BlockPos walkTarget(PathNode node) {
        if (this.resident.level() instanceof ServerLevel level) {
            return this.walkTargets.targetFor(level, this.resident, node.pos());
        }
        return node.pos();
    }

    private boolean navigateTo(PathNode node, BlockPos target) {
        boolean moved = this.resident.getNavigation().moveTo(
            target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D, TRIP_SPEED);
        if (!moved) {
            return false;
        }
        // 原版给了路径 ≠ 能走到：路径被截断在墙边 / 楼梯口时 canReach() 是 false，
        // 以前会沿着这半截路走两步就停住，然后每 10 tick 重来 —— 玩家看到的就是原地打转。
        net.minecraft.world.level.pathfinder.Path path = this.resident.getNavigation().getPath();
        return path == null || path.canReach();
    }

    /**
     * 原版寻路给不出路时的兜底：**路网节点是玩家标定的可走位置**，直接朝它迈步。
     *
     * @return true = 已经接管这一脚（调用方别再重算路径）
     */
    private boolean nudgeTo(PathNode node, BlockPos target) {
        if (Math.abs(this.resident.getY() - target.getY()) > 1.25D) {
            // 差一整层：直推会穿模，交给调用方去试后面的点
            return false;
        }
        if (this.nudgedId == node.id()) {
            return true; // 已经在朝这个点迈步了，别每 10 tick 重新下发
        }
        this.nudgedId = node.id();
        // 必须先停掉被截断的原版路径，否则 PathNavigation 每 tick 会把 MoveControl 覆盖回去
        this.resident.getNavigation().stop();
        this.resident.getMoveControl().setWantedPosition(
            target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D, TRIP_SPEED);
        return true;
    }

    /** 到点后的动作（走 / 跳 / 爬梯 / 传送）。 */
    private void performAction(PathNode node) {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return;
        }
        PathAction action = node.action();
        if (action == PathAction.JUMP) {
            this.resident.getJumpControl().jump();
        } else if (action == PathAction.TELEPORT) {
            // 传送点：直接落到这个点上（必须能站，不然会卡进方块）；节点在台阶里就落到它顶面
            BlockPos target = this.walkTarget(node);
            if (this.resident.isClearStand(level, target)) {
                this.resident.teleportTo(target.getX() + 0.5D, target.getY(),
                    target.getZ() + 0.5D);
            }
        }
        // WALK / CLIMB：原版寻路上台阶 / 贴梯子自己会处理
    }

    /**
     * 到达一个点：水平按「点是否被方块埋住」放宽，垂直 0.75 格内（楼梯上下层不算到达）。
     *
     * <p>2026-12-09：以前垂直容差 1.5 格 → 站在楼梯**下面一层**就被判「到过上面那一点」，
     * 于是反复 advance / 回退，玩家看到的是在单格楼梯上原地抽搐旋转。现在高差 > 0.75 不算到，
     * 只有「要跳上去」的点（JUMP）才放宽到 1.5。</p>
     *
     * <p>T2'（2026-12-12）：楼梯上每级台阶 0.5、两层差 1.0~1.5，`dy=1.50` 永远卡在 0.75 外，
     * 于是把**水平收紧到 1.0**、垂直放宽到 1.5 单独认一次「到点」——垂直宽了但水平只有 1 格，
     * 站在楼梯下面一层时水平距离通常已经 >1 格，不会再误判楼层。</p>
     */
    private boolean atNode(PathNode node) {
        // 0.3.4alpha13：用「实际站位」判定到点（节点在台阶方块里时，站到它顶面就算到）
        BlockPos target = this.walkTarget(node);
        double dy = Math.abs(this.resident.getY() - target.getY());
        double horizontalSq = this.horizontalDistSq(target);
        if (horizontalSq <= NODE_ARRIVE_STAIRS_HORIZONTAL_SQ
                && dy <= NODE_ARRIVE_STAIRS_VERTICAL) {
            return true;
        }
        if (dy > 0.75D && !(node.action() == PathAction.JUMP && dy <= NODE_ARRIVE_VERTICAL)) {
            return false;
        }
        // 原版路径已经走完、离点只剩 2.2 格内：直接算到点（别每 10 tick 重发同一小段）
        if (!this.navigationBusy() && horizontalSq <= NODE_ARRIVE_NEAR_SQ) {
            return true;
        }
        double limit = NODE_ARRIVE_HORIZONTAL_SQ;
        if (this.resident.level().getBlockState(target).blocksMotion()) {
            limit = BLOCKED_NODE_ARRIVE_SQ;
        }
        return horizontalSq <= limit;
    }

    /** 正常走完整条路线：**不设冷却**（到了出口点后起点=出口点，下一次规划自然就返回 null）。 */
    private void finish() {
        this.releaseSegment();
        this.waiting = false;
        this.waitTicks = 0;
        this.route = null;
        this.index = 0;
        this.handingOff = false;
        this.handoffTicks = 0;
        this.cachedTrip = null;
        this.cachedAtTick = Integer.MIN_VALUE;
    }

    /**
     * 一行诊断（2026-12-12 T1）：给 {@code /worldplayers diag} 用。
     *
     * <p>目标：现场一跑就能看出「卡在哪一步」——是没进路网（giveUp）、在等段、在追最后几格，
     * 还是站在节点旁边 `atNode` 判不到、每 10 tick 重发。字段全部是真实运行时值，不改任何行为。</p>
     */
    public String diagnose() {
        StringBuilder out = new StringBuilder();
        out.append("route=").append(this.route == null ? "-" : this.index + "/" + this.route.size())
            .append(" dest=").append(this.destinationKey.isEmpty() ? "-" : this.destinationKey)
            .append(" repath=").append(this.navTicks)
            .append(" navBusy=").append(this.navigationBusy() ? 1 : 0)
            .append(" stall=").append(this.stallTicks)
            .append(" trip=").append(this.tripTicks);
        if (this.route != null && this.index < this.route.size()) {
            PathNode node = this.route.get(this.index);
            out.append(" node=").append(node.pos().toShortString())
                .append(" d=").append(String.format(java.util.Locale.ROOT, "%.2f",
                    Math.sqrt(this.horizontalDistSq(node))))
                .append(" dy=").append(String.format(java.util.Locale.ROOT, "%.2f",
                    Math.abs(this.resident.getY() - node.pos().getY())))
                .append(" action=").append(node.action());
        }
        if (this.route != null && !this.route.isEmpty()) {
            // T4 诊断（2026-12-12）：入口 / 出口坐标 —— 看「是不是绕到别的楼层再下来」
            out.append(" enter=").append(this.route.get(0).pos().toShortString())
                .append(" exit=").append(this.route.get(this.route.size() - 1).pos().toShortString());
        }
        if (this.destinationPos != null) {
            out.append(" target=").append(this.destinationPos.toShortString());
        }
        if (this.waiting) {
            out.append(" wait=").append(this.waitTicks);
        }
        if (this.handingOff) {
            out.append(" handoff=").append(this.handoffTicks);
        }
        if (this.nudgedId != -1) {
            out.append(" nudged=").append(this.nudgedId);
        }
        if (this.badExitId != -1) {
            out.append(" badExit=").append(this.badExitId);
        }
        int giveUpLeft = this.giveUpUntil - this.resident.tickCount;
        if (giveUpLeft > 0) {
            out.append(" giveUp=").append(giveUpLeft).append('t').append(" key=").append(this.giveUpKey);
        }
        int retryLeft = this.retryAfterTick - this.resident.tickCount;
        if (retryLeft > 0) {
            out.append(" retry=").append(retryLeft).append('t');
        }
        return out.toString();
    }

    /** 这一趟走不通：30 秒内同一目的地交还原版寻路（之后可以再试一次）。 */
    private void giveUp() {
        this.releaseSegment();
        this.waiting = false;
        this.waitTicks = 0;
        this.giveUpKey = this.destinationKey;
        this.giveUpUntil = this.resident.tickCount + GIVE_UP_TICKS;
        this.failedKey = this.destinationKey;
        this.retryAfterTick = this.resident.tickCount + GIVE_UP_TICKS;
        this.route = null;
        this.index = 0;
        this.handingOff = false;
        this.handoffTicks = 0;
        this.cachedTrip = null;
        // 放弃这一趟 = 30 秒后重新试所有出口（不再记仇）
        this.badExitId = -1;
        this.badExitDestKey = "";
        this.badExitCount = 0;
    }

    @Override
    public void stop() {
        this.resident.getNavigation().stop();
        this.resident.applyMovementSpeed(ResidentEntity.BASE_MOVEMENT_SPEED);
        this.resident.setPathTripActive(false);
        // 第三轮：结束这一趟就把段让出来（同一段别的居民还在等）
        this.releaseSegment();
        if (this.resident.level() instanceof ServerLevel level) {
            PathTraffic.of(level).releaseAll(this.resident.getUUID());
        }
        this.waiting = false;
        this.waitTicks = 0;
        this.route = null;
        this.index = 0;
        this.stallTicks = 0;
        this.handingOff = false;
        this.handoffTicks = 0;
        this.nudgedId = -1;
        this.destinationPos = null;
        this.cachedTrip = null;
        // 清掉「通勤」状态；调试棒 / 回床的目标由原来的通勤 goal 接管（它的目的地数据没被覆盖）
        if (this.resident.commuteTarget() == null) {
            this.resident.setWorkActivity(null, "");
        } else if (ResidentJobs.IDLE.equals(this.resident.jobKey())) {
            // 2026-12-12 修：只有自由活动才把状态写回「通勤」。
            // 以前这里无条件写 COMMUTE —— 玩家切到「跟随」后 goal 被 stop，又把 activity 盖回通勤，
            // Jade / 浮窗就显示「跟随 → 通勤」。
            this.resident.setActivity(ResidentJobs.COMMUTE);
        }
    }

    /** 诊断用：现在正在赶路吗（/worldplayers diag）。 */
    public boolean running() {
        return this.route != null && this.index < this.route.size();
    }

    /** 诊断 / U0 救援用：当前要走的节点（没有路线 = null）。 */
    @Nullable
    public PathNode currentNode() {
        if (this.route == null || this.index >= this.route.size()) {
            return null;
        }
        return this.route.get(this.index);
    }

    /** 诊断用：当前要去哪。 */
    @Nullable
    public BlockPos destination() {
        Trip trip = this.cachedTrip;
        return trip == null ? null : trip.destination().pos();
    }
}
