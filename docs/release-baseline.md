# Skyfire Release 基线

> 建立时间：2026-12-13 23:58（CST）
> 代码：`28b66f6 feat(ui): refine status hero and empty state actions`
> 设备：HA1AJCE4（GSI，Android 17 / API 37）

## 命令与结果

```bash
export ANDROID_HOME=/home/shorin/tools/android
flock /tmp/skyfire-gradle.lock -c \
  'ANDROID_HOME=/home/shorin/tools/android ANDROID_SDK_ROOT=/home/shorin/tools/android ./gradlew :app:assembleRelease'
```

- `BUILD SUCCESSFUL in 1m`，`lintVitalRelease` 通过。
- 产物：`app/build/outputs/apk/release/app-release.apk`
- 大小：**6,806,946 字节 ≈ 6.81 MB（十进制）/ 6.49 MiB**
- sha256 前缀：`0e7dd1c90d95164d`
- versionCode 154 / versionName 1.10.75；minSdk 31 / targetSdk 37。
- R8 + `shrinkResources` 均开启。

## R8 修复

依赖升级到 `commons-compress 1.28.0` 后，R8 full mode 因可选编解码器缺失类失败：

```
Missing class com.github.luben.zstd.ZstdInputStream
Missing class org.tukaani.xz.XZInputStream / SingleXZInputStream / MemoryLimitException
```

Skyfire 只用 tar / gzip / bzip2 / zip，已在 `app/proguard-rules.pro` 加：

```proguard
-dontwarn com.github.luben.zstd.**
-dontwarn org.tukaani.xz.**
-dontwarn org.brotli.dec.**
```

## 签名

仓库没有 `keystore.properties`，release 回退 **debug 签名**。这个包只能用于本地测试，不能分发。

## 设备验证

- 安装 release 包成功，冷启动 916ms，进程正常，主界面完整。
- 状态卡、搜索栏、空状态「重新扫描曲库」、底栏均正常，无 R8 裁剪导致的缺类。
- **COUI 引擎复测正常**：手动截图和 `adb screencap` 都能出图；此前一次黑图是旧进程/首帧时序，不是 COUI 渲染故障。
- 激进 COUI 模式已在 COUI 下验证：状态卡改为 `CouiCard`，见 `docs/ui-audit/COUI_AGGRESSIVE.md`。
- 真机启动/卡顿数据未采集；本报告只有 release 构建与 GSI 启动结果。

## 已知限制

- release 是 debug 签名，不能发布。
- GSI 上的 COUI 黑屏待查（可能是 COUI backdrop/RenderEffect 与 GSI 的兼容问题）。
- 未接真机，未做 release 的启动耗时/内存/卡顿基线。
