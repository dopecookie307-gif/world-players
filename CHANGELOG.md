# Changelog

All notable changes to World Players. Format loosely follows [Keep a Changelog](https://keepachangelog.com/).

## [0.4.0] — 2026-12-17

> 0.3.4alpha1 ~ alpha18 的收口版本（逐条见下方 alpha 记录）。

### 新增

- **蓝图**：可将区域内的方块导出为蓝图（.nbt）。
- **基地系统**：框选基地后自动登记容器与工作方块，居民会在基地里自行存放背包中的物资、升级装备、并按需取用或合成工具。
- **物品黑白名单**：用以控制居民能从基地拿走的物品、以及允许哪些食物。
- **互动 HUD**：不需要手册也能直接控制居民的行为。
- **水桶**：居民现在会使用水桶落地水避免摔落伤害以及扑灭自身的火焰。
- **登出**：流浪的居民现在在死亡后会弹出离开了游戏的信息。
- **箭矢穿透**：居民的箭矢将会穿透其他居民。

### 修复

- **无敌盾牌**：居民使用盾牌的防御范围从面前的270°改为180°；在居民攻击时，盾牌不再同时防御攻击。
- **弓箭命中**：修复了居民使用弓时箭矢无法命中生物的bug。

### 英文摘要 (English summary)

- Added blueprints, the base system (auto-registered containers and workstations, storage / gear upgrades / taking and crafting on demand), item allow/deny lists, the interaction HUD, water buckets, a "left the game" notice for wandering residents, and arrow pass-through for resident arrows.
- Fixed shield defense (270° → 180° in front, and no blocking while attacking) and bow accuracy (resident bow arrows now hit their targets).

## [0.3.4alpha18] — 2026-12-17

### 修复 / Fixed

- **居民弓射不中敌人**：弓的弹道一直沿用骷髅的固定提前量「水平距离 × 0.2」，而箭速只有 1.6F，
  1.6 的箭飞 10 格只下坠约 0.6 格，多抬出的 1 格多让箭在平地都从目标头顶上方掠过——目标矮一点 / 站得低一点就全飞过头。
  现在改为**按实际箭速反解弹道**（与原版箭相同的逐 tick 物理：速度 ×0.99、每 tick 下坠 0.05），
  不管距离和高低差，箭都在瞄点（身体 1/3 高）经过目标。
- 「simpleShotTick」共用同一套发射函数，一起受益。
- 诊断日志：`[wp-arrow] shoot`（出生点 / 瞄点 / 距离 / 初速）、`block`（箭落点）、`impact` / `hurt` 继续保留，验证通过后删。

### 英文摘要 (English summary)

- Fixed resident bows never hitting: the old aim used the skeleton's fixed lead (`horizontal distance × 0.2`) with
  only 1.6F arrow speed, which lifted arrows more than a block over the target's head. Arrows now use a true
  ballistic solve against the vanilla arrow physics, so they pass through the aim point at any distance or height
  difference. Shared with the generic ranged path.
- Added `[wp-arrow] shoot` / `block` diagnostic lines (kept until the next live test confirms the fix).

## [0.3.4alpha17] — 2026-12-17

### 修复 / Fixed

- **牧场达到上限后不繁殖也不屠宰（站着挂机）**：动物数量正好等于 `animalMax` 时，繁殖因 `>= 上限` 被跳过、
  屠宰因 `<= 上限` 被跳过 → 只剩「剪毛等 60 秒」循环。现在只有**超过上限**才跳过繁殖；等于上限时仍喂一轮
  （繁殖后超编 → 屠宰压回上限），牧场恢复「剪毛 → 繁殖 → 屠宰」循环。
- **牧场缺饲料时不再悄悄跳过**：`findFeedTarget` 不再先过滤背包有没有饲料；缺饲料会走「缺饲料」聊天池，
  不再什么都不说、什么都不做。
- **居民弓箭命中排查 / 友军穿透**：`ProjectileImpactEvent` 里居民箭矢命中其它生物时清零目标受击无敌帧并写
  `[wp-arrow]` 诊断日志（命中对象 / 无敌帧 / 是否举盾 / 血量）；命中己方居民时取消碰撞、箭继续飞
  （不误伤、也不会被己方盾牌弹开）。

### 英文摘要 (English summary)

- Fixed ranches going idle when the animal count equals `animalMax`: breeding was skipped at `>= max` while
  butchering was skipped at `<= max`, leaving only the 60-second shear wait loop. Breeding now only skips when
  over the cap, so the ranch resumes its breed-then-butcher cycle.
- Missing feed now goes through the "no feed" chat instead of being silently skipped.
- Resident arrows now pass through friendly residents (no friendly fire / no deflection from ally shields), reset
  the target's hurt invulnerability before impact, and print `[wp-arrow]` diagnostic lines for troubleshooting.

## [0.3.4alpha16] — 2026-12-17

### 修复 / Fixed

- **居民弓箭命中却被弹开 / 不造成伤害**：多个居民或连续射击同一目标时，原版受击无敌帧把后续箭判成
  `amount <= lastHurt` → `hurt` 返回 false → 箭被弹开（deflect）、不造成伤害（光灵箭也不发光）。
  现在监听 `LivingIncomingDamageEvent`：箭的 owner 是居民时先把目标 `invulnerableTime` 清零，
  每一支命中的居民箭都正常结算伤害；玩家 / 怪物之间的箭仍按原版无敌帧。

### 英文摘要 (English summary)

- Fixed resident arrows being deflected with no damage when several arrows hit the same target in quick
  succession: for arrows owned by residents, the target's hurt invulnerability timer is cleared before damage
  is resolved, so every arrow that hits deals damage (spectral arrows glow again too). Player/mob arrows keep
  vanilla invulnerability rules.

## [0.3.4alpha15] — 2026-12-17

### 修复 / Fixed

- **水桶用完滞留主手**：落地水 / 自燃灭火后不再立刻把水桶收回背包、也不再自动换回原主手物品；
  水桶留在主手，直到需要主手做别的行动才切换。原主手物品留在水桶原来的槽位 / 背包里。
  落地放水 → 4 tick 后收走水 → 铁桶音效保持原样。
- **坠落提前拿桶**：坠落超过 4 格时就把水桶换到主手（不用等落地瞬间）。
- **盾牌防御 270° → 面前 180°**：只挡正面半圈（`ResidentCombatBody.blocksFromFront`，带单测）。
- **攻击瞬间降盾**：居民挥出攻击的瞬间把盾降下（约 6 tick 的挥击时间），
  不再一边攻击一边保持几乎绝对防御。

### 英文摘要 (English summary)

- Water buckets now linger in the main hand after use (both fall-water and self-extinguish) instead of returning
  to the inventory immediately; the previous main-hand item stays in the bucket's old slot. The bucket is also
  pulled into the main hand while falling more than 4 blocks.
- Shield block arc changed from 270° to a 180° front arc, and the shield is lowered for ~6 ticks when a resident
  swings an attack (no more near-absolute defense while attacking).

## [0.3.4alpha14] — 2026-12-17

### 修复 / Fixed

- **合成失败聊天刷屏**：工具检查（`BaseAccessTracker.toolCheckTick`）排出的存取还在跑时，
  `toolChecked` 被反复置回 false → 存取一结束就又排一次，合成失败讯息每秒 1 条连发（牧场剪刀 + 铁锭被禁时 17 条）。
  现在记住「这次检查自己排的存取还在跑」（`toolAttemptActive`），结束时由 `markFinished` 收尾；
  同一轮工作只尝试 / 只报一次，跨存取（再按补给 / 新工作轮次）仍可再报；盾牌与铁桶同 tick 仍可各发一条。
- **水桶动作实际拿桶**：落地水 / 灭火前先把水桶换到主手（原主手物品暂存到水桶原来的槽位），
  倒水后 4 tick 收回水桶、原物品换回主手；倒水期间主手被别的动作换走时不再硬换回去。
- **流浪居民死亡 1 秒后的黄色离开讯息**：新增 `ResidentLeaveNotice`，没有床的居民死亡时记下裸名（无名用
  「居民」/「Resident」），1 秒后在聊天栏广播黄色 `{名字}离开了游戏。` / `{名字} left the game.`；
  有床居民不发；换服 / 重开世界会清掉未发完的队列。

### 英文摘要 (English summary)

- Fixed repeated craft-failure chat spam: the tool check now remembers when its own base-access run is
  pending/running and stops re-queuing access runs after every failure (one attempt/report per work round,
  still repeatable across later accesses).
- Water-bucket actions (fall protection / extinguishing) now actually put the water bucket in the main hand
  for the pour and restore the previous main-hand item when the water is reclaimed.
- Added a yellow "{name} left the game." chat notice one second after a homeless resident dies (bare custom name,
  falling back to "居民"/"Resident"; residents with a bed are unaffected).

## [0.3.4alpha13] — 2026-12-17

### 修复 / Fixed

- **ari 上二楼床卡一楼**：`directWalk`（「目标太近就交给原版寻路」）以前只看 3D 直线距离，床在二楼时
  走到楼下（水平几格 / 垂直 4 格）就被判「够近」→ 路网中途收工 → 原版爬不上最后一段楼梯 → 永久卡住。
  现在只有**同层（|dy| ≤ 1）且 12 格内**才直接走原版，跨楼层目标继续走路网（`PathRoute.directWalkAllowed`，带单测）。
- **工业铁楼梯上抽搐旋转**：路网节点落在 `createdeco:industrial_iron_catwalk_stairs` 这类「非原版楼梯方块 /
  节点在台阶方块里 / 偏离顶面」的点上时，寻路 / 直推 / 到点判定都用**实际能站的格子**（优先节点上方一格，
  再不行找半径 1 内最近的能站格；新增 `ResidentEntity.isClearStand` 会同时检查实体碰撞箱，避开伸上来的栏杆）。
  实心墙里的坏节点保持旧的「路过也算到」兜底，不往上挪（`PathNodeWalkTargets`，带单测）。

### 英文摘要 (English summary)

- Fixed residents getting stuck on the ground floor when their bed is upstairs (the "close enough, use vanilla pathing"
  shortcut now requires the target to be on the same floor), and fixed spinning/stalling on path nodes placed inside
  non-vanilla stair blocks such as Create Deco's industrial iron catwalk stairs by resolving each node to an actually
  standable cell (entity-clearance checked) for walking, nudging, arrival and deadlock teleports.

## [0.3.4alpha12] — 2026-12-16

### 修复 / Fixed

- **熟牛排不吃 / 低血不吃**：`ResidentHunger.tickEat` 的「逃跑续命」只在真的在战斗（`isInCombat` 且**有目标**）时成立；
  只是受击后的 30 秒宽限期（没有目标、不会去跑 16 格）按普通补血进食走，不会再被 `reached()` 永久挡住。
  判定拆成纯逻辑 `EatCombatRule`（含单测）。
- **菜刀不当剑**：`#c:tools/knife` 只算工具（`ToolCategory.KNIFE`），菜刀判定优先于 `#c:tools/sword`；
  近战武器选择 / 主手武器判定 / 横扫判定都排除菜刀；缺真正的剑（哪怕有斧头）仍会取用或合成剑。
- **牧场剪刀只在「绵羊 + 勾选剪毛」时需要**（牛 / 猪 / 鸡不再为剪刀报缺铁锭）。
- **存取期间不社交**：存取 goal 运行中或处于 `SUPPLY/STOCK/HANDLING_BAG/CRAFTING` 时，不被选为社交目标、
  不挂「缺饭」需求；**非农田员工**不再保留锄头（按普通物品存回基地）。
- **HUD「基地补给」按钮去掉 hover tooltip**（其他按钮不变）。
- **基地存取直线视野 / 禁止传送**：开容器、炼药锅、工作台都要直线视野（站位也会挑有视线的一侧）；
  存取期间（含进区通勤）路网借路不走 TELEPORT 节点、卡方块自救不再瞬移。
- **挖掘 / 填充开始时机**：被绑定工程区不会立刻去工地；点「开始工程」才给在线员工发一次工具检查 →
  缺工具先去最近基地存取 / 合成，再回工地；工具检查没排上时会稍后重试。
- **填充工合成填充方块**：仓库没有现成方块时用仓库材料合成（干草块这类 3×3 需要工作台；没工作台走 C 池）。
- **物品允许搜索**：结果浮层打开时不再绘制下面的名单区（物品图标不会盖住搜索结果）。
- **合成失败聊天池**：去掉「每样物品每种原因只说一次」的永久去重与 1 秒排队；每次失败都会发，
  盾牌与铁桶可在同一次存取里同时报，失败多次可重复报。
- **装备升级**：仓库里有更好的盔甲 / 剑 / 同类型远程武器就拿来替换身上装备，旧装备直接放回刚开的容器；
  `equipBestGear` 也会看主手里的盔甲；旧装备不再被 `keepCounts` 当作要留的东西。
- **随身水桶**：居民自己着火时往脚下倒水灭火、几 tick 后收回（水桶回背包、地面不留水）；
  即将受到坠落伤害（不含末影珍珠传送）时同样倒水规避并收回。

### 英文摘要 (English summary)

- Fixed residents starving next to cooked steak (combat-recovery gate now requires an actual combat target),
  knives being treated as swords, ranch shear tool demand (only sheep with shearing enabled),
  social/beg-for-food triggers during base access, hoes kept by non-farm workers, the HUD supply-button tooltip,
  base access block interactions now require line of sight and never teleport, mine/fill projects only trigger tool
  checks after "start project" and fill workers craft blocks from base materials, item-allowance search overlay
  occlusion, repeated / simultaneous crafting-failure chat pools, gear upgrades from base storage with old gear
  stored back, and emergency water-bucket use for self-ignition and fall damage (ender-pearl teleports excluded).

## [0.3.4alpha11] — 2026-12-16

### 新增 / Added

- **成就系统**（6 个）：别忘了市长梦（首次获得居民手册）、一位新居民入住（首次用手册对床招募）、
  生化安全（隐藏 + 史诗：首次把居民命名为「李三光」或「Resident Nice」）、一群猪仰慕你，希望加入你的城市
  （首次创建牧场）、要致富，先撸树（首次创建树场）、鱼，好大的鱼（首次创建渔场）。中英文标题与描述齐备。
  - 6 advancements: Don't Forget Your Dream of Becoming a Mayor!, A New Resident, Resident Nice (hidden challenge),
    For Greater Ranch!, Log In, The Codfather.
- **首次进入世界赠送居民手册**：`WPServerConfig.giftManualOnFirstJoin`（默认开；每个玩家每个世界一次）。
- **互动 HUD「基地补给」按钮**：回家休息下方；强制居民去玩家已加载范围内最近的基地存取一次（无视日程 / 绑定 /
  冷却；睡眠 / 战斗中不起效）；有基地 / 没有基地各有聊天池；前往基地时通勤状态显示基地名。
- **工具检查链（阶段 4）**：起床 / 新绑工作时检查工作区需要的工具与材料，缺就去最近的基地存 / 取 / 合成；
  合成等级降级 钻石 → 铁 → 圆石 → 木；工作工具新增菜刀（`#c:tools/knife`，只取不合成、保留至多一件）；
  牧场 / 树场 / 渔场 / 挖掘 / 填充 / 农田需求表；挖掘工完工追加一次存取。
- **合成失败聊天池**：禁用 / 允许但缺料 / 没有工作台三池（中英文；每样物品每种原因一次、排队 1 秒冷却）；
  缺料只报仓库现有材料无法合成的直接材料。
- **自由时间新日程**：游荡 30 秒 → 128 格内已加载可达的自订 / 娱乐 / 基地等权随机（排除当前区域、1×1 自订不选、
  基地共用 30 秒冷却）→ 通勤（自由时间照常倒计时，显示「闲逛（目的地名）」）→ 抵达 +5% 心情（每次外出一次）→
  自订 10 秒 / 娱乐配置时长 / 基地触发一次存取 → 回游荡；自由时间结束立刻取消并回床。
- **工作速度倍率**新增作用于存取每次取放（8 tick）与合成每步（20 tick，含 `/worldplayers craft`），最低 1 tick。

### 修复 / Fixed

- 物品允许页：按钮中文只显示「物品允许」；食物黑白名单 hover 改为「禁止居民食用这些 / 只允许居民食用这些」；
  搜索浮层盖住整块名单区并可滚动；拼音按完整度计分 + 同分按注册 id 排序（`zuanshi` 把「钻石」排最前）。
- `/worldplayers diag` 增加进食现场字段（hunger / hp / eat / use / combat / sleep / hcd / foodSlot）。

### 英文摘要 (English summary)

- Added 6 advancements, first-join manual gift (`giftManualOnFirstJoin`, default on), interact HUD "Base Supply"
  button (forced base access within the player's loaded range, supply chat pools, base name shown while commuting),
  stage-4 tool/material check chain (diamond → iron → stone → wood crafting fallback, knife tool category),
  crafting-failure chat pools (banned / missing / no workbench), and a reworked free-time schedule
  (30s stroll → equal-weight random loaded reachable custom/entertainment/base target within 128 blocks →
  commute with live free-time countdown → +5% mood once → 10s custom / configured entertainment / base access → back
  to wandering; free time end cancels everything and sends the resident to bed).
- Fixed the Item Allowance UI (labels, food hover, scrollable full-cover search results, pinyin ranking) and extended
  `workSpeedMultiplier` to base-access hand ticks (8) and crafting steps (20, including `/worldplayers craft`).

## [0.3.4alpha7] — 2026-12-15

### 新增

- **物品允许（Item Allowance）页面**（28 号单步骤 2）：手册「基地仓储 → 所有物品」下新增「物品允许」按钮；
  物品 / 食物两类各自切换黑 / 白名单（黑 / 白正方形图标 + hover 说明）；支持全部物品 / 仅含饱食度食物的搜索
  （中文 / 英文 / ID / 拼音，匹配度 + tag 排序）、勾选加入、X 删除；全局一份、所有玩家共通。
- 白名单为空时退出页面弹确认框：「是」保存并回到「所有物品」，「否」留在页面继续改。
- 默认物品黑名单：皮革、下界合金锭、铜锭、铁锭、钻石；
  默认食物黑名单：金苹果、附魔金苹果、腐肉、毒马铃薯、河豚、蜘蛛眼 + 所有原版生鱼 / 生肉。

### Changed

- **物品名单语义**：黑名单 = 居民不能从基地容器拿走名单内物品；白名单 = 只能拿走名单内物品；
  空白名单 = 全部禁止。只限制「从仓库拿走」，背包里已有的东西不受限；只禁物品本身，派生品可用。
- **食物名单语义**：黑名单食物不算食物（不食用、不社交分享、存取时不当作食物取出，存取时当普通物品存入）；
  白名单只有名单内食物算食物；空白名单 = 全部禁止。
- 移除旧 `baseDisabledItems` 配置和硬编码的「下界合金装备全禁」，统一由新名单接管。
- 基地存取 / 合成计划、饥饿进食、社交分享、右键喂食都走新策略。
- 新增 `ItemAllowanceDataTest`（默认名单 / 空白名单全禁 / 白名单只允许名单内 / ID 规范化）。

### Added (English)

- **Item Allowance page**: a new "Item Allowance" button under Storage → All Items. Two categories (Items / Food), each with a
  black / white list toggle (black / white square icon + hover text). Search covers all items (food tab: only items with hunger
  points) with Chinese / English / ID / pinyin matching, percent + tag ordering, an add button and X delete. Global, shared by
  all players. Leaving with an empty whitelist asks for confirmation (Yes = save & return to All Items, No = stay).
- Default item blacklist: leather, netherite ingot, copper ingot, iron ingot, diamond.
  Default food blacklist: golden apple, enchanted golden apple, rotten flesh, poisonous potato, pufferfish, spider eye,
  all vanilla raw fish and raw meat.

### Changed (English)

- **Item list semantics**: blacklist = residents cannot take these items out of base storage; whitelist = they may only take
  listed items; an empty whitelist forbids everything. Only taking from storage is restricted; items already in a resident's
  inventory are unrestricted. Only the listed item itself is restricted; derived items are allowed.
- **Food list semantics**: foods in the blacklist are not treated as food (not eaten, not shared, not taken as food during
  access; stored as ordinary items). A whitelist only treats listed foods as food. An empty whitelist forbids all food.
- Removed the old `baseDisabledItems` config and the hard-coded "all netherite gear forbidden" check.
- Base access / crafting plans, hunger, social food sharing and right-click feeding all use the new policy.
- Added `ItemAllowanceDataTest`.

## [0.3.4alpha6] — 2026-12-15

### 修复（基地阶段 3 实测反馈，28 号任务单步骤 1）

- **开箱动画 / 音效**：同一个容器连续取放时保持开盖，不再每放一组就关箱重开；只在换容器、
  这一轮存取结束、或被战斗 / 跟随 / 站立 / 玩家打开界面打断时才播放关箱音效 + 收盖动画。
  取放节奏保持原样（每次操作后仍歇 8 tick）。
- **存物品优先挑内容非空的容器**：先挑能放下且已有物品的箱子，满了才换下一个非空容器，
  都没有非空容器时才用空箱子；同一优先级内再比距离。
- **存取期间不被 PathRescue 传送**：`SUPPLY` / `STOCK` / `HANDLING_BAG` / `CRAFTING`
  以及基地存取 goal 运行中一律不救援。
- **`/worldplayers base access` 与存取前往基地不再传送**：走路网 / 通勤寻路进区，
  超时 / 走不到时居民聊天提示，不再偷偷传送；进区通勤也走心情 / 体力移速档。
- **缺材料 / 缺工作台聊天带基地名**：「基地「X」里没有工作台…」「基地「X」：我想做盾牌…」。
- 补单测：开盖保持、容器偏好、操作间隔节奏。

### Fixed (English)

- Base access chest animation / sound: the same container stays open across consecutive transfers;
  the close sound + lid animation only play when switching containers, ending the access run, or being
  interrupted by combat / follow / stand / player UI. The original 8-tick transfer rhythm is kept.
- Storing items prefers non-empty containers; empty containers are a fallback; distance breaks ties.
- PathRescue no longer teleports residents during base access (`SUPPLY` / `STOCK` / `HANDLING_BAG` /
  `CRAFTING` or while the base access goal is running).
- `/worldplayers base access` and travel to a base no longer teleport: they walk via path network /
  commute pathing with a clear chat notice on timeout.
- Missing-material / missing-workbench chat now includes the base name.
- Added unit tests for the open-lid state, container preference and transfer rhythm.

## [0.3.4alpha5] — 2026-12-15

### 新增

- **基地存取行为（基地阶段 3）**：绑定基地的居民**真正进入基地**（离开再进）时触发一次存取，
  30 秒冷却；跟随 / 站立 / 路过 / 复活不触发。先存再取：存下多余物品，再按
  盾牌 → 盔甲 → 弓弩 → 箭 → 食物 → 剑 → 水桶 的顺序补齐；走到容器 4.5 格内才动手（挥手 +
  开箱动画 + 音效）。合成时会把基地容器里的材料一起算进来。
- 调试命令 `/worldplayers base access`：把离玩家最近的居民强行送入一次存取日程。
- 基地存取禁用物品列表（`config/worldplayers-server.toml` 的 `baseDisabledItems`）：
  默认禁用钻石、铁锭、皮革、金锭、金苹果、附魔金苹果、铜锭（只禁该物品本身）。

### Changed

- 保存区域类型界面：基地排到最顶；基地 / 自订区域的悬停说明精简（自订区域改为「居民会在里面假装工作」）。
- 工作区域详情页滚动条可用鼠标拖拽；「基地详情」与「基地内容」换位，基地详情中的容器和工作方块显示图标。
- 基地仓储：按钮「基地」→「基地 >」，点击进入区域选择的基地子类列表；
  从基地仓储进去的返回回基地仓储，从区域选择进去的返回回区域选择。
- 文案：英文 `Colony Items` → `All Items`、侧边栏 `Base Storage` → `Storage`；中文「殖民地物品」→「所有物品」。
- 传送兜底不再限制「每趟最多 2 次」，保留 10 秒冷却。

### Added (English)

- **Base access (stage 3)**: residents assigned to a base trigger one access run on truly entering it
  (leave and re-enter), with a 30 s cooldown; follow / stand / passing through / respawn do not trigger.
  Stock first, then take in order: shield → armor → bow/crossbow → arrows → food → sword → bucket.
  Container interactions require being within 4.5 blocks (hand swing, lid animation, sound).
  Crafting can use materials from base containers.
- `/worldplayers base access`: forces the nearest resident into one access run.
- Configurable disabled items for base access (`baseDisabledItems`).

### Changed (English)

- Zone type screen: Base moved to the top; Base / Custom hover text shortened
  (Custom: "Residents will roleplay as working in here.").
- Area detail scrollbar is draggable; Base details / Base contents swapped and block lines now show icons.
- Base storage: "Bases" button → "Bases >" jumps to the Base subtype list; Back returns to Storage when
  opened from Storage, otherwise to Region Select.
- Renamed `Colony Items` → `All Items` and sidebar `Base Storage` → `Storage`; Chinese 殖民地物品 → 所有物品.
- Removed the 2-teleports-per-trip cap in PathRescue while keeping the 10 s cooldown.

## [0.3.4alpha4] — 2026-12-14

### 新增

- **基地（基地阶段 1 / 2）**：区域规划里新增「基地」类型（箱子图标）——框选保存后就是一块基地；
  里面的**容器（箱子 / 陷阱箱 / 木桶 / 模组容器，末影箱不算）和工作方块（合成台、熔炉、高炉、
  烟熏炉、切石机、堆肥桶、点燃的营火）自动登记**，大箱子按实际方块数计。
- **手册「基地仓储」栏**：侧边栏新加一栏（箱子图标，默认排第二，旧配置自动插位）。
  页面顶端三块大按钮切换：**殖民地物品**（所有基地容器物品合计，工作方块内容物不记）/
  **基地**（基地列表，点进去看区域详情）/ **独立工作方块**（登记按钮 + 列表，点击坐标白色高亮 20 秒）。
- 基地详情页新增「**基地内容**」（容器里的物品）与「**基地详情**」（容器 / 工作方块 × 数量）；
  未加载的区块会跳过并标「不完整」。
- **独立工作方块**：手册里点「登记工作方块」→ 右键准心指着的方块即登记；被破坏时**全服提示**
  「位于（坐标）的{方块名}被破坏了！」。独立方块永不画普通区域边框。
- 合成支持**多批量**：同一配方不够数量会连做多批（例如 12 个丛林告示牌 = 4 批），
  之前只做 1 批，会误报「缺木板 / 木棍」。

### Added

- **Bases (stage 1 / 2)**: a new "Base" zone type (chest icon) in region planning. Containers
  (chest / trapped chest / barrel / modded containers; ender chests excluded) and work blocks
  (crafting table, furnace, blast furnace, smoker, stonecutter, composter, lit campfire) inside are
  registered automatically; double chests count as two blocks.
- **Manual "Base Storage" tab**: new sidebar tab (chest icon, defaults to second; older configs get it
  inserted). Three full-width buttons switch between **Colony Items** (sum of all base containers,
  work-block contents excluded) / **Bases** (list → area detail) / **Standalone Work Blocks**
  (register button + list; click a row to highlight the block for 20s).
- Base detail page shows **Base contents** (items in containers) and **Base details**
  (containers / work blocks × count); unloaded chunks are skipped and marked incomplete.
- **Standalone work blocks**: register by right-clicking the block you aim at; destroying one announces
  "(x, y, z) 的{block}被破坏了！" to everyone. Standalone blocks never draw a normal zone outline.
- Crafting now supports **multiple batches** of the same recipe (e.g. 12 jungle signs = 4 batches);
  previously only one batch was planned, which produced a misleading "missing planks / sticks" message.

## [0.3.4alpha3] — 2026-12-14

### 修复

- **合成命令在跟随 / 站立模式下毫无反应**：指派合成的 AI 目标优先级太低，被跟随 / 站岗永久压住；
  现在把它提到「通勤 / 路网」之上（战斗仍可打断），任何模式下命令都能执行。
- **走到工作台就卡住**：以前把「走到台子方块中心」当目标，而台子是实心方块、寻路走不进去；
  现在走到台子旁边能站的格子，站定 3 格内才动手；走不到 / 被挡住时系统提示会写明距离与视线情况。
- **缺料提示看不懂**：「缺铁锭 ×9」其实是把「铁块 → 9 铁锭」这类配方展开算歪了；
  现在只报**目标配方缺的那一样材料**（缺 1 个铁锭就写「缺铁锭 ×1」）。
- **命令格式**：改成 `/worldplayers craft <物品id> [数量]`（自动找离玩家最近的居民），
  `/worldplayers craft plan <物品id>` 只推演；物品参数支持 **tab 补全**（原版 + 模组的物品 / 方块）。
- **居民在房间与走廊锚点之间来回走**：回床目标只有几格时不再绕路网（以前床离她 4 格，路网非要她先回到入口点）；
  路网走完最后几格时也不再「刚下指令就当成走完了」，避免每一 tick 重新规划同一趟。
- **睡着的居民不再进食、不再产生社交需求**。

### Fixed

- **Craft command did nothing in follow / stand mode**: the task goal priority was too low and was permanently
  blocked by follow / stand goals; it now sits above commute / path-network (combat can still interrupt).
- **Stuck walking to the crafting table**: it used to target the table's own block centre (a solid block no path
  can enter); it now walks to a standable neighbouring block, and failure messages state the distance / line of sight.
- **Confusing shortage report**: "missing 9 iron ingots" came from expanding recipes like "iron block → 9 ingots";
  it now only reports the material the target recipe actually lacks.
- **Command format**: `/worldplayers craft <item> [count]` (nearest resident), `/worldplayers craft plan <item>`,
  with tab completion for vanilla + modded items / blocks.
- **Resident pacing between her room and the corridor anchor**: a bed only a few blocks away no longer detours
  through the path network, and the last-few-blocks handoff no longer treats "just issued" as "already arrived".
- **Sleeping residents no longer eat or raise social needs.**

## [0.3.4alpha2] — 2026-12-14

### 新增

- **3×3 合成能力**（基地阶段 0）：居民现在能做需要工作台的配方（剑 / 镐 / 斧 / 盾 / 盔甲 / 弓 / 弩 这类 3×3），
  合成台不限制同时使用人数；必须站在**工作台 3 格内 + 直线视野**才能动手，找不到台子就跳过这次合成。
- **合成是原子的一步一秒**：每一步都「先扣材料、再出成品」，中间不会被战斗等打断；每步 1 秒 + 挥臂动作。
  合成本身不耗体力、不加心情。
- **调试命令**：`/worldplayers craft <居民> <物品id> [数量]` 让居民做一次合成，
  材料够 → 成品进背包并用系统提示报成功；不够 → 系统提示**具体缺哪种材料、缺几个**。
  `/worldplayers craft <居民> plan <物品id>` 只打印步骤表与材料缺口，不动背包。
  原来的 `/worldplayers craft`（手工/插火把诊断）保持不变。
- 配方链式回溯深度从 4 层加到 6 层（铁锭 ↔ 铁粒、原木 → 木板 → 木棍 → 工具这类多级链才走得通）。

### Added

- **3×3 crafting**: residents can now craft recipes that need a crafting table (swords / picks / axes / shields /
  armor / bows / crossbows); tables are not exclusive, but the resident must stand within 3 blocks with line of sight.
- **Atomic 1-second steps**: each step consumes ingredients and produces the result in the same tick (cannot be
  interrupted mid-step), with a 1s pause and a hand swing per step; crafting costs no stamina or mood.
- **Debug command**: `/worldplayers craft <resident> <item> [count]` runs one crafting task (result goes into the
  resident's inventory, system message on success; on failure it lists exactly which materials are missing and how
  many). `/worldplayers craft <resident> plan <item>` prints the plan and the shortage only. The old
  `/worldplayers craft` (hand-crafting diagnostics) is unchanged.
- Recipe backtracking depth raised from 4 to 6 levels.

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
