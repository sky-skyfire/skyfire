package com.skyfire.piano.data

/** 云引擎的日志口：纯 JVM 模块不依赖 Android；App 启动时把 sink 接到 Logx。 */
object CloudLog {
    @Volatile
    var sink: (String, String) -> Unit = { _, _ -> }

    fun log(tag: String, message: String) = sink(tag, message)
}
