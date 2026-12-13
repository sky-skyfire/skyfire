# COUI 搜索框（主页）实现记录

> 对应任务：t_4bab6a95（P0）。依据：`docs/audit/COUI_REMAINING.md` §建议 1 + A1 行。
> 结论先行：**用了真的 COUI `SearchBar`，没有回退到 M3 兜底方案**。构建、单测全绿；设备回归按任务约定交给主会话。

## 1. 改动清单

| 文件 | 位置 | 改动 |
|---|---|---|
| `app/src/main/java/com/skyfire/piano/ui/kit/CouiKit.kt` | `:304-368`（新增 `CouiSearchField`） | COUI 引擎走 `SearchBar`；其它三套引擎原样转发给既有 `kit.TextField` |
| 同上 | `:42-55` | 新增 4 个 import：`rememberCouiBackdrop` / `CouiSearchBarDefaults` / `SearchBar` / `rememberCouiSearchBarState`；另加 `ThemeEngine`（判引擎） |
| `app/src/main/java/com/skyfire/piano/ui/MainScreen.kt` | `:576-585` | 主页 `item(key = "search")`：`kit.TextField(...)` → `CouiSearchField(query, onQueryChange, placeholder = "搜索乐谱")` |
| 同上 | `:68-79` | import 换行：去 `kit.TextField`，加 `kit.CouiSearchField` |

零改动（任务约束）：`MainState` / `visibleSongs()` 过滤逻辑、`CloudScreen.kt`、`EditorTab.kt`、`PanelContent.kt`、依赖版本、主题 token。
`SkyComponents.kt` 的 `TextField` COUI 分支保持原样——那 28 处是表单输入（密钥、口令、方案名），不是搜索，按审计建议没有一次性替换。

## 2. 实际用到的 COUI API（`javap` 取自 alpha24 jar）

```
com.itos.coui.search.SearchBarKt
  SearchBar-ImXVKpI(modifier, state: CouiSearchBarState, query: String,
                    onQueryChange: (String)->Unit, onExpandedChange: (Boolean)->Unit,   // 非空！
                    placeholder: String, cancelText: String, clearDescription: String,
                    dark: Boolean, backdrop: CouiBackdrop,                            // 必填（无默认语义见 §3）
                    onSearch: (()->Unit)?, shadowProgress: Float,
                    colors: CouiSearchBarColors, enabled: Boolean, themeTint: Color)

com.itos.coui.search.CouiSearchBarStateKt.rememberCouiSearchBarState(expanded: Boolean)
com.itos.coui.search.CouiSearchBarDefaults.colors(dark: Boolean)   // = onSurface / onSurfaceVariant / theme.container
com.itos.coui.search.CouiSearchBarDefaults.{height=52dp, surfaceHeight=40dp,
                                           horizontalMargin=16dp, shape=CouiCapsuleShape}
com.itos.coui.backdrop.CouiBackdropKt.rememberCouiBackdrop()       // 给 SearchBar 用的采样源
```

`SearchBarKt` / `CouiSearchBarState` 都没有 `@RequiresApi`（`javap -v | grep RequiresApi` = 0），minSdk 31 直接可用，不需要像 `CouiSegmented` 那样加 API 34 守卫。

## 3. 审计文档里有三处按字面写不能成立（已按字节码改正）

审计 §建议 1 给的配方是「`onSearch = {}`、`onExpandedChange = null`（收起态当普通输入框）」+ `rememberCouiSearchBarState(initiallyExpanded = false)`。反编译 `SearchBarKt` 后发现三处对不上，照抄会编译失败或一运行就崩：

1. **`onExpandedChange` 非空**：方法体开头就是 `Intrinsics.checkNotNullParameter(function2, "onExpandedChange")`，Kotlin 侧类型是 `(Boolean) -> Unit`。传 `null` 编译不过；而且收起态根本没有「输入通道」。
2. **`backdrop` 是硬依赖**：不传时它取 `LocalCouiToolbarBackdrop.current ?: LocalCouiBackdrop.current`，两个都为空时直接
   `throw IllegalStateException("搜索需要显式 backdrop 或独立的顶栏作用域")`。本仓没有顶栏作用域（`LocalCouiBackdrop` 只有 `ProvideCouiBackdrop` 会提供，全仓无人调用），所以必须显式传。
3. **状态函数的参数名是 `expanded`，不是 `initiallyExpanded`**，而且语义是「目标值」不是「初始值」：
   `rememberCouiSearchBarState` 内部 `SideEffect { state.updateTarget(expanded) }`，每帧把当前布尔同步进弹簧动画。
   也就是说**展开态由调用方持有**：传 `var expanded by remember { mutableStateOf(false) }`，点收起条时 COUI 回调 `onExpandedChange(true)` 再把它设 true。

由此推出的真实交互模型（也是 ColorOS 搜索条本身的模型）：收起态 = 只读展示（`BasicTextField` 在收起态是 disabled），点一下展开并自动抢焦点弹输入法，右侧滑出「取消」；`onQueryChange` 只在展开态回调（源码里是 `if (enabled && state.expanded) onQueryChange(it)`）。所以「收起态当普通输入框」这件事在 alpha24 的 `SearchBar` 上**做不到**，只能在「换组件」和「保留 M3 文本框」之间选。

## 4. backdrop 选型：给它一张独立的、未挂录制源的 backdrop

主页已经有一张给底栏用的 `couiBackdrop`（`MainScreen.kt:234`），正文 Box 被 `Modifier.couiBackdrop(...)` 包住录制。**不能**把它传给搜索框：`CouiBackdrop.recordAndDraw` 是「先 `layer.record { drawContent() }`、再 `drawLayer`」，而搜索框本身就在这份 `drawContent` 里——采样自己 = 图层自反馈。

`CouiSearchField` 内部 `rememberCouiBackdrop()` 自己建一张、不接任何录制源。`CouiBackdrop.draw()` 在 `coordinates == null || !recorded` 时直接 return，所以：不画玻璃、不崩溃，SearchBar 落到 `colors.fallbackBackground`（= COUI 主题 `container`）的**实心胶囊**，前景 `onSurface`、占位符 `onSurfaceVariant`。与 ColorOS 设置页的搜索条观感一致，也避免为一条列表内控件常驻一张全屏图形层（本仓 `MainScreen.kt:238-241` 的注释就是为此把 `layerBackdrop` 收窄到「悬浮 + 玻璃」才开）。

## 5. 交互语义（相对旧搜索框的变化，需要设备回归时确认）

| 场景 | 旧（M3 填充框） | 新（COUI SearchBar） |
|---|---|---|
| 常驻可见 | 是，一直可编辑 | 是，收起态显示占位符 / 已有词 |
| 开始输入 | 点一下直接打 | 点一下展开（自动弹键盘）+ 右侧出现「取消」 |
| 过滤 | 边打边过滤 `state.query` | 相同（`onQueryChange` → `state.query`，`visibleSongs()` 未改） |
| 清空 | 手动删字 | 展开态「×」→ `onQueryChange("")`；「取消」收起时也清空 |
| 取消/收起 | 无此概念 | 点「取消」收起并清空关键词（ColorOS 语义：退出搜索） |
| 横向缩进 | 左右各 16dp（列表内边距） | 左右各 32dp（列表 16dp + `SearchBar` 自带 `horizontalMargin=16dp`） |

「取消即清空」是有意的：不留一个收起后看不见的过滤条件；列表恢复全量，和底部空状态里的「清除搜索」按钮语义一致。
另外 `query` 仍可能由外部清空（空状态的「清除搜索」、进入云曲库等），此时展开态会同步回空串——`SearchBar` 的 `query` 是受控参数，不会留内部残值。

## 6. 其它引擎不受影响

`CouiSearchField` 第一行判 `LocalSkyUiEngine.current != ThemeEngine.COUI` → 原样调用既有 `kit.TextField(value, onValueChange, label = placeholder, useLabelAsPlaceholder = true)`，参数与被替换的三行完全等价（`I18n.tr` 仍在 kit 内做）。Miuix / Apple / Material 三套引擎的观感零变化。

## 7. 验证（本卡不碰设备）

```bash
flock /tmp/skyfire-gradle.lock -c 'ANDROID_HOME=/home/shorin/tools/android \
  ANDROID_SDK_ROOT=/home/shorin/tools/android ./gradlew :app:compileDebugKotlin'      # BUILD SUCCESSFUL（13s，无新增告警）
flock /tmp/skyfire-gradle.lock -c 'ANDROID_HOME=/home/shorin/tools/android \
  ANDROID_SDK_ROOT=/home/shorin/tools/android ./gradlew :app:assembleDebug :app:testDebugUnitTest'
# BUILD SUCCESSFUL in 13s，43 tasks / 21 executed
```

- 单测：`scripts/count_unit_tests.py app/build/test-results/testDebugUnitTest` → **TOTAL 303，failures=0，errors=0，skipped=0，GREEN**（基线同量，无回归；本卡未新增用例，理由是纯渲染层替换、无可测纯函数）。
- 产物：`app/build/outputs/apk/debug/app-debug.apk`（21,895,958 B，00:36 重新打包）。
- 代码确实进包：`unzip -p app-debug.apk 'classes*.dex' | strings | grep -c CouiSearchField` → **13**。

## 8. 风险与兜底

| 风险 | 说明 / 触发条件 | 兜底 |
|---|---|---|
| 展开/收起在 `LazyColumn` 里的观感 | 搜索框是 `item(key="search")`，会跟列表一起滚走；展开只改自身宽度（弹簧 `widthProgress`），不越出 52dp 高度，**静态判断不会被列表裁剪**；但真机展开动画 + 键盘是否同帧到位没法在 JVM 验 | 若设备上展开闪烁/被裁：把搜索框提到固定页头（与 `TabHeader` 同层），或按审计兜底换 M3 `TextField` + `CouiCapsuleShape` + `CouiTheme` 取色（只需改 `CouiSearchField` 内部 20 行，调用点不动） |
| 32dp 横向缩进偏窄 | 比旧框窄 32dp（COUI 自带外边距），手机 393dp 宽时胶囊约 329dp | 需要贴齐卡片的话在调用点加一个「抵消 16dp」的 layout 修饰符即可，不涉及组件改动 |
| 收起态不可直接输入 | 交互模型差异（见 §5），首次使用可能有人以为点不动 | 点一下即展开 + 自动弹键盘，符合 ColorOS 习惯；若用户反馈强烈，兜底同上（换 M3 胶囊） |
| 玻璃观感没吃到 | 独立未录制 backdrop ⇒ 实心 `container` 胶囊，无模糊 | 若一定要玻璃，需要给搜索框单独一条「只录背景、不录正文」的采样链，成本远高于本卡范围 |
| 焦点/键盘 | 展开由 `LaunchedEffect(expanded, enabled)` 抢焦点；列表滚出组合时 `remember` 复位为收起 → 键盘一并收起（不会出现「键盘开着但没有输入框」） | 预期行为，无需处理 |

## 9. 没做的

- 设备回归（安装 / 展开 / 输入 / 取消 / 转屏 / 深色 + 4 引擎切换）——按任务约定由主会话统一做，避免多 agent 抢 adb。
- A2 云曲库搜索（`CloudScreen.kt:866/1213`）、A3 编辑器文件搜索（`EditorTab.kt:142`）、A4 悬浮面板搜索（`PanelContent.kt:404`）：**未动**。它们复用同一个 `CouiSearchField` 即可接上，但 A4 还涉及 `FLAG_NOT_FOCUSABLE` 窗口切可聚焦，需要单独一张卡。
