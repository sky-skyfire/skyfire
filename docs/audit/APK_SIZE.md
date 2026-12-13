# APK 体积审计（Skyfire release）

> 审计时间：2026-12-14（CST）
> 对象：`app/build/outputs/apk/release/app-release.apk`
> 版本：versionCode 154 / versionName 1.10.75，minSdk 31 / targetSdk 37，AGP 9.5.1
> 大小：**6,806,946 字节 = 6.81 MB（十进制）/ 6.49 MiB**
> sha256：`0e7dd1c9…a26392`，与 `docs/release-baseline.md` 记录的基线一致（同一份包）
> 性质：**只读审计**。未改 APK、未删 assets、未动 `build.gradle.kts`；所有实验产物都落在临时工作区。

## 0. 结论先给

体积的 **96.45%** 只有两块：

| 块 | 压缩后字节 | 占 APK |
|---|---:|---:|
| `classes.dex`（**未压缩**打包） | 4,756,772 | 69.88% |
| `assets/instruments/Piano`（采样，含 1 个许可证文本） | 1,808,866 | 26.57% |

- 前者压一下就掉 **2.49 MB**（6.81 MB → 4.32 MB，实测，见 §4.1），是这份包唯一的大杠杆。
- 后者是采样数据，不能动（§5）。
- 其余全部内容合计 **241,308 字节 = 3.55%**，再怎么抠都是零头；除 dex 外最大的一项可减收益也只有 0.12 MB（而且那要砍功能，见 §4.3）。

一句话：这份 APK 已经不是「靠优化能瘦」的状态了，除了压缩 dex，剩下能做的都是 0.1 MB 量级。

## 1. 测量与交叉验证

| 检查 | 结果 |
|---|---|
| `ls -l` / `os.path.getsize` | 6,806,946 字节 |
| `apkanalyzer apk file-size` | 6,806,946（一致） |
| `apkanalyzer apk download-size` | 4,239,710（Play 分发时按压缩后算，见 §4.1 的风险段） |
| `apkanalyzer apk summary` | `com.skyfire.piano 154 1.10.75` |
| `apkanalyzer files list` | 93 行 = 64 文件 + 29 目录 |
| `unzip -v` / Python `zipfile` 中央目录 | 64 条目，压缩后合计 6,786,626 |
| 完整性判据 | 6,786,626 + 20,320（头/中央目录/签名）= 6,806,946，**无孤儿数据**（不是增量打包写坏的包） |
| `sha256sum` | `0e7dd1c90d95164de3b23f3445fb81c7c358fdf9674fd68f0d37f49f58a26392` |

两条独立来源（apkanalyzer 与 zip 中央目录）的条目数、文件大小都对齐，下面的数字可以直接当基准。

## 2. 组成表

APK 内部是压缩存储的，所以「占 APK」按**压缩后**字节算；「原始」列是解压后的重量。

| 组成 | 条目 | 原始字节 | 压缩后字节 | 占 APK |
|---|---:|---:|---:|---:|
| `classes.dex` | 1 | 4,756,772 | 4,756,772 | **69.88%** |
| `assets/instruments/Piano`（PCM） | 16 | 2,670,118 | 1,808,866 | **26.57%** |
| `resources.arsc` | 1 | 109,652 | 109,652 | 1.61% |
| `assets/i18n/en.json` | 1 | 142,932 | 47,810 | 0.70% |
| `lib/`（2 个 ABI） | 4 | 55,384 | 24,353 | 0.36% |
| `kotlin/*.kotlin_builtins` | 8 | 54,007 | 12,425 | 0.18% |
| `assets/dexopt`（baseline profile） | 2 | 10,246 | 10,246 | 0.15% |
| `res/` | 23 | 14,987 | 7,650 | 0.11% |
| `META-INF/` | 7 | 13,220 | 5,050 | 0.07% |
| `AndroidManifest.xml` | 1 | 17,196 | 3,802 | 0.06% |
| 打包开销（签名块 / 中央目录 / 对齐） | — | — | 20,320 | 0.30% |
| **合计** | **64** | **7,844,514** | **6,806,946** | **100.00%** |

（「原始」合计 7,844,514 = 64 个条目解压后的总和；打包开销只存在于压缩后的 APK 里，没有「原始」形态。）

## 3. 逐块判读

### 3.1 `classes.dex` 4,756,772 字节（69.88%）

**它是 Stored（未压缩）**——`unzip -v` 里这一行的方式是 `Stored`、压缩率 0%，不是 `Defl`。原因在 AGP 的默认值里（`javap` 反编译 `com.android.build.api.variant.impl.DexPackagingOptionsImpl` 的构造器可见）：`useLegacyPackaging = dsl.dex.useLegacyPackaging ?: (minSdk < 28)`。本包 `minSdk = 31` ⇒ 默认 `false` ⇒ dex 不压缩，好让 ART 直接 mmap、省安装时解压；代价就是 APK 里白放着 4.76 MB。`output-metadata.json` 里也标着 `minSdkVersionForDexing: 31`。

dex 内部结构（解析 `map_list` 得到的精确分段）：

| 区段 | 字节 | 占 dex |
|---|---:|---:|
| 头 + ids（string/type/proto/field/method/class_def） | 626,864 | 13.18% |
| `code_item`（真正的字节码） | 2,987,172 | 62.80% |
| `string_data`（字符串池） | 825,943 | 17.36% |
| `class_data` | 186,051 | 3.91% |
| `type_list` | 66,502 | 1.40% |
| `debug_info_item` | 52,720 | 1.11% |
| 注解 / encoded_array / map | 11,520 | 0.24% |

**判读：dex 里没有可白捡的肥肉。** 调试信息已经基本剥干净（只有 452 个 method 还带 `debug_info`，占 1.11%，再剥只值 52 KB 且会让崩溃栈没法还原）；字符串池 17.36% 是混淆后的短名 + 资源名，删不掉；62.8% 是字节码本身，想减只能**删代码**。

内容归因（`mapping.txt` 反混淆 + `apkanalyzer dex packages`，共 3,670,307 字节可归因给类；换算成 APK 压缩后体积的系数 ≈ 0.48）：

| 来源 | 类字节 | 占类字节 | ≈ APK 内（压缩后） |
|---|---:|---:|---:|
| `androidx.compose.*`（含 material3） | 1,639,307 | 44.66% | ≈ 0.79 MB |
| ├ `compose.ui` | 590,473 | 16.09% | ≈ 0.28 MB |
| ├ `compose.foundation` | 543,333 | 14.80% | ≈ 0.26 MB |
| ├ `compose.material3` | 234,460 | 6.39% | ≈ 0.11 MB |
| └ `compose.runtime` + `animation` | 271,041 | 7.38% | ≈ 0.13 MB |
| `com.skyfire.piano`（本项目代码） | 781,688 | 21.30% | ≈ 0.38 MB |
| `com.itos.coui`（COUI-Kit） | 257,955 | 7.03% | ≈ 0.12 MB |
| `kotlinx.coroutines` | 165,846 | 4.52% | ≈ 0.08 MB |
| `top.yukonga.miuix` | 150,877 | 4.11% | ≈ 0.07 MB |
| `androidx.core` | 81,367 | 2.22% | ≈ 0.04 MB |
| `org.apache.commons`（commons-compress） | 72,795 | 1.98% | ≈ 0.03 MB |
| `com.materialkolor`（取色） | 50,775 | 1.38% | ≈ 0.02 MB |
| `rikka.shizuku` + `moe.shizuku` | 28,912 | 0.79% | ≈ 0.01 MB |

R8 本身是干活的：`usage.txt` 删了 61,909 行、`seeds.txt` 只保 2,580 行、映射表 4,908 个类里只有 147 个没改名（都是 `-keep` 的 shizuku / service / inject）。**没有发现可以靠改 ProGuard 规则白捡的体积**。

值得注意的一点：`ThemeEngine` 有 4 套引擎（`MIUIX` / `MATERIAL` / `COUI` / `APPLE`），compose + miuix + coui 三套组件库同时在包里，占类字节 55.8%。这是本项目 dex 偏大的结构性原因，也是 §4.3 的由来。

### 3.2 `assets/instruments/Piano` 2,670,118 → 1,808,866 字节（26.57%）

16 个 `.pcm`，但只有 15 个是采样：

- `0.pcm` … `14.pcm`：15 个，每个约 177 KB = 88,889 个 16-bit 采样点，按 `Sampler.SR = 44100` 算是 **~2.0 秒单声道 16bit @44.1kHz**。
- `99.pcm`：12,080 字节，**不是采样**，是 FreeSound 包里那份许可证/说明文本（开头就是 `Sound pack downloaded from Freesound.org`），被一起改名成了 `.pcm`。`InstrumentStore.readSample()` 只读 `0..14`，运行时不会碰它。压缩后只占 1,216 字节，删了也省不了什么，而且它可能是署名合规的一部分——**保留**。

这里已经做过一次正确优化：`.wav` 改 `.pcm` 绕开 AAPT2 对媒体扩展名的「默认不压缩」，2.67 MB → 1.79 MB（`build.gradle.kts` 里有注释记录）。

### 3.3 `resources.arsc` 109,652 字节（1.61%，Stored）

只有 24 个字符串条目，却占了 109 KB——因为带了 **88 个语言配置**（`zu` / `zh-rTW` / `vi` / `uz` / `ur` / … 一直到 `en-rXC` 伪语言）。这些不是 App 自己的文案（App 的英文在 `assets/i18n/en.json`，中文在代码里），而是 miuix / material3 自带的 24 条通用文案（`default_error_message`、`state_on`、`m3c_dialog` 之类）。

按 chunk 实测：97 个 `RES_TABLE_TYPE` 里，15 个（default / en / zh*，以及带密度等限定符的非 string 类型）占 9,648 字节，**82 个非 zh/en 的 string 配置占 63,960 字节**；再加上这些语言的字符串值约 26 KB ⇒ 裁到 `zh` + `en` 大约能省 **0.09 MB**（109,652 → 约 19 KB）。见 §4.2。

### 3.4 `lib/`、`kotlin/`、其它

`lib/` 只有 **4 个文件、2 个 ABI**（详见 §6 的更正）：

| 文件 | 原始 | 压缩后 |
|---|---:|---:|
| `lib/arm64-v8a/libskykbd.so` | 17,720 | 7,961 |
| `lib/arm64-v8a/libandroidx.graphics.path.so` | 9,952 | 4,242 |
| `lib/x86_64/libskykbd.so` | 17,608 | 7,992 |
| `lib/x86_64/libandroidx.graphics.path.so` | 10,104 | 4,158 |

`kotlin/*.kotlin_builtins`（8 个，54,007 → 12,425）是 kotlin-reflect 的运行时元数据。dex 里只有 `KCallable` / `KProperty` / `KProperty0` 三个接口壳，**没有 kotlin-reflect 实现**，所以没人会读它们——属于可排除的死重量，但只值 12 KB。

`assets/i18n/en.json`（142,932 → 47,810）是英文界面的数据源，必要。`assets/dexopt/baseline.prof(.m)`（10,246）是启动 profile，删了启动变慢，别动。

## 4. Top 3 可减项

### 4.1 【第一优先】`classes.dex` 改回压缩：−2,485,254 字节（−2.49 MB / −2.37 MiB，−36.5%）

- **对象**：`classes.dex`，当前 4,756,772 字节，Stored。
- **证据（实测，不是估算）**：把这份 APK 复制一份、只把 `classes.dex` 用 deflate(level 6) 重写（其余条目原样），产物 **4,321,692 字节**；原包 6,806,946 ⇒ 差 **2,485,254 字节 = 2.49 MB（2.37 MiB，36.5%）**。dex 本身 4,756,772 → 2,283,790（压缩率 48.0%，dex 自身省 2,472,982；整包多出的 12,272 是重写 zip 时各条目头部/对齐变化）。
- **落地方式**（一行 DSL，AGP 9.5.1 已用 `javap` 确认 `Packaging.dex { useLegacyPackaging }` 存在）：

  ```kotlin
  packaging {
      dex { useLegacyPackaging = true }
  }
  ```

- **风险**：低，但有两个必须知道的代价：
  1. **冷启动 / 安装**：dex 变成压缩后，ART 不能再直接 mmap，首次加载要多一次解压。装完 dexopt 之后影响很小，但「安装后第一次启动」会比现在慢一点。要量化就在真机上对比冷启动（本卡只读，没做）。
  2. **对 Play 分发零收益**：`apkanalyzer apk download-size` 现在是 4,239,710——Play 本来就是按压缩后体积发给用户的。这 2.49 MB 只对**直接分发 APK**（GitHub release / 网盘 / 数据线拷）有意义。Skyfire 目前是侧载分发，所以收益成立。
- **验收口径**：改完 `unzip -v` 里 `classes.dex` 的方式应变成 `Defl`、APK ≈ 4.32 MB；再 `aapt2 dump badging` 核 versionCode、真机冷启动对比一次。

### 4.2 【低风险顺手做】资源语言裁剪：−约 0.09 MB

- **对象**：`resources.arsc`，当前 109,652 字节（Stored）。
- **证据**：97 个 `RES_TABLE_TYPE` chunk 中 82 个属于非 zh/en 语言，合计 **63,960 字节**；这些语言的字符串值约 26 KB（1,066 条值）。裁掉后 arsc 预计从 109,652 → **约 19 KB**，即 −0.09 MB。
- **落地方式**（`javap` 已确认 AGP 9.5.1 的 `ApplicationAndroidResources.localeFilters: Set<String>` 存在）：

  ```kotlin
  androidResources { localeFilters += listOf("zh", "en") }
  ```

- **风险**：极低。被裁的是 miuix / material3 那 24 条通用文案的 82 种语言版本；App 自己的界面语言走 `assets/i18n/en.json` + 代码内中文，不经过 arsc。唯一要注意的是如果以后要支持繁体中文，得把 `zh-rTW` / `zh-rHK` 一起列进去。

### 4.3 【需产品决策】砍掉一套 UI 引擎：−0.07 ~ 0.12 MB

- **对象**：`ThemeEngine` 目前 4 套（`MIUIX` / `MATERIAL` / `COUI` / `APPLE`），dex 里三套组件库并存。
- **证据**（类字节 → 压缩后 APK 体积，系数 0.48）：

  | 砍掉 | 类字节 | ≈ 省 |
  |---|---:|---:|
  | COUI（`com.itos.coui`） | 257,955 | ≈ 0.12 MB |
  | Material3（`androidx.compose.material3`） | 234,460 | ≈ 0.11 MB |
  | Miuix（`top.yukonga.miuix`） | 150,877 | ≈ 0.07 MB |

  另外 COUI 还带两个许可文件（合计 4,724 字节）和一个 `libandroidx.graphics.path.so`（两个 ABI 合计 8,400 字节，不过这个 androidx 库也可能被别处用到）。
- **风险**：**中高**。这是功能回退，不是优化——用户能选引擎是这个 App 的特性，砍哪一套都要产品拍板；`APPLE` 引擎本来就被 `APPLE_ENGINE_ENABLED` 关着，但它和 Miuix 共用组件，单独关掉省不了体积。**不建议在没有明确产品决定时做**。
- **备注**：名义收益（0.07~0.12 MB）和 §4.2 差不多，但风险高一个量级——从「收益/风险」看应该排在 4.2 后面。

### 4.4 边际项（各 <13 KB，可做可不做）

| 项 | 当前 | 预计省 | 风险 |
|---|---:|---:|---|
| 排除 `kotlin/*.kotlin_builtins`（无 kotlin-reflect 实现） | 12,425 | 12,425 | 低（除非将来引入 kotlin-reflect） |
| 去掉 `x86_64` ABI（只有模拟器用） | 12,150 | 12,150 | 低，但会让模拟器跑不了（用户有真机，模拟器是备用验证手段） |

两项合计 24,575 字节 = **0.024 MB**，相对 6.8 MB 是噪声。做不做取决于是否顺手。

## 5. 不能动的

| 项 | 压缩后字节 | 为什么不能动 |
|---|---:|---|
| `assets/instruments/Piano/0..14.pcm`（15 个采样） | 1,807,650 | 播放引擎 `Sampler.SR = 44100` 直接吃 16bit PCM；重编码要重出 15 个样本 + 改播放端，音质立刻掉。已经做过 `.wav→.pcm` 的正确优化，没有第二次白捡的空间。 |
| `lib/*/libskykbd.so` | 15,953 | uinput 键盘的 JNI，运行时按绝对路径 `System.load`，必须解压到 `nativeLibraryDir`（`jniLibs.useLegacyPackaging = true` 就是为它设的）。删了注入功能直接没了。 |
| `resources.arsc` 的 default/en/zh 部分 + `res/` + `AndroidManifest.xml` | 121,104 | 组件注册、主题、无障碍服务描述、通知渠道——必要资源。 |
| `assets/i18n/en.json` | 47,810 | 英文界面唯一数据源。 |
| `assets/dexopt/baseline.prof(.m)` | 10,246 | 启动 profile，删了启动变慢。 |
| `META-INF/*LICENSE*` | 4,724 | 合规署名。 |
| `assets/instruments/Piano/99.pcm` | 1,216 | 是 FreeSound 的许可证文本（不是采样），署名合规，别删。 |

## 6. 与卡片基线的两处更正

审计过程中发现任务描述里的两条前提和实际包不一致，按实测记录：

1. **ABI 是 2 套，不是 3 套**：`app/build.gradle.kts` 的 `abiFilters` 只列了 `arm64-v8a` + `x86_64`，APK 里也只有这两个目录（各 2 个 `.so`）。**没有 `armeabi-v7a`**，所以「三套里删一套」这个前提不成立；真正还能选的只有「要不要保留 `x86_64`」（12,150 字节，见 §4.4）。
2. **`assets/instruments/Piano` 里是 15 个采样 + 1 个许可证文本**（`99.pcm`），不是 16 个采样。§3.2 已说明。

## 7. 复现命令

```bash
APK=app/build/outputs/apk/release/app-release.apk
export JAVA_HOME=~/tools/android/jdk-21.0.13.1+2
AA=~/tools/android/cmdline-tools/latest/bin/apkanalyzer

$AA apk file-size "$APK"        # 6806946
$AA apk download-size "$APK"    # 4239710
$AA apk summary "$APK"          # com.skyfire.piano 154 1.10.75
$AA files list "$APK" | wc -l   # 93（64 文件 + 29 目录）
$AA dex packages "$APK" > /tmp/dex_packages.txt

unzip -v "$APK"                       # 看 classes.dex 是 Stored 还是 Defl
unzip -l "$APK" | sort -k1 -nr | head # 按原始大小排序
~/tools/android/build-tools/37.0.0/dexdump -f <解出来的 classes.dex>   # map_list / 各区段
~/tools/android/build-tools/37.0.0/aapt2 dump resources "$APK"        # arsc 的语言配置
```

归因用 `app/build/outputs/mapping/release/mapping.txt`（本次审计时存在，66 MB）把混淆名换回原始包名，再按类字节聚合。

## 8. 附注（超出本卡范围，仅供参考）

PCM 那 1.81 MB 是本卡认定「不能动」的部分。如果哪天要重新考虑，量化后的选项是：8-bit ADPCM 可压到约 0.5 MB（音质损失明显）、或把 15 个 2 秒采样裁到 1.5 秒（约 −0.45 MB，尾音会被切）。两条都要重出资产 + 改 `Sampler`，不是配置能解决的，所以不建议放进这一轮优化。

## 9. 落地验证（2026-12-14 00:26，主会话执行）

- `app/build.gradle.kts` 已加 `packaging { dex.useLegacyPackaging = !debugOnlyBuild }`（release 压缩，debug 不压）。
- 最终 `assembleRelease`（1.10.76，含 COUI search/dialog/radio + I18n 懒加载 + 顶栏收起 + release 签名）：**4,390,153 字节 = 4.39 MB**（−2,416,793 B，−35.5%）。
- `unzip -v`：`classes.dex` 4,832,352 → `Defl:N 2,324,155`（52%）。
- GSI 冷启动 3 次：592 / 560 / 603 ms，中位数 **592ms**（旧 release 基线 916ms；签名块不影响运行时）。
- release + 激进 COUI + COUI 搜索框截图正常（`release-final.png`）。
- 结论：第一优先项已落地，收益与预估一致（预估 4.32 MB，实际 4.39 MB；多出的 0.07 MB 是后续 COUI 搜索/弹窗/单选代码与签名块）。
