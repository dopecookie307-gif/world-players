# Changelog

All notable changes to World Players. Format loosely follows [Keep a Changelog](https://keepachangelog.com/).

## [0.3.3] — 2026-12-14

### 修复

- **弓弩瞄准**：弓 / 弩按骷髅、掠夺者的 1.6 速度口径瞄准，箭不再整排飞过头顶；弩装烟花火箭走直线瞄准。
- **弩的使用**：上弦判定不再被副手举盾 / 进食误判；充能卡住会自动收尾；多重射击 N 发只消耗 1 支箭。
- **击杀掉落**：居民击杀的怪物按玩家击杀结算（`killed_by_player` 掉落 + 经验），光灵箭命中会发光。
- **受伤逃跑**：低血量时真的放下盾、吃一口再回战斗（跑够 16 格停下吃，吃完 5 秒冷却）；进食中被贴脸会中断回战斗。
- **寻路与传送**：修了几处部分寻路、站位与进区传送的问题。

### 变更

- 内部代码整理（手册 / 工作目标 / 居民实体拆分），玩法与界面零变化。

### Fixed

- **Bow / crossbow aiming**: aims with the skeleton / pillager 1.6-velocity profile, arrows no longer overshoot;
  crossbow firework rockets fly straight.
- **Crossbow use**: reload detection no longer confused by shield blocking or eating; stuck charge timers are
  force-finished; multishot consumes one arrow for N projectiles.
- **Kill loot**: kills by residents now settle like player kills (`killed_by_player` drops + experience);
  spectral arrows glow on hit.
- **Fleeing when hurt**: low-health residents really drop the shield, take a bite, then resume combat
  (stop to eat after 16 blocks of travel, 5s cooldown after eating); eating is interrupted when an enemy closes in.
- **Pathfinding & teleport**: fixed several partial pathfinding, stance and zone-entry teleport issues.

### Changed

- Internal code cleanup (manual / work goal / resident entity split); no gameplay or UI changes.

## [0.3.3alpha7] — 2026-12-13

### 修复

- 受伤逃跑后「有饭却吃不上」的第二步：进食检查有个 10 秒节流，而战斗只让居民站住等 5 秒 ——
  窗口总是被错过。现在低血量逃生时**跳过这个节流**（每 tick 都可以尝试吃），等吃窗口放宽到 5 秒。

### Fixed

- Second part of "fleeing with food in the bag but never actually eating": the eat check had a 10-second
  throttle while combat only lets the resident stand still for 5 seconds, so the window was always missed.
  Low-health fleeing now bypasses that throttle (may try to eat every tick), and the wait window is 5s.

## [0.3.3alpha6] — 2026-12-13

### 修复

- **受伤逃跑后站着不动、有饭却吃不上**（真凶）：战斗中居民会一直举着盾格挡，而原版「开始使用物品」
  在已经使用物品时会被直接忽略 —— 于是食物永远举不起来，居民举着盾站住等饭、被活活砍死。
  现在开始进食前会先放下盾，并且「有饭也吃不上」超过 3 秒会自动放弃这次逃生、回战斗。

### Fixed

- **Fleeing on low health, then standing still with food in the bag**: a resident blocks with its shield
  while fighting, and vanilla silently ignores "start using item" while another item is in use — so food
  could never be raised, and the resident stood there holding the shield while waiting to eat. Eating now
  drops the shield first, and if eating still can't start within 3 seconds the flee is abandoned and
  combat resumes.

## [0.3.3alpha5] — 2026-12-13

### 修复

- **低血量逃跑后站着不动、被活活砍死**：以前跑到 16 格就站住「等吃饭」，包里却没有能吃的东西 →
  永久直立。现在**有饭才站住吃**，没饭立刻放弃这次逃生、回战斗（并进 5 秒冷却）。
- **吃东西时被贴脸砍死**：进食中怪物逼近到 4 格内会边吃边后退；逼近到 2 格内直接中断这一口、
  交回战斗（没吃完不消耗食物）。
- **光灵箭不发光**：射箭现在按背包里**实际的箭种**生成箭矢（荧光箭 = 光灵箭，命中会挂发光），
  以前一律当普通箭射出去。

### Fixed

- **Fleeing on low health, then standing still until killed**: the resident used to stop after 16 blocks
  and wait to eat even with nothing edible in the bag. Now it only stops when it actually has food;
  otherwise the flee is abandoned immediately and it returns to combat (with the 5-second cooldown).
- **Killed while eating**: while eating, a monster closing to 4 blocks makes the resident retreat while
  eating; at 2 blocks the bite is interrupted and combat resumes (no food consumed).
- **Spectral arrows didn't glow**: arrows are now created from the actual ammo item in the bag
  (spectral arrow = glowing on hit) instead of always as a plain arrow.

## [0.3.3alpha4] — 2026-12-13

### 修复

- 弓 / 弩的瞄准换成**骷髅与掠夺者的原生口径**：初速 1.6、瞄点身体 1/3 高、提前量「水平距离 × 0.2」。
  以前用玩家满弓的 3.0 初速配同一个补偿，等于超量抬高 2~3 格，箭全部从目标头顶飞过。
- 居民击杀的怪物，掉落现在**完全按玩家击杀结算**（同维度 128 格内有玩家时）：
  `killed_by_player` 的专属掉落（头颅等）会掉，经验也照原版生成；旁边没玩家时才退化为只掉经验。
- 「持弩呆立」继续修：3 格内有怪时，手上**没有近战武器**也会继续拉弦射击（以前会一直让路、什么都不做）；
  战斗里真的「什么都不做」时至少朝目标走一步；弓的「拉弓中」只认手上这把弓。
- `/worldplayers diag` 现在会打出战斗细节（目标距离 / 视线 / 主手武器 / 是否上弦 / 拉弓 / 冷却 /
  远程与近战槽 / 走位分量），呆立时一眼看卡在哪一步。

### Fixed

- Bow / crossbow aiming now follows the **vanilla skeleton / pillager recipe**: velocity 1.6, aim point at
  the target's lower third, lead `horizontal × 0.2`. The old 3.0 velocity paired with the same lead
  over-elevated the shot by 2–3 blocks, so arrows flew over every head.
- Monsters killed by residents now drop loot **exactly like a player kill** (when a player is within 128
  blocks in the same dimension): `killed_by_player` drops (heads etc.) appear and vanilla experience is
  generated. Without a nearby player it falls back to experience only.
- More "crossbow freeze" fixes: with no melee weapon in hand, a resident keeps loading and firing even with
  a monster inside 3 blocks; a last-resort step toward the target when the combat goal would otherwise do
  nothing; the "drawing a bow" test now only accepts the bow actually in use.
- `/worldplayers diag` now prints combat details (target distance / line of sight / main hand / charged /
  drawing / cooldown / ranged and melee slots / strafe components) so a freeze is diagnosable at a glance.

## [0.3.3alpha3] — 2026-12-13

### 修复

- 居民的弩射**烟花火箭**时改成**直线瞄准**：烟花不受重力，原来照箭的口径补下坠，会从目标头顶飞过去
  （箭仍然按原版弹道补下坠）。
- 箭矢精度：瞄点统一到目标身体 1/3 高，提前量改成原版口径「水平距离 × 0.2」，散布从 0.2 收到 0.1~0.12。
- 居民击杀怪物现在**会掉经验**（以前只有玩家 / 友军击杀才有）。
- 低血量逃跑：不再要求「离怪 16 格」，改成**自己累计跑出 16 格就吃一口**；吃完 5 秒内不再进「逃跑进食」。
  以前慢速追击下会无限逃跑、永远吃不上。
- 弩「上弦中」的判定加固：副手举盾 / 主手在吃别的东西时不再被误判成上弦中，充能计时异常时强制收尾，
  不再出现站着不动的僵住。

### Fixed

- The resident's crossbow now aims **straight** when firing firework rockets (rockets ignore gravity, so the
  old arrow-style drop compensation sent them over the target's head); arrows keep the vanilla arc.
- Arrow accuracy: aim point is the target's lower third, lead is the vanilla `horizontal × 0.2`, spread is
  down to 0.1–0.12 from 0.2.
- Monsters killed by residents now **drop experience** (previously only player / allied kills did).
- Low-health fleeing: instead of "16 blocks away from the monster", the resident eats once it has
  **travelled 16 blocks itself**, and won't trigger flee-eating again for 5 seconds.
- Hardened the "reloading" test for crossbows (no more mistaking an off-hand shield block or eating for
  loading; a stuck charge timer is force-finished instead of leaving the resident standing still).

## [0.3.3alpha2] — 2026-12-13

### 修复

- 弩现在能装烟花火箭了：找弹药的顺序改成「先箭、后烟花火箭」，和玩家用弩时一致
  （以前只认箭，背包里只有烟花时弩一直上不了弦）。
- 多重射击真的会一次出 N 发了（居民侧以前装填时把挑出来的 3 发砍成 1 发）。
  **消耗和玩家完全一样：多重射击只消耗 1 支箭**；装上烟花火箭时同样会一次出 3 发火箭。
- 弩发射烟花火箭时按原版的 1.6 初速射出（以前一律按箭的 3.15），耐久也不再被多扣 1 点。

### Fixed

- Crossbows can now load firework rockets: ammo lookup prefers arrows first, then firework rockets,
  matching how a player's crossbow behaves (previously arrows only, so a rocket-only crossbow never
  loaded).
- Multishot now really fires N projectiles at once (the resident's load step used to be hard-coded
  to a single projectile, discarding the extra ones). Ammo use is identical to a player's:
  **Multishot consumes one arrow**; with firework rockets loaded it fires three rockets as well.
- Rockets fired from a resident's crossbow now leave at the vanilla 1.6 velocity (previously the
  arrow's 3.15), and no longer cost one extra point of durability.

## [0.3.3alpha1] — 2026-12-13

### 修复

- 自由活动的游荡现在**真的**会优先去 32 格内最近的道路区域了：以前只要日程里排好了娱乐目标，
  娱乐逻辑就一直占着移动权限，游荡（含「沿道路闲逛」）永远轮不到。现在游荡先起，
  但日程排好娱乐计划时游荡会主动让路，娱乐照常去。

### Fixed

- Free-time strolling now really prefers roads. Previously, whenever the schedule had picked an
  entertainment area, the entertainment goal kept holding the movement flag, so strolling (including
  road-wandering) could never start. Strolling now starts first, but yields whenever an entertainment
  plan is pending, so visits to the entertainment area still happen as before.

## [0.3.2] — 2026-12-13

### 新增

- 工作效率速率：服务端配置 `workSpeedMultiplier`，默认 1.0，范围 0.1~20。
- 填充工程的方块搜索支持中文名 / 拼音（JEC）/ 英文名 / id，搜索结果按字数匹配度排序。
- 路网：用路径笔画出路径点与锚点，居民会沿你画的路走（上下楼、跨桥都认），迷路时自动朝目标传送一小段。
- 自由活动的游荡优先沿道路：居民会先走去 **32 格内最近的道路区域**，然后只在这条道路里闲逛；
  附近没有道路区域时，照旧在原地附近自由游荡。

### 修复

- 车万女仆不再把居民当攻击目标。

### Added

- Work speed multiplier: server config `workSpeedMultiplier`, default 1.0, range 0.1–20.
- Fill-block search accepts Chinese names / pinyin (JEC) / English names / ids, ranked by character
  match percentage.
- Path network: draw path points and anchors with the path brush; residents follow the routes you draw
  (including stairs and bridges), and hop a short distance toward the goal when stuck.
- Free-time strolling now prefers roads: residents walk to the **nearest road area within 32 blocks** and
  wander only along that road. With no road area nearby they wander around their current spot as before.

### Fixed

- Touhou Little Maid no longer targets residents.

## [0.3.2.alpha22] — 2026-12-12

Internal refactor only — **no player-visible change**. (alpha10–21 were iterative fixes tracked in the
project's internal tech log; this entry opens the code-cleanup pass.)

### Changed

- Added `ui/widget/WpPaintedButton`: a transitional helper owning the hand-painted button primitives
  (box / row highlight / border / tick / cross / back arrow / vanilla sprite button) used by the manual,
  work-zone detail and resident screens. About 20 call sites now go through it; every drawing parameter
  is byte-for-byte identical to the old inline code, so nothing moves on screen.

### Fixed

- Carries the alpha21 fix: residents implement `Npc`, so Touhou Little Maid no longer targets them.

## [0.3.2.alpha9] — 2026-12-11

Interaction HUD fixes, chat test lines, and configurable schedule durations.

### Fixed

- **Free time now really enters the free phase** (it used to only switch the mode, leaving the work timer
  running). Works from any mode, including Follow / Stand.
- **Tooltips now show for disabled buttons** ("no job" / "no bed") and for the pressed Work button
  (hover was using `isMouseOver()`, which ignored inactive widgets; now it uses plain geometry).
- **Assign bed now really opens the bed-binding mode** and closes the HUD.
- The right column is pinned to the right edge of the screen.
- The HUD header no longer shows the wandering state, countdown or has-work / has-bed flags; it shows
  **Workplace: <zone name>** instead.

### Added

- **Chat button is enabled**: it says one of five test lines through the existing chat channel.
- **Server config**: `workDurationTicks` and `freeWorkDurationTicks` (1–30 minutes each, default 10,
  unit = ticks, range 1200–36000). A resident without a job still gets **work + free** as free time.

## [0.3.2.alpha8] — 2026-12-11

Interaction HUD, step 3: the two-column button layout, plus the new path-brush texture.

### Added

- The transparent HUD now shows the real buttons: left column **Follow / Stand / Work / Free time /
  Go rest**, right column **Chat / Inventory / (while homeless) Assign bed**.
- The button for the current state is shown "pressed" (vanilla disabled sprite + bright label):
  Work while in the work phase, Free time while in the free phase, Follow / Stand while in that mode.
  Hovering shows the live countdown ("Work time: 09:59"), which keeps ticking while the HUD is open.
- Buttons that cannot be used are greyed out with the reason (no job / no bed).
- Assign bed only appears while the resident has no bed, and enters the existing bed-binding mode.
- Path brush now uses its own texture (the `stick.png` supplied by the owner) instead of the vanilla stick.

## [0.3.2.alpha7] — 2026-12-11

Interaction HUD, step 2: session + network layer and the transparent HUD shell. Still developer-facing;
existing screens are untouched.

### Added

- Right-clicking a resident now opens the transparent interaction HUD (feeding still takes priority).
  The HUD releases the mouse, keeps the hotbar visible, does not pause the game, and closes with ESC or E.
- One interaction session per resident: a second player only gets an action-bar notice. Hurting the
  resident, walking more than 8 blocks away, dying or logging out closes the HUD automatically.
- HUD state is pushed every 20 ticks: current mode, schedule phase and the remaining work / free time
  (`mm:ss`) that R3 will show as the "pressed" button's tooltip. **Schedule time keeps ticking while the
  HUD is open** (only the old inventory screen pauses it).
- Manual left-click on a resident with an open HUD no longer cycles the mode.

## [0.3.2.alpha6] — 2026-12-11

Button-widget fix build (still developer-facing; no player-visible change to existing screens).

### Fixed

- A button no longer stays highlighted after being clicked, and its tooltip no longer stays on screen.
  Hover is now decided by the pointer position instead of keyboard focus (`isHoveredOrFocused()` returns
  true for the focused widget even after the mouse leaves).

## [0.3.2.alpha5] — 2026-12-11

Development build of the `0.3.2` line: the first piece of the 0.4 interaction menu (button widgets),
**no player-visible change** to existing screens.

### Added

- `ui/widget`: `WpButton` (normal / hover / pressed-or-current / disabled, vanilla sprites, vanilla
  `UI_BUTTON_CLICK` on press), `WpButtonStyle`, `WpButtonBar` (coordinate-only arranger, no hand-drawn
  buttons, no divider). Built for the upcoming interaction HUD; existing screens are untouched.
- Developer-only button state gallery: press **F9** in game to open it (ESC / F9 closes). It shows the
  four states, a live click counter, a tooltip and a disabled button that must not react.

## [0.3.2.alpha4] — 2026-12-11

Maintenance build of the `0.3.2` line: code blocks tidied up, no player-visible change.

### Changed

- Code blocks were reorganised into five new service classes (mode switching, schedule, zones, pickup,
  interaction sessions). They are **pure additions**: no existing call site was changed, so behaviour is
  identical to `alpha3`. This build verifies that the new classes ship and start cleanly.

## [0.3.2.alpha3] — 2026-12-09

Third development build of the `0.3.2` line (see `alpha1` / `alpha2` below for the earlier two).

### Fixed

- **Residents now leave the path network only at an anchor.** Anchors are stations, path points are the
  road between them — the exit used to be "the nearest node", which could be a path point next to the door.
  A resident then got off the route at the roadside and walked straight into the wall toward its target.
  `PathRoute` now prefers anchor exits (within 24 blocks of the nearest node) and only falls back to a path
  point when no anchor is available.
- **Social visits move both residents.** The recipient used to stand still and just look at the giver, so a
  wall between them could never be crossed. Both sides now approach each other (each with its own
  path-network detour when vanilla pathfinding cannot get there).
- **No more spinning in place on stairs / on a path segment.** Three causes were fixed:
  - `PathShortcut` re-issued `moveTo` every tick while the vanilla path reported `isDone` — that is the
    visible "twitching / spinning" on the single-block stair. It now only re-issues movement after a plan or
    after reaching a node.
  - When vanilla pathfinding cannot produce a route at all (Create Deco industrial iron stairs, one-block
    wide spots), residents now **walk the node directly** via `MoveControl` instead of re-running the same
    impossible path every 10 ticks.
  - A node that is already being walked to via `MoveControl` is not re-issued again.
- **Re-survey the network a few seconds after a failed arrival.** If the resident reached the anchor but
  vanilla still cannot reach the goal, it re-plans from the new position (at most 3 trips per 10 s) instead
  of standing at the wall forever.

## [0.3.2.alpha2] — 2026-12-09

Second development build of the `0.3.2` line.

### Changed

- **The path network is tried before vanilla pathfinding whenever a resident has somewhere to go.**
  - The distance gate for "is this trip worth the network" dropped from **12 blocks to 4**. Middle-sized
    buildings with one door used to leave roughly half of the approaches to plain vanilla pathfinding,
    which then walked into the nearest wall and stopped.
  - `PathRoute` now tries up to **6 entry anchors** (was 4) and several exit anchors, and rejects a
    route that is longer than `direct × 2.5 + 16` (close-range trips should not be sent around a whole
    building).
  - Entry-anchor reachability is cached per planning pass, so the extra candidates do not cost several
    extra A* runs.

### Added

- **Social visits and combat reinforcements detour over the path network** when vanilla pathfinding cannot
  reach the other side. New helper `PathShortcut` (lightweight: plan + walk node by node, no segment
  queueing): it only takes over when `canReach` fails, re-plans after 2 s of being stuck (at most twice),
  and hands control back to vanilla for the last few blocks.
  - Social: while a social pair is locked, the path-network goal yields (`basicAllowed`), so the giver can
    route around the wall instead of the two residents hugging the same wall forever.
  - Combat: when the target is farther than 4 blocks and out of sight (behind a wall / one floor up), the
    resident follows network anchors until it can see or reach the target again.

## [0.3.2.alpha1] — 2026-12-09

First development build of the `0.3.2` line.

### Fixed

- **Single-block custom areas: employees no longer stop just outside the area.** A resident walking to a
  custom area with only one standable spot used to stand one block outside it and stay in the
  **“Commuting”** state forever — the area only recognised the resident once a player pushed or knocked it in.
  - The path network now uses the area's **standable arrival spot** instead of the area bounding-box centre.
    For a single-block area the centre is the floor block itself, so `canReach` always failed and the
    resident was left standing on an anchor.
  - The work goal retries entering the area as soon as the resident bumps into a wall (not only when the
    vanilla path reports `isDone`).
  - New fallback for a resident that has been standing next to the area for 4 s: it first nudges itself in
    with `MoveControl` (no pathfinding, so it can squeeze into a one-block gap), and if that still does not
    move it, it is moved onto the standable spot (same idea as the existing unstick / deadlock fallbacks).
    The fallback only ever applies within 3 blocks and only to a spot that is verified standable.

## [0.3.1] — 2026-11-28

The formal release that collects every `0.3.1-alpha.*` build below.

### Added

- **Path network.** A hand-drawn route network that residents actually walk.
  - New item `worldplayers:path_brush`: left click cycles a spot through **path point → anchor → delete**,
    right click selects a point and then links it to another, **Alt + scroll** changes that point's action.
    Points are placed one block outside the clicked face; while holding the brush, points and segments
    within 32 blocks render through blocks (anchors purple, path points yellow-green, blocked or floating red).
  - Each point stores its dimension, anchor flag, action (walk / jump / climb ladder / teleport) and width;
    segments default to two-way.
  - Residents really use it: `PathRoute` picks the nearest same-level entry / exit anchor and runs Dijkstra
    over segments, `ResidentPathNetGoal` walks point by point, executes the actions and hands the last few
    blocks back to vanilla pathfinding. Entry anchors are validated with `canReach` (up to 4 candidates).
  - Segments are **shared passages** with capacity `min(width of both ends)`. A resident reserves the next
    segment before walking it, queues at the node otherwise with the **“Waiting for passage”** status, and a
    5 s deadlock fallback teleports it across the blocked segment. Strolling avoids segments and nodes, so
    nobody loiters in stairwells.
  - Teaching HUD, a dedicated creative tab in front of the vanilla one, and crafting recipes: path brush =
    stick + iron nugget, debug wand = 2 sticks.
- **Custom work areas** (`custom`, paper icon): blank-slate areas with no fixed work. Employees commute to
  them by area name, wander inside, optionally stand on the single standable spot, and display a
  **“Work status:”** line above their head that is saved on every edit.

### Changed

- **One travel-speed rule.** Path-network walking, work-area commuting, combat, wand / bed commuting and
  returning from stand duty all go through `ResidentEntity#applyTravelSpeed()` (the lower mood / stamina
  tier, walking multiplier 1.0, combat 1.15). The base speed returns once a resident is inside an area, so
  the travel boost never leaks into in-area work.
- **Follow / Stand pause sleep instead of cancelling it**: the resident gets up, stamina stays where it was,
  no continuation window and no failed-nap penalty; leaving the mode resumes the previous activity,
  including the rest of the sleep.
- **Tree farm** now scans the area plus **40 blocks above** and fells whole trees **without walking to them**
  (no more leaf-blocked line of sight, no canopy head-stuck teleports), picks the nearest free tree
  systematically and ages unreachable targets out after 60 s.
- **Ranch**: per-area slaughter lock, automatic weapon switching (`#c:tools/knife` first), the max-count
  comparison fixed to `<=`, breeding cooldown restored (`setInLoveTime(600)`), and work animals excluded
  from combat targets, assistance and melee sweeps.
- **Fishery**: an off-hand fishing rod counts as having one and is moved to the main hand.

### Fixed

- Residents stuck inside open door frames and endlessly opening / closing doors; fence gates now close
  behind them.
- Wrong-floor anchors (3D-nearest → same-level scoring), stairway stalls (movement detection, skipping a
  passed node, larger arrival radius for buried nodes) and anchors that could not be reached at all.
- Switching Follow / Stand left a stale status line; non-IDLE switches now clear the activity / destination.
- The path goal fighting the work and sleep goals: the commute goal yields through `handlesTrip()`, and a
  tired resident with a bed is only taken back to bed (no more room ↔ tree-farm ping-pong).
- Fishing-catch, hunger-chat, torches and the rest of the `0.3.0` polish listed in the alpha entries below.

### Notes

- The `0.3.1-alpha.1` … `0.3.1-alpha.12` entries below are kept for history; this release contains all of them.

## [0.3.1-alpha.12] — 2026-11-25

### Added
- **Custom Areas** (`workzone type "custom"`, paper icon): a blank-slate work area you can assign employees to,
  with no fixed work.
  - Residents commute to it like any other work area (the commute destination is the area name), then simply
    wander inside the area.
  - While working they lose **0.1 stamina every 6 seconds**.
  - If the area contains exactly **one** standable spot, the employee stands in that single spot instead of
    wandering (rescan every 5 s; areas larger than 32 768 blocks are treated as multi-spot).
  - The area detail page has a **“Work status:”** text field right below the employee slots. Whatever is typed
    is shown as the resident's job line above their head while they work (empty = “Working”).
  - The text is **saved on every change**, so closing the page in any way (✕, ESC, back button, switching
    screens) keeps the content; it is stored on the zone and synced with the zone list.
  - The custom text is shown as-is (no translation lookup), limited to 40 characters.

## [0.3.1-alpha.11] — 2026-11-24

### Added
- **Path-network traffic, round three (queuing / no lingering / head-on avoidance).**
  Every path segment is now a shared passage resource with capacity `min(width of both endpoints)` — default `1`,
  i.e. one resident at a time. A resident reserves the next segment before walking it, releases it on arrival,
  and queues at the node otherwise, showing the new **“Waiting for passage”** status instead of a generic commute.
  Because a one-lane segment is exclusive both ways, two residents going up and down the same stairs can never
  meet head-on; whoever got there first goes through and the other waits.
- Segment occupancy lives in a runtime-only table (`resident/path/PathTraffic`) keyed by level. It is refreshed
  every 10 ticks and expiring entries are dropped after 10 s, so unloaded or dead residents can never lock a path.
- Queue deadlock fallback: after 5 s of waiting the resident is teleported across the blocked segment (if the
  target node is a safe stance), guaranteeing that everyone eventually gets through.
- While queuing the resident steps aside to a safe neighbouring block so it does not block the junction itself.

### Changed
- **Strolling no longer happens on the path network.** `ResidentStrollGoal` refuses to start while the resident
  is standing on a segment (`PathNetworkData#isTravelLane`, 3-block clearance, stops within 2.5 blocks of a node
  count as landings), and it rejects walk targets that fall inside a segment. Residents therefore stop loitering
  in narrow stairwells / corridors and block the people who are actually travelling.

### Notes
- `PathNode#bidirectional` is still not exposed in the UI; every segment is treated as two-way, which is exactly
  why the exclusive-lane rule resolves head-on conflicts without any retreat logic.

## [0.3.1-alpha.10] — 2026-11-24

### Changed
- **One movement rule for everything that travels**: path-network walking, work-area commuting and combat now all
  use the mood / stamina tier speed — the lower of the two tiers, capped by low hunger and scaled while eating —
  through the single helper `ResidentEntity#applyTravelSpeed()`. Walk multipliers are 1.0, combat keeps its
  1.15 chase multiplier.
- Commuting into a work area now also uses that tier speed, and the resident returns to the base walking speed
  once inside the area, so the travel boost never leaks into in-area work.
- Removed the alpha.9 `WALK_GOAL_SPEED` / `applyWalkSpeed()` pair: that constant speed (0.252) silently
  disabled the mood / stamina tiers, because the base value 0.28 is already below the lowest tier (0.30).

## [0.3.1-alpha.9] — 2026-11-24

> Superseded by 0.3.1-alpha.10: the constant travel speed introduced here disabled the mood / stamina tiers.

### Changed
- **The path network now walks at exactly the same speed as a normal work-area commute.** Both use the shared
  `ResidentEntity.WALK_GOAL_SPEED` (`0.9`) with the normal walking speed attribute (`0.28`), so the resident no
  longer speeds up on the network and slows down on the ground — one speed, one place to change it.
  The work-area commute also re-applies the normal walking speed explicitly, so a leftover sprint from a
  previous goal cannot leak into it.

### Notes
- Bed / debug-wand commuting (`ResidentCommuteGoal`) keeps its old mood-based speed; it was not part of this request.

## [0.3.1-alpha.8] — 2026-11-24

### Fixed
- **Walking speed while following the path network was far too slow** (well under the normal pace even at full
  mood / stamina). The network trip now uses the existing movement system
  (`moodMovementSpeed` + the same multiplier as the commute goal, refreshed every second) instead of the
  slow strolling pace introduced in alpha.5.
- **Residents stopped dead once they reached the last anchor.** After finishing the network route the goal
  now keeps walking toward the actual destination for up to ten seconds (and stops early when it arrives,
  when the destination is unreachable, or when it stops making progress); only then does the original goal
  take over again. Points that vanilla pathfinding cannot reach are also skipped automatically.

## [0.3.1-alpha.7] — 2026-11-24

Third round of in-game fixes for the path network.

### Fixed
- **Residents ping-ponging between their room and the work area**: when exhausted (stamina ≤ 10 %), the
  work goal refused to work but the path-network goal still routed them to the work area, while the
  bed-return timer kept asking them to go home every 30 seconds. The network goal now only handles the
  **bed trip** while a resident with a bed is exhausted; work / entertainment trips fall back to vanilla
  pathfinding (or not at all) until they rest.
- **Residents that only walked once the player dragged them onto the stairs**: the entry anchor used to be
  chosen by distance alone, even when it could not be reached (wall / floor in the way). The planner now
  tries up to four same-floor entry candidates in order and picks the first one vanilla pathfinding can
  actually reach.

## [0.3.1-alpha.6] — 2026-11-24

Second round of in-game fixes for the path network.

### Fixed
- **Residents walking to the room directly below their own destination**: the exit anchor was chosen by plain
  3D distance, so an anchor on the floor below was "closer" than one on the same floor. Anchors on the same
  level are now preferred (same floor and within 12 blocks horizontally → same floor → anything, scored as
  horizontal + 4 × vertical distance). New points also auto-connect to same-floor points first, so placing a
  room anchor no longer creates a vertical "shortcut" segment.
- **Residents getting stuck on the stairs** (`navDone=false` while not moving): the goal now watches actual
  movement — after 2 seconds without moving it jumps and re-paths, after 6 seconds it gives up for this trip
  (vanilla pathfinding takes over for 30 seconds). It also advances past a point that is already behind it,
  and treats a point that is buried inside a block as reached from 2.5 blocks away.
- **Work status stuck on "Commuting" after switching to Follow / Stand**: switching modes now clears the
  transient activity and destination immediately, and restores the commute destination when switching back
  to free activity.

## [0.3.1-alpha.5] — 2026-11-24

Fixes from the first in-game test of the path network round 2 (residents going home / commuting).

### Fixed
- **Residents ignored the drawn path when going back to bed.** The path-network goal and the commute goal
  shared priority 2, and Minecraft never lets a goal replace one with the same priority — so once the
  commute goal held the MOVE flag, the network goal could never run. The two goals now share one decision
  (`ResidentPathNetGoal#handlesTrip()`); the commute goal yields whenever the network can handle the trip,
  and takes the last few blocks back when the trip is done or impossible.
- **Residents could not be switched to Follow / Stand while walking to bed.** The commute goal now only
  runs in free activity (`IDLE`), so the player's Follow / Stand orders always win; switching back resumes
  the commute.
- **Residents stuck standing still next to the bed** (`navDone=true`, path ending at their own position):
  vanilla pathfinding often refuses to path onto the bed block itself. The commute goal now falls back to
  a standable, reachable spot beside the target.

### Changed
- **No more "On a path trip" status**: residents walking the network show the existing **Commuting**
  status with the destination name.
- **No more speed boost while walking the network**: the resident walks at its normal pace (base movement
  speed, strolling multiplier) instead of the old fast commute speed.

## [0.3.1-alpha.4] — 2026-11-24

Path brush linking, two crafting recipes, and **path network round 2: residents actually walk the network**.

### Added
- **Two shapeless recipes**: Resident Wand = 2 sticks (`resident_wand.json`), Path Brush = 1 stick +
  1 iron nugget (`path_brush.json`).
- **Residents follow the path network** (`PathRoute` + `ResidentPathNetGoal`): for trips longer than
  12 blocks (debug-wand commute, going home to bed, commuting to a work area, heading to an
  entertainment area) the resident walks "entry point → each point in order → exit point" over the
  drawn network, then hands the last few blocks back to vanilla pathfinding. Point actions are honoured
  (jump / teleport); a point that cannot be reached within 3 seconds ends the trip and falls back to
  old behaviour. Status shows **On a path trip** with the destination name.

### Changed
- **Right click on a path point/anchor is now the link mode**: the first right click selects the point
  (drawn white, shown in the tutorial panel), the second right click on another point connects the two
  and leaves link mode. **Shift + right click anywhere** leaves link mode. Right clicking the same
  point again also cancels.
- Action editing moved off the right click: **Alt + scroll** changes the selected point's action when
  something is selected, otherwise it still changes the next point's action.

### Notes
- Bed / villager claiming work is dropped per the owner's request (never implemented).

## [0.3.1-alpha.3] — 2026-11-24

### Changed
- **Shift + right click on the path brush now does nothing** — deleting is already the third left click;
  the combination is freed up for a future feature.
- A new point links to the previous point, or else to the **nearest node within 32 blocks** (preferring
  nodes that have no segment yet). Editing or deleting other points no longer breaks the next connection.

### Fixed
- Residents getting stuck in an **open wooden door frame**, toggling the door and playing the sound forever:
  - the door goal no longer starts on a door that is already open;
  - it no longer closes the door while the resident is still within 1.6 blocks — the door stays open and
    is closed later by the door tracker once the resident is through;
  - delayed closing now handles wooden doors (both halves) as well as fence gates.

## [0.3.1-alpha.2] — 2026-11-24

Path brush fixes from the first in-game test.

### Fixed
- **Left click is now one edit per press.** Holding the button (or a quick human click) no longer runs the
  point through path point → anchor → delete; repeated attack events while the button is held are swallowed.
- **Points, anchors and segments are drawn through blocks** (no depth test), so a point that ended up inside
  a block is still visible.
- **Points always get a connecting line**: a new point links to the previous point, and when there is none,
  to the nearest unlinked node within 32 blocks.

## [0.3.1-alpha.1] — 2026-11-24

Path network, round 1: draw it and see it. Residents do not follow the network yet (that is round 2).

### Added
- **Path Brush** (`worldplayers:path_brush`, stick model for now):
  - left click cycles a spot through **path point → anchor → delete**;
  - right click cycles that point's action (walk / jump / climb / teleport);
  - Shift + right click deletes after a confirmation screen;
  - Alt + scroll changes the action used by the next point placed.
  - Points are placed on the **outer face of the clicked block**, like a torch; editing reaches 64 blocks.
- **Path network rendering** while holding the brush: anchors (purple), path points (yellow-green) and segments
  within **32 blocks**; a point that is occupied or unsupported is drawn red.
- **Left-side tutorial panel** while holding the brush (collapsible, saved to the client config).
- **World Players creative tab**, ordered before vanilla's first tab; the manual, wand, spawn egg and path brush
  now live there instead of the vanilla tabs.

### Changed
- The manual now opens on the **top-most sidebar page** (following the player's edited order) instead of always
  opening "Area selection".

## [0.3.0] — 2026-11-23

The "colony" update: work areas, a daily schedule, and a life of their own.

### Added
- **Work areas** planned with the manual (64-block ray, six faces, colours, list/detail pages, scrolling):
  road, mine, fill, farm, tree farm, ranch, fishery, entertainment, forbidden.
- **Employees** — up to 5 per area (fishery 1); selecting an area takes employees over from others.
- **Farm** — harvest, till, replant; **Farmer's Delight compatible: every crop, rice included**.
- **Tree farm** — scans the area + 40 blocks above, fells whole trees without walking into the canopy.
- **Mine / Fill** — queued BFS projects with tool / block checks, stance outside the area, finish fireworks.
- **Ranch** — animal type, max count 2–64, optional shearing; shearing → breeding → slaughtering loop,
  automatic best-weapon selection.
- **Fishery** — water search, casting, bite timing, vanilla fishing loot, Lure / Luck of the Sea.
- **Entertainment** areas and a **forbidden** area type.
- **Daily schedule** — work 10 min → free time → wandering → entertainment → bed.
- **Mood, stamina and hunger** with decay, rest, eating and food sharing.
- **Beds** — binding, sleeping until stamina is full, 5 s respawn at the bed.
- Optional **Yes Steve Model** support (geometry, animations, controllers, hand items).
- Optional **Just Enough Characters** pinyin search, **Modular Golems** peace, resident **Jade** panel.
- `/worldplayers diag` for debugging AI goals and pathfinding.

### Changed
- Manual — scrollable render options and area-type list, marquee names, tooltips, 500-char area descriptions.
- Sleep is now **paused** by Follow / Stand instead of being interrupted.
- Work mode display, chat messages (2 s queue) and status card refresh logic.

### Fixed
- Constant "commuting" / standing still when the work area contains crops or one-block-tall regions.
- Tree farm getting stuck on leaves or only walking around the outside of a full forest.
- Ranch animals being treated as enemies, whole herds wiped out by sweep attacks.
- Breeding never cooling down, slaughter off-by-one, cross-area employee theft.
- Thousands of "skin not found" log lines per session.

## [0.2.0] — 2026-11-18

- **Resident manual** page: right-click to open, left-click a resident to cycle Follow / Stand / Free;
  toggle the status card, editable sidebar order.
- **4 humanoid models** (wide / slim / kid-wide / kid-slim); **10 %** of residents are left-handed.
- **Death messages** in chat; **Chat Heads** support.
- Open the custom skin folder from the inventory; download skins by **Mojang ID**.
- **English** language support (alongside Simplified Chinese).
- **Danger avoidance** — never walks into lava, fire, magma, cactus, sweet berries, cobwebs or powder
  snow; relocates after environmental damage.
- **Full combat system**
  - hostile mobs attack residents like they attack players; neutral mobs are only fought back;
  - never attacks players, iron golems or other residents;
  - picks the best armour and highest-damage weapon (prefers swords) and switches melee / ranged on its own;
  - keeps a safe distance, archers / crossbowmen seek their own shots, idle crossbows are reloaded;
  - assists residents or players under attack within 32 blocks; gives up on unreachable enemies;
  - shield blocks 270° in front; weapon, armour and shield durability and enchantments apply;
  - absorbs XP, **Mending** repairs gear, dropped XP is not kept on death.

## [0.1.0] — 2026-11-17

The baseline.

- **Resident spawn egg** summons a resident.
- **Resident manual** — while held, shows a compact status overlay (name / mood, mode, health, hunger, stamina).
- Player-style **inventory** (36 slots + 4 armour + offhand) with normal durability use.
- **Totem of undying** in any inventory slot blocks one lethal hit.
- Rename residents and change their skins.
- **3D Skin Layers** compatibility.
