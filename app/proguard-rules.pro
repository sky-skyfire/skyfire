-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class com.skyfire.piano.service.** { *; }
# 注入守护进程是被 app_process 按类名拉起来的，R8 改名/裁掉就再也起不来
-keep class com.skyfire.piano.inject.** { *; }
