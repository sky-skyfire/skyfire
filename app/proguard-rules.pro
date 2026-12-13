-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class com.skyfire.piano.service.** { *; }
# 注入守护进程是被 app_process 按类名拉起来的，R8 改名/裁掉就再也起不来
-keep class com.skyfire.piano.inject.** { *; }

# commons-compress 的可选编解码器（zstd/xz/brotli）没有随包引入；
# Skyfire 只用 tar / gzip / bzip2 / zip，R8 对缺失的可选类只需要 dontwarn。
-dontwarn com.github.luben.zstd.**
-dontwarn org.tukaani.xz.**
-dontwarn org.brotli.dec.**
