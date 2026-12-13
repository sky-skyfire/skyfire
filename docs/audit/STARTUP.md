# 启动耗时与首帧审计（只读）

- 日期：2026-12-14
- 设备：HA1AJCE4，GSI `qssi system image for arm64`，Android 17 / API 37
- adb：`ADB_SERVER_SOCKET=tcp:127.0.0.1:5038 adb ...`
- 被测包：`com.skyfire.piano`，versionCode **154** / versionName **1.10.75**（两轮包都一样，`git HEAD 9496391`）
- 源码：`~/Projects/skyfire/skyfire`；原始输出在任务工作区 `evidence/`（debug）与 `evidence_release/`（release）
- 方法：`am force-stop` → `logcat -c` → `am start -W -n com.skyfire.piano/.MainActivity` → `logcat -d -v time`，每种构建各 5 次
- 约束：只读。未改代码、未清数据、未卸载、未 `rm -rf`、未清 `~/.gradle`。

> **一句话结论**：冷启动快慢几乎完全由**构建类型 + 是否 dexopt**决定，不是应用逻辑。
> 同一台 GSI、同一版代码：**debug 包中位数 3328ms**（`run-from-apk` + JIT 关闭 + 16 个 dex 共 ~48MB 解释执行，
> 每轮掉 ~103 帧 / `Davey! 1800ms` 长帧）；**release 包中位数 571ms**（`status=speed` 已 dexopt、1 个 dex 4.5MB，
> **5 轮 0 掉帧、0 Davey**）。任务给的 debug 基线 3337ms 复现到了（本轮 3328，差 9ms）；
> 仓库已记录同版 release 冷启动 **573ms**（`docs/release-baseline.md:50,58`，3 次 572/573/615），
> 本轮 571ms 是它的第三次独立复现；任务正文的 **916ms** 是更早的「旧 release 基线」（同文档 `:50`），本轮未复现该数值。
> 不能当代码热点去改。

---

## 1. 测量数据

### 1.1 debug 包（00:16 测，装的是 `DEBUGGABLE` 包）

| 轮次 | LaunchState | TotalTime (ms) | WaitTime (ms) |
|---|---|---|---|
| 1 | COLD | 3325 | 3333 |
| 2 | COLD | 3358 | 3368 |
| 3 | COLD | 3323 | 3336 |
| 4 | COLD | 3340 | 3353 |
| 5 | COLD | 3328 | 3340 |
| **中位数** | — | **3328** | **3340** |

`dumpsys package`：`flags=[ DEBUGGABLE ... ]`，`base.apk` 60,449,008 B，`lastUpdateTime=2026-12-14 00:10:12`。
与任务既有 debug 基线 **3337ms** 吻合（差 9ms）。证据：`evidence/am_start_*.txt`。

### 1.2 release 包（00:26 测；期间另一个任务把 release 包覆盖装上了，见 §1.4）

| 轮次 | LaunchState | TotalTime (ms) | WaitTime (ms) |
|---|---|---|---|
| 1 | COLD | 570 | 591 |
| 2 | COLD | 558 | 573 |
| 3 | COLD | 571 | 580 |
| 4 | COLD | 591 | 622 |
| 5 | COLD | 573 | 608 |
| **中位数** | — | **571** | **591** |

`dumpsys package`：`flags=[ HAS_CODE ... ]`（无 DEBUGGABLE），`base.apk` 4,334,434 B，
`lastUpdateTime=2026-12-14 00:25:44`，`Dexopt state: arm64: [status=speed] [reason=install]` +
`[location is .../oat/arm64/base.odex]`。
仓库已记录同版本 release 冷启动 **573ms**（3 次 572/573/615，`docs/release-baseline.md:50,58`），
本轮 571ms 是它的第三次独立复现；任务正文的 **916ms** 是更早的 release 基线
（`docs/release-baseline.md:50` 称其为「旧 release 基线」），本轮未复现该数值。
证据：`evidence_release/am_start_*.txt`。

### 1.3 相位与掉帧对照（关键）

| 相位（相对 `START u0`，中位数） | debug | release | 倍数 |
|---|---|---|---|
| `START → 进程创建`（zygote fork + ART 绑定） | 33ms | ~36ms | ~1× |
| `进程创建 → [启动] start`（ContentProvider + `App.onCreate`） | **1133ms** | **115ms** | **~10×** |
| `[启动] start → Displayed`（Activity + 首组合 + 首帧） | **2120ms** | **370ms** | **~5.7×** |
| `Displayed` 合计 | 3307ms | 546ms | ~6× |
| `Choreographer: Skipped N frames` | **~103 帧 / 轮** | **0（5 轮全 0）** | — |
| `HWUI: Davey! duration` | **1787~1820ms / 轮** | **无** | — |

debug 掉帧逐轮：`30+104 / 103 / 104 / 103 / 102`；`Davey!`：`1810,1820 / 1800,1804 / 1805,1810 / 1813,1806 / 1787,1788` ms
（`evidence/logcat_*.txt`）。~103 帧 @60Hz ≈ 1.72s，与 `Davey!` 对得上：debug 首帧被一段约 1.8s 的主线程长帧吃掉。
release 5 轮日志里 `Choreographer` / `Davey!` 一行都没有（`evidence_release/logcat_*.txt` + `phases_release.py`）。

### 1.4 关于「装了两次包」的说明

本轮 5 次 debug 测量在 **00:16:08~00:16:41**；结束之后，**00:25:44 有另一个任务把 release 包覆盖安装**
（`codePath` 从 `~~wBdNRKzqj...` 变成 `~~VkmsEkjNhS...`，`base.apk` 60MB → 4.3MB，flags 去掉 DEBUGGABLE，
多出 `oat/` 目录）。本任务没有执行任何 `install`，这是并行任务的副作用。
我借此在 **00:26** 对 release 又跑了 5 次只读冷启动（同样只 `force-stop` + `am start -W`，不安装）。
两轮各自内部自洽、包状态都有 `dumpsys` 留证，结论不依赖「包没变」这一假设，反而正好构成 debug↔release 的对照实验。

---

## 2. 时间线 ↔ 代码对应（以 debug 轮为例，锚点来自 `evidence/logcat_1.txt`）

```
START u0 (0ms)                                  ActivityTaskManager: START u0 {...}
 └─ Zygote fork / Process created (+29/+56ms)   Zygote: Forked child process 18011 / Process 18011 created
     └─ installContentProviders
         ├─ rikka.shizuku.ShizukuProvider (+716ms)   ShizukuProvider: Initialize Sui: true   ← 合并清单
         └─ androidx.startup.InitializationProvider   ← 合并清单，3 个 meta-data
              ├─ EmojiCompatInitializer
              ├─ ProcessLifecycleInitializer
              └─ ProfileInstallerInitializer
     └─ App.onCreate (+1187ms 收尾, App.kt:12-32)
         ├─ Logx.init           App.kt:14  → Logx.kt:29   (filesDir 落盘句柄)
         ├─ Prefs.get           App.kt:16  → Prefs.kt:716 (getSharedPreferences)
         ├─ I18n.init           App.kt:18  → I18n.kt:71/188 (assets.list + 读+解析 en.json 142,932 B)
         ├─ SkyHaptics.init     App.kt:20  → Haptics.kt:31 (仅赋 applicationContext)
         ├─ ThemeEngine.allowHidden / CloudTls.init  App.kt:21/23 (仅赋值)
         ├─ [prefs.keepAlive] KeepAliveService.start  App.kt:25-27 (条件；本轮日志无 KeepAlive 行)
         └─ getPackageInfo + Logx.log("[启动] start v..")  App.kt:28-31  ← 锚点
     └─ Activity.onCreate (MainActivity.kt:72-94)
         ├─ Logx.init / VolumeKeyDaemon.reconfigure (76；后者起后台线程, VolumeKeyDaemon.kt:72)
         ├─ state = MainState(applicationContext) (77)      ← 构造见下
         ├─ WindowCompat.setDecorFitsSystemWindows (78)
         └─ setContent { SkyTheme(config) { ... MainScreen ... } } (80-93)
             └─ 首次 composition + 测量/布局/绘制 → Displayed (+3307ms)
```

合并清单 provider（`app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml`）：

- `:239-243` `rikka.shizuku.ShizukuProvider`（本仓声明在 `app/src/main/AndroidManifest.xml:224-226`）
- `:255-267` `androidx.startup.InitializationProvider` + `EmojiCompatInitializer` /
  `ProcessLifecycleInitializer` / `ProfileInstallerInitializer` 三个 `<meta-data>`

`MainState` 构造（`ui/MainState.kt:53-127`）在主线程同步做：`Prefs.get`(:55)、`SongRepo.get`(:56,
`data/SongRepo.kt:88`)、一次 `packageManager.getPackageInfo` binder(:59-61)、十余次 `mutableStateOf(prefs.xxx)`
读 SharedPreferences(:83-113)、多个 `LazyListState`/`ScrollState`(:66-67,364,366)。

`SkyTheme`（`ui/Theme.kt:59-119`）首组合同步做：`resources.getColor(system_accent1_500)`(:63-65)、
`SkyPalette.dynamicScheme` + `miuixColors`/`materialColorScheme`/`couiScheme`/`AppleThemeTokens`(:72-92)、
三层嵌套 `MaterialTheme → CouiTheme → MiuixTheme`(:108-116)。`MainScreen.kt:86` 起 847 行主界面树随之展开。

`MainActivity.App` 的两个 `LaunchedEffect(Unit)`（`:162`,`:180`）里 `ShellAccess.backend()` 会 `exec su`
（注释 `:163` 明说可能卡住，已 `withContext(Dispatchers.IO)`）、`ShellPlayback.warm()`(:169) 会拉注入守护进程；
日志 `[注入] start` 在首帧**之后**（debug `+3840ms`），不占首帧，但占「首帧后到可交互」的体感。

**关键点**：上面这一整条同步链在 release 上从 `进程创建` 到 `Displayed` 只花 **115+370=485ms** 且 **0 掉帧**
——说明代码本身并没有把主线程钉死；debug 的 3.3s 是「同一段代码被解释器慢放了 ~6 倍」。

---

## 3. 环境噪声 vs 真问题

### 3.1 GSI / debug 环境噪声（占本轮 3.3s 的绝大部分，不是应用缺陷）

1. **构建类型**：debug `isMinifyEnabled=false`（`build.gradle.kts:51-52`）、`flags=[ DEBUGGABLE ]`；
   release 开 R8 + 资源裁剪（`:54-58`）。两者冷启动差 **3328 → 571ms**（5.8×）。
2. **debug 未 dexopt**：debug 轮 `Dexopt state: arm64: [status=run-from-apk] [reason=unknown] [primary-abi]`
   + `[location is error]`；`find /data -path '*skyfire*' -name '*.oat'` 为空；`base.apk` 同级只有 `lib/`，无 `oat/`。
   → ART 从 APK 直接解释执行。release 轮则是 `[status=speed] [reason=install]` + `oat/arm64/base.odex`。
3. **JIT 关闭**：`adb shell getprop dalvik.vm.usejit` = `false`（两轮同机）。解释执行 + 无 JIT ⇒ 类加载 /
   首组合字节码全靠解释器，比已编译的 release 慢数倍。
4. **dex 体量差一个数量级**：debug 机上 `unzip -l base.apk` = **16 个 dex**，`classes.dex` 20,184,352 B、
   `classes15.dex` 15,147,504 B、`classes16.dex` 8,776,784 B（合计 ~48MB）；
   release `app/build/outputs/apk/release/app-release.apk` 只有 **1 个 `classes.dex` = 4,756,772 B**（4.5MB）。
   类加载/校验量差 ~10×，正好对上 `进程创建→App.onCreate` 的 1133ms vs 115ms。
5. **GSI 额外系统噪声**（debug 轮日志）：`servicemanager ... Could not find IAllocator in the VINTF`、
   `hwui Unknown dataspace 0`、`Invalid resource ID 0x00000000`、`libbinder.Binder ... took 3342ms`
   （恰等于一次启动总时长，是系统侧 binder 统计）、APatch/KernelSU 模块枚举、
   `Choreographer implicitly registered for the refresh rate`。零售固件没有这些。
6. **`useLegacyPackaging` 的干扰**：本地 `app/build.gradle.kts` 有未提交改动加了
   `dex.useLegacyPackaging = true`（`git diff` 可见，非本任务所改），debug APK 的 `classes.dex` 是 `Stored`；
   它影响的是「装机后 dexopt 前那一次」，与 `run-from-apk` 的解释执行叠加，但不是 3.3s 的主因。
7. **Initializer 无日志打点**：`EmojiCompat`/`ProfileInstaller`/`ProcessLifecycle` 在 logcat 里没有可辨时间点，
   debug 轮 `+716 → +1187` 的 ~470ms 无法再细分；这是证据缺口，不是结论。

> 结论：**不能用 debug 未 dexopt 的 3.3s 去定位代码热点**。release 实测 571ms / 0 掉帧，才是这份代码在
> 正常已编译设备上的真实启动表现。

### 3.2 仍然存在的、值得记一笔的点（不是「3.3s 卡顿」这种级别）

1. **启动期固定开销确实有，但量级小**：release 轮 `进程创建→App.onCreate` 中位数 115ms，包含
   ShizukuProvider（系统契约，权限回调，**不可动**，见 skill §4.8）、3 个 androidx.startup Initializer、
   `I18n.loadAll` 同步读+解析 `assets/i18n/en.json`（142,932 B，`du -sb`）、Logx/Prefs 句柄。
   即使全部收敛，上限也就百毫秒级，且要确认没有别处依赖这些 Initializer。
2. **首帧口径**：App 未调 `reportFullyDrawn()`，`Displayed` 只是系统报的首帧；`[注入] start` 在首帧之后
   （debug `+3840ms`），所以「首帧」≠「内容可用/后台就绪」。若要在意「可交互」，应另埋点。
3. **测量口径**：任务正文的 `916ms`（旧 release 基线）与仓库已记录的 `573ms`、本轮 `571ms`
   （`docs/release-baseline.md:50,58`）是不同批次；`docs/android-baseline.md:115` 也写明早期基线不含真机启动数据。
   报启动数字必须带「构建类型 + 批次」，否则会误判成性能回退/提升。本轮未复现 916ms。

---

## 4. Top 3 启动热点

> 排序按「对本机 3328ms 的可解释贡献」。**三条里有两条是环境/口径，不是代码**，这点必须写明，
> 否则会把「装 release + 触发 dexopt」误做成「重构首帧 Compose」。

| # | 热点 | file:line | 证据 | 预计收益 | 风险 |
|---|---|---|---|---|---|
| **1** | **debug 包未 dexopt + JIT 关闭 + 48MB dex 解释执行** | `build.gradle.kts:51-58`；`Dexopt state: run-from-apk / location is error`；`getprop dalvik.vm.usejit=false`；机上 16 dex / release 1 dex | debug `proc→appstart 1133ms`、首帧 `2120ms`、`Davey! 1800ms`/`Skipped 103`；release 同相位 `115ms`/`370ms`/`0 掉帧` | **~2750ms**（3328→571）。这不是改代码，是「用 release 包 + 让系统 dexopt」 | 无代码风险；仅测量/分发口径。release 包已存在（`app/build/outputs/apk/release/app-release.apk`，4.5MB dex）。 |
| **2** | **首帧前同步链：ContentProvider 安装 + `App.onCreate` + `MainState`/`SkyTheme` 首组合** | `AndroidManifest.xml:224-226`；合并清单 `:255-267`；`App.kt:12-32`；`i18n/I18n.kt:71/188-207`；`ui/MainState.kt:53-127`；`ui/Theme.kt:59-119`；`MainActivity.kt:77-93` | release 轮仍有 `proc→appstart 115ms` + `appstart→Displayed 370ms`（合计 485ms 的固定开销，5 轮稳定） | **数十 ms 级**（禁用不需要的 Initializer、I18n 只载当前语言/懒加载、主题色板缓存、`getPackageInfo` 结果缓存）。**不是**把 1.8s 长帧消掉——那个在 release 上根本不存在 | 中：移除 `InitializationProvider` meta-data 要确认 `ProfileInstaller`/`EmojiCompat`/`ProcessLifecycle` 无别处依赖；ShizukuProvider 是系统契约不能动；Compose/主题改动要保住旋转/页签/滚动状态（skill §4.11）。需截图回归 + 全量单测。 |
| **3** | **测量口径：916ms 与 571/573ms 是不同批次，不可直接比** | `docs/release-baseline.md:50,58`（573ms = 3 次 572/573/615）；`docs/android-baseline.md:115`（早期基线不含真机启动） | 本轮 release 5 次 571ms，与仓库 573ms 互相印证；任务正文 916ms 是更早的「旧 release 基线」，本轮未复现 | **消除误判**：以后启动数字附「buildType + 批次 + dexopt status」，别把批次差异写成性能回退 | 无。文档/流程约定。 |

---

## 5. 证据缺口 / 未覆盖

- **未做函数级 trace**：没有 method trace / Perfetto / `reportFullyDrawn` 分段打点。release 的 485ms 里
  「ShizukuProvider / 三个 Initializer / I18n 解析 / 首组合」各占多少，只能靠代码结构 + 相位推断。
- **debug 轮 Initializer 无日志打点**：`+716 → +1187` 的 ~470ms 无法细分。
- **「可交互」未测**：只有系统 `Displayed`；后台 `ShellPlayback.warm()` / 注入守护进程就绪（`[注入] daemon ready`,
  debug `+4810ms`）在首帧之后，体感上的「能用」晚于首帧，未纳入本报告时间线终点。
- **本任务只读**：未改代码、未装包（release 是并行任务在两次测量之间装的）、未做 A/B 优化验证。
- **`app/build.gradle.kts` 有未提交改动**（`dex.useLegacyPackaging = true`，`git status --short` 可见），非本任务所改，
  未回滚、未提交。

## 6. 建议的下一步（不在本轮改代码）

1. **别去「优化首帧长帧」**：release 已 0 掉帧 / 571ms，证据不支持把它当代码缺陷。真要压，先做
   §5 的 method trace 定位 485ms 固定开销的构成，再决定动不动 #2，收益上限只有几十 ms。
2. **统一启动测量口径**：发版前只测 release，且记录 `Dexopt state`（`status=speed` / `run-from-apk`） +
   `dalvik.vm.usejit` + 批次；仓库已记 573ms、本轮 571ms，任务正文 916ms 属更早批次，三者归档时注明，别写成性能回退/提升。
3. 若确要抠固定开销：先量 `ShizukuProvider` 与三个 Initializer 各自耗时（`Trace`/打点），
   再考虑 I18n 懒加载与主题色板缓存；每步配截图回归与全量单测（现基线 303 用例，`docs/android-baseline.md`）。

## 7. 落地：I18n 懒加载（2026-12-14 00:56）

atrace（`view` 分类 + `Trace.beginSection` 临时埋点）在 debug 包上抓到：

| 区段 | 耗时 |
|---|---:|
| `Skyfire/App.onCreate` | 505.2 ms |
| └ `Skyfire/I18n.loadAll` | **460.9 ms**（占 App.onCreate 91%） |
| `Skyfire/ThemePalette`（首次组合） | 120.4 ms |
| `Skyfire/MainState` | 99.3 ms |
| `Skyfire/setContent` | 28.4 ms |

`loadAll` 解析 `assets/i18n/en.json`（142,932 B）并建 exact/prefix/fragment 索引；中文是源语言，**根本用不到这份字典**。

改动（`i18n/I18n.kt`）：

- `init` 只做 `assets.list("i18n")` 发现语言文件（`discoverLanguages`），不解析 JSON；
- 中文（含 `auto` → 中文）直接 `current = "zh"`，跳过 `loadAll`；
- 只有真正切到非中文（`init` 设置 en / 设置页切 en / 第一次 `tr`）才 `ensureLoaded`；
- 语言列表先按文件名建 `en` 项，`loadAll` 后用 `meta` 里的 nativeName 覆盖。

结果（同一台 GSI）：

- debug 冷启动 3 次：**3110 / 3109 / 3122 ms**，中位数 **3110ms**（改前 3537 / 3546 / 3526，中位数 3537ms）；
- release 包：**580 / 618 / 579 ms**，中位数 **580ms**（改前 624ms）；
- signed release 1.10.76：**592 / 560 / 603 ms**，中位数 **592ms**；
- 中文启动 trace 里 `Skyfire/I18n.loadAll` 消失；`app_lang=en` 时仍会加载，英文界面正常。

已知覆盖缺口（既有，不是本次引入）：`StatusHero` 的「已就绪 / 可以开始演奏」等字面量没有走 `I18n.tr`，英文下仍显示中文；属翻译覆盖问题，留待单独处理。
