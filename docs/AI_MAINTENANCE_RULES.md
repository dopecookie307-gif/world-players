# AI_MAINTENANCE_RULES · 维护规则（未来每一次改动都按这个来）

> 写给人看，也写给「下一轮会话里的自己」看。目标只有一个：**让下一次改动读得更少、改得更少、错得更少。**
> 与 `CODE_MAP.md` 配套：先查地图，再按本规则动手。
> 违反本规则的改动，一律视作「新增史山」，即使功能做对了也要返工。

---

## 1. 文件大小（硬指标）

| 类型 | 软上限 | 硬上限 | 超了怎么办 |
|---|---|---|---|
| 普通类（服务/模型/数据） | **300 行** | 500 行 | 按职责拆文件 |
| AI goal | **400 行** | 600 行 | 拆委托类（学 `RanchWork` / `FisheryWork`） |
| Screen / HUD | **500 行** | 800 行 | 拆组件与「页面块」 |
| 实体类 | **800 行** | 1200 行 | 按委托拆（存储/战斗/交互） |

> 注：现有巨类（`WorkZoneDetailScreen` 1580、`ResidentPathNetGoal` 1034、`ResidentCombatGoal` 885）**只准变小，不准变大**。任何往它们里新增的代码，必须先在旁边建小文件。
> 0.3.3alpha8 的 E4 已把 `ManualScreen`（2194→461）、`ResidentWorkGoal`（2388→466）、`ResidentEntity`（2361→1861）拆小；
> 拆分后的文件职责见 `交接.md` 指向的 `memory/topics/refactor-e4.md`。

## 2. 分层与依赖方向

```
ui/  ──►  domain/  ──►  data/
net/ ──►  domain/  ──►  data/
compat/ ──►  ui/ 或 domain/（单向，不允许 domain 依赖 compat 的具体实现）
```

- 允许：`ui → service`、`net → service`、`service → SavedData`
- **禁止**：`domain/service` 里 `import` 任何 `client/`、`Screen`、`GuiGraphics`
- **禁止**：`net/*Payload` 里写业务（校验→委托 service，回包→统一方法）
- **禁止**：`Screen` 里直接 `new WorkZone(...)` 或改存档

## 3. 入口唯一（一个动作一个服务）

| 动作 | 唯一入口（目标） |
|---|---|
| 切跟随/站立/工作/自由/休息 | `ResidentModeService.setMode(...)` |
| 强制切日程阶段 / 重置计时 | `ScheduleService.forcePhase(...)` |
| 区域增删改 / 加员工 | `ZoneService.*` |
| 捡垃圾目标选择 | `PickupService.findTarget(...)` |
| 互动会话开/关 | `InteractSessionService` |
| 聊天台词 | `DialogueProvider` |

- 手册左键、互动菜单按钮、以后的其他入口，**都必须调同一个服务**，不许各自复制逻辑。
- 新代码里**禁止**再出现 `WorkZone.TYPE_XXX.equals(...)` 的分支；要问类型元数据（`ZoneType.isWorkplace()` 等）。

## 4. 数据不进 Java

- 文案 → `assets/worldplayers/lang/*.json`
- 台词池 / 对话清单 → `assets/worldplayers/dialogue/*.json`
- 可调数值 → `WPServerConfig` / `WPClientConfig`
- 类型元数据（图标、颜色、描述键、槽位数、外扩） → **一张表**（0.4 的 `ZoneType`），不许散在 `isXxx()` 里
- 判定白名单（哪些实体中立/保护） → `data/worldplayers/tags/`

## 5. 命名与结构约定

| 后缀 | 含义 | 必须放 |
|---|---|---|
| `XxxService` | 业务规则、无 UI、无网络 | `domain/` 或功能包 |
| `XxxPayload` | 只做编解码 + 委托 | `net/` |
| `XxxScreen` / `XxxHud` | 只做绘制与输入 | `ui/` |
| `XxxData` | `SavedData` 与序列化 | `data/` |
| `XxxGoal` | MC AI goal，薄壳 | `resident/ai/` |
| `XxxType` | 类型元数据/枚举 | 对应 domain 包 |
| `XxxWork` | 某工种的具体行为 | `resident/ai/` 下的子包 |

- 一个文件一个 public 类；文件名 = 类名。
- 包按「功能领域」分（zone / resident / schedule / ui / net / compat），不按「技术层」硬切。
- 新功能先在 `docs/CODE_MAP.md` 登记入口，再写代码。

## 6. 改动纪律

1. **一步一编译**：每次 `gradlew build` 必须过；不攒大批量。
2. **可独自进游戏**：每批改动要能单独开存档验证，不留「半成品开关」。
3. **旧行为零变化**：重构批次里不允许夹带功能改动；功能批次里不允许顺手重构。
4. **存档只增不改**：新增字段必须有缺省回退；不能删已有 NBT 键；格式变更走 version 迁移。
5. **不猜 API**：动第三方（YSM/Jade/性别模组）前先反编译或查源码（`工具\cfr.jar`）。
6. **静态可变状态一律避免**：需要跨 tick 缓存的，写明清理时机（存档切换/服务器停止），并放进 `XxxData` 或显式 `clearAll()`。

## 7. 文档同步（每次改动的最后一步）

- 新增/移动入口 → 更新 `docs/CODE_MAP.md` 一行。
- 新增需求/规则/决策 → 更新 `纸上谈兵/19-0.4目标清单.md`（0.4 范围）或新建对应文档。
- 构建/修复流水 → 追加 `memory/tech-log.md`（`## [日期] kind | 标题`）。
- 交接给下一会话 → 只改 `交接.md` 的「当前状态 / 下一步」，不写细节。

## 8. 测试与验收

- 纯逻辑（类型元数据、日程数学、拾取过滤、配置夹取）**必须**能脱离 MC 跑：不依赖 `Level`/`Player`。
- 每个 0.4 批次至少更新一条手动验收项（写在 19 号文档第 6 节）。
- UI 批次必须「改前/改后截图」各一套，用于像素比对。

## 9. 禁止清单（出现即返工）

- ❌ 在 `ManualScreen` / `WorkZoneDetailScreen` 里新增业务逻辑
- ❌ 在 `net/*Payload` 里写存档/聊天/广播的完整流程
- ❌ 新增 `WorkZone.TYPE_XXX` 判断（应走元数据表）
- ❌ 把配置值写死在 Java 常量里（0.4 起，所有时长/半径走 config）
- ❌ 在实体类里新增「一个功能一个字段 + 一段 tick 逻辑」（应委托给 goal/service）
- ❌ 复制粘贴一段「按钮绘制」代码（新 UI 用 `WpButton`；旧三屏的过渡期用 `WpPaintedButton`）
