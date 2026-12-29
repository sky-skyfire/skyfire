# 萤火琴匣（Skyfire）

[English](README.en.md) · 简体中文

Skyfire 是一个面向 Sky 的本地演奏辅助工具：读取本机谱面，按时间轴把音符送到游戏，再通过悬浮面板控制播放。应用使用 Kotlin 与 Jetpack Compose 编写，默认离线，不登录、不上传；只有在启用可选的云曲库插件后，才会访问插件声明的地址。

从 [Releases](https://github.com/sky-skyfire/skyfire/releases/latest) 下载 APK。安装前请先阅读文末的免责声明。

## 功能

- **本地曲库**：扫描 `Sky音乐/曲库/`，支持 `.txt`、`.json`、ABC 文本谱、方格谱和 zip 合集；自动识别 UTF-8 / UTF-16 / GB18030，支持搜索、收藏与中文优先排序。
- **云曲库与收藏写回**：插件声明 `favoritesSync` 时，可把新加收藏或完整收藏列表写回服务器；未声明的插件保持只读。云曲库页面提供「上传收藏」，可手动把当前插件的完整收藏列表发到服务器。插件自检会显示收藏接口和写回模式。
- **演奏与悬浮面板**：按绝对时间轴注入触摸，同一时刻的多个音合并为一条手势；支持开始、暂停、继续、停止、跳转、倍速与延音。一级面板选谱，二级面板控制播放；离开游戏时可设为暂停、停止或不做，暂停后切回游戏继续。
- **游戏识别与渠道服**：自动记住播放时处于前台的 Sky 客户端；设置 → 常用 →「游戏应用」可以手动指定渠道服或改过包名的客户端，也可以切回自动。内置国服、国际服、B 服、九游、vivo、OPPO、应用宝等常见包名，其他 `com.netease.sky.*` 前缀也会按 Sky 处理。
- **谱面预览**：光阵 / 卷帘 / 五线谱 / 简谱四种视图；五线谱为高音 + 低音大谱表，简谱支持双声部与同拍数字横向排布，可上下滑动，播放时自动跟随当前小节，暂停后可按当前播放位置回跳。
- **键位与音量键**：内置 14 / 15 / 21 键预设，触摸模式支持 1–32 键自定义；音量上、下键可映射为暂停、继续、显示/隐藏面板、倍速等动作，后端可选自动、无障碍、Root 或 Shizuku。
- **后端状态**：设置 → 注入直接显示当前 Shizuku 实现（Shizuku / Stellr）或 root 实现（KernelSU / Magisk / APatch）；有 root 时优先用 root，避免重复申请 Shizuku 权限。
- **导入、多语言与外观**：可从文件管理器或聊天软件分享谱面/插件 zip 导入；内置简体中文与 English；提供 COUI 与 Miuix 两套界面主题，以及明暗、字体缩放、背景和主题色设置。
- **后台与防误触**：演奏时保持前台服务；离开游戏可设为暂停、停止或不做，暂停后切回继续；忽略系统窗口和自家面板切换造成的误判。悬浮面板一级列表可在本地曲库与云端曲库之间左右滑动切换。

## 插件

插件都是本地 zip，应用不会执行插件中的代码。安装前可以先用应用内自检；插件字段错误、网络失败或谱面格式不符都会给出提示，不会写入半份文件。

本仓库只提供插件格式与规范，不附带可直接使用的云曲库 / 乐器插件；插件请自行编写或从第三方获取。

### 云曲库

云曲库是可选联网功能，默认关闭。插件只包含 `cloud-plugin.json`（可选 `tls/` 证书目录），用声明式字段描述服务器地址、索引、搜索、取谱、收藏、鉴权和谱面解码方式。查询统一走一个通用引擎：

- **索引**：请求 `indexPath`，按 `indexListPath` 取出曲目数组，用 `indexNameField` / `indexIdField` 解析；支持分页、后缀过滤、版本缓存和云端收藏。
- **搜索**：配置 `searchPath` 与 `searchParam` 后请求服务端；未配置时只过滤已加载的索引。
- **取谱**：按 `songPath` 中的 `{id}`、`songIdParam` 或 `songNameParam` 取回内容，按 `songField` 提取，再按 `scoreEncoding` 解码并校验 `songNotes`。

默认只允许 HTTPS，签名密钥只保存在本机。完整字段、模板变量、AES 参数和发布检查见 [云曲库插件规范](docs/CLOUD_PLUGIN_SPEC.md)；也可以直接使用 [JSON Schema](docs/cloud-plugin.schema.json) 和 [最小示例](docs/examples/cloud-plugin.example.json)。

### 乐器

乐器插件是一个 zip，包含可选的 `instrument.json` 和 `0.wav` 至 `14.wav` 共 15 个采样，对应 Sky 的 15 键布局；一个 zip 也可以放多套子文件夹。采样推荐 PCM WAV、16-bit、单声道、44.1 kHz，长度 0.2–2 秒。

把 zip 放进 `Sky音乐/乐器插件/` 后可批量导入，也可以在音色页面直接选择 zip。应用自带一套钢琴采样，安装后即可试听。完整规则见 [乐器插件规范](docs/INSTRUMENT_PLUGIN_SPEC.md)。

## 构建

需要 JDK 21+、Android SDK 37（compileSdk 37）和 Gradle 9.6。首次构建前先拉取子模块（乐谱核心格式转换库 `sky-sheet-kit-kotlin`），并在项目根目录创建 `local.properties`：

```bash
git submodule update --init --recursive
```

```properties
sdk.dir=/path/to/Android/Sdk
```

然后执行：

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

工程分为 `:app`（Android）与 `:core`、`:cloud-engine` 两个纯 JVM 模块（保留原包名，供桌面端复用）；层间依赖由 `ArchitectureTest` 约束，可单独运行 `./gradlew :core:build :cloud-engine:build`。

Release 构建会启用 R8 与资源压缩，并读取本地的 `keystore.properties`；该文件不入库，缺少时回退 debug 签名。修改 `app/src/main/jni/` 下的 C 源码后，先设置 `ANDROID_NDK_HOME`，再运行 `bash tools/build_native.sh` 重编 `libskykbd.so`。

## 兼容性

Android 12（API 31）及以上，主要面向 arm64-v8a；x86_64 用于模拟器。不同厂商的后台限制、无障碍实现和输入设备权限可能影响体验。无障碍服务是基础能力；Root / Shizuku 只在需要更稳定的注入或音量键后端时使用，不是必需项。

## 开源致谢

感谢以下项目与社区。应用内「关于」页也列出了完整组件、版本和许可证。

**使用：**

- [Kotlin](https://github.com/JetBrains/kotlin)（Apache-2.0）与 [Jetpack Compose](https://github.com/JetBrains/compose-multiplatform)（Apache-2.0）：开发语言、协程与界面框架。
- [Miuix UI](https://github.com/compose-miuix-ui/miuix)（Apache-2.0）：卡片、底栏、弹窗、基础控件与液态玻璃效果。
- [COUI-Kit](https://github.com/ItosEO/COUI-Kit)（MPL-2.0）：ColorOS 17 风格的界面组件与浮动底栏。
- [material-color-utilities](https://github.com/jordond/materialkolor)（Apache-2.0）：HCT 调色盘与动态取色。
- [Shizuku API](https://github.com/RikkaApps/Shizuku-API)（Apache-2.0）：用户授权下的 shell 级调用。
- [Apache Commons Compress](https://github.com/apache/commons-compress)（Apache-2.0）：tar / gzip / bzip2 / zip 谱面包解压。

**参考：**

- [InstallerX-Revived](https://github.com/wxxsfxyzm/InstallerX-Revived)：预测性返回、主题设置弹窗和二级页转场的交互参考。
- [SukiSU Ultra](https://github.com/SukiSU-Ultra/SukiSU-Ultra) 与 [KernelSU](https://github.com/tiann/KernelSU)：状态卡、悬浮底栏和多引擎布局的交互参考。

同时也感谢云曲库与乐器插件的作者。第三方组件的版权归各自作者所有，具体许可见对应项目和应用内「关于」页。

## 免责声明

本项目是独立的第三方工具，与 Sky 的开发商、发行商及其关联方没有雇佣、合作、授权、认可或赞助关系。项目名称、界面和文档不代表官方立场。

自动演奏可能违反游戏的服务条款或用户协议，可能导致账号被限制、封禁或其他处罚。是否使用、如何使用以及由此产生的后果，由使用者自行判断并承担。

应用需要无障碍服务、悬浮窗、Root 或 Shizuku 等系统能力；这些能力可能影响设备稳定性、续航或其它应用。请在了解风险后自行授权，并避免在重要设备或账号上直接尝试。

云曲库插件由第三方提供，应用不审核其内容、合法性、安全性或可持续性；插件指向的服务器、谱面版权和下载行为由插件作者与使用者负责。

软件按 GPL-3.0 以“现状”提供，不附带任何明示或暗示的担保。请自行备份曲库、键位和设置；因使用或无法使用本软件造成的损失，作者与贡献者不承担责任。

## 许可

本项目以 **GNU General Public License v3.0** 发布，详见 [`LICENSE`](LICENSE)。Copyright (C) 2026 Skyfire contributors。第三方依赖和参考项目保留各自的许可证；应用内「关于」页提供了对应入口。
