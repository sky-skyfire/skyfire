# 激进 COUI 模式

## 为什么要加

COUI 引擎下，大部分 UI 已经走 COUI-Kit：

- `GroupCard` / `SectionHeader` / `DividerLine` / `EmptyBlock` / `PrimaryPill` 都有 `ThemeEngine.COUI` 分支（`ui/components/Common.kt:137/171/220/699/475`）。
- 底栏在 COUI 下直接用 `CouiNavigationBar`（`ui/MainScreen.kt:355`）。

但还有两处是自定义绘制，COUI 引擎会落到 Miuix 分支：

1. `StatusHero`：`ui/components/StatusHero.kt:132-136` 的 `when(engine)` 没有 COUI 分支，COUI 走 `StatusHeroMiuix`，仍然画 132dp 同心圆、用 `secondaryContainer` 淡紫卡。
2. `TabHeader`：`ui/components/TabHeader.kt:55-60` 只分了 Material / Miuix，COUI 走 Miuix 的 30sp→19sp 滚动收放。

结果：选了 COUI 引擎，首页仍然是「Miuix 画法的状态卡 + Miuix 标题」，只是颜色和底栏是 COUI。激进模式就是补上这两处。

## 开关与数据流

| 层 | 位置 |
|---|---|
| 设置项 | 外观 → 界面引擎 → COUI → 「激进 COUI」（`ui/AppearanceScreen.kt:186`） |
| 存储 | `Prefs.couiAggressive`，key `coui_aggressive`（`data/Prefs.kt:164-166`, `:699`） |
| 状态 | `MainState.couiAggressive`（`ui/MainState.kt:95`） |
| 配置 | `ThemeConfig.couiAggressive`（`ui/theme/ThemeConfig.kt:13`） |
| 下发 | `SkyTheme` 提供 `LocalCouiAggressive`（`ui/Theme.kt:104`） |

只有 `engine == COUI && couiAggressive` 时 `LocalCouiAggressive` 才为 true；切到别的引擎不会误伤。

## 生效范围

- `StatusHero` → `StatusHeroCoui`（`StatusHero.kt:98-99`, `:155`）：
  - `CouiCard` + `CouiText`（`HomeTitle` / `ItemTitle` / `ItemSummary`）+ `PrimaryPill`。
  - 不再画同心圆、不再叠贴纸、不再用自定义 hero 图片。
- `TabHeader` → `CouiTabHeader`（`TabHeader.kt:55-56`, `:122`）：
  - 展开态 `CouiText(HomeTitle)`，滚动后交叉淡出到 `CouiText(TopBar)`；`collapse` 从 `rememberCollapse` 传入。
  - 标题高度 40dp→24dp，副标题 `t < 0.3` 淡出，背景随 `t` 补色。
- 卡片、分组、空状态、按钮原本就是 COUI 分支，不变。
- 底栏原本就是 `CouiNavigationBar`，不变。

## 证据

设备：HA1AJCE4（GSI，Android 17 / API 37）。

| 状态 | 截图 | 观察 |
|---|---|---|
| 普通 COUI | `coui-normal.png` | 淡紫 `secondaryContainer` 卡 + 132dp 大对勾环 + Miuix 标题 |
| 激进 COUI | `coui-aggressive-final.png` | 白色 `CouiCard`、无对勾环、`HomeTitle` 标题、`PrimaryPill` 按钮 |

- 顶栏收起实测（signed release 1.10.76）：上滑前「乐谱」bounds `[24,51][144,111]`（60px），上滑后 `[24,45][78,81]`（36px），副标题消失。

- 冷启动：`am start -W` TotalTime **3337ms**（GSI，debug 包）。
- `adb exec-out screencap` 与 `adb shell screencap -p` 都能出图；此前一次 COUI 黑图是旧进程/首帧时序，不是渲染故障。
- 构建/单测/lint 结果见提交说明。

## 仍是自定义的部分（有依据地保留）

- **搜索框**：COUI-Kit 没有文本输入组件，仍用 `ui/kit/TextField`；颜色和圆角已经跟随 COUI。
- **谱面预览 / 钢琴键盘**：内容画布，不是 UI chrome，保留 Canvas。
- **免责声明 / 导入弹窗**：还没接 COUI Dialog；下一步可以单独做。

这三项不是“漏了”，是当前 COUI-Kit 没有对应组件或属于内容绘制。
