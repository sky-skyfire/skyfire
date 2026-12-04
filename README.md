# 萤火琴匣（Skyfire）

[English](README.en.md) · 简体中文

面向 Sky 的本地演奏辅助工具，使用 Kotlin + Jetpack Compose 编写。默认离线：不登录、不上传数据；只有可选的云曲库插件会在用户打开开关后，按插件声明的地址发起网络请求。

> 本项目是独立的第三方工具，与 Sky 的开发商、发行商无关联，也未获得其授权、认可或赞助。自动演奏可能违反游戏服务条款，使用风险由使用者自行承担。

## 功能

- **本地曲库**：扫描 `Sky音乐/曲库/`，支持 `.txt`、`.json`、ABC 文本谱、方格谱和 zip 合集；自动识别 UTF-8 / UTF-16 / GB18030 编码，支持搜索、收藏和中文优先排序。
- **演奏**：按乐谱绝对时间轴注入触摸，同一时刻的多个音会合并为一条手势的多条 stroke；支持开始、暂停、继续、停止和进度跳转。
- **悬浮面板**：一级面板选谱，二级面板控制播放、速度、延音、收藏和进度；面板可拖动，也可收成小球。
- **键位标定**：内置 14 / 15 / 21 键预设，触摸模式支持 1–32 键自定义；拖动方框对齐琴键，按顺序点满后自动保存，换分辨率按比例缩放。
- **导入与分享**：从文件管理器或聊天软件把乐谱、插件 zip 分享到「萤火琴匣」，直接导入曲库或安装插件。
- **音量键**：音量上、下键可分别映射为暂停、继续、显示/隐藏悬浮窗、倍速等动作；实现方式可选自动、无障碍、Root 或 Shizuku。
- **多语言**：设置 → 界面 → 界面语言，内置简体中文与 English，切换后立即生效，不需要重启；语言文件放在 `assets/i18n/`，新增语言不需要改 Kotlin。
- **主题与外观**：支持 COUI 与 Miuix 两套界面主题，可调整明暗、字体缩放、背景渐变或图片、动态取色和预设主题色。
- **前台服务与防误触**：演奏时保持服务运行；从游戏切走时自动暂停，切回后继续。

## 查询规范

云曲库采用声明式插件：插件只提供 `cloud-plugin.json`，应用不执行插件代码。查询统一走通用引擎，分为三个阶段：

1. **索引**：请求插件声明的 `indexPath`，按 `indexListPath` 取出曲目数组，用 `indexNameField` / `indexIdField` 解析名称和 ID；支持分页、后缀过滤、索引版本缓存和云端收藏。
2. **搜索**：配置 `searchPath` 和 `searchParam` 后，搜索框请求服务端；未配置时只过滤已加载的索引。搜索结果与索引使用同一套字段规则。
3. **取谱**：按 `songPath` 中的 `{id}` 占位符、`songIdParam` 或 `songNameParam` 请求谱面，按 `songField` 取出内容，再按 `scoreEncoding` 解码并校验 `songNotes`。

鉴权通过 `authTemplate` / `authAlgorithm` 声明，支持 md5、sha256、hmac-sha256，以及 query 或 header 两种放置方式。默认只允许 HTTPS；密钥只保存在本机，不写入日志。完整字段、模板变量和示例见 [`docs/CLOUD_PLUGIN_SPEC.md`](docs/CLOUD_PLUGIN_SPEC.md)。

## 音乐插件规范

乐器插件是一个 zip，包含可选的 `instrument.json` 和 `0.wav` 到 `14.wav` 共 15 个采样，对应 Sky 的 15 键布局；也支持一个 zip 内放多套子文件夹。`instrument.json` 目前只读取 `name` 字段。

采样推荐 PCM WAV、16-bit、单声道、44.1 kHz，长度 0.2–2 秒。插件可放在 `Sky音乐/乐器插件/` 后从应用内批量导入，也可直接在音色页面选择 zip。仓库自带的钢琴音色是一套极简合成采样，仅用于保证安装后可试听；真实音色请自行制作或导入。完整规则见 [`docs/INSTRUMENT_PLUGIN_SPEC.md`](docs/INSTRUMENT_PLUGIN_SPEC.md)。

## 构建

需要 JDK 21+、Android SDK 37（compileSdk 37）和 Gradle 9.6。首次构建前在项目根目录创建 `local.properties`：

```properties
sdk.dir=/path/to/Android/Sdk
```

然后执行：

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Release 构建会启用 R8 和资源压缩，需要本地的 `keystore.properties`；文件不入库，缺少时回退 debug 签名。修改 `app/src/main/jni/` 下的 C 源码后，先设置 `ANDROID_NDK_HOME` 指向 NDK 目录，再运行 `bash tools/build_native.sh` 重编 `libskykbd.so`。

## 目录结构

```text
app/src/main/java/com/skyfire/piano/
├─ core/          乐谱解析、时间轴、键位、音量键动作
├─ data/          设置、曲库索引、插件 manifest、乐器采样
├─ service/       无障碍演奏服务、悬浮面板
├─ inject/        Root / Shizuku 注入守护进程
├─ ui/            Compose 界面与组件
└─ i18n/          运行时语言文件加载
 app/src/main/assets/i18n/     语言文件
 app/src/main/jni/             JNI 源码
 docs/                         插件规范与示例
```

## 许可

本项目以 **GNU General Public License v3.0** 发布，详见 [`LICENSE`](LICENSE)。Copyright (C) 2026 Skyfire contributors。第三方依赖的许可信息见各依赖仓库和应用内「关于」页面。
