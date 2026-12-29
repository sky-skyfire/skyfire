# AGENTS.md — 萤火琴匣 / Skyfire

## 项目

- Kotlin 2.4.20 + Jetpack Compose，Gradle 多模块：`:app`（Android）+ `:core` / `:cloud-engine`（纯 JVM，保留原包名）+
  `:ui-kit`（Android library：`ui/kit`、`ui/theme`、`ui/liquid`、`i18n`）+ `includeBuild` 的 `sky-sheet-kit-kotlin`。
  `compileSdk 37` / `minSdk 31` / `targetSdk 37`，JDK 21。
- applicationId：`com.skyfire.piano`；应用名：萤火琴匣。
- 4 套 UI 引擎：COUI / Miuix / Apple / Material。主题入口 `ui/theme/Theme.kt`（在 `:ui-kit`），公共组件在 `ui/kit/` 与 `ui/kit/SkyComponents.kt`。
- 页面取色统一 `ui.theme.SkyColors.current`，不要直接 import `top.yukonga.miuix.kmp.theme.MiuixTheme`（`ArchitectureTest` 会拦）；
  miuix 的 NavDisplay/blur 等引擎专属 API 仍可在 `MainScreen`/`BottomBar` 直接使用。
- 分层方向：`root → ui* → service* → data → platform → core`；`core` 不得 import Android/Compose，
  `service` 不得 import ui。改层间依赖后跑 `ArchitectureTest`。`platform/` 是 App 内的 Android 胶水层
  （Logx、A11y、ScanProgress、TapSink、OverlayPanel 门面、AppLaunch 等）。
- release 已启用 R8 + `shrinkResources`；assets 里 15 个 PCM 采样约 1.79MB，`app/build.gradle.kts` 有注释说明不要加 `noCompress("wav")`。不要重复建议“开启 R8”。

## 构建与测试（本机）

```bash
git submodule update --init --recursive   # libs/sky-sheet-kit-kotlin：乐谱核心格式转换独立仓库
export ANDROID_HOME=/home/shorin/tools/android
export ANDROID_SDK_ROOT=$ANDROID_HOME

./gradlew :core:build :cloud-engine:build   # 纯 JVM 模块
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:testDebugUnitTest --tests "*ArchitectureTest"   # 层间依赖约束
./gradlew :app:lintDebug
./gradlew :app:assembleRelease     # 只有 android-qa 跑
```

- 公开镜像：以私有主干为唯一真源，`python3 tools/sync_public.py --check` 看漂移，
  `python3 tools/sync_public.py --apply --commit` 同步到 `../skyfire`（排除内部 docs/plugins）；
  不要在公开仓单独改功能再往回合。

- 乐谱核心格式转换（`com.skysheet`）已剥离到独立仓库 `sky-skyfire/sky-sheet-kit-kotlin`，
  通过 Git 子模块 `libs/sky-sheet-kit-kotlin` + Gradle composite build 引用；
  不要再把 `com/skysheet` 源码拷回 `app/src/main/java`。

- SDK：`/home/shorin/tools/android`（platforms android-37.1 / build-tools 37.0.0）。
- 修改 `app/src/main/jni/` 后，先设置 `ANDROID_NDK_HOME`，再运行 `bash tools/build_native.sh` 重编 `libskykbd.so`。
- 构建缓存：本机 Gradle cache 已有依赖；不要清理 `~/.gradle`。

## 设备

- 目标机：荣耀 BVL-AN16；serial 以 `adb devices` 为准。
- 安装：`adb install -r app/build/outputs/apk/debug/app-debug.apk`
- 启动：`adb shell am start -W -n com.skyfire.piano/.MainActivity`
- 没有连接设备时，不要声称“真机验证通过”，只能报告构建/lint/单测结果。

## UI 规则（美化任务）

- 必须复用现有设计 token、`ui/kit` 组件和 4 套引擎的主题色；不要硬编码颜色绕过主题。
- 不要为单一屏幕新增 UI/动画依赖；不要改 4 套引擎的公共 API。
- 一次只改一个屏幕或一组组件；改动前先读 `ui/Theme.kt`、`ui/ThemePalette.kt`、`ui/kit/`。
- 保留现有信息架构、入口和功能；不删除、不隐藏用户可见功能。
- 有设备时保留 before/after 截图；无设备时输出可复现的 Compose 变更说明。
- 优先做“高影响、低风险”的 polish：层级、间距、圆角、分隔线、空状态、按压反馈、过渡动画。

## 依赖规则（升级任务）

- 一次只升一组；每组一个 commit；升完跑 `assembleDebug` + `testDebugUnitTest` + `lintDebug`。
- 本任务的稳定目标：`androidx.lifecycle:*` 2.11.1、`androidx.core:core-ktx` 1.19.1、`org.jetbrains.compose.material3:material3-android` 1.13.0、`commons-compress` 1.28.0。
- 不要在本任务动 AGP 9.5.1、Gradle 9.6、Kotlin 2.4.20；Kotlin 2.5.0 只放单独实验分支。
- 不要升 Miuix 到 0.9.5-rc、COUI alpha，除非任务明确要求。
- 记录 before/after 版本、构建结果和失败回滚点。

## 模型路由（按倍率）

- **WorkBuddy Self 只跑低倍率**：`hy4std` x0.29、`fast-model` x0.15、`deepseek-v4.1-flash` x0.11、`balanced-model` x0.50。
- **倍率 ≥0.69 的模型不要走 WorkBuddy**：`deep-model` x1.0、`kimi-k3.1-pro` x0.97、`glm-5.4` x0.69，改用绿萝中转站 `custom:gpt`。
- **绿萝实测可用**：`MiniMax-M4`、`deepseek-v4.1-flash`、`deepseek-v4.1-flash-1017`。
- **绿萝当前 502，不要用**：`glm-5.3`、`glm-5.4`、`kimi-k3*`、`qwen4-max`、小写 `minimax-*`。
- 高价值评审 / UI / 架构 → 绿萝 `MiniMax-M4`；批量改码 → 绿萝或 WorkBuddy 的 `deepseek-v4.1-flash`。

## 构建锁

- 多 agent 并行时，所有 Gradle 命令必须串行，避免两个 daemon 抢内存：
  ```bash
  flock /tmp/skyfire-gradle.lock -c 'ANDROID_HOME=/home/shorin/tools/android ./gradlew :app:assembleDebug'
  ```
- 不要同时跑 `assembleRelease` 和 `testDebugUnitTest`。

## 工作区

- 每个任务用 `--workspace worktree --branch wt/<task>`，不要直接改 main。
- 任务完成必须 commit；不要提交 `keystore.properties`、`.env`、签名文件。
- 报告格式：`file:line` + 改法 + before/after 指标 + 是否通过构建/测试。
