# Skyfire Android 构建 / 质量基线

> 建立时间：2026-12-13 23:31 (CST, UTC+08:00)
> 分支：`wt/baseline`（基于 `aeb553e docs: serialize Gradle builds across agents`）
> 任务：t_f2f99707（只读 + 写报告，不改 `app/src/main`、不改构建配置）
> 结论摘要：`assembleDebug` / `testDebugUnitTest` 绿，`lintDebug` 红（6 errors）；无设备，真机未验证。

## 1. 环境

| 项 | 值 |
| --- | --- |
| OS | Linux 7.3.8-zen1-1-zen（Arch，zen 内核） |
| JDK | OpenJDK 21.0.13.1+2-LTS（Temurin-21.0.13.1+2），`java -version` 实测 |
| Android SDK | `ANDROID_HOME` / `ANDROID_SDK_ROOT` = `/home/shorin/tools/android`（platforms android-37.1 / build-tools 37.0.0） |
| Gradle | 9.6.0（`gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl`，官方分发 URL） |
| Python | 3.14.10（仅用于统计脚本，不参与构建） |
| 构建锁 | `flock /tmp/skyfire-gradle.lock -c '...'`，按 AGENTS.md 串行化 Gradle |
| gradle.properties | `org.gradle.jvmargs=-Xmx2048m`、`parallel=true`、`caching=true`、`configuration-cache=true`（problems=warn）、`android.builtInKotlin=false`、`android.newDsl=false`、`android.suppressUnsupportedCompileSdk=37` |

应用配置（`app/build.gradle.kts`）：`applicationId`/`namespace` = `com.skyfire.piano`；`compileSdk = 37`（`compileSdkMinor = 1`）；`minSdk = 31`；`targetSdk = 37`；`versionCode = 154`；`versionName = 1.10.75`；`abiFilters = [arm64-v8a, x86_64]`；release 已启用 R8 + `shrinkResources`，debug 不裁不压不混淆。

命令统一使用：
```bash
export ANDROID_HOME=/home/shorin/tools/android
export ANDROID_SDK_ROOT=$ANDROID_HOME
flock /tmp/skyfire-gradle.lock -c 'ANDROID_HOME=/home/shorin/tools/android ANDROID_SDK_ROOT=/home/shorin/tools/android ./gradlew :app:<task>'
```

## 2. 命令结果

| 命令 | 退出码 | 墙钟耗时 | 构建内部耗时 | 任务统计 | 警告 / 提示 |
| --- | --- | --- | --- | --- | --- |
| `:app:assembleDebug` | 0 | 30s | `BUILD SUCCESSFUL in 1s` | 36 actionable：14 executed / 22 from cache；Configuration cache entry stored | Kotlin `w:` 1 条 + AGP `WARNING:` 2 条（详见下） |
| `:app:testDebugUnitTest` | 0 | 1s | `BUILD SUCCESSFUL in 783ms` | 25 actionable：3 executed / 4 from cache / 18 up-to-date；`testDebugUnitTest FROM-CACHE` | 同上 |
| `:app:lintDebug` | **1** | 216s | `BUILD FAILED in 3m 27s` | 27 actionable：9 executed / 18 up-to-date | **6 errors / 145 warnings / 18 hints** |

三份日志都落在 scratch：`baseline-logs/assembleDebug.log`、`testDebugUnitTest.log`、`lintDebug.log`。

### 2.1 构建期警告（Gradle 层，三条命令一致）

- `w: ⚠️ Deprecated 'org.jetbrains.kotlin.android' plugin usage`（Kotlin 编译警告 1 条）。
- `WARNING: The option setting 'android.builtInKotlin=false' is deprecated.`
- `WARNING: The option setting 'android.newDsl=false' is deprecated.`
- 附 3 行抑制建议 `Add android.sync.suppressAgpWarnings=DEPRECATED_DSL ...`。

即每轮 Gradle 命令约 3 条警告行（1 Kotlin + 2 AGP），与 AGP 9 内置 Kotlin / new DSL 的兼容开关有关，当前配置是刻意为之（miuix 需要 KGP 2.4 元数据），不是回归。

### 2.2 单测绿灯实证（XML 计数）

唯一绿灯依据是 `app/build/test-results/testDebugUnitTest/TEST-*.xml`：

- 53 个 XML 文件，`tests=303`、`failures=0`、`errors=0`、`skipped=0`。
- 注意：`testDebugUnitTest` 本轮为 `FROM-CACHE`，用例数来自缓存结果；退出码 0、`BUILD SUCCESSFUL` 都不是绿灯依据，以 XML 计数为准。

### 2.3 lint 失败明细（6 errors）

全部为 Compose lint 检查，分两类：

| 检查 | 数量 | 位置 |
| --- | --- | --- |
| `LocalContextGetResourceValueCall`（`androidx.compose.ui`） | 2 | `app/src/main/java/com/skyfire/piano/ui/AppIconScreen.kt:216`、`app/src/main/java/com/skyfire/piano/ui/Theme.kt:63` |
| `UnusedBoxWithConstraintsScope`（`androidx.compose.foundation`） | 4 | `app/src/main/java/com/skyfire/piano/editor/ui/EditorScreen.kt:717`、`:1065`、`app/src/main/java/com/skyfire/piano/ui/ScorePreviewScreen.kt:587`、`:786` |

首条失败原文：
```
.../ui/AppIconScreen.kt:216: Error: Querying resource values using LocalContext.current is not configuration-aware and may return stale values if the Configuration changes [LocalContextGetResourceValueCall from androidx.compose.ui]
    label = I18n.tr(context.getString(R.string.app_name)),
```

完整文本报告：`app/build/intermediates/lint_intermediate_text_report/debug/lintReportDebug/lint-results-debug.txt`（`errors=6 warnings=145` 与 Gradle 日志的 `6 errors, 145 warnings, 18 hints` 一致）。

lint 报告里带 `[<id> from <detector>]` 标注的条目分布（共 37 条，是 151 条带严重级别条目中的一部分，非全量）：

| id | 条数 |
| --- | --- |
| `AutoboxingStateCreation` | 18 |
| `ModifierParameter` | 7 |
| `UnusedBoxWithConstraintsScope` | 4 |
| `FrequentlyChangingValue` | 4 |
| `LocalContextGetResourceValueCall` | 2 |
| `ConfigurationScreenWidthHeight` | 2 |

其余 warning 多为无 `from` 标签的常规检查（例如 `DefaultLocale`：`PanelContent.kt:898` 的 `String.format` 未显式给 Locale）。

## 3. APK 大小

- 文件：`app/build/outputs/apk/debug/app-debug.apk`
- 大小：**51,672,178 字节 ≈ 51.67 MB（十进制）≈ 49.28 MiB**
- mtime：1797175600（对应 baseline 轮次内 `packageDebug` 产物）

口径说明：这是 **debug 包**，不裁不压不混淆，且大量任务 `FROM-CACHE`。按开发规范，**体积只报 release**，51.67 MB 只能当 debug 基线，不能当发布体积或优化依据；release 体积基线需由 android-qa 单独跑 `:app:assembleRelease` 建立。

## 4. 依赖版本（当前值 / AGENTS.md 稳定目标）

| 依赖 | 当前版本 | 声明位置 |
| --- | --- | --- |
| AGP（`com.android.application`） | **9.5.1** | `build.gradle.kts` |
| Kotlin（`org.jetbrains.kotlin.android` / `plugin.compose`） | **2.4.20** | `build.gradle.kts` |
| Gradle | **9.6.0** | `gradle/wrapper/gradle-wrapper.properties` |
| `androidx.lifecycle:lifecycle-runtime-compose` | **2.10.0**（目标 2.11.1） | `app/build.gradle.kts` |
| `androidx.core:core-ktx` | **1.18.0**（目标 1.19.1） | `app/build.gradle.kts` |
| `org.jetbrains.compose.material3:material3-android` | **1.12.0-alpha03**（目标 1.13.0） | `app/build.gradle.kts` |
| `org.apache.commons:commons-compress` | **1.27.1**（目标 1.28.0） | `app/build.gradle.kts` |
| Miuix（`miuix-ui-android` / `miuix-preference-android` / `miuix-blur` / `miuix-nav-android`） | **0.9.4** | `app/build.gradle.kts` |
| COUI（`io.github.itoseo:coui` / `coui-icons`） | **0.0.1-alpha24** | `app/build.gradle.kts` |

其余直接依赖（备查）：`com.materialkolor:material-color-utilities:5.0.1`、`androidx.activity:activity-compose:1.13.0`、`dev.rikka.shizuku:api:13.1.5`、`dev.rikka.shizuku:provider:13.1.5`、`junit:junit:4.13.2`、`org.json:json:20240303`。项目无 `gradle/libs.versions.toml`，版本全部硬编在 `app/build.gradle.kts` / 根 `build.gradle.kts`。

## 5. 设备 / 真机状态

`adb devices -l` 输出：
```
List of devices attached
```
**无任何设备，真机未验证**：本基线不含启动耗时、卡顿、UI 截图、装机指纹等真机数据（未编造）。构建与单测、lint 结论均为本机 JVM/Gradle 环境结果。

## 6. 已知限制

1. `lintDebug` 非绿（6 errors），当前仓库没有 `lint-baseline.xml`，要把 lint 纳入 CI 门禁需先修这 6 处或建 baseline。
2. 缓存命中率高：`assembleDebug` 22/36 from cache、`testDebugUnitTest FROM-CACHE`、`lintDebug` 18/27 up-to-date；上述耗时是**增量/缓存态**，不代表干净构建耗时。要冷基线需单独跑一次 `--rerun-tasks` 或 clean 后计时。
3. `configuration-cache=true`（problems=warn）与 `android.builtInKotlin=false` / `android.newDsl=false` 是 deprecated 组合，每轮有 3 条警告；按注释是 AGP 9 + KGP 2.4.20（miuix 元数据）的兼容选择。
4. debug APK 51.67 MB 是未裁剪包，不能用于体积归因；体积/瘦身任务应从 release 产物量起。
5. 本任务约束：未改 `app/src/main`、未改构建配置，仅新增本文件。

## 7. 下一步建议（按优先级）

1. **修 6 处 lint error**：`LocalContextGetResourceValueCall` 两处改成 configuration-aware 取资源值（如 `stringResource(...)` 或 `LocalConfiguration` 感知的读取）；`UnusedBoxWithConstraintsScope` 四处要么删掉 `BoxWithConstraints` 换普通 `Box` / 用 `Modifier` 派生，要么真正用上 scope。修完重跑 `:app:lintDebug` 把 errors 归零，再考虑 CI 门禁。
2. **依赖按稳定目标升级**：`androidx.lifecycle:*` 2.11.1、`core-ktx` 1.19.1、`material3-android` 1.13.0、`commons-compress` 1.28.0，一次一组、每组一 commit、每组跑 `assembleDebug` + `testDebugUnitTest` + `lintDebug`；不动 AGP 9.5.1 / Gradle 9.6 / Kotlin 2.4.20，不升 Miuix 到 0.9.5-rc、COUI alpha。
3. **接设备后补真机走查**：装 debug 包前先单独 `:app:assembleDebug` 并用 dex 里的新字面量核对装机指纹；无设备时继续保留「真机未验证」口径。
4. **建立 release 体积 / lint baseline**：由 android-qa 单独跑 `:app:assembleRelease`，记录版本戳 + 包内 assets 校验；如需长期跟踪 lint 存量告警，引入 `lint-baseline.xml` 只报新增问题。
5. **冷构建计时**（可选）：`--rerun-tasks` 跑一轮，把缓存态耗时与干净态耗时分开记录，避免后续优化拿错基线。
