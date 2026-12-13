# COUI 引擎单选：实现记录

> 任务：t_5f4da24c（P1，代码）。依据 `docs/audit/COUI_REMAINING.md` 的 A9 行与 §建议 3。
> 本轮只改外观页引擎单选，未上设备（构建 + JVM 单测验证），无 `adb install`。

## 1. 改动

只动一个文件：`app/src/main/java/com/skyfire/piano/ui/AppearanceScreen.kt`

| 位置 | 改法 |
|---|---|
| `:76-78`（import 块） | 新增 `com.itos.coui.radiobutton.CouiRadioButtonDefaults`、`com.itos.coui.radiobutton.RadioButton as CouiRadioButton`、`com.itos.coui.theme.CouiTheme` |
| `:827-829` | `ThemeEngineRow` 顶部读 `val coui = LocalSkyUiEngine.current == ThemeEngine.COUI`、`couiAccent = CouiTheme.colorScheme.accent`、`couiDark = CouiTheme.isDark` |
| `:838-855` | 原来手画的 20dp 圆环（`Box.size(20.dp).clip(CircleShape).border(6.dp / 1.5.dp)`）拆成两支：COUI 引擎走 `CouiRadioButton`，其它引擎原样保留旧 Box |

改后 COUI 分支：

```kotlin
CouiRadioButton(
    modifier = Modifier.size(22.dp),
    selected = selected,
    enabled = true,
    colors = CouiRadioButtonDefaults.colors(couiAccent, couiDark),
)
```

保持不变的部分（逐条对照任务范围）：

- 4 个引擎行（MIUIX / MATERIAL / COUI / APPLE）的调用点与选中判定：`state.themeEngine == engine.id`，一行未动（`:155-215`）。
- 点击回调与写盘：整行仍是 `Modifier.tapHaptic { onClick() }`，回调里照旧 `state.themeEngine = id; prefs.themeEngine = id`。
- 标题 / 图标 / 右侧三颗引擎配色预览点（`colors.primary / secondaryContainer / tertiaryContainer`，10dp）原样保留——那是配色预览，属内容，按报告 §建议 3 不换组件。
- 非 COUI 引擎：`else` 分支是原来那段代码的原样拷贝，Miuix / Material / Apple 观感零变化。

## 2. API 签名（javap 实测，非记忆）

jar：`~/.gradle/caches/9.6.0/transforms/07656e99d0476164c704898a9d497b09/transformed/coui-0.0.1-alpha24-api.jar`
（runtime 版：`.../0a1d102abbbb26191904d24153caa367/transformed/coui-0.0.1-alpha24-runtime.jar`）

```text
$ javap -classpath coui-0.0.1-alpha24-api.jar com.itos.coui.radiobutton.RadioButtonKt
public static final void RadioButton(androidx.compose.ui.Modifier, boolean, boolean,
  com.itos.coui.radiobutton.CouiRadioButtonColors, androidx.compose.runtime.Composer, int, int);
# LVT 参数名：0 modifier  1 selected  2 enabled  3 colors

$ javap -classpath coui-0.0.1-alpha24-api.jar com.itos.coui.radiobutton.CouiRadioButtonDefaults
public final com.itos.coui.radiobutton.CouiRadioButtonColors colors-DxMtmZc(long, boolean);
# 1 selected (J = Color)  2 dark

$ javap -classpath coui-0.0.1-alpha24-api.jar com.itos.coui.theme.CouiColorScheme
# 有 getAccent-0d7_KjU() / getOnAccent / getCard / getContainer / getControlAccent …
```

补充两条本轮新增的、报告里没写的事实：

- `CouiRadioButtonDefaults.colors()` 内部**就是从这一个强调色派生整套 7 个角色**（selected / unselected / disabledSelected / disabledUnselected / center / disabledCenter / animatedCenter），所以只传一个 accent 是正确的用法，不需要自己算颜色。
- `RadioButton` **自身不接 `onClick`，也不带 `clickable` / `toggleable` / `selectable` / `focusable` 修饰符**（`javap -c` 在 `RadioButtonKt` 里对这五个符号零命中，只有 `SizeKt.size` + `drawBehind` + `Animatable`）。所以：
  - 点整行仍然由外层 `tapHaptic` 处理，行为与改前一致，无需传回调；
  - 但**它也不提供 `Role.RadioButton` 无障碍语义**——和改前的手画圆环一样，TalkBack 读到的是外层 clickable 的普通按钮语义。这是「没有回归」，但不是「顺手变好」（见 §4）。
- 组件内部自己会套 `Modifier.size(24.dp)`；我在外面传 `22.dp` 覆盖它（`size` 链里最外层先约束），既贴近原来 20dp 圆环的占位、又比默认 24dp 少 2dp 的行高变化。

## 3. 验证结果（本机，无设备）

```
$ flock /tmp/skyfire-gradle.lock -c 'ANDROID_HOME=/home/shorin/tools/android \
    ANDROID_SDK_ROOT=/home/shorin/tools/android ./gradlew :app:assembleDebug :app:testDebugUnitTest'
BUILD SUCCESSFUL in 24s
```

- **单测**：`scripts/count_unit_tests.py app/build/test-results/testDebugUnitTest` → `TOTAL 303 failures=0 errors=0 skipped=0 GREEN`（52 个测试类，全绿）。
- **lint**（额外跑一遍，确认没引入新告警）：`:app:lintDebug` `BUILD SUCCESSFUL`，报告 `lint-results-debug.xml` 仍是 **133 Warning + 8 Hint、0 error**，与上一轮 lint 清理任务的基线（133/8）完全一致。
- **产物**：`app/build/outputs/apk/debug/app-debug.apk`（21,893,366 B，debug 不裁剪，勿与 release 6.81 MB 比较）。
- **编译产物回读**（证明新调用真的编进去了，不是缓存命中）：

```text
$ javap -p -c app/build/tmp/kotlin-classes/debug/com/skyfire/piano/ui/AppearanceScreenKt.class
  getstatic  Field com/itos/coui/radiobutton/CouiRadioButtonDefaults.INSTANCE
  invokevirtual Method com/itos/coui/radiobutton/CouiRadioButtonDefaults."colors-DxMtmZc":(JZ)L…CouiRadioButtonColors;
  invokestatic Method com/itos/coui/radiobutton/RadioButtonKt.RadioButton:(Landroidx/compose/ui/Modifier;ZZL…CouiRadioButtonColors;…)V
```

## 4. 风险与未验证项

风险等级：**低**（单项视觉替换，不改数据流、不碰 prefs 口径）。

1. **未上真机**（任务要求不碰设备）。以下只能由主会话的设备回归确认：
   - COUI 引擎下四行单选呈 ColorOS 圆环样式，选中/未选中/按压缩放都正常；
   - 点「Miuix / Apple / Material」后树切到别家主题，COUI 单选消失属预期；切回 COUI 应恢复（`LocalSkyUiEngine` 驱动，无残留状态）；
   - 行高变化：圆环 20dp → 22dp，行内 `vertical = 14.dp` 不变，单行理论 +2dp；若视觉上四行显得偏松，改 `size(20.dp)` 即可（组件内部 24dp 会被外层约束到 20）。
2. **`CouiTheme.isDark` 被无条件读取**（不在 `if (coui)` 里读），这是有意的：避免条件式 composable 调用，且 `CouiTheme` 在 `Theme.kt:111` 无论哪个引擎都提供，读取安全。代价是非 COUI 引擎也参与一次 Compose 快照读取，可以忽略。
3. **无障碍语义没有提升**：COUI `RadioButton` 不带 `Role.RadioButton`。若要做成真正的单选组（TalkBack 播报「已选中/未选中」），需要把整行换成 `Modifier.selectable(selected, role = Role.RadioButton, interactionSource, indication)`，那会改动点击路径与 Miuix 的 ripple 样式，属另一个任务，本轮按「只换渲染层」的约束没做。
4. **`CouiRadioButtonDefaults.colors()` 第一个参数在 LVT 里叫 `selected` 但类型是 `Color`**（报告 §6 第 5 条已提示）。本轮用**位置参数** `colors(couiAccent, couiDark)` 传，规避命名歧义；编译通过即证明重载解析正确。
5. 无 `RequiresApi` 约束：`javap`/报告均确认 `RadioButtonKt` 里 0 处 `@RequiresApi`，minSdk 31 可用。
