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
- 大小：**4,390,254 字节 ≈ 4.39 MB（十进制）/ 4.19 MiB**（dex 压缩 + release 签名后；压缩前 6.81 MB）
- sha256 前缀：`cdcb3b23d2279091`
- versionCode 154 / versionName 1.10.75；minSdk 31 / targetSdk 37。
- R8 + `shrinkResources` 均开启；`classes.dex` 用 `dex.useLegacyPackaging = !debugOnlyBuild`（release 压缩，debug 不压）。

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

## dex 压缩

`classes.dex` 原来以 Stored 方式打包（4.76 MB）。按 `docs/audit/APK_SIZE.md` §4.1 的实测结论，在 `app/build.gradle.kts` 加：

```kotlin
packaging {
    dex.useLegacyPackaging = true
}
```

结果：`classes.dex` 变成 `Defl:N 2,324,215`，APK **6,806,946 → 4,390,254 字节（−2.42 MB / −35.5%）**。
debug 包不压缩（16 dex + 无 dexopt，压了冷启动 3.3s→3.9s），release 才压；debug 冷启动 3.1s（I18n 懒加载后），release 实测 3 次 580 / 618 / 579 ms，中位数 **580ms**（同代码 debug-signed 包；签名块只增加约 2.8KB，不影响运行时）。

## 签名

release 现在用本地 keystore 签名：

- `keystore/skyfire-release.jks`：RSA 4096，alias `skyfire`，有效期 10000 天
- `keystore.properties`：`chmod 600`，已加入 `.gitignore`（不进版本库）
- `apksigner verify --print-certs`：`CN=Skyfire, OU=Mobile, O=Skyfire, L=Shanghai, ST=Shanghai, C=CN`
- 证书 SHA-256：`77033eadfae55ea8ba74ea50fc2b1095573ab21c3a2baab27942e5cb74495816`

**keystore 和密码文件必须备份**；丢失后无法覆盖安装/更新已发布的包。
已安装的 debug 签名包不能直接升级到 release 签名包，需要先卸载（会清应用数据）。

## 设备验证

- 安装 release 包成功，冷启动 3 次 580 / 618 / 579 ms，中位数 **580ms**，进程正常，主界面完整。
- 状态卡、搜索栏、空状态「重新扫描曲库」、底栏均正常，无 R8 裁剪导致的缺类。
- **COUI 引擎复测正常**：手动截图和 `adb screencap` 都能出图；此前一次黑图是旧进程/首帧时序，不是 COUI 渲染故障。
- 激进 COUI 模式已在 COUI 下验证：状态卡改为 `CouiCard`，见 `docs/ui-audit/COUI_AGGRESSIVE.md`。
- 真机启动/卡顿数据未采集；本报告只有 release 构建与 GSI 启动结果。

## 已知限制

- release 已用本地 keystore 签名，可侧载分发；keystore 必须备份。
- 未接真机，未做 release 的启动耗时/内存/卡顿基线。
