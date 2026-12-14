# CODE_MAP · 代码地图（改东西之前先看这一页）

> 目的：**减少每次开工的定位成本**。先在这里找「我要改的东西在哪」，再打开对应文件；
> 不要一上来就 grep 整个仓库、也不要先读 2000 行的巨类。
> 维护规则：**每次改动若新增入口 / 新包 / 新文件，必须在本页补一行**（见 `AI_MAINTENANCE_RULES.md` 第 7 条）。

包根：`WorldPlayers/src/main/java/com/worldplayers/`

---

## 0. 一分钟速查（最常做的 12 件事）

| 我想… | 先读 | 主要改 |
|---|---|---|
| 加一个工作区类型 / 改类型显示 | `resident/WorkZone.java`（类型常量+isXxx） | 未来：`ZoneType` 元数据表；现在：`WorkZone` + `ResidentJobs` + `ManualScreen` + `RegionPlanner` |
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
| `command/WPCommands.java` | `/worldplayers mood/hunger/stamina/craft/diag/instructions`（**未加权限等级**） |
| `config/WPServerConfig.java` | 服务端配置（招募食物数；0.4 起加时段） |
| `config/WPClientConfig.java` | 客户端渲染/排序偏好 |

## 2. 居民（核心实体）

| 文件 | 行数量级 | 职责 |
|---|---|---|
| `resident/ResidentEntity.java` | ~1860 | 实体本体：AI goal 注册、生存数值、tick、日程、床、拾取、属性速度、`hurt`/格挡/死亡 override |
| `resident/ResidentSaveData.java` | ~120 | NBT 存读（键名零变化；E4c 拆出） |
| `resident/ResidentInteraction.java` | ~90 | 右键：喂食 / 打开 0.4 互动 HUD / 改名 |
| `resident/ResidentCombatBody.java` | ~300 | 举盾、攻击充能、弩装填、环境伤害逃生、卡方块自救、受击台词/心情、图腾 |
| `resident/ResidentJobs.java` | ~200 | 工作状态 id → 语言键的**文案注册表**（不含行为） |
| `resident/ResidentHunger.java` / `ResidentFoodTier.java` | ~440 / ~120 | 饥饿与食物分级 |
| `resident/ResidentSocial.java` / `ResidentChat.java` / `ResidentChatPool.java` | ~200/~150/~150 | 社交、聊天发送、台词池 |
| `resident/ResidentSkins.java` / `PlayerSkins.java` | ~280 | 皮肤池（`config/worldplayers/skins/`） |
| `resident/BedBinder.java` / `BedBindingData.java` | ~450 / ~130 | 招募、床绑定（无玩家归属） |
| `resident/ResidentRevival.java` / `ResidentDoors.java` | — | 复活队列 / 栅栏门 |
| `resident/ResidentCrafting.java` / `ResidentDisplayNames.java` | — | 合成 / 显示名 |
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
| `resident/ai/ResidentCommuteGoal.java` / `ResidentPathNetGoal.java` / `ResidentPathPolicy.java` | 通勤 / 路网接入 / 路网策略 |
| `resident/ai/ResidentCombatGoal.java` / `ResidentCombat.java` / `ResidentDanger*.java` | 战斗 / 危险逃离 |
| `resident/ai/ResidentSocialGoal.java` / `ResidentCraftingGoal.java` / `ResidentOpenDoorGoal.java` | 社交 / 合成 / 开门 |
| `resident/ai/ResidentFleeEat.java` | 逃跑进食状态机（自身累计 16 格才吃、吃完 5 秒冷却；0.3.3alpha3） |
| `resident/ai/CrossbowFireworkShot.java` | 弩装烟花火箭时的直线瞄准射击（不走原版下坠补偿；0.3.3alpha3） |

## 5. 网络（客户端 ↔ 服务端）

全部在 `network/`，注册在 `WorldPlayers#onRegisterPayloads`。

| 方向 | 包 |
|---|---|
| C→S | `ResidentSettingsPayload`、`PlayerSkinRequestPayload`、`ZoneSavePayload`、`ZoneDeletePayload`、`ZoneRenamePayload`、`ZoneEmployeesPayload`、`ZoneTreePayload`、`ZoneRanchPayload`、`ZoneProjectPayload`、`ZoneDescriptionPayload`、`ZoneStatusTextPayload`、`BedBindPayload`、`OpenResidentViewPayload`、`WandClickPayload`、`PathEditPayload` |
| S→C | `ZoneListPayload`、`ZoneProjectProgressPayload`、`ResidentListPayload`、`PlayerSkinPayload`、`RecruitCostPayload`、`PathSyncPayload`、`BedBindExitPayload` |

> 只有 `PathEditPayload` / `WandClickPayload` 校验手持物品；`ResidentSettings` / `PlayerSkinRequest` 校验 64 格；**其余无校验**。

## 6. 客户端 UI 与渲染

| 文件 | 行数量级 | 职责 |
|---|---|---|
| `client/manual/ManualScreen.java` | ~460 | 居民手册外壳：纸张 / 关闭 / 侧边栏显隐 / 输入分派 / 音效 |
| `client/manual/` 其余 9 个文件 | 90~470 | `ManualLayout` 布局常量、`ManualUi` 绘制原语、`ManualSidebar` 栏位栏、`ManualMemberPage` 成员页、`ManualZonePage` / `ManualZoneOrder` / `ManualZoneRows` 区域页、`ManualDeleteDialog`、`ManualRenderPage` |
| `client/WorkZoneDetailScreen.java` | ~1580 | 区域详情：员工栏、树场/牧场/工程设定、简介、状态文字 |
| `client/RegionPlanner.java` | ~685 | 调试棒选区、六面、滚轮缩放、区域颜色 |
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
| `ui/hud/InteractHudScreen` | 透明 HUD：两列按钮（左 5 个模式 / 右 聊天·背包·分配床铺），已按下 / 置灰 / hover 倒计时，ESC/E 关闭 |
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
