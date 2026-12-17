package com.worldplayers.resident.ai;

import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.path.PathAction;
import com.worldplayers.resident.path.PathNode;
import com.worldplayers.resident.path.PathRoute;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.pathfinder.Path;

/**
 * 轻量「借路网绕一段」助手（2026-12-09，主人要求：社交 / 战斗增援也要先找路网）。
 *
 * <p>为什么不用 {@link ResidentPathNetGoal}：那个 goal 是一整趟独立行程（优先级 2、只有
 * 上班 / 娱乐 / 调试棒三种目的地、还要排队和写状态）。社交与战斗有自己的目标对象、优先级和
 * 打断规则，需要的是「**原版寻路到不了目标 → 借路网走几段 → 到了就交回原版**」这一小块能力。</p>
 *
 * <p>行为约定（2026-12-09 第三轮修正）：</p>
 * <ul>
 *   <li>只在「原版 {@code canReach} 到不了目标」时自动接管（战斗里就是隔着墙 / 隔一层楼）；</li>
 *   <li>**只锚点「下车」**（锚点 = 车站、路径点 = 道路）：出口由 {@link PathRoute} 负责只挑锚点；</li>
 *   <li>走完路网后如果原版还是走不到目标，**过一会儿再探一次路网**（每 10 秒最多 3 趟）；</li>
 *   <li>原版给不出路时用 {@code MoveControl} 直推节点（Create 装饰方块 / 一格宽楼梯原版常常判不通过）；</li>
 *   <li>不参与段排队 —— 社交 / 战斗都是短途，不会和别的居民在窄段上迎面撞。</li>
 * </ul>
 */
final class PathShortcut {
    /** 自动规划的最小间隔（别每 tick 跑 Dijkstra）。 */
    private static final int PLAN_COOLDOWN = 20;
    /** 规划失败后，同一个目的地多少 tick 内不再试。 */
    private static final int REFUSE_TICKS = 60;
    /** 沿路网走时原地不动多少 tick 就重算（2 秒）。 */
    private static final int STALL_TICKS = 40;
    /** 最多重算几次（之后交还原版）。 */
    private static final int MAX_REPLANS = 2;
    /** 「借路网」的限流：多久算一轮、一轮最多几趟。 */
    private static final int TRIP_WINDOW = 200;
    private static final int MAX_TRIPS = 3;
    /** 「在移动」的位移阈值（格²）。 */
    private static final double STALL_MOVE_SQ = 0.0025D;
    /** 到点判定：水平 1.5 格、垂直 1.5 格（与 ResidentPathNetGoal 一致）。 */
    private static final double NODE_ARRIVE_HORIZONTAL_SQ = 1.5D * 1.5D;
    private static final double NODE_ARRIVE_VERTICAL = 1.5D;

    private final ResidentEntity resident;
    /** 允不允许在路网的 TELEPORT 节点做传送（基地存取期间为 false，0.3.4alpha12）。 */
    private final boolean allowTeleport;
    private List<PathNode> route = List.of();
    private int index;
    private int planCd;
    private int replans;
    private int stallTicks;
    private double lastX;
    private double lastY;
    private double lastZ;
    private String refusedKey = "";
    private int refusedUntil;
    /** 需要重新下发一次移动（刚规划好 / 刚推进到下一个点）。 */
    private boolean needsMove;
    /** 借路网的限流计数（防止走完又立刻重新规划，来回打转）。 */
    private int trips;
    private int tripsResetAt;

    PathShortcut(ResidentEntity resident) {
        this(resident, true);
    }

    PathShortcut(ResidentEntity resident, boolean allowTeleport) {
        this.resident = resident;
        this.allowTeleport = allowTeleport;
    }

    /** 丢掉当前路线（目标换了 / 社交结束 / 战斗结束）。 */
    void reset() {
        this.route = List.of();
        this.index = 0;
        this.stallTicks = 0;
        this.replans = 0;
        this.planCd = 0;
        this.needsMove = false;
    }

    /** 正在沿路网走。 */
    boolean active() {
        return !this.route.isEmpty() && this.index < this.route.size();
    }

    /**
     * 每 tick 调一次（在调用方自己 {@code moveTo} 之前）。
     *
     * @return true = 这一 tick 的移动已经交给路网，调用方不要再去覆盖导航
     */
    boolean tick(BlockPos target, double speed) {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        if (this.planCd > 0) {
            this.planCd--;
        }
        if (this.active()) {
            this.tickOnRoute(level, target, speed);
            return this.active();
        }
        if (this.planCd > 0 || this.refused(target)) {
            return false;
        }
        // 原版能走到目标：不抢，交给调用方的 moveTo
        if (this.canReach(target)) {
            return false;
        }
        return this.planTrip(level, target);
    }

    /**
     * 立刻试一次规划（调用方判定「原版走完还是没靠近」时用）。
     *
     * @return true = 规划成功并已接管移动
     */
    boolean planNow(BlockPos target) {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return false;
        }
        if (this.active()) {
            return true;
        }
        if (this.refused(target)) {
            return false;
        }
        return this.planTrip(level, target);
    }

    // ------------------------------------------------------------------
    // 沿路网走
    // ------------------------------------------------------------------

    private void tickOnRoute(ServerLevel level, BlockPos target, double speed) {
        this.trackStall();
        if (this.stallTicks >= STALL_TICKS) {
            // 走不动（锚点画歪 / 被方块埋 / 楼梯太窄）：重算，最多重算两次
            if (++this.replans > MAX_REPLANS) {
                this.giveUp(target);
                return;
            }
            if (!this.planTrip(level, target)) {
                return;
            }
        }
        PathNode node = this.route.get(this.index);
        if (this.at(node)) {
            this.performAction(node);
            this.index++;
            this.stallTicks = 0;
            this.replans = 0;
            this.needsMove = true;
            this.snapLast();
            if (this.index >= this.route.size()) {
                // 到站（锚点）：先把控制权交还原版走最后几格。
                // 原版还走不到的话，下一次 tick 会重新探测路网（planCd 之后）。
                this.route = List.of();
                this.index = 0;
                return;
            }
            node = this.route.get(this.index);
        }
        // 只在刚规划好 / 刚换点时才下发移动，**不要每 tick 重发**（那是「原地抽搐」的直接原因）
        if (this.needsMove) {
            this.needsMove = false;
            this.walkTo(node, speed);
        }
    }

    /** 走向一个节点；原版给不出路（或被截断）时直接朝点迈步（不吃寻路）。 */
    private void walkTo(PathNode node, double speed) {
        double x = node.pos().getX() + 0.5D;
        double y = node.pos().getY();
        double z = node.pos().getZ() + 0.5D;
        boolean reached = this.resident.getNavigation().moveTo(x, y, z, speed);
        if (reached) {
            Path path = this.resident.getNavigation().getPath();
            reached = path == null || path.canReach();
        }
        if (reached) {
            return;
        }
        if (Math.abs(this.resident.getY() - y) <= 1.25D) {
            // 路网节点是玩家标定的可走位置：原版判不通过（Create 装饰方块 / 一格宽楼梯 / 截断在墙边）
            // 就直接推过去。先停掉被截断的原版路径，否则 PathNavigation 每 tick 会覆盖 MoveControl。
            this.resident.getNavigation().stop();
            this.resident.getMoveControl().setWantedPosition(x, y, z, speed);
        } else {
            // 差一层：先跳一下，下一 tick 再按 stall 逻辑重算
            this.resident.getJumpControl().jump();
        }
    }

    private boolean planTrip(ServerLevel level, BlockPos target) {
        int now = this.resident.tickCount;
        if (now - this.tripsResetAt >= TRIP_WINDOW) {
            this.trips = 0;
            this.tripsResetAt = now;
        }
        if (this.trips >= MAX_TRIPS) {
            return false;
        }
        this.planCd = PLAN_COOLDOWN;
        // 门槛给 1 格：社交 / 增援就是两个人隔一堵墙，按普通通勤的 4 格门槛会被直接拒掉。
        // 出口由 PathRoute 只挑锚点（锚点 = 车站 / 下车点）。
        List<PathNode> planned = PathRoute.plan(level, this.resident.blockPosition(), target, 1.0D,
            node -> this.canReach(node.pos()));
        if (planned == null || planned.isEmpty()) {
            this.refusedKey = keyOf(target);
            this.refusedUntil = now + REFUSE_TICKS;
            return false;
        }
        // 第一个点可能就在脚下（入口锚点就是最近的那个）：直接从下一个点开始
        int start = this.at(planned.get(0)) ? 1 : 0;
        if (start >= planned.size()) {
            this.refusedKey = keyOf(target);
            this.refusedUntil = now + REFUSE_TICKS;
            return false;
        }
        this.route = planned;
        this.index = start;
        this.stallTicks = 0;
        this.replans = 0;
        this.needsMove = true;
        this.trips++;
        this.snapLast();
        return true;
    }

    /** 走不动太多次：这一趟交给原版，同一个目的地 3 秒内不再试路网。 */
    private void giveUp(BlockPos target) {
        this.refusedKey = keyOf(target);
        this.refusedUntil = this.resident.tickCount + REFUSE_TICKS;
        this.route = List.of();
        this.index = 0;
        this.stallTicks = 0;
        this.replans = 0;
        this.needsMove = false;
    }

    private boolean refused(BlockPos target) {
        return this.refusedKey.equals(keyOf(target))
            && this.resident.tickCount < this.refusedUntil;
    }

    private boolean canReach(BlockPos pos) {
        Path path = this.resident.getNavigation().createPath(pos, 1);
        return path != null && path.canReach();
    }

    /** 到点动作（走 / 跳 / 爬梯 / 传送）—— 和 ResidentPathNetGoal 同一套语义。 */
    private void performAction(PathNode node) {
        if (!(this.resident.level() instanceof ServerLevel level)) {
            return;
        }
        if (node.action() == PathAction.JUMP) {
            this.resident.getJumpControl().jump();
        } else if (node.action() == PathAction.TELEPORT && this.allowTeleport
                && ResidentEntity.isSafeStand(level, node.pos())) {
            this.resident.teleportTo(node.pos().getX() + 0.5D, node.pos().getY(),
                node.pos().getZ() + 0.5D);
        }
        // WALK / CLIMB：原版寻路上台阶、贴梯子自己会处理
    }

    private boolean at(PathNode node) {
        double dy = Math.abs(this.resident.getY() - node.pos().getY());
        // 垂直容差 0.75：站在楼梯下面一层不能被判成「到过上面那一点」（否则会反复 advance/回退、抽搐）
        if (dy > 0.75D && !(node.action() == PathAction.JUMP && dy <= NODE_ARRIVE_VERTICAL)) {
            return false;
        }
        double dx = this.resident.getX() - (node.pos().getX() + 0.5D);
        double dz = this.resident.getZ() - (node.pos().getZ() + 0.5D);
        return dx * dx + dz * dz <= NODE_ARRIVE_HORIZONTAL_SQ;
    }

    private void trackStall() {
        double moved = this.resident.position().distanceToSqr(this.lastX, this.lastY, this.lastZ);
        if (moved > STALL_MOVE_SQ) {
            this.stallTicks = 0;
            this.snapLast();
        } else {
            this.stallTicks++;
        }
    }

    private void snapLast() {
        this.lastX = this.resident.getX();
        this.lastY = this.resident.getY();
        this.lastZ = this.resident.getZ();
    }

    private static String keyOf(BlockPos pos) {
        return Long.toString(pos.asLong());
    }
}
