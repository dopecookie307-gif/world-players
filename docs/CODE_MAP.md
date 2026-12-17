# CODE_MAP · 代码地图（改东西之前先看这一页）

> 目的：**减少每次开工的定位成本**。先在这里找「我要改的东西在哪」，再打开对应文件；
> 不要一上来就 grep 整个仓库、也不要先读 2000 行的巨类。
> 维护规则：**每次改动若新增入口 / 新包 / 新文件，必须在本页补一行**（见 `AI_MAINTENANCE_RULES.md` 第 7 条）。

包根：`WorldPlayers/src/main/java/com/worldplayers/`

---

## 0. 一分钟速查（最常做的 12 件事）

| 我想… | 先读 | 主要改 |
|---|---|---|
| 加一个工作区类型 / 改类型显示 | `resident/ZoneType.java`（元数据表）+ `resident/WorkZone.java`（类型常量） | 未来：`ZoneType` 元数据表；现在：`WorkZone` + `ResidentJobs` + `ManualScreen` + `RegionPlanner` |
| 改某种工作怎么干 | `resident/ai/ResidentWorkGoal.java` 的 `tick()` 分派 | 对应 `FarmingWork` / `LumberWork` / `ProjectWork` / `CustomWork` / `RanchWork` / `FisheryWork` |
| 改居民一天怎么过 | `resident/schedule/ResidentSchedule.java` | 常量 / 阶段 / 倒计时；配置见 `config/WPServerConfig` |
| 改跟随/站立/闲逛规则 | `resident/ResidentEntity.java#setJobKey` | 对应 goal：`ResidentFollowGoal` / `ResidentStrollGoal` |
| 改捡东西 | `resident/ai/ResidentPickupGoal.java` + `ResidentEntity#pickUpAtFeet` | 同上 |
| 加一个客户端→服务端操作 | `WorldPlayers#onRegisterPayloads` | `network/XxxPayload.java` |
| 改工作区 UI | `client/ManualScreen.java`（清单/类型/删除） | 详情页在 `client/WorkZoneDetailScreen.java` |
| 改居民界面（背包/改名/皮肤） | `client/ResidentScreen.java` | `menu/ResidentMenu.java` + `network/ResidentSettingsPayload` |
| 改区域规划选区 | `client/RegionPlanner.java` | 颜色在 `RegionPlanner#zoneColor` |
| 改配置项 | `config/WPServerConfig.java`（跟存档） / `WPClientConfig.java`（客户端） | 同步包见 `network/RecruitCostPayload` |
| 改路径网 | `resident/path/*` + `client/PathBrush*` + `network/PathEditPayload` | — |
| 兼容别的模组 | `compat/jade/` `compat/ysm/` `compat/jec/` `compat/modulargolems/` | 新兼容建 `compat/<modid>/` 包 |

---

## 1. 启动与注册（一切从这里长出来）

| 文件 | 职责 |
|---|---|
| `WorldPlayers.java` | 模组主类：注册实体/物品/菜单/创造栏、payload、事件监听、配置 |
| `registry/WPEntities.java` / `WPItems.java` / `WPMenus.java` / `WPCreativeTabs.java` | 注册表 |
| `command/WPCommands.java` | `/worldplayers mood/hunger/stamina/craft/base access/diag/instructions`（**未加权限等级**） |
| `command/WPCraftCommand.java` | `craft` 的分支实现：`craft <物品id> [数量]`（离玩家最近的居民）/ `craft plan <物品id>`；物品参数带 tab 补全（0.3.4alpha3 改格式） |
| `command/WPBaseCommand.java` | `base access`：把离玩家最近的居民强行送入一次存取日程；走通勤寻路进区不传送（0.3.4alpha5 / alpha6） |
| `config/WPServerConfig.java` | 服务端配置（招募食物数；0.4 起加时段） |
| `config/WPClientConfig.java` | 客户端渲染/排序偏好 |

## 2. 居民（核心实体）

| 文件 | 行数量级 | 职责 |
|---|---|---|
| `resident/ResidentEntity.java` | ~1860 | 实体本体：AI goal 注册、生存数值、tick、日程、床、拾取、属性速度、`hurt`/格挡/死亡 override |
| `resident/ResidentSaveData.java` | ~120 | NBT 存读（键名零变化；E4c 拆出） |
| `resident/ResidentInteraction.java` | ~90 | 右键：喂食 / 打开 0.4 互动 HUD / 改名 |
| `resident/ResidentCombatBody.java` | ~340 | 举盾（0.3.4alpha15 攻击瞬间降盾）、攻击充能、弩装填、环境伤害逃生、卡方块自救、受击台词/心情、图腾 |
| `resident/ResidentJobs.java` | ~200 | 工作状态 id → 语言键的**文案注册表**（不含行为） |
| `resident/ResidentHunger.java` / `ResidentFoodTier.java` | ~500 / ~120 | 饥饿与食物分级；战斗禁食判定委托 `resident/EatCombatRule.java`（纯逻辑，0.3.4alpha12） |
| `resident/ResidentWaterBucket.java` | ~220 | 随身水桶应急（0.3.4alpha12）：自燃倒水 / 坠落前倒水，4 tick 后收走水、铁桶音效；0.3.4alpha15 水桶用完滞留主手、坠落 >4 格提前拿桶 |
| `resident/ResidentLeaveNotice.java` | ~90 | 流浪居民死亡 1 秒后的黄色「离开游戏」讯息（0.3.4alpha14）：死亡时记裸名，延迟队列由服务端 tick 推进 |
| `resident/ResidentSocial.java` / `ResidentChat.java` / `ResidentChatPool.java` | ~200/~150/~200 | 社交、聊天发送、台词池（SUPPLY_OK / SUPPLY_NONE 0.3.4alpha11） |
| `resident/CraftFailChat.java` | ~130 | 合成失败聊天池（禁用 / 缺料 / 没有工作台；**每次失败立刻发、可重复 / 可同时**；0.3.4alpha9 建，alpha12 改） |
| `server/Achievements.java` | ~50 | 成就统一授予（6 个成就的 criteria 触发；0.3.4alpha10） |
| `resident/ResidentSkins.java` / `PlayerSkins.java` | ~280 | 皮肤池（`config/worldplayers/skins/`） |
| `resident/BedBinder.java` / `BedBindingData.java` | ~450 / ~130 | 招募、床绑定（无玩家归属） |
| `resident/ResidentRevival.java` / `ResidentDoors.java` | — | 复活队列 / 栅栏门 |
| `resident/ResidentCrafting.java` / `ResidentDisplayNames.java` | — | 合成（`plan(...)` 支持 2×2 / 3×3；`execute` 进主手、`executeToInventory` 进背包） / 显示名 |
| `resident/craft/CraftStation.java` | — | 合成台判定与查找（3 格 + 直线视野，搜索半径 16；`standSpot` 找台子旁能站的格） |
| `resident/craft/CraftShortfall.java` | — | 「缺什么材料、缺几个」（只按目标配方直接材料统计；判定以 `ResidentCrafting.plan` 为准） |
| `resident/ResidentKillReward.java` | — | 居民击杀的经验补发（`LivingDeathEvent`；0.3.3alpha3） |
| `resident/ColonyAnchors.java` | — | 殖民地锚点（游荡范围） |

## 3. 工作区（数据 + 行为）

| 文件 | 职责 |
|---|---|
| `resident/WorkZone.java` | 区域 record：**类型常量 + isXxx + 编解码**（加类型的痛点所在） |
| `resident/WorkZoneData.java` | SavedData（主世界存，**无 dimension 字段**） |
| `resident/ai/ResidentWorkGoal.java` | ~470 | 工作 goal 外壳：生命周期、工种分派、共享冷却/黑名单/背包满暂停、诊断 |
| `resident/ai/FarmingWork.java` / `LumberWork.java` / `ProjectWork.java` / `CustomWork.java` | ~350/~540/~500/~100 | 农田 / 树场 / 挖掘填充 / 自订区域（E4a 拆出） |
| `resident/ai/ZoneEnter.java` | ~330 | 通勤进区：落脚点缓存、寻路重试、卡门口两档兜底（`zoneArrivalTarget`） |
| `resident/ai/TreeStands.java` / `TreeBags.java` | ~100/~50 | 树干 / 苗 / 槽位站位、背包与树苗判定 |
| `resident/ai/WorkTools.java` / `WorkMovement.java` | ~90/~150 | 找工具 / 验证可达 / 掉落容量；区域内踱步 / moveTo / 出区保护 |
| `resident/ai/RanchWork.java` / `fishery/FisheryWork.java` | 牧场 / 渔场委托实现 |
| `resident/tree/TreeFarmIndex.java` / `TreeFarmGrid.java` / `TreeSpecies.java` | 树场槽位、网格、树种 |
| `resident/project/ProjectQueue.java` / `ProjectRules.java` / `ProjectStance.java` | 挖掘/填充工程 |

## 4. AI 与日程

| 文件 | 职责 |
|---|---|
| `resident/schedule/ResidentSchedule.java` | 三段状态机（WORK/FREE/SLEEP）+ 三个硬编码时长常量 |
| `resident/ai/ResidentPickupGoal.java` | 主动走过去捡（5 格 / 200 tick；能不能捡问 `PickupService`） |
| `resident/ai/ResidentFollowGoal.java` / `ResidentStrollGoal.java` / `ResidentSleepGoal.java` / `ResidentEntertainmentGoal.java` | 跟随 / 闲逛 / 睡觉 / 娱乐 |
| `resident/ai/ResidentCommuteGoal.java` / `ResidentPathNetGoal.java` / `ResidentPathPolicy.java` | 通勤 / 路网接入 / 路网策略；路网节点实际站位解析在 `resident/ai/PathNodeWalkTargets.java`（0.3.4alpha13） |
| `resident/ai/ResidentCombatGoal.java` / `ResidentCombat.java` / `ResidentDanger*.java` | 战斗 / 危险逃离 |
| `resident/ai/ResidentSocialGoal.java` / `ResidentCraftingGoal.java` / `ResidentOpenDoorGoal.java` | 社交 / 合成 / 开门 |
| `resident/ai/ResidentCraftTaskGoal.java` | 命令驱动的 3×3 合成任务（**优先级 2**，压过跟随/通勤；每步 1 秒 + 挥臂、成品进背包、系统提示；0.3.4alpha2/alpha3） |
| `resident/ai/ResidentBaseAccessGoal.java` | 基地存取日程（0.3.4alpha5 阶段 3；alpha6 走通勤寻路不传送、聊天带基地名；alpha9 新增自由时间 `freeOuting` 模式；alpha11 通勤显示基地名）：生命周期、存阶段、取阶段分派 |
| `resident/ai/BaseAccessOps.java` | ~500 | 存取操作助手：走路（开容器要直线视野，站位也挑有视线一侧，alpha12）/ 找容器（非空优先）/ 开箱动画 / 背包空间 / 垃圾丢弃 |
| `resident/ai/BaseAccessGear.java` | ~150 | 装备升级助手（0.3.4alpha12）：从仓库找更好盔甲 / 剑 / 同类型远程武器；旧装备放回刚开的容器 |
| `resident/ai/ContainerOpenState.java` | 开盖状态：同容器连续取放保持开盖、换容器才关旧的；操作间隔 `touch(pos, ticks)`（alpha9 可缩放） |
| `resident/ai/PathNodeWalkTargets.java` | ~110 | 路网节点「实际站位」解析（0.3.4alpha13）：节点在台阶方块里 / 站不了时，优先换到上方一格，再找半径 1 内的能站格 |
| `resident/ai/BaseAccessTake.java` | 取阶段：盾牌 → 盔甲 → 弓弩 → 箭 → 食物 → 剑 → 水桶 → 工作工具+材料（alpha9；带合成失败聊天池） |
| `resident/ai/BaseAccessWork.java` | 取阶段最后一步（alpha9）：工作工具已有跳过 / 取现成 / 按 钻石→铁→圆石→木 合成 / 失败报聊天池；工作材料（树苗 / 饲料 / 填充方块） |
| `resident/base/WorkNeeds.java` | 工作区工具 / 材料需求检查（alpha9）：居民身上缺不缺工具与树苗 / 饲料 / 填充方块（触发去基地用） |
| `resident/ai/ResidentOutingGoal.java` | 自由时间「基地目标」走路 goal（alpha10）：把居民带到随机选中的基地 + 显示「闲逛（基地名）」 |
| `resident/ai/BaseAccessCraft.java` | 存取里的合成运行时：搬基地材料 → 工作台 → 每步 1 秒（alpha9 随工作速度缩放；没工作台走 C 池） |
| `resident/base/BaseItemRules.java` | 存取物品规则：留/存/取、食物评分、工具择优（含 KNIFE，菜刀优先于剑判定）、物品允许（`isTakeAllowed` / `isFood`）、`requiredTools`（牧场剪刀只要绵羊 + 勾选剪毛）/ `ranchFeed`（alpha9，alpha12 改） |
| `resident/base/WeaponRules.java` | 武器强弱比较（0.3.4alpha12）：攻击伤害 → 附魔总等级 → 耐久；弓弩同类别比较 |
| `resident/base/BaseCraftPlan.java` | 背包 + 基地容器合并材料的合成计划与「要搬哪些材料」计算 |
| `resident/ai/ResidentFleeEat.java` | 逃跑进食状态机（自身累计 16 格才吃、吃完 5 秒冷却；0.3.3alpha3） |
| `resident/ai/CrossbowFireworkShot.java` | 弩装烟花火箭时的直线瞄准射击（不走原版下坠补偿；0.3.3alpha3） |

## 5. 网络（客户端 ↔ 服务端）

全部在 `network/`，注册在 `WorldPlayers#onRegisterPayloads`。

| 方向 | 包 |
|---|---|
| C→S | `ResidentSettingsPayload`、`PlayerSkinRequestPayload`、`ZoneSavePayload`、`ZoneDeletePayload`、`ZoneRenamePayload`、`ZoneEmployeesPayload`、`ZoneTreePayload`、`ZoneRanchPayload`、`ZoneProjectPayload`、`ZoneDescriptionPayload`、`ZoneStatusTextPayload`、`BedBindPayload`、`OpenResidentViewPayload`、`WandClickPayload`、`PathEditPayload`、`BaseRequestPayload`、`BaseRegisterPayload`、`ItemAllowanceRequestPayload`、`ItemAllowanceSavePayload` |
| S→C | `ZoneListPayload`、`ZoneProjectProgressPayload`、`ResidentListPayload`、`PlayerSkinPayload`、`RecruitCostPayload`、`PathSyncPayload`、`BedBindExitPayload`、`BaseSyncPayload`、`ItemAllowanceSyncPayload` |

> 只有 `PathEditPayload` / `WandClickPayload` 校验手持物品；`ResidentSettings` / `PlayerSkinRequest` 校验 64 格；**其余无校验**。

## 6. 客户端 UI 与渲染

| 文件 | 行数量级 | 职责 |
|---|---|---|
| `client/manual/ManualScreen.java` | ~460 | 居民手册外壳：纸张 / 关闭 / 侧边栏显隐 / 输入分派 / 音效 |
| `client/manual/ManualStoragePage.java` | — | 「基地仓储」页：三块全宽按钮切换所有物品 / 基地 > / 独立工作方块；所有物品下新增「物品允许」按钮（0.3.4alpha7） |
| `client/ItemAllowanceScreen.java` | ~600 | 物品允许页面：物品 / 食物两类黑白名单、搜索 + 勾选加入 + X 删除、白名单为空退出确认；alpha8 搜索浮层盖住名单区 + 结果滚动 + 食物 hover |
| `client/ItemSearch.java` | ~360 | 物品搜索数据源（全物品 / 只含饱食度食物；中英 ID 拼音 + 匹配度 + tag；alpha8 拼音按完整度计分 + 注册 id 同分排序） |
| `client/ItemAllowanceStore.java` | — | 客户端物品允许策略缓存 / 请求 / 保存 |
| `client/BaseStore.java` | — | 客户端基地快照（每基地物品 / 方块统计 / 独立方块 / 殖民地物品合计） |
| `client/BaseDetailSection.java` | — | 区域详情页的「基地内容 / 基地详情」两段（详情页只留 3 行钩子） |
| `client/BaseBlockPickMode.java` | — | 选方块登记独立工作方块的状态（右键登记 / 左键取消，HUD 提示） |
| `client/manual/` 其余 9 个文件 | 90~470 | `ManualLayout` 布局常量、`ManualUi` 绘制原语、`ManualSidebar` 栏位栏、`ManualMemberPage` 成员页、`ManualZonePage` / `ManualZoneOrder` / `ManualZoneRows` 区域页、`ManualDeleteDialog`、`ManualRenderPage` |
| `client/WorkZoneDetailScreen.java` | ~1580 | 区域详情：员工栏、树场/牧场/工程设定、简介、状态文字 |
| `client/RegionPlanner.java` | ~685 | 调试棒选区、六面、滚轮缩放、区域颜色 |
| `client/ZoneBlueprintExporter.java` | ~200 | 蓝图导出：体积上限 128、名字消毒 / 重名、`StructureTemplate` 写 `schematics/<名>.nbt`（不依赖 Create） |
| `client/ResidentScreen.java` | ~590 | 居民背包/改名/换皮肤 |
| `client/BedBindMode.java` / `WandInputHandler.java` | ~340 / — | 绑床 HUD / 调试棒输入 |
| `client/PathBrushHandler.java` / `PathBrushHud.java` / `PathRenderer.java` | — | 路径笔 |
| `client/ResidentRenderer.java` / `ResidentNameplate.java` / `YsmModelRenderer.java` | — | 居民渲染、名字/状态浮窗、YSM 模型 |
| `client/ZoneStore.java` / `ResidentStore.java` / `PathStore.java` | — | 客户端缓存 |

## 7. 物品与菜单

`item/ResidentManualItem`（右键打开手册；左键敲居民循环模式）、`item/ResidentWandItem`（调试棒）、`item/PathBrushItem`（路径笔）、`menu/ResidentMenu`（背包容器，`remote()` = 手册只读）。

## 8. 兼容层

`compat/jade/`（Jade 提示）、`compat/ysm/`（YSM 模型：`YsmModels` 发现、`YsmGeometry`、`Molang`、`YsmPose`）、`compat/jec/`（机械动力拼音匹配）、`compat/modulargolems/`（傀儡互不仇恨）。

## 9. 资源与数据（不进 Java 的东西）

| 路径 | 内容 |
|---|---|
| `src/main/resources/data/worldplayers/tags/` | 物品/实体标签（crops、raw_meat、negative_food、plantable_seeds、feedable_resident、protected、neutral） |
| `src/main/resources/data/worldplayers/advancement/` | 6 个成就 JSON（mayor_dream 根；new_resident / resident_nice / ranch / lumber / fishery；alpha10） |
| `src/main/resources/data/worldplayers/recipe/` | 合成表 |
| `src/main/resources/assets/worldplayers/lang/` | 文案（zh_cn / en_us） |
| `assets/worldplayers/skins/` | 内置皮肤（运行期铺到 `config/worldplayers/skins/`） |
| `config/worldplayers/skins/customs/` | 玩家自己丢的皮肤 |

## 10. 已知的「地雷」位置

| 位置 | 风险 |
|---|---|
| `WorkZone` 类型常量 + 5 处 UI switch + `ResidentJobs.workJobFor` | 加类型要同步 8~11 处 |
| `ResidentWorkGoal#tick` 的工种分派 | E4a 后分派已简化为「各 Work 类调用」，新工种照 `FarmingWork` 建文件 |
| `WorkZoneData` 不存维度 | 跨维度同坐标会互相干扰 |
| `ResidentPickupGoal#insideWorkZoneIfWorking` | ✅ 已修（0.3.2.alpha10）：方法删除，规则改由 `PickupService#pickupAllowedNow` 统一判定 |
| 静态缓存 `TreeFarmIndex` / `ProjectQueue` / `RanchCycle` / `FisheryCache` | 跨存档靠 `load()` 清理，漏一处就串数据 |
| `WorkZoneDetailScreen` / `ManualScreen` 内嵌业务 | 改规则要动 UI 文件 |
| 命令无 `requires` | 任何玩家可执行调试命令 |

## 11. 服务壳（E2，2026-12-11，纯新增）

> 0.4 的地基：**只新增类、不改旧调用点**，内部先直接委托现有代码。
> 现有 goal / 界面**暂未**改调这些服务（零行为变化）；0.4 接线时逐个替换旧调用点。

| 服务 | 唯一入口职责 | 现在委托给 |
|---|---|---|
| `domain/service/ResidentModeService` | 跟随 / 站立 / 自由活动切换、手册左键循环 | `ResidentEntity#setJobKey` |
| `domain/service/ScheduleService` | 读阶段、剩余时间、mm:ss；强制切阶段 / 重置（待接线） | `ResidentSchedule` 公开读取 |
| `domain/service/ZoneService` | 区域增删改、改名、员工指派（含抢人规则） | `WorkZoneData` |
| `domain/service/PickupService` | 捡取目标筛选（工作范围 / 树场外扩 / 自由范围） | `ResidentPickupGoal` 同口径重写 |
| `domain/service/InteractSessionService` | 每居民互动会话锁、进入 / 退出 / 受伤取消 | `ResidentEntity#startViewing/stopViewing` |
| `domain/service/BaseService` | 基地扫描 / 容器物品汇总 / 同步客户端 / **容器取放接口**（0.3.4alpha5） | `WorkZoneData` + `BaseData`；取放底层在 `BaseContainerAccess` |
| `domain/service/BaseAccessTracker` | 存取触发：真正进区事件 + 30 秒冷却（0.3.4alpha5）；工具检查一轮只排一次存取（0.3.4alpha14） | `ResidentBaseAccessGoal` |
| `domain/service/BaseContainerAccess` | 容器 / 工作方块 / 炼药锅坐标扫描 + put/take 底层（0.3.4alpha5） | `BaseService` 内部委托 |
| `data/BaseData` | 独立工作方块登记表（SavedData `worldplayers_base`） | — |
| `data/ItemAllowanceData` | 物品允许全局策略（SavedData `worldplayers_item_allowance`）：物品 / 食物黑白名单 + 默认名单（0.3.4alpha7） | — |
| `domain/service/ItemAllowanceService` | 物品允许判定 / 同步 / 保存唯一入口；全玩家共通不查 OP | `ItemAllowanceData` |
| `server/BaseActions` | 独立方块登记 / 取消登记校验、方块被破坏的全服提示 | `BaseData` + `BaseService` |
| `server/Achievements` | 成就授予唯一入口（`award(player, advancement, criterion)`；6 个成就 id 常量；alpha10） | `PlayerAdvancements` |

## 12. 新 UI 组件（R1，2026-12-11，纯新增）

> 0.4 互动菜单的地基：**只给新界面用**，现有手册 / 详情页 / 居民界面仍走手绘，暂不改造。
> 详细约定见 `纸上谈兵/20-互动菜单实施计划.md`。

| 文件 | 职责 |
|---|---|
| `ui/widget/WpButtonStyle` | 三张原版 sprite + 四档文字色 + 音效开关（不复制任何 png） |
| `ui/widget/WpButton` | 四态按钮：常态 / hover 高亮 / 已按下（disabled 贴图 + 亮字）/ 不可点（灰字）；按下即响 `UI_BUTTON_CLICK` |
| `ui/widget/WpButtonBar` | 排列器（**唯一算坐标的地方**）：纵向 / 横向、间距、组间距、右上 / 左上锚点 |
| `ui/debug/WpButtonGalleryScreen` | **F9** 四态演示屏（开发者自测，不进入玩家正常流程） |
| `client/WpButtonGalleryKeys` / `WpButtonGalleryClient` | F9 按键注册与打开（单独文件，未碰 `WorldPlayersClient`） |

> 规则：新 UI 里禁止 `gui.fill` 拼按钮；界面只写「锚点 + 边距」，坐标由 `WpButtonBar` 算。

## 13. 互动 HUD（R2/R3，2026-12-11）

> 0.4 F1 的会话 / 网络层 + 两列按钮（R3）。现有手册 / 详情页 / 居民界面仍然不动。

| 文件 | 职责 |
|---|---|
| `ui/hud/InteractHudScreen` | 透明 HUD：两列按钮（左 5 个模式 + 基地补给 / 右 聊天·背包·分配床铺；基地补给 0.3.4alpha11），已按下 / 置灰 / hover 倒计时，ESC/E 关闭 |
| `config/WPServerConfig` | 服务端配置：`recruitFoodCost`、`workDurationTicks`、`freeWorkDurationTicks`（1~30 分钟，tick） |
| `network/ResidentInteractOpenPayload` | S→C：打开 HUD（居民 UUID + 名字） |
| `network/ResidentInteractStatePayload` | S→C：每 20 tick 的状态快照（jobKey / phase / remainingTicks / hasWork / hasBed） |
| `network/ResidentInteractActionPayload` | C→S：HUD 动作（跟随 / 站立 / 自由 / 工作 / 休息 / 背包 / 绑床 / 聊天） |
| `network/ResidentInteractClosePayload` / `ResidentInteractForcedClosePayload` | C→S 主动关 / S→C 强制关 |
| `network/InteractNetwork` | 服务端发包辅助 + 状态快照组装（唯一入口） |
| `server/InteractActions` | 动作执行（校验会话归属与 8 格，全部委托 E2 服务 / 现有界面） |
| `server/InteractSessionTicker` | 每 tick 维护：登出 / 死亡 / 8 格关闭 + 每 20 tick 推状态 |

> 相关服务：`domain/service/InteractSessionService`（会话锁，`snapshot()` / `cancel()` 返回 owner）、
> `domain/service/ScheduleService`（`forcePhase` 已接线）、`ResidentSchedule#forcePhase`。
