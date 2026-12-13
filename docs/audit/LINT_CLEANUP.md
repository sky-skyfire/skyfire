# Lint warning 清理

> 时间：2026-12-14 00:19（CST）
> 起始代码：`9496391 feat(ui): add aggressive COUI mode (opt-in)`
> 终点代码：`b4214d9 refactor(lint): 数值 Compose 状态改用 mutableInt/Long/FloatStateOf`
> 分支：`wt/lint-warnings`

## 结论

| 指标 | before | after | 变化 |
|---|---|---|---|
| **errors** | 0 | 0 | 0 |
| warnings | 143 | 133 | **−10** |
| hints | 18 | 8 | **−10** |
| 合计 issues | 161 | 141 | **−20** |

按 issue id：

| issue id | before | after | 修掉 |
|---|---|---|---|
| `UseKtx` | 97 | 90 | **7** |
| `AutoboxingStateCreation`（Hint） | 18 | 8 | **10** |
| `ObsoleteSdkInt` | 4 | 1 | **3** |
| 其余 15 类 | — | — | 0（按任务约束不动，见下） |

改动范围：16 个文件、+34 / −32 行，全部在 `app/src/main/java/com/skyfire/piano`；
未动 `app/build.gradle.kts`、`proguard-rules.pro`、依赖版本。

## 三个 commit（每类一个）

| commit | 内容 | 条数 |
|---|---|---|
| `c2ae4c6` | 移除 minSdk 31 下恒真的 `SDK_INT` 分支（`ObsoleteSdkInt`） | 3 |
| `3bd6231` | `Uri.parse(String)` → `String.toUri()`（`UseKtx`） | 7 |
| `b4214d9` | 数值 Compose 状态改用 `mutableInt/Long/FloatStateOf`（`AutoboxingStateCreation`） | 10 |

### 1. ObsoleteSdkInt × 3（`c2ae4c6`）

`minSdk = 31`，`SDK_INT >= 31` / `>= P(28)` 恒真，恒假分支是死代码。

| 文件:行 | 改法 |
|---|---|
| `ui/kit/Haptics.kt:38` | 只保留 `VIBRATOR_MANAGER_SERVICE` + `VibratorManager.defaultVibrator`；删掉 `SDK_INT >= 31` 判断与 `VIBRATOR_SERVICE` 兼容分支；删掉因此不再使用的 `android.os.Build` 导入 |
| `data/PluginVault.kt:150` | `if (strongBox && SDK_INT >= P)` → `if (strongBox)`；删掉不再使用的 `android.os.Build` 导入 |
| `data/SongRepo.kt:705` | `appVersion()`：三元判断改为直接 `info.longVersionCode` |

### 2. UseKtx — `String.toUri` × 7（`3bd6231`）

`androidx.core.net.toUri()` 的实现就是 `Uri.parse(this)`，逐字节等价；`core-ktx 1.19.1` 已是直接依赖。

| 文件:行 | 用途 |
|---|---|
| `MainActivity.kt:695` | 悬浮窗权限 `package:` URI |
| `MainActivity.kt:712` | 全文件访问权限 `package:` URI |
| `ui/AppIconShortcut.kt:130` | ColorOS 快捷方式权限查询 URI |
| `ui/Backdrop.kt:93` | 自定义背景图 URI |
| `service/KeepAliveService.kt:128` | 忽略电池优化授权 URI |
| `ui/components/Stickers.kt:108` | 贴纸图 URI |
| `ui/ToolsScreen.kt:131` | 自定义输出目录树 URI |

`MainActivity` / `KeepAliveService` / `Stickers` 里 `android.net.Uri` 导入随之不再使用，一并删除；
`AppIconShortcut`（`Uri.fromParts`）、`Backdrop`（`uri: Uri` 形参）、`ToolsScreen`（多处 `Uri` 类型）保留。

### 3. AutoboxingStateCreation × 10（`b4214d9`）

数值 `mutableStateOf` 会装箱；`MutableIntState` / `MutableLongState` / `MutableFloatState`
都是 `MutableState<T>` 的子接口，`by` 委托与重组语义不变。

| 文件:行 | 状态 |
|---|---|
| `core/ScanProgress.kt:25,29` | `done`、`total` → `mutableIntStateOf` |
| `editor/ui/EditorState.kt:24,30` | `tool`、`position` → `mutableIntStateOf` |
| `ui/CloudScreen.kt:723` | `searchPage` → `mutableIntStateOf` |
| `ui/PlayerScreen.kt:216` | `posMs` → `mutableIntStateOf` |
| `service/OverlayService.kt:125` | `panelLevel` → `mutableIntStateOf` |
| `ui/MoreScreens.kt:122` | `tick` → `mutableIntStateOf` |
| `ui/ScorePreviewScreen.kt:159` | `posMs` → `mutableLongStateOf` |
| `ui/ScorePreviewScreen.kt:280` | `headerCollapse` → `mutableFloatStateOf` |

`ScorePreviewScreen` 里 `headerCollapse` 换类型后，`TabHeader(collapse: State<Float>)` 调用点无需改动
（`MutableFloatState : State<Float>`）。

## 验证

每条改动后都跑 `:app:assembleDebug :app:testDebugUnitTest`（`flock /tmp/skyfire-gradle.lock` 串行）：

| commit | assembleDebug | 单测（XML 统计） |
|---|---|---|
| `c2ae4c6` | BUILD SUCCESSFUL | tests=303 / failures=0 / errors=0（53 个 suite，结果 mtime 为当轮） |
| `3bd6231` | BUILD SUCCESSFUL | tests=303 / failures=0 / errors=0 |
| `b4214d9` | BUILD SUCCESSFUL | tests=303 / failures=0 / errors=0 |

最终 `lintDebug`（`lintAnalyzeDebug` 真跑，非缓存，耗时 1m28s）：**0 errors**，141 issues。

```bash
export ANDROID_HOME=/home/shorin/tools/android
flock /tmp/skyfire-gradle.lock -c \
  'ANDROID_HOME=/home/shorin/tools/android ANDROID_SDK_ROOT=/home/shorin/tools/android ./gradlew :app:lintDebug' 
# → BUILD SUCCESSFUL；app/build/reports/lint-results-debug.{txt,xml,html,sarif}
```

计数口径：解析 `lint-results-debug.xml` 的 `<issue>` 节点，按 `id` + `severity` 聚合
（`severity="Error"` 计数为 0）。

## 按约束未修的 warning（共 141 条剩余）

| issue id | 条数 | 不修原因 |
|---|---|---|
| `UseKtx`（`SharedPreferences.edit`） | 89 | 全在 `data/Prefs.kt`，89 处机械改写超出「≤20 条」范围；留待单独一批 |
| `UseKtx`（`Bitmap.scale`） | 1 | `data/AppIconPacks.kt`，需确认 `core-ktx` 版本与缩放语义，未在本批范围 |
| `StaticFieldLeak` | 10 | 需改架构（单例持 Context 的生命周期），非低风险 |
| `AutoboxingStateCreation` | 8 | `ui/MainState.kt` ×7、`editor/ui/EditorScreen.kt` ×1，本批已到 20 条上限 |
| `ModifierParameter` | 7 | 要调整 4 套 UI 引擎公共组件的参数顺序（AGENTS.md 禁止改公共 API） |
| `FrequentlyChangingValue` | 4 | Compose 语义判定，任务明确排除 |
| `NewerVersionAvailable` / `AndroidGradlePluginVersion` | 5 | 版本升级，任务明确排除 |
| `UnusedResources` | 4 | 可能被反射/动态引用，任务明确排除 |
| `UnsafeDynamicallyLoadedCode` | 3 | 改 `load` 语义（native 加载路径），非行为等价 |
| `ConfigurationScreenWidthHeight` | 2 | 改会改变弹窗尺寸计算，行为不等价 |
| `ObsoleteSdkInt`（`mipmap-anydpi-v26`） | 1 | 资源目录合并，改 res 结构超出代码清理范围 |
| `DefaultLocale` / `GetInstance`(AES-ECB) / `CustomX509TrustManager` / `DiscouragedPrivateApi` / `SdCardPath` / `BatteryLife` / `RedundantLabel` | 7 | 涉及数字格式、加密模式、TLS、反射私有 API、存储路径与清单策略，均需单独评估 |

## 备注

- `ui/MoreScreens.kt` 有一处**既有**重复导入（`import com.skyfire.piano.ui.components.TabHeader`），
  HEAD 就存在、编译不受影响；不属本任务范围，未改动。
- 本机未连真机，本报告只有构建 / 单测 / lint 结果，没有真机走查结论。
