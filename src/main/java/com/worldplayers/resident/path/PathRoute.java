package com.worldplayers.resident.path;

import com.worldplayers.resident.ResidentEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * 路网寻路（第二轮，`0.3.1-alpha.4`，2026-11-24）。
 *
 * <p>「大头走路网，小头用原版」（{@code 路径网系统_设计草案.md} 第 1 节）：</p>
 * <ol>
 *   <li>找**入口点**：离居民最近的节点（{@link #ENTRY_RANGE} 格内）；</li>
 *   <li>找**出口点**：离目标最近的节点（{@link #EXIT_RANGE} 格内）；</li>
 *   <li>在段上跑 Dijkstra（节点几十～几百个，开销可以忽略），拿回一串要依次走过去的点；</li>
 *   <li>到了出口点就交还原版寻路走最后几格。</li>
 * </ol>
 *
 * <p>**段一律按双向走**（第一轮的数据里 {@code bidirectional} 还没有界面能改，第三轮做排队时再区分单向）。</p>
 *
 * <p>没有路网 / 没连上 / 太近 → 返回 null，调用方回落老行为。</p>
 */
public final class PathRoute {
    /** 入口点搜索范围（格）。 */
    public static final int ENTRY_RANGE = 48;
    /** 出口点搜索范围（格）。 */
    public static final int EXIT_RANGE = 48;
    /**
     * 起点到目的地直线距离小于这个就别管路网了（原版寻路够用）。
     *
     * <p>2026-12-09 主人要求「路网优先」：从 12 格降到 4 格 —— 以前「中等建筑另一侧走过来」这种
     * 十几格的路程有一半概率落到这行下面直接判 null，于是居民只会贴着墙用原版寻路。</p>
     */
    public static final double MIN_TRIP_DISTANCE = 4.0D;
    /** 一条路线最长多少格（防止数据坏掉绕地球一圈）。 */
    public static final double MAX_ROUTE_LENGTH = 1024.0D;
    /**
     * 路线最多比直线长多少倍（防止近距离被路网带去绕整栋楼）。
     * 门口在另一侧的情况本来就要绕，所以放得比较宽。
     */
    private static final double DETOUR_FACTOR = 2.5D;
    /** 绕远上限的固定余量（格）。 */
    private static final double DETOUR_SLACK = 16.0D;
    /** 入口点最多试几个（每个都要验「原版走得到」，别拖慢规划）。 */
    private static final int MAX_ENTRY_TRIES = 6;
    /** 出口点最多试几个（最近的出口在原版走不到的位置时换下一个）。 */
    private static final int MAX_EXIT_TRIES = 3;
    /**
     * 锚点作为下车点的「距离容忍」（格）：锚点比最近节点远这么多以内就仍然优先用它。
     *
     * <p>2026-12-09 主人规则：**锚点 = 车站（下车点）、路径点 = 道路（中间站）** ——
     * 以前出口直接取「最近的节点」，可能挑到门旁的路径点，居民就在路边下车、对着墙直线撞。
     * 现在只要附近有锚点就在锚点下车（门前的那个）。</p>
     */
    private static final double ANCHOR_EXIT_SLACK = 24.0D;

    /** 认为「同一层」的垂直差（格）。 */
    private static final int SAME_FLOOR_DY = 2;
    /**
     * 离目的地这么近（格）就交给原版寻路直接走、不绕路网（0.3.4alpha13）。
     * 注意：这个「近」只在**同层**才算数 —— 跨楼层的目标哪怕直线距离很近也要走路网，
     * 否则路网会在中途（例如一楼床正下方）把控制权交回原版，原版爬不上最后一段楼梯。
     */
    public static final double DIRECT_WALK_DISTANCE = 12.0D;
    /** 直接走允许的最大垂直差（格）：站在楼梯中间差 2~3 格不算同层，仍交给路网。 */
    private static final int DIRECT_WALK_SAME_FLOOR_DY = 1;

    /**
     * 这个目标能不能「太近 → 直接走原版寻路」（aria 卡一楼，0.3.4alpha13）。
     *
     * @param from 居民当前脚所在格
     * @param to   目的地格
     */
    public static boolean directWalkAllowed(BlockPos from, BlockPos to) {
        if (Math.abs(from.getY() - to.getY()) > DIRECT_WALK_SAME_FLOOR_DY) {
            return false;
        }
        return from.distSqr(to) <= DIRECT_WALK_DISTANCE * DIRECT_WALK_DISTANCE;
    }
    /** 垂直距离的折算权重：跨一层 ≈ 多走 4 格水平距离。 */
    private static final double VERTICAL_WEIGHT = 4.0D;
    /** 「就在附近」的水平距离（优先挑同层又近的入口，别让人为了上路网横穿半栋楼）。 */
    private static final double NEAR_HORIZONTAL = 12.0D;
    /**
     * 跨组桥接的水平上限（格，T5，2026-12-12）。
     *
     * <p>玩家的路网是**分段画**的：仓库里一片、街道一片、居民楼一片，组与组之间通常没连线。
     * 现在允许「同层、水平 ≤ 96 格」的两个**锚点**之间自动接桥，把多张路网串成一趟路线。</p>
     *
     * <p>2026-12-12 晚修正：原来上限 32 格，主人现场「仓库到居民楼隔着一片空地」直接接不上 →
     * 交原版 → 艹墙 → U0 传送。现在桥可以长，但**按 {@link #BRIDGE_STEP} 自动插入虚拟中继点**，
     * 保证每一小段都在原版寻路范围（32 格）内。</p>
     */
    private static final double BRIDGE_MAX = 96.0D;
    /** 长桥上每隔多少格插一个虚拟中继点（原版寻路单次约 32 格，留足余量）。 */
    private static final double BRIDGE_STEP = 16.0D;
    /** 虚拟中继点 id 的起点（负数，不落盘、不进渲染）。 */
    private static final int VIRTUAL_ID_BASE = -100_000;
    /** 组图最多跨几个组（防止桥接出绕地球的路线）。 */
    private static final int MAX_GROUP_HOPS = 6;

    /** 规划一条从 {@code from} 到 {@code to} 的路网路线（入口点不做可达验证）。 */
    @Nullable
    public static List<PathNode> plan(ServerLevel level, BlockPos from, BlockPos to) {
        return plan(level, from, to, null);
    }

    /**
     * 规划一条从 {@code from} 到 {@code to} 的路网路线。
     *
     * @param entryReachable 可选：验证「居民能不能用原版寻路走到这个入口点」。
     *                       2026-11-24 主人报「只能把居民拖到楼梯上才肯走」：入口点离得近但被墙挡住时，
     *                       它会一直卡在原地 —— 这里按「同层就近」的顺序逐个试，挑第一个走得到的入口。
     * @return 依次要走过的点（含入口点和出口点）；不需要 / 走不通时返回 null
     */
    @Nullable
    public static List<PathNode> plan(ServerLevel level, BlockPos from, BlockPos to,
                                      @Nullable Predicate<PathNode> entryReachable) {
        return plan(level, from, to, MIN_TRIP_DISTANCE, entryReachable);
    }

    /**
     * 同上，但可以指定「多近就不管路网」的门槛。
     *
     * <p>2026-12-09：社交 / 战斗增援是**两个人隔着一堵墙**（直线 2~3 格），按 4 格门槛会被直接拒掉，
     * 所以 {@code PathShortcut} 传 1 格进来；普通通勤仍然用 {@link #MIN_TRIP_DISTANCE}。</p>
     */
    @Nullable
    public static List<PathNode> plan(ServerLevel level, BlockPos from, BlockPos to, double minDistance,
                                      @Nullable Predicate<PathNode> entryReachable) {
        return plan(level, from, to, minDistance, entryReachable, null);
    }

    /**
     * 同上，再多一个「这个出口能不能用」的过滤（2026-12-12）。
     *
     * <p>现场：「走到锚点后原地旋转 / 打掉门框也不动」——路网把居民送到一个**走不到目的地**的出口锚点，
     * {@code beginHandoff} 追最后几格失败后直接收工，下一 tick 又重新规划出同一条路线，
     * 形成「起步 → 到点 → 收工」的每 tick 循环（玩家看到原地旋转）。
     * 现在 goal 会记下走不通的出口 id，这里把它排除，自动换下一个出口。</p>
     */
    @Nullable
    public static List<PathNode> plan(ServerLevel level, BlockPos from, BlockPos to, double minDistance,
                                      @Nullable Predicate<PathNode> entryReachable,
                                      @Nullable Predicate<PathNode> endAllowed) {
        double direct = Math.sqrt(from.distSqr(to));
        if (direct < minDistance) {
            return null;
        }
        PathNetworkData data = PathNetworkData.get(level);
        ResourceLocation dimension = level.dimension().location();
        List<PathNode> nodes = new ArrayList<>();
        for (PathNode node : data.nodes()) {
            if (node.dimension().equals(dimension)) {
                nodes.add(node);
            }
        }
        if (nodes.size() < 2) {
            return null;
        }
        List<PathNode> ends = orderedCandidates(nodes, to, EXIT_RANGE);
        if (ends.isEmpty()) {
            return null;
        }
        // T4（2026-12-12 主人现场「进 2 楼→3 楼→2 楼、从 1 楼楼梯翻出来去树场」）：
        // 出口以前只按「水平 + 4×垂直」打分，楼梯外 / 上一层的节点也可能被选中 → 路线从楼梯下方穿过。
        // 现在只留「与目的地同层」（|dy| ≤ SAME_FLOOR_DY）的出口；同层一个都没有才退回全部候选，
        // 避免整条路线因为楼层数据不全而凭空消失。
        List<PathNode> sameFloorEnds = new ArrayList<>();
        for (PathNode node : ends) {
            if (Math.abs(node.pos().getY() - to.getY()) <= SAME_FLOOR_DY) {
                sameFloorEnds.add(node);
            }
        }
        if (!sameFloorEnds.isEmpty()) {
            ends = sameFloorEnds;
        }
        // 2026-12-09（主人规则：锚点 = 车站 / 下车点，路径点 = 道路 / 中间站）：
        // 附近有锚点就**只在锚点下车**；一个锚点都没有才退而用最近的路径点。
        List<PathNode> exitOrder = ends;
        List<PathNode> anchorEnds = new ArrayList<>();
        PathNode nearestEnd = ends.get(0);
        for (PathNode node : ends) {
            if (node.anchor()
                    && node.pos().distSqr(nearestEnd.pos()) <= ANCHOR_EXIT_SLACK * ANCHOR_EXIT_SLACK) {
                anchorEnds.add(node);
            }
        }
        if (!anchorEnds.isEmpty()) {
            exitOrder = anchorEnds;
        }
        Map<Integer, List<PathSegment>> edges = new HashMap<>();
        for (PathSegment segment : data.segments()) {
            edges.computeIfAbsent(segment.from(), key -> new ArrayList<>()).add(segment);
            edges.computeIfAbsent(segment.to(), key -> new ArrayList<>()).add(segment);
        }
        Map<Integer, PathNode> byId = new HashMap<>();
        for (PathNode node : nodes) {
            byId.put(node.id(), node);
        }
        double maxRoute = direct * DETOUR_FACTOR + DETOUR_SLACK;
        List<PathNode> starts = orderedCandidates(nodes, from, ENTRY_RANGE);
        // 入口可达性验证（createPath）很贵：同一次规划里每个入口只验一次
        Map<Integer, Boolean> reachableCache = new HashMap<>();
        // T5：先按「玩家画的段」把节点分成若干张路网，跨组时再用同层锚点短桥接起来
        Map<Integer, Integer> groupOf = groupsOf(nodes, edges);
        Map<Long, List<Bridge>> bridgeCache = new HashMap<>();
        // 2026-12-09：出口也允许多试几个 —— 最近的锚点可能在墙里 / 上一层，原版最后几格走不过去
        int endsTried = 0;
        for (PathNode end : exitOrder) {
            if (endAllowed != null && !endAllowed.test(end)) {
                continue;
            }
            if (++endsTried > MAX_EXIT_TRIES) {
                break;
            }
            int tried = 0;
            for (PathNode start : starts) {
                if (start.id() == end.id()) {
                    continue;
                }
                if (entryReachable != null
                        && !reachableCache.computeIfAbsent(start.id(), id -> entryReachable.test(start))) {
                    continue;
                }
                if (++tried > MAX_ENTRY_TRIES) {
                    break;
                }
                int startGroup = groupOf.getOrDefault(start.id(), start.id());
                int endGroup = groupOf.getOrDefault(end.id(), end.id());
                Map<Integer, List<PathSegment>> graph = edges;
                Map<Integer, PathNode> graphById = byId;
                double routeLimit = maxRoute;
                if (startGroup != endGroup) {
                    // T5（2026-12-12 主人现场「仓库管理员找不到 4 楼居民楼的床」）：
                    // 两张路网之间没有玩家画的段 → 用「同层锚点长桥 + 自动中继点」把组串成多跳路线，
                    // 顺序由组图 Dijkstra 决定（例如：仓库锚点 → 街上锚点 → 居民楼锚点 → 4 楼锚点）。
                    List<Bridge> bridges = bridgeCache.computeIfAbsent(
                        pairKey(startGroup, endGroup),
                        key -> bridgesBetween(groupOf, nodes, startGroup, endGroup));
                    if (bridges.isEmpty()) {
                        continue;
                    }
                    Expanded expanded = withBridges(level, edges, byId, bridges);
                    graph = expanded.edges();
                    graphById = expanded.byId();
                    // 跨楼路线本来就比直线长，放宽绕远上限
                    routeLimit = Math.max(maxRoute, direct * 4.0D + 64.0D);
                }
                List<PathNode> route = shortest(graph, graphById, start, end, routeLimit);
                if (route != null) {
                    return route;
                }
            }
        }
        return null;
    }

    /** 从 {@code start} 到 {@code end} 的 Dijkstra（双向段）。没连上 / 太远 / 绕得太离谱返回 null。 */
    @Nullable
    private static List<PathNode> shortest(Map<Integer, List<PathSegment>> edges,
                                           Map<Integer, PathNode> byId,
                                           PathNode start, PathNode end, double maxRoute) {
        Map<Integer, Double> best = new HashMap<>();
        Map<Integer, Integer> prev = new HashMap<>();
        // 优先队列里存 {节点 id, 已走代价 ×1000 的整数}，避免自定义 record
        PriorityQueue<int[]> queue = new PriorityQueue<>(
            Comparator.comparingDouble((int[] entry) -> (double) entry[1]));
        best.put(start.id(), 0.0D);
        queue.add(new int[]{start.id(), 0});
        while (!queue.isEmpty()) {
            int[] top = queue.poll();
            int currentId = top[0];
            PathNode current = byId.get(currentId);
            if (current == null) {
                continue;
            }
            double currentCost = best.getOrDefault(currentId, Double.MAX_VALUE);
            if (top[1] > currentCost * 1000.0D + 1.0D) {
                continue;
            }
            if (currentId == end.id()) {
                break;
            }
            for (PathSegment segment : edges.getOrDefault(currentId, List.of())) {
                int nextId = segment.from() == currentId ? segment.to() : segment.from();
                PathNode next = byId.get(nextId);
                if (next == null) {
                    continue;
                }
                double step = Math.sqrt(current.pos().distSqr(next.pos()));
                double cost = currentCost + step;
                if (cost < best.getOrDefault(nextId, Double.MAX_VALUE) - 1.0E-6D) {
                    best.put(nextId, cost);
                    prev.put(nextId, currentId);
                    queue.add(new int[]{nextId, (int) Math.round(cost * 1000.0D)});
                }
            }
        }
        if (!best.containsKey(end.id()) || best.get(end.id()) > MAX_ROUTE_LENGTH) {
            return null;
        }
        // 2026-12-09：绕远上限 —— 近距离（4~12 格）时路网可能整条绕到建筑另一侧，
        // 超过「直线 × 2.5 + 16」就判为不值得，交还原版寻路。
        double totalLength = best.get(end.id());
        if (totalLength > maxRoute) {
            return null;
        }
        List<PathNode> route = new ArrayList<>();
        Integer cursor = end.id();
        int guard = 0;
        while (cursor != null && guard++ < 512) {
            PathNode node = byId.get(cursor);
            if (node == null) {
                return null;
            }
            route.add(0, node);
            if (cursor == start.id()) {
                break;
            }
            cursor = prev.get(cursor);
        }
        if (route.isEmpty() || route.get(0).id() != start.id()) {
            return null;
        }
        return List.copyOf(route);
    }

    /**
     * 把节点按「玩家画过的段」分成若干张路网（并查集）。
     *
     * <p>T5（2026-12-12）：仓库、街道、居民楼通常是三张分开画的路网；分组之后才能做跨组桥接。</p>
     */
    private static Map<Integer, Integer> groupsOf(List<PathNode> nodes,
                                                  Map<Integer, List<PathSegment>> edges) {
        Map<Integer, Integer> parent = new HashMap<>();
        for (PathNode node : nodes) {
            parent.put(node.id(), node.id());
        }
        for (List<PathSegment> list : edges.values()) {
            for (PathSegment segment : list) {
                if (!parent.containsKey(segment.from()) || !parent.containsKey(segment.to())) {
                    continue;
                }
                union(parent, segment.from(), segment.to());
            }
        }
        Map<Integer, Integer> groupOf = new HashMap<>();
        for (PathNode node : nodes) {
            groupOf.put(node.id(), find(parent, node.id()));
        }
        return groupOf;
    }

    private static int find(Map<Integer, Integer> parent, int id) {
        int root = id;
        while (parent.getOrDefault(root, root) != root) {
            root = parent.get(root);
        }
        int cursor = id;
        while (cursor != root) {
            int next = parent.getOrDefault(cursor, root);
            parent.put(cursor, root);
            cursor = next;
        }
        return root;
    }

    private static void union(Map<Integer, Integer> parent, int a, int b) {
        int rootA = find(parent, a);
        int rootB = find(parent, b);
        if (rootA != rootB) {
            parent.put(rootA, rootB);
        }
    }

    /**
     * 从 {@code fromGroup} 到 {@code toGroup} 要补的桥（T5 多级路网）。
     *
     * <p>只允许「两个**锚点**、同层（|dy| ≤ {@link #SAME_FLOOR_DY}）、水平 ≤ 32 格」的桥：
     * 组与组之间没有玩家画的段时，先按组对求一条最短桥，再在组图上跑 Dijkstra 决定跨组顺序
     * （例如：仓库锚点 → 街上锚点 → 居民楼锚点 → 4 楼锚点）。返回空 = 两张网接不上。</p>
     */
    private static List<Bridge> bridgesBetween(Map<Integer, Integer> groupOf,
                                               List<PathNode> nodes,
                                               int fromGroup, int toGroup) {
        List<PathNode> anchors = new ArrayList<>();
        for (PathNode node : nodes) {
            if (node.anchor()) {
                anchors.add(node);
            }
        }
        // 每两个组之间只留一条最短桥（同层锚点对），组多时也不会变成三角网
        Map<Long, Bridge> bestPerPair = new HashMap<>();
        for (int i = 0; i < anchors.size(); i++) {
            PathNode a = anchors.get(i);
            int groupA = groupOf.getOrDefault(a.id(), a.id());
            for (int j = i + 1; j < anchors.size(); j++) {
                PathNode b = anchors.get(j);
                int groupB = groupOf.getOrDefault(b.id(), b.id());
                if (groupA == groupB) {
                    continue;
                }
                if (Math.abs(a.pos().getY() - b.pos().getY()) > SAME_FLOOR_DY) {
                    continue;
                }
                double dx = a.pos().getX() - b.pos().getX();
                double dz = a.pos().getZ() - b.pos().getZ();
                double horizontal = Math.sqrt(dx * dx + dz * dz);
                if (horizontal > BRIDGE_MAX) {
                    continue;
                }
                long key = pairKey(groupA, groupB);
                Bridge current = bestPerPair.get(key);
                if (current == null || horizontal < current.distance()) {
                    bestPerPair.put(key, new Bridge(groupA, groupB, a, b, horizontal));
                }
            }
        }
        if (bestPerPair.isEmpty()) {
            return List.of();
        }
        Map<Integer, List<Bridge>> groupEdges = new HashMap<>();
        for (Bridge bridge : bestPerPair.values()) {
            groupEdges.computeIfAbsent(bridge.groupA(), key -> new ArrayList<>()).add(bridge);
            groupEdges.computeIfAbsent(bridge.groupB(), key -> new ArrayList<>()).add(bridge);
        }
        // 组图 Dijkstra（代价 = 桥的水平距离，存「×1000 的整数」）
        Map<Integer, Double> dist = new HashMap<>();
        Map<Integer, Integer> prevGroup = new HashMap<>();
        Map<Integer, Bridge> prevBridge = new HashMap<>();
        PriorityQueue<int[]> queue = new PriorityQueue<>(
            Comparator.comparingInt((int[] entry) -> entry[1]));
        dist.put(fromGroup, 0.0D);
        queue.add(new int[]{fromGroup, 0});
        while (!queue.isEmpty()) {
            int[] top = queue.poll();
            int group = top[0];
            double cost = top[1] / 1000.0D;
            if (cost > dist.getOrDefault(group, Double.MAX_VALUE) + 1.0E-6D) {
                continue;
            }
            if (group == toGroup) {
                break;
            }
            for (Bridge bridge : groupEdges.getOrDefault(group, List.of())) {
                int other = bridge.groupA() == group ? bridge.groupB() : bridge.groupA();
                double next = cost + bridge.distance();
                if (next < dist.getOrDefault(other, Double.MAX_VALUE) - 1.0E-6D) {
                    dist.put(other, next);
                    prevGroup.put(other, group);
                    prevBridge.put(other, bridge);
                    queue.add(new int[]{other, (int) Math.round(next * 1000.0D)});
                }
            }
        }
        if (!dist.containsKey(toGroup)) {
            return List.of();
        }
        List<Bridge> bridges = new ArrayList<>();
        Integer cursor = toGroup;
        int guard = 0;
        while (cursor != null && cursor != fromGroup && guard++ < MAX_GROUP_HOPS) {
            Bridge bridge = prevBridge.get(cursor);
            Integer previous = prevGroup.get(cursor);
            if (bridge == null || previous == null) {
                return List.of();
            }
            bridges.add(0, bridge);
            cursor = previous;
        }
        return bridges;
    }

    /**
     * 复制一份边表并追加桥段；长桥按 {@link #BRIDGE_STEP} 插入虚拟中继点（T5.1）。
     *
     * <p>虚拟中继点：id 为负数，不落盘、不渲染、不占通行段；只是为了让「仓库锚点 → 街上锚点」
     * 这种几十格的桥拆成每 16 格一小段，每一段都在原版寻路范围内，不会直推艹墙。</p>
     */
    private static Expanded withBridges(ServerLevel level, Map<Integer, List<PathSegment>> edges,
                                        Map<Integer, PathNode> byId, List<Bridge> bridges) {
        Map<Integer, List<PathSegment>> copy = new HashMap<>();
        for (Map.Entry<Integer, List<PathSegment>> entry : edges.entrySet()) {
            copy.put(entry.getKey(), new ArrayList<>(entry.getValue()));
        }
        Map<Integer, PathNode> nodes = new HashMap<>(byId);
        int[] virtualId = {VIRTUAL_ID_BASE};
        for (Bridge bridge : bridges) {
            List<PathNode> chain = buildBridgeChain(level, bridge.a(), bridge.b(), virtualId);
            for (PathNode node : chain) {
                nodes.put(node.id(), node);
            }
            for (int i = 1; i < chain.size(); i++) {
                PathSegment segment = new PathSegment(chain.get(i - 1).id(), chain.get(i).id());
                copy.computeIfAbsent(segment.from(), key -> new ArrayList<>()).add(segment);
                copy.computeIfAbsent(segment.to(), key -> new ArrayList<>()).add(segment);
            }
        }
        return new Expanded(copy, nodes);
    }

    /** 桥两端 + 中间自动找的可站虚拟点。找不到可站点的位置就跳过（由原版绕过去）。 */
    private static List<PathNode> buildBridgeChain(ServerLevel level, PathNode a, PathNode b,
                                                   int[] virtualId) {
        List<PathNode> chain = new ArrayList<>();
        chain.add(a);
        double distance = Math.sqrt(a.pos().distSqr(b.pos()));
        int steps = Math.max(1, (int) Math.ceil(distance / BRIDGE_STEP));
        for (int i = 1; i < steps; i++) {
            double t = (double) i / steps;
            double x = a.pos().getX() + 0.5D + (b.pos().getX() - a.pos().getX()) * t;
            double z = a.pos().getZ() + 0.5D + (b.pos().getZ() - a.pos().getZ()) * t;
            BlockPos stand = findStandNear(level, BlockPos.containing(x, a.pos().getY(), z));
            if (stand != null) {
                chain.add(new PathNode(virtualId[0]--, stand, level.dimension().location(),
                    false, PathAction.WALK, 1, true));
            }
        }
        chain.add(b);
        return chain;
    }

    /** 在目标格附近（同层优先、上下 2 格）找一个能站的格子。 */
    @Nullable
    private static BlockPos findStandNear(ServerLevel level, BlockPos base) {
        for (int dy = 0; dy <= 2; dy++) {
            for (int sign : dy == 0 ? new int[]{1} : new int[]{1, -1}) {
                BlockPos center = base.offset(0, dy * sign, 0);
                for (int radius = 0; radius <= 2; radius++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        for (int dz = -radius; dz <= radius; dz++) {
                            if (Math.abs(dx) != radius && Math.abs(dz) != radius) {
                                continue;
                            }
                            BlockPos candidate = center.offset(dx, 0, dz);
                            if (!level.isLoaded(candidate)) {
                                continue;
                            }
                            if (ResidentEntity.isSafeStand(level, candidate)) {
                                return candidate;
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /** 分组 + 桥接后的图（边表 + 含虚拟点的节点表）。 */
    private record Expanded(Map<Integer, List<PathSegment>> edges, Map<Integer, PathNode> byId) {
    }

    /** 组对的 key（两个组无序）。 */
    private static long pairKey(int a, int b) {
        long low = Math.min(a, b);
        long high = Math.max(a, b);
        return (low << 32) | (high & 0xFFFFFFFFL);
    }

    /** 组与组之间的一条桥：两个同层锚点 + 水平距离。 */
    private record Bridge(int groupA, int groupB, PathNode a, PathNode b, double distance) {
    }

    /**
     * 按「同层就近 → 同层 → 其他」排好序的候选节点（入口 / 出口都按这个顺序逐个试）。
     *
     * <p>**必须优先同层**（2026-11-24 主人报「回床跑到自己房间底下那间」）：纯 3D 最近会把
     * 「楼上正下方」的锚点算得比同层隔几格的那个更近，居民就会走到下一层的同名房间再卡住。
     * 三档：同层且水平 ≤12 格 → 同层 → 全部（打分 = 水平 + 4×垂直）。</p>
     */
    private static List<PathNode> orderedCandidates(List<PathNode> nodes, BlockPos pos, int range) {
        List<PathNode> near = new ArrayList<>();
        List<PathNode> same = new ArrayList<>();
        List<PathNode> rest = new ArrayList<>();
        Map<PathNode, Double> score = new HashMap<>();
        double limit = (double) range * range;
        for (PathNode node : nodes) {
            if (node.pos().distSqr(pos) > limit) {
                continue;
            }
            double dx = node.pos().getX() - pos.getX();
            double dz = node.pos().getZ() - pos.getZ();
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            int dy = Math.abs(node.pos().getY() - pos.getY());
            double value = horizontal + VERTICAL_WEIGHT * dy;
            score.put(node, value);
            if (dy > SAME_FLOOR_DY) {
                rest.add(node);
            } else if (horizontal <= NEAR_HORIZONTAL) {
                near.add(node);
            } else {
                same.add(node);
            }
        }
        Comparator<PathNode> byScore =
            Comparator.comparingDouble(node -> score.getOrDefault(node, Double.MAX_VALUE));
        near.sort(byScore);
        same.sort(byScore);
        rest.sort(byScore);
        List<PathNode> ordered = new ArrayList<>(near);
        ordered.addAll(same);
        ordered.addAll(rest);
        return ordered;
    }

    private PathRoute() {
    }
}
