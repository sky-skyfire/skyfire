# COUI 免责声明弹窗：实现记录（t_6f2fd0ac）

> 对应审计：`docs/audit/COUI_REMAINING.md` §建议 2 / A5 行（`ui/DisclaimerDialog.kt:67` + `:82`）。
> 本轮只改渲染层，未碰 `MainActivity` 调用时机、`Prefs` 与文案常量；未上设备。

## 1. 改了什么

只动一个文件：`app/src/main/java/com/skyfire/piano/ui/DisclaimerDialog.kt`（+80 / -9）。

| 位置 | 改法 |
|---|---|
| `:60` `DisclaimerDialog()` | 倒计时状态提到入口（COUI / 非 COUI 两条分支共用同一份 `remaining`，逻辑不变） |
| `:70` | `if (LocalSkyUiEngine.current == ThemeEngine.COUI) { CouiDisclaimerDialog(...); return }` |
| `:73-155` | 非 COUI 分支原样保留：裸 `Dialog` + `Card` + `PrimaryPill`，仅把提示语抽成 `DISCLAIMER_HINT` 常量（两分支共用） |
| `:166-207` `CouiDisclaimerDialog()` | 新增：COUI `dialog.Dialog`，`placement = CouiDialogPlacement.Center` |
| `:170-181` | `confirmAction = CouiDialogAction(text = 倒计时文案, onClick = onAccept, enabled = remaining <= 0, style = Primary)` |
| `:177` | `message = DISCLAIMER_HINT`（倒计时说明走 COUI 的 message 槽） |
| `:184-190` | `properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)` |
| `:191-207` | `content`（`ColumnScope`）：六条 `Disclaimer.paragraphs` 用 `CouiText(kind = ItemSummary)`，横向补 `CouiDialogDefaults.contentPadding`（24dp） |

保留项逐条对过：

- **按钮与回调**：只有 `onAccept` 一个出口（现有实现本来就只有「我已阅读并同意」，没有拒绝回调），未新增按钮、未改语义。
- **`Prefs` 已读标记**：仍在 `MainActivity.kt:195-198`（`state.prefs.disclaimerAccepted = true`），本轮未动。
- **文案与首次启动流程**：`Disclaimer.TITLE` / `Disclaimer.paragraphs` / `READ_SECONDS = 5` 全部原样引用；`MainActivity` 的 `if (showDisclaimer)` 时机未动。
- **其他 Dialog**（导入密码 / 图标包删除等）：未触碰。

## 2. 用到的 API 签名（`javap` 核过，jar 同审计附录 A）

```
com.itos.coui.dialog.DialogKt
  Dialog(modifier, onDismissRequest: ()->Unit, confirmAction: CouiDialogAction, dark: Boolean,
         title: String?, message: String?, dismissAction: CouiDialogAction?,
         neutralAction: CouiDialogAction?, placement: CouiDialogPlacement,
         colors: CouiDialogColors, shape: Shape, cornerRadius: Dp,
         material: CouiDialogMaterial?, backdrop: CouiBackdrop?,
         properties: DialogProperties, visible: Boolean?, themeTint: Color,
         content: @Composable ColumnScope.()->Unit)

com.itos.coui.dialog.CouiDialogAction(text, onClick, enabled = true, style = Secondary, colors = null)
com.itos.coui.dialog.CouiDialogPlacement { Bottom, Center }
com.itos.coui.dialog.CouiDialogActionStyle { Secondary, Primary }
com.itos.coui.dialog.CouiDialogDefaults.contentPadding  // 24.dp
```

必需参数只有两个：`onDismissRequest`、`confirmAction`（其余在 `$default` 里都有默认值；`dark` 默认取 `CouiTheme.isDark`，`properties` 默认 `DialogProperties(dismissOnBackPress=true, dismissOnClickOutside=true, usePlatformDefaultWidth=false)`）。

## 3. 三条与审计正文不一致的地方（以字节码为准，已按字节码实现）

审计 §建议 2「风险」写的是「正文在 ColumnScope 里**不自动滚**，`heightIn(max=360).verticalScroll` 要自己保留」。反编译 `DialogKt` 后实际情况相反：

1. **正文已经在滚动容器里**：`message` 与 `content` 都被包进 `Column(Modifier.weight(1f).verticalScroll(rememberScrollState()))`（`Dialog.kt` 反编译 `DialogWithActions` 内）。所以 COUI 分支**故意不套**自己的 `verticalScroll` —— 同轴嵌套滚动会让内层吃掉手势、外层滚不动。`heightIn(max=360)` 也随之去掉，交给 COUI 的 `maxHeight` 收敛。
2. **`content` 槽没有横向内边距**（`message` 有 24dp，`content` 没有），所以正文自己补 `padding(horizontal = CouiDialogDefaults.contentPadding)`，否则条款会贴边。
3. **动作行空列表会崩**（`requireDialogActionRows`: `minRows..4`，且每行非空）。这里 `dismissAction = null`、`confirmAction` 恒定非空 ⇒ 始终 1 行；`enabled = false` 不参与行数过滤，倒计时期间不会崩。

## 4. 构建与测试结果

```bash
flock /tmp/skyfire-gradle.lock -c 'ANDROID_HOME=/home/shorin/tools/android \
  ANDROID_SDK_ROOT=/home/shorin/tools/android \
  ./gradlew :app:assembleDebug :app:testDebugUnitTest'
```

- `:app:compileDebugKotlin` → BUILD SUCCESSFUL（真实执行，非 UP-TO-DATE）
- `:app:assembleDebug :app:testDebugUnitTest` → **BUILD SUCCESSFUL**（`app-debug.apk` 21,895,678 B，mtime 00:30）
- 单测（`scripts/count_unit_tests.py`，XML 计数）：**303 / F0 E0 S0 GREEN**，与本次改动前一致，无回归；全部 `TEST-*.xml` mtime 均为本次运行。
- 未跑 `lintDebug`（本仓 lint 6 个 error 是既有基线，与本次改动无关，任务也未要求）；未 `assembleRelease`。
- 未 `adb install`、未点设备。

包内取证（debug 包不混淆，直接读 dex）：

```
classes11.dex: Lcom/itos/coui/dialog/CouiDialogPlacement;=1  Lcom/itos/coui/dialog/DialogKt;=1  CouiDisclaimerDialog=4
```

改动前 `com/itos/coui/dialog/**` 在全仓零引用，能读到这两个符号即证明本轮代码进了包。

## 5. 风险与待验项

| 级别 | 项 | 说明 / 怎么确认 |
|---|---|---|
| 中 | **只在 COUI 引擎下生效** | 有意为之：Material / Miuix / Apple 三套引擎保持原卡片弹窗（审计的问题描述是「选了 COUI 引擎后不 COUI」，非 COUI 引擎换皮属于另一件事）。想全引擎统一的话，删掉 `:70` 的分支即可，但要先定 Miuix/Material 下的观感。 |
| 低 | 正文文字用 `CouiText(kind = ItemSummary)`（13sp），与旧版 13sp/20sp 略有字距/行高差异 | 需真机截图确认六条条款可读、不被截断 |
| 低 | 弹窗高度与滚动 | 依赖 COUI 的 `maxHeight` + 内部滚动；若真机上按钮被顶出屏幕，说明内容撑破了 weight 列，届时把正文改回 `heightIn(max = 240.dp)` 再交回外层滚动 |
| 低 | 遮罩颜色 | 旧版是自绘 58% 黑底；新版用 `CouiDialogColors.dimAmount`（ColorOS 自己的值），首启观感会与之前不同 |
| 低 | 倒计时每秒重组 | 只更新 `confirmAction` 的文案与 `enabled`，dialog 窗口不重建（`visible = null`，无进出场动画重放） |
| 待验 | 真机首启 | 主会话统一做设备回归：首次安装 → 5 秒倒计时文案逐秒变、按钮置灰 → 结束点一次进主界面；返回键与点外部都不关 |

## 6. 下一步（不在本任务内）

- 设备回归（主会话）：COUI 引擎首启截图 + 深色/浅色各一张。
- 若确认观感 OK，可按同一套路数处理审计 §建议 4（`AppIconScreen.kt:239` 的 M3 `AlertDialog`）与导入密码弹窗 —— 但那两处是「标题 + content + 多按钮」，`dialog.Dialog` 的动作行模型要用 `actionRows` 重载，单独评估。
