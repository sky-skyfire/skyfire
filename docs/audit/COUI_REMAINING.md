# COUI 剩余自定义组件审计

> 范围：`app/src/main/java/com/skyfire/piano/ui/**` 与 `editor/ui/**`，只回答一件事——**选了 COUI 引擎之后，还有哪些界面不是 COUI 画法**，以及 COUI-Kit 里有没有对应的东西。
> 方法：读源码 + 直接对 `coui-0.0.1-alpha24-api.jar` 做 `jar tf` / `javap`。下文所有 COUI 组件名、参数名都来自字节码（`javap -v` 的 `LocalVariableTable`），不是按习惯猜的；原始输出见附录 A。
> 约束：本轮只读，未改 `app/src/main`，未上设备。

Jar 位置（本机）：

```
~/.gradle/caches/9.6.0/transforms/07656e99d0476164c704898a9d497b09/transformed/coui-0.0.1-alpha24-api.jar
```

---

## 0. 结论先行

- **有 COUI 对应物的大件已经全部接上了**：卡片、分组、设置行、分隔线、开关、滑杆、分段选择、锚点菜单、底栏、云曲库分类 chip。所以「COUI 引擎只有颜色是 COUI」这个说法已经不成立了。
- **还剩下的自定义 UI 只有三类**，性质完全不同，不能一起处理：
  1. **该换、现在没换**（有 COUI 组件，调用点还没接）：搜索框、首次启动免责声明、导入密码弹窗、图标包删除确认、贴纸弹窗、外观页引擎单选。
  2. **COUI-Kit 确实没有，只能自绘**：通用按钮、线性进度条、徽章/标签、空状态、色板网格与取色器。
  3. **内容画布**（谱面预览、五线谱、图标绘制、贴纸、悬浮球）：不是 UI chrome，**不应该替换**。
- 一句话优先级：**搜索框 → 免责声明弹窗 → 外观页引擎单选**。三项都不改数据流，只换渲染层。

数字口径：`ui/` + `editor/` 下 58 个 `.kt`，其中 13 个出现 COUI 符号（9 个真正在选 COUI 组件、`AppearanceScreen.kt` 只比较引擎 id、另外 3 个是主题色板），其余 45 个文件完全不提 COUI —— 它们靠 `ui/kit` 与 `ui/components` 透传，所以拿到的是 COUI 画法，只是**取色**还走 `MiuixTheme.colorScheme`。

---

## 1. COUI-Kit 里到底有什么

`jar tf` + 逐个 `javap` 得到的**完整公开组件清单**（`com.itos.coui.*` 下所有 `*Kt` 里的 `public static final void`）：

| 包 | 公开 composable | 本仓是否用了 |
|---|---|---|
| `layout` | `Group` / `Item` / `Divider` / `Footer` / `Scaffold` | ✅ `CouiKit.kt:125`（Item）、`Common.kt:221`（Divider） |
| `text` | `Text`（9 种 `CouiTextKind`：ItemTitle / ItemSummary / ItemValue / TopBar / HomeTitle / GroupTitle / GroupFooter / SheetTitle / Search） | ✅ 多处 |
| `theme` | `CouiTheme` / `CouiContent`（`CouiText` / `CouiIcon`） | ✅ `Theme.kt:111` |
| `sheet` | `BottomSheet` / `CouiSheetSurface` / `SheetToolbar` | ✅ `SkyComponents.kt:651` |
| `menu` | `Menu`（`CouiMenuPopup`）/ `CouiMenuItem` / 锚点 / 子菜单 | ✅ `CouiKit.kt:240` |
| `segmentbutton` | `SegmentedControl`（`@RequiresApi(34)`） | ✅ `CouiKit.kt:267` |
| `navigation` | `NavigationBar`（`@RequiresApi(34)`） | ✅ `MainScreen.kt:355` |
| `chip` | `ChipTab` / `ChipTabRow` | ✅ `CloudScreen.kt:1542` |
| `switch` / `slider` | `Switch` / `Slider` | ✅ `SkyComponents.kt:280` / `:342` |
| `effect` | `couiButtonFeedback` / `couiNavigationFeedback` / `couiFabFeedback` / `couiToolbarFeedback` / `couiSwitchFeedback` | ⚠️ 只用了 button（`CouiKit.kt:186`） |
| `dialog` | `Dialog` / `InputDialog` / `SingleChoiceDialog` / `LoadingDialog` / `CouiDialogWindow` / `DialogButton` | ❌ **没用** |
| `search` | `SearchBar` + `rememberCouiSearchBarState` | ❌ **没用** |
| `radiobutton` | `RadioButton` | ❌ **没用**（外观页手画） |
| `checkbox` | `Checkbox` | ❌（本仓没有勾选场景） |
| `topappbar` | `TopAppBar` / `LargeTopAppBar` / `CollapsingTopAppBar` / `TopAppBarSearch` / `TopAppBarSearchPair` / `TopAppBarButton(Group)` / `TopAppBarSurface` | ❌ | 
| `picker` | `WheelPicker` / `CalendarPicker` | ❌（没有滚轮/日历场景） |
| `progressbar` | `ConicGlowProgressBar`（**只有环形**） | ❌ |
| `floatingactionbutton` / `floatingtoolbar` | `Fab` / `ToolbarSurface` / `ToolbarButton` / `ToolbarLayout` | ❌ |
| `messageinput` | `MessageInputBar` | ❌（聊天型输入，不适用） |

### 明确「COUI-Kit 没有」的东西

对标本仓所有自绘 chrome 后，逐条核实过，以下**在 alpha24 里找不到对应公开组件**：

| 缺的东西 | 证据 | 本仓受影响处 |
|---|---|---|
| 通用 `Button` | 只有 `DialogButton` / `TopAppBarButton` / `Fab` / `ToolbarButton` / `ChipTabButton`，没有可传容器色的通用按钮 | `PrimaryPill` / `GhostPill` |
| 线性进度条 | `progressbar` 包只有 `ConicGlowProgressBar`（环形）+ `CouiConicProgressDefaults` | `ScanBlock`、`ImportScreen` |
| 普通单行文本框 | 只有 `SearchBar`（搜索形态）、`InputDialog`（弹窗形态）、`MessageInputBar`（聊天形态） | 28 处 `kit.TextField` |
| 徽章 / 标签 / 状态 pill | `chip` 包只有可点击的 tab 形态，没有只读标签 | `StatusPill` |
| 空状态块 | `layout` 只有 `Group` / `Item` / `Divider` / `Footer` | `EmptyBlock` |
| 色板网格 / 取色器 | 无 | `AppearanceScreen` 的主题色区 |
| 通用 `TabRow`（非 chip、非底栏） | 只有 `ChipTabRow` 与 `NavigationBar` | 预览页模式 chip |

---

## 2. 接线现状（谁已经吃了 COUI）

| 文件 | 接了什么 |
|---|---|
| `ui/kit/CouiKit.kt` | COUI 组件的唯一入口：`CouiCard` / `CouiSectionTitle` / `CouiRow` / `CouiPopupRow` / `CouiSegmented` / `CouiNavigationBar` |
| `ui/kit/SkyComponents.kt` | `Text` / `Card` / `Switch` / `Slider` / `Scaffold` / `HorizontalDivider` / `WindowDialog` 的 COUI 分支；**`TextField` 的 COUI 分支是 M3 TextField（:457-493）** |
| `ui/components/Common.kt` | `GroupCard`(:137) / `SectionHeader`(:171) / `DividerLine`(:220) / `SettingRow`(:257) / `StatusPill`(:420) / `PrimaryPill`(:475) / `GhostPill`(:545) / `SegmentedRow`(:620) / `EmptyBlock`(:704) / `ScanBlock`(:775) |
| `ui/components/OptionPreference.kt` | `:85` → `CouiPopupRow` |
| `ui/MainScreen.kt` | `:354` `CouiNavigationBar`、`:653` `SongRowCoui` |
| `ui/CloudScreen.kt` | `:1440` + `CouiCloudTabs` / `:1542` `ChipTab` |
| `ui/components/StatusHero.kt` / `TabHeader.kt` | 只在**激进模式**（`LocalCouiAggressive`）下走 COUI，见 §3 B6 |
| `ui/ProbeScreen.kt` | 只借 `CouiShape` + `CouiTheme` 配色，不换组件 |

> 结论：**普通 COUI 模式下，状态卡和页标题仍是 Miuix 画法**（`StatusHero.kt:142-144` 的 `when(engine)` 没有 COUI 分支，只有激进模式在 `:98` 提前返回）。这是 `COUI_AGGRESSIVE.md` 已经记录过的有意设计，本审计不重复讨论。

---

## 3. 剩余自定义组件全表

编号规则：**A** = 有 COUI 对应物、值得换；**B** = 只换渲染层/只能部分换；**C** = COUI-Kit 没有，保留自绘；**D** = 内容画布，不该换。

| 组件 | 当前实现 | COUI 对应 | 能否替换 | 工作量 | 风险 |
|---|---|---|---|---|---|
| **A1** 主页搜索框 | `ui/MainScreen.kt:578` → kit `TextField` → COUI 分支 = M3 `TextField`（`ui/kit/SkyComponents.kt:457-493`） | `search.SearchBar` | ✅ 能 | M | 中（SearchBar 自带展开/取消动画，放进 LazyColumn item 要固定在收起态） |
| **A2** 云曲库搜索 ×2 | `ui/CloudScreen.kt:866`、`:1213`（同一个 kit `TextField`） | `search.SearchBar` | ✅ 能 | S | 低 |
| **A3** 编辑器文件搜索 | `ui/EditorTab.kt:142` | `search.SearchBar` | ✅ 能 | S | 低 |
| **A4** 悬浮面板搜索 | `ui/overlay/PanelContent.kt:404` `SearchRow`（内部仍是 kit `TextField`） | `search.SearchBar` | ✅ 能 | M | 中（面板窗口 `FLAG_NOT_FOCUSABLE`，输入框要先切可聚焦；SearchBar 自带焦点管理，需实测 IME） |
| **A5** 首次启动免责声明 | `ui/DisclaimerDialog.kt:67` 裸 `androidx.compose.ui.window.Dialog` + `Card`（`:82`）；配色只分 Material / Miuix（`:46-57`） | `dialog.Dialog`（`CouiDialogPlacement.Center`） | ✅ 能 | S | 低 |
| **A6** 导入密码弹窗 | `ui/ImportScreen.kt:338-377`：外壳已是 `WindowDialog`→`CouiSheet`，但输入是 M3 `TextField`（`kit.TextField`） | `dialog.InputDialog` | ✅ 能 | S | 低-中（InputDialog 吃 `TextFieldValue`，要改状态类型） |
| **A7** 删除图标包确认 | `ui/AppIconScreen.kt:239` M3 `AlertDialog` | `dialog.Dialog` + `CouiDialogAction` | ✅ 能 | S | 低 |
| **A8** 贴纸编辑弹窗 | `ui/components/Stickers.kt:169` 裸 `Dialog` | `dialog.Dialog` / `sheet.BottomSheet` | ✅ 能 | S | 低 |
| **A9** 引擎单选（外观页） | `ui/AppearanceScreen.kt:820` `ThemeEngineRow`，`:829-838` 手画 20dp 圆环（`border(6.dp / 1.5.dp)`） | `radiobutton.RadioButton` | ✅ 能 | S | 低 |
| **A10** 调色板风格 chip | `ui/AppearanceScreen.kt:959` `PaletteStyleChips`（FlowRow + 自绘圆角底） | `chip.ChipTab` / `ChipTabRow` | ⚠️ 部分 | M | 中（FlowRow 多行 ↔ ChipTabRow 单行横滚，形状要改） |
| **A11** 预览模式 / 角色 chip | `ui/ScorePreviewScreen.kt:520` `ModeChip`、`:539` `RoleChip` | `chip.ChipTab` / `ChipTabRow` | ⚠️ 部分 | M | 中（同上；且 `RoleChip` 带色点，属内容语义） |
| **A12** 面板过滤 chip | `ui/overlay/PanelContent.kt:501` `FilterChip` | `chip.ChipTab` | ⚠️ 部分 | M | 中（面板宽 ~180dp，横滚要验） |
| **B1** 主/次按钮 | `ui/components/Common.kt:475`（COUI 分支用 M3 `Button`）、`:545`（`FilledTonalButton`） | **无通用 Button**；可加 `effect.couiButtonFeedback` 补手感 | ⚠️ 只能补手感 | S | 低 |
| **B2** 扫描进度块 | `ui/components/Common.kt:775-808`；**`:790` 在 COUI 分支里调的是 Miuix `LinearProgressIndicator`** | **无线性进度**（只有 `ConicGlowProgressBar`） | ❌ 不换组件 | — | 低（建议至少改成 CouiTheme 取色） |
| **B3** 导入进度条 | `ui/ImportScreen.kt:107-123` 手画 `Box` + `clip(RoundedCornerShape(3.dp))` | 同上 | ❌ | — | — |
| **B4** 状态 pill | `ui/components/Common.kt:419-464`（COUI 分支 `:420` 自绘圆角底） | 无 badge/tag | ❌ | — | — |
| **B5** 空状态块 | `ui/components/Common.kt:697-753`（COUI 分支 `:704` = `CouiCard` + Column） | 无空状态组件 | ❌ | — | — |
| **B6** 页标题折叠 | `ui/components/TabHeader.kt`（自写 `rememberCollapse`；COUI 只在 `:55` 激进模式生效，`:122` `CouiTabHeader`） | `topappbar.CollapsingTopAppBar` | ⚠️ 能但会改交互 | L | 高（滚动收放要与 LazyListState 重接，激进模式现在是「固定高度」） |
| **B7** 底栏 | `ui/BottomBar.kt:124` `SkyBottomBar`（自绘玻璃/悬浮两种） | `navigation.NavigationBar` —— `ui/MainScreen.kt:354` 已在 API34+ 主路径用了它 | ✅ 主路径已覆盖 | — | 仅 API<34 或 `CouiFloatingRenderer` 创建失败时回退自绘 |
| **C1** 主题色色板网格 | `ui/AppearanceScreen.kt:866` `ColorSwatchGrid`、`:932` `SwatchCell` | 无 | ❌ | — | — |
| **C2** 自定义 HSV 取色 | `ui/AppearanceScreen.kt:992` `CustomColorDialog`（**外壳已是 kit `WindowDialog` → CouiSheet**，只有内部滑杆/色块自绘） | 无取色器 | ❌ | — | — |
| **C3** 图标包网格 | `ui/AppIconScreen.kt`（弹窗之外的部分） | 无 | ❌ | — | — |
| **D1** 光阵键位预览 | `ui/ScorePreviewScreen.kt:571` `KeyGridPreviewCanvas`，`Canvas` 在 `:590` | 内容画布 | 🚫 不换 | — | — |
| **D2** 落谱画布 | `ui/ScorePreviewScreen.kt:767` `ScorePreviewCanvas`，`Canvas` 在 `:789` | 内容画布 | 🚫 不换 | — | — |
| **D3** 五线谱 / 简谱 | `ui/NotationScore.kt:213`（帧）、`:290`（编号行 Canvas）、`:349`（lanes）、`:471`（大谱表 Canvas） | 内容画布 | 🚫 不换 | — | — |
| **D4** 图标绘制 | `ui/Glyphs.kt`（14 处 `Canvas` / `draw*`） | 内容 | 🚫 不换 | — | — |
| **D5** 状态卡同心圆 | `ui/components/StatusHero.kt:693-704`（`StatusHeroMiuix` 内 `drawCircle` ×4） | 激进 COUI 已用 `StatusHeroCoui`（`:155`）绕过 | 🚫 不换（已有 COUI 替代路径） | — | — |
| **D6** 贴纸层 | `ui/components/Stickers.kt:134` `StickerLayer` | 用户内容 | 🚫 不换 | — | — |
| **D7** 悬浮球 / 标定层 | `ui/overlay/BubbleContent.kt`、`CalibrationContent.kt`、`BoxCalibrationContent.kt` | 自身视觉（叠在别人 App 上） | 🚫 不换 | — | — |
| **D8** 背景 / 玻璃 / 边缘淡出 | `ui/Backdrop.kt`、`ui/liquid/Lens.kt`、`ui/liquid/Vibrancy.kt`、`ui/components/EdgeFade.kt` | 装饰效果 | 🚫 不换 | — | — |

---

## 4. 三个最值得替换的项

排序依据：**视觉可见度 × 出现频率 × 改动面**。三项都不动数据流，只换渲染层，且都只碰一个文件（A1 碰两个）。

### 建议 1：主页搜索框 → `SearchBar`（P0）

**为什么它排第一**：主页的四个视觉元素里，状态卡（激进模式下是 `CouiCard`）、列表行（`SongRowCoui`）、底栏（`CouiNavigationBar`）都已经 COUI，**只剩搜索框还是 Material 填充式输入框**——18dp 圆角 + `surfaceVariant` 底 + 无描边（`SkyComponents.kt:483-491`），在 COUI 页面里一眼就能认出来。

- 位置：`ui/kit/SkyComponents.kt:457-493`（COUI 分支），首个调用点 `ui/MainScreen.kt:578`
- 现状：`androidx.compose.material3.TextField(shape = RoundedCornerShape(18.dp), focusedContainerColor = surfaceVariant, …)`，注释里写着「COUI 没有独立文本框」——这句话对**通用文本框**成立，对**搜索场景**不成立。

**COUI 证据**（`javap` 签名 + `LocalVariableTable` 参数名）：

```
com.itos.coui.search.SearchBarKt
  SearchBar(modifier, state: CouiSearchBarState, query: String, onQueryChange: (String)->Unit,
            onExpandedChange: ((Boolean)->Unit)?, placeholder: String, cancelText: String,
            clearDescription: String, dark: Boolean, backdrop: CouiBackdrop?,
            onSearch: (() -> Unit)?, shadowProgress: Float, colors: CouiSearchBarColors,
            enabled: Boolean, themeTint: Color)

com.itos.coui.search.CouiSearchBarStateKt.rememberCouiSearchBarState(initiallyExpanded: Boolean)
com.itos.coui.search.CouiSearchBarDefaults.colors(dark: Boolean)
com.itos.coui.search.CouiSearchBarDefaults.getShape()  // -> com.itos.coui.shape.CouiCapsuleShape
```

`RequiresApi` 检查：`SearchBarKt` 里**没有** `@RequiresApi` 注解（同一批里 `NavigationBarKt` 有 4 处 `value=34`、`SegmentedControlKt` 有 3 处），所以 minSdk 31 可用，不需要像 `CouiSegmented` 那样加 `Build.VERSION.SDK_INT >= 34`。

**改法**：

1. 在 `CouiKit.kt` 加 `CouiSearchField(query, onQueryChange, placeholder, modifier)`，内部 `state = rememberCouiSearchBarState(false)`、`dark = CouiTheme.isDark`、`colors = CouiSearchBarDefaults.colors(dark)`、`onSearch = {}`、`onExpandedChange = null`（收起态当普通输入框用）。
2. `SkyComponents.kt` 的 `TextField` COUI 分支改成：搜索语义的调用点显式走新组件，其余（密钥、口令、方案名）保留 M3 `TextField` —— **不要**把 28 处 `TextField` 一次性换掉，那 23 处是表单输入，不是搜索。
3. 先只改 `ui/MainScreen.kt:578` 一处，跑通再看 A2/A3。

**验收**：主页截图里搜索框应为 COUI 胶囊形（`CouiCapsuleShape`），输入「晴天」后列表按 `state.query` 过滤（沿用现有逻辑，无需改 `MainState`）。

**风险**：中。`SearchBar` 是「顶部可展开 + 取消按钮」的交互模型，`onExpandedChange` / `cancelText` 都在暗示这一点。塞进 `LazyColumn` 的 `item(key="search")` 后它会跟着列表滚走，展开动画也可能被列表裁剪。**兜底方案**：若收起态表现不稳，把搜索挪成固定页头（和 `TabHeader` 同一层），或者退回 M3 但改成 COUI 胶囊形状 + `CouiTheme` 取色（成本更低、收益减半）。

---

### 建议 2：首次启动免责声明 → `CouiDialog`（P1）

**为什么**：这是**每个新用户看到的第一屏**，而它现在完全不走 COUI —— `ui/DisclaimerDialog.kt:67` 直接用平台 `Dialog`，颜色只分 Material / Miuix 两支（`:46-57`），COUI 引擎下拿到的是 Miuix 的 `surface`。`COUI_AGGRESSIVE.md:57` 也把它记为「还没接 COUI Dialog」。

- 位置：`ui/DisclaimerDialog.kt:67`（Dialog）、`:82`（`Card`）、`:121`（`PrimaryPill` 倒计时按钮）
- 现状：全屏黑底 58% + 居中卡片，倒计时结束前按钮 disabled；`dismissOnBackPress = false`、`dismissOnClickOutside = false`。

**COUI 证据**：

```
com.itos.coui.dialog.DialogKt
  Dialog(modifier, onDismissRequest: ()->Unit, confirmAction: CouiDialogAction, dark: Boolean,
         title: String?, message: String?, dismissAction: CouiDialogAction?, neutralAction: CouiDialogAction?,
         placement: CouiDialogPlacement, colors: CouiDialogColors, shape: Shape, cornerRadius: Float,
         material: CouiDialogMaterial, backdrop: CouiBackdrop?, properties: DialogProperties,
         visible: Boolean?, themeTint: Color,
         content: @Composable ColumnScope.()->Unit)

com.itos.coui.dialog.CouiDialogAction(text: String, onClick: (()->Unit)?, enabled: Boolean,
                                      style: CouiDialogActionStyle, colors: CouiDialogActionColors)
com.itos.coui.dialog.CouiDialogPlacement { Bottom, Center }
com.itos.coui.dialog.CouiDialogDefaults.colors(dark) / .material(dark) / .primaryActionColors(color)
```

三个关键契合点：

1. `CouiDialogAction` **自带 `enabled` 字段** —— 倒计时逻辑（`remaining <= 0`）可以原样搬进动作，不用再在 content 里塞一个 disabled 的按钮。
2. `Dialog` 有 `properties: DialogProperties` 参数 —— `dismissOnBackPress = false` / `dismissOnClickOutside = false` 能继续传。
3. `placement = CouiDialogPlacement.Center` 就是这个页面的形态（同包只有 `Bottom` / `Center` 两个值）。

**改法**：只动 `DisclaimerDialog.kt`。标题走 `title`，`Disclaimer.paragraphs` 进 `content`（`ColumnScope`），`confirmAction = CouiDialogAction(if (remaining > 0) "请阅读完（${remaining}s）" else "我已阅读并同意", onAccept, enabled = remaining <= 0)`，`dismissAction = null`（不给关闭口）。

**验收**：首启截图 = COUI 居中圆角弹窗；倒计时中动作置灰、秒数每秒变；倒计时结束后点一次进主界面。返回键与点外部都不关（`properties` 生效）。

**风险**：低。唯一要注意的是 `Dialog` 的正文在 `ColumnScope` 里**不自动滚**（现在的 `heightIn(max = 360.dp).verticalScroll(...)` 要自己保留），否则长条款会把按钮撑出屏幕。

---

### 建议 3：外观页引擎单选 → `CouiRadioButton`（P1）

**为什么**：`ui/AppearanceScreen.kt:820` 的 `ThemeEngineRow` 是**手画的单选圆环**——`Box(20dp).border(if (selected) 6.dp else 1.5.dp, …)`（`:829-838`）。这是「用 COUI 的页面在挑引擎」，画法却是自己拿 `border` 拼的，和 ColorOS 原生单选视觉对不上。

- 位置：`ui/AppearanceScreen.kt:820`（`ThemeEngineRow`），`:175-182`（COUI 那一栏的调用点）
- 现状：20dp 圆环 + 尾随三颗 10dp 色点（`colors.primary/secondaryContainer/tertiaryContainer`，`:849-858`）

**COUI 证据**：

```
com.itos.coui.radiobutton.RadioButtonKt
  RadioButton(modifier, selected: Boolean, enabled: Boolean, colors: CouiRadioButtonColors)

com.itos.coui.radiobutton.CouiRadioButtonDefaults
  colors(selected: Color, dark: Boolean)   // LVT 名字就是 selected，首个参数是 Color（选中态色）
```

`RequiresApi`：`RadioButtonKt` 里 0 处 → minSdk 31 可用。

**改法**：把 `:829-838` 那段 `Box(...).border(...)` 换成

```kotlin
RadioButton(
    modifier = Modifier.size(22.dp),
    selected = selected,
    enabled = true,
    colors = CouiRadioButtonDefaults.colors(CouiTheme.colorScheme.accent, CouiTheme.isDark),
)
```

整行仍用现有 `Row` + `tapHaptic`（点整行切换），右侧三颗色点保留——**那是引擎配色预览，属内容，不该换成 COUI 组件**。

**验收**：外观 → 界面引擎，四行单选在 COUI 引擎下呈 ColorOS 单选样式；点一行切换立即生效（现有 `onClick` 逻辑不动）。

**风险**：低。注意这个页面本身在切换引擎：点「Apple」后整棵树切到 Apple 主题，COUI 单选消失是预期的；再切回来应恢复。

---

### 建议 4（备选，工作量同为 S）：`AppIconScreen` 的 M3 `AlertDialog`

`ui/AppIconScreen.kt:239` 是**全仓唯一一个 `androidx.compose.material3.AlertDialog`**（`grep` 只有这一处）。它在 COUI 引擎下会渲染成 Material 默认弹窗皮，与本页的 COUI 卡片直接相邻。换成 `dialog.Dialog` + 两个 `CouiDialogAction`（confirm / dismiss）即可，与建议 2 复用同一套包装。

---

## 5. 内容画布：明确不替换

这些是「用户在看的东西」，不是界面的皮。换掉它们等于改产品：

| 画布 | 位置 | 为什么不能换 |
|---|---|---|
| 光阵键位预览 | `ui/ScorePreviewScreen.kt:571/590` | 按真实键位排 rows × cols，绘制音符下落，需要逐帧同步播放进度 |
| 落谱画布 | `ui/ScorePreviewScreen.kt:767/789` | 同上，纵向滚动 + 命中热区 |
| 五线谱 / 简谱 | `ui/NotationScore.kt:213/290/349/471` | 谱面排版是自家格式（拍号、连音、休止符），任何通用组件都表达不了 |
| 图标绘制 | `ui/Glyphs.kt` | 手写 `ImageVector` 路径，目的是省掉 `materialIconsExtended`（见技能 § 体积规则） |
| 状态卡同心圆 | `ui/components/StatusHero.kt:693-704` | 已经由激进 COUI 的 `StatusHeroCoui`（`:155`）替代，非 COUI 引擎才画 |
| 贴纸层 | `ui/components/Stickers.kt:134` | 用户自己贴的图，位置/缩放/旋转由用户决定 |
| 悬浮球 / 标定层 | `ui/overlay/*` | 叠在别人的 App 上，尺寸与命中区必须自己算 |
| 背景 / 玻璃 / 边缘淡出 | `ui/Backdrop.kt`、`ui/liquid/*`、`components/EdgeFade.kt` | 装饰效果，COUI-Kit 里只有 `CouiBackdrop`（采样源），没有这些渲染 |

---

## 6. 未验证 / 待确认

如实列出本轮拿不到结论的点，避免下游把它当成「已验证」：

1. **没有任何替换被实机验证**。本轮是只读审计，没改 `app/src/main`、没装机、没截图。§4 的验收标准是给实现轮的，不是已完成项。
2. **`SearchBar` 在 `LazyColumn` item 里的行为未验证**：滚动、焦点保持、展开动画被列表裁剪这三件事只能上真机看。`MainScreen.kt` 的搜索项在列表第 3 个 item（`head` / `status` / `search`），滚动后会离开视口——这可能本身就是产品问题，需要产品决定「搜索是否固定页头」。
3. **`InputDialog` 的 `TextFieldValue` 版本**需要把 `ImportScreen` 里的 `var pwd by mutableStateOf("")`（`ui/ImportScreen.kt:337`）改成 `TextFieldValue`，会牵动 `state.submitImportPassword(p)` 那一行；未验证是否值得（也可以继续用 `CouiSheet` + 普通输入框）。
4. **`Dialog` 的 `dark` / `colors` / `material` 三个参数没有默认值的证据不足**：`javap` 看不到 `$default`（`@Composable` 的默认参数由 Compose 插件在调用点展开，本来就不会生成 `$default`），实现时按 `CouiKit.kt` 的既有写法显式传 `dark = CouiTheme.isDark` 最稳。
5. **`CouiRadioButtonDefaults.colors` 第一个参数在 LVT 里叫 `selected`**（类型是 `Color`，mangled 说明是 value class）。名字看着像布尔，实际传颜色；实现时用命名参数容易写错，建议位置参数或先写一个小样编译验证。
6. **未评估视觉回归**：`AppearanceScreen` 与 `DisclaimerDialog` 都已有 Material / Miuix / Apple 三支分支，接 COUI 时要保证另外三支一行不动（都是 `if (engine == …)` 早返回，天然隔离）。

---

## 附录 A：`javap` 原始输出（关键片段）

```text
$ javap -classpath coui-0.0.1-alpha24-api.jar com.itos.coui.search.SearchBarKt
public static final void SearchBar-ImXVKpI(androidx.compose.ui.Modifier,
  com.itos.coui.search.CouiSearchBarState, java.lang.String,
  kotlin.jvm.functions.Function1<? super java.lang.String, kotlin.Unit>,
  kotlin.jvm.functions.Function1<? super java.lang.Boolean, kotlin.Unit>,
  java.lang.String, java.lang.String, java.lang.String, boolean,
  com.itos.coui.backdrop.CouiBackdrop, kotlin.jvm.functions.Function0<kotlin.Unit>,
  float, com.itos.coui.search.CouiSearchBarColors, boolean, long,
  androidx.compose.runtime.Composer, int, int, int);

# LocalVariableTable 参数名：
# 0 modifier  1 state  2 query  3 onQueryChange  4 onExpandedChange  5 placeholder
# 6 cancelText  7 clearDescription  8 dark  9 backdrop  10 onSearch  11 shadowProgress
# 12 colors  13 enabled  14 themeTint
```

```text
$ javap -classpath coui-0.0.1-alpha24-api.jar com.itos.coui.dialog.DialogKt
public static final void Dialog-7epz5fE(androidx.compose.ui.Modifier,
  kotlin.jvm.functions.Function0<kotlin.Unit>, com.itos.coui.dialog.CouiDialogAction,
  boolean, java.lang.String, java.lang.String, com.itos.coui.dialog.CouiDialogAction,
  com.itos.coui.dialog.CouiDialogAction, com.itos.coui.dialog.CouiDialogPlacement,
  com.itos.coui.dialog.CouiDialogColors, androidx.compose.ui.graphics.Shape, float,
  com.itos.coui.dialog.CouiDialogMaterial, com.itos.coui.backdrop.CouiBackdrop,
  androidx.compose.ui.window.DialogProperties, java.lang.Boolean, long,
  kotlin.jvm.functions.Function3<? super androidx.compose.foundation.layout.ColumnScope, …,
  kotlin.Unit>, androidx.compose.runtime.Composer, int, int, int);

# LocalVariableTable 参数名：
# 0 modifier  1 onDismissRequest  2 confirmAction  3 dark  4 title  5 message
# 6 dismissAction  7 neutralAction  8 placement  9 colors  10 shape  11 cornerRadius
```

```text
$ javap -classpath coui-0.0.1-alpha24-api.jar com.itos.coui.dialog.CouiDialogAction
public com.itos.coui.dialog.CouiDialogAction(java.lang.String,
  kotlin.jvm.functions.Function0<kotlin.Unit>, boolean,
  com.itos.coui.dialog.CouiDialogActionStyle,
  com.itos.coui.dialog.CouiDialogActionColors);

# LocalVariableTable 参数名：1 text  2 onClick  3 enabled  4 style  5 colors
# 同时存在 (…, int, DefaultConstructorMarker) 重载 ⇒ 后几个参数有默认值
```

```text
$ javap -classpath coui-0.0.1-alpha24-api.jar com.itos.coui.radiobutton.RadioButtonKt
public static final void RadioButton(androidx.compose.ui.Modifier, boolean, boolean,
  com.itos.coui.radiobutton.CouiRadioButtonColors, androidx.compose.runtime.Composer, int, int);

# LocalVariableTable 参数名：1 selected  2 enabled  3 colors

$ javap -classpath coui-0.0.1-alpha24-api.jar com.itos.coui.radiobutton.CouiRadioButtonDefaults
public final com.itos.coui.radiobutton.CouiRadioButtonColors colors-DxMtmZc(long, boolean);
# LocalVariableTable 参数名：1 selected (J = Color)  2 dark
```

```text
# minSdk 约束核查（grep RequiresApi 计数）
search.SearchBarKt              : 0
dialog.DialogKt                 : 0
dialog.InputDialogKt            : 0
radiobutton.RadioButtonKt       : 0
navigation.NavigationBarKt      : 4   (value=34)
segmentbutton.SegmentedControlKt: 3   (value=34)

# app/build.gradle.kts: minSdk = 31
```

```text
# COUI-Kit 没有的东西（jar 里搜不到任何匹配）
$ jar tf coui-…-api.jar | grep -iE 'button' | grep -v '\$'
com/itos/coui/dialog/CouiDialogButtonKt.class
com/itos/coui/floatingactionbutton/FabKt.class
com/itos/coui/floatingtoolbar/FloatingToolbarActionsKt.class
com/itos/coui/topappbar/TopAppBarButtonKt.class
com/itos/coui/topappbar/TopAppBarButtonGroupKt.class
com/itos/coui/chip/ChipTabKt.class          # ChipTabButton
# → 没有通用 Button，也没有 LinearProgressIndicator / Badge / EmptyState
```
