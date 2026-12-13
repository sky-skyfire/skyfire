# Skyfire UI polish 审计

> 范围：主屏状态卡、底栏、通用卡片、空状态；4 套引擎（COUI / Miuix / Apple / Material）。
> 结论：现有 UI 已经成熟，**不要重写**。只做 3 个高影响、低风险的 polish；不要新增渐变/玻璃/大圆角堆叠。

## 设计方向

保留 4 套引擎各自的形态（COUI 的实心卡片、Miuix 的胶囊、Apple 的图纸细线、Material 的 tonal 分层），只强化两件事：**状态卡的层级**（Material 现在太抢）和**可点击卡片的按压反馈**（现在只有振动，没有视觉）。不做的：不统一四套引擎的视觉语言，不加新 UI 库，不删除入口。

## 5 个具体问题

### 1. Material 状态卡「已就绪」用整块 primary，层级过重（P0）

- 位置：`ui/components/StatusHero.kt:268-330`，`color = colors.primary.copy(alpha = bgAlpha)`。
- 现状：Material 引擎的 188dp 状态卡是一整块高饱和 primary；Miuix 用 `secondaryContainer`（`StatusHero.kt:454-470`），Apple 用 `t.sheet`（`StatusHero.kt:145-153`）。同一张卡在不同引擎下重量差一档。
- 建议：Material 改成 `primaryContainer` + `onPrimaryContainer`；徽章用 `onPrimaryContainer`；主按钮改 `primary`/`onPrimary` 保持对比。圆环装饰保留。
- 影响：主屏第一眼更稳，Material 不再像「警告条」。

### 2. 可点击 Card 只有振动，没有视觉按压态（P1）

- 位置：`ui/kit/SkyComponents.kt:202-251`，`onClick` 分支只加 `tapHaptic {}`。
- 现状：底栏有完整的 press scale / 速度拉伸（`BottomBar.kt:192-250`），但卡片、分组行没有；点卡片时只有振动，手指下没有任何视觉确认。
- 建议：在 `ui/kit` 加一个 `Modifier.skyPressable(onClick)`：`MutableInteractionSource` + `collectIsPressedAsState` + `animateFloatAsState`，按下 `scale=0.985`、`alpha=0.92`，80ms 内插值；`Card` 的 `onClick` 分支统一走它。Apple 的 `AppleCard` 保持现状。
- 影响：点击反馈从「只有马达」变成「有形变」，整机手感更整。

### 3. EmptyBlock 没有行动入口（P1）

- 位置：`ui/components/Common.kt:698-734`，签名只有 `text` 和 `hint`。
- 现状：曲库为空、搜索无结果时只能显示两行字，用户还得自己找入口。
- 建议：加可选参数 `actionLabel: String? = null, onAction: (() -> Unit)? = null`；有 action 时在 hint 下加 8dp 间距，用现有 `PrimaryPill`（Miuix/COUI）或 `Button`（Material）渲染。Apple 走 `AppleButtonPrimary`。
- 影响：空状态从「说明」变成「下一步」。

### 4. 圆角没有 token，三处各写各的（P2）

- 位置：`ui/kit/SkyComponents.kt:191-199`（Card 16dp）、`ui/components/Common.kt:145-166`（GroupCard Material 20dp / Miuix 18dp）、`ui/components/StatusHero.kt:106-110`（Material 28dp / Miuix 24dp）。
- 现状：同一个引擎里 Card 16、GroupCard 20、Hero 28，新增页面时容易再写一个 18/22/26。
- 建议：加 `object SkyRadii { val Card = 16.dp; val Group = 20.dp; val Hero = 24.dp; val Pill = 999.dp }`，只替换这三处；不改各引擎的形态。
- 影响：后续新页面不再漂移；本轮不动也行。

### 5. AMOLED 下卡片和纯黑背景几乎贴在一起（P2）

- 位置：`ui/theme/ThemePalette.kt:172-181`（`surfaceContainerLow = 0xFF080808`、`surfaceContainer = 0xFF0A0A0A`、`background = Black`）。
- 现状：AMOLED 下 Card 的 8% 灰底和纯黑背景对比很低，分组边界靠留白，弱光下容易糊成一片。
- 建议：AMOLED 下给 `GroupCard`/`Card` 加 0.6dp `outlineVariant.copy(alpha = 0.18f)` 描边（或把 `surfaceContainerLow` 提到 `0xFF101010`）。需要把 `amoled` 状态传进组件，改动面比前三条大，放 P2。
- 影响：AMOLED 暗光下分组更清楚，不改变亮色和普通暗色。

## 本轮实现范围（P0/P1）

只做 1、2、3：

1. `StatusHero.kt`：Material ready 卡从 `primary` 改 `primaryContainer`，同步 contentColor/徽章/按钮。
2. `SkyComponents.kt`：新增 `Modifier.skyPressable`，`Card` 的 `onClick` 分支使用。
3. `Common.kt`：`EmptyBlock` 增加可选 action，调用点按需传；不要改所有调用点，只加默认参数。

## 验收

- `./gradlew :app:assembleDebug` 绿。
- `./gradlew :app:testDebugUnitTest` 303 用例 0 失败。
- `./gradlew :app:lintDebug` 0 errors（基线已修）。
- 无设备：不声称真机截图；等 BVL-AN16 连上后再做 before/after 截图。
- 每个改动一个 commit；不要动 `app/build.gradle.kts`、不要动依赖版本。
