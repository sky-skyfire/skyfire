package com.skyfire.piano.platform

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 曲库扫描进度。
 *
 * 数据被清掉之后第一次扫描要把目录里每首谱都读一遍、解析一遍（一万多首时是几十秒），
 * 之前界面只有一句「正在读取乐谱目录…」，看着像卡死。这里把进度露出来：
 * 主界面和悬浮面板都直接读这个单例。
 *
 * 写入发生在 IO 线程（扫描是并行的），Compose 的 snapshot 写入本身是线程安全的，
 * 重组仍在主线程发生。
 */
object ScanProgress {

    /** 正在扫描 */
    var running by mutableStateOf(false)
        private set

    /** 已经处理的文件数（缓存命中 + 新解析） */
    var done by mutableIntStateOf(0)
        private set

    /** 这轮要处理的文件总数 */
    var total by mutableIntStateOf(0)
        private set

    val fraction: Float
        get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)

    fun begin(total: Int) {
        this.total = total
        done = 0
        running = total > 0
    }

    fun tick(done: Int) {
        this.done = done.coerceIn(0, total)
    }

    /** 扫描结束（成功、失败都调），进度条随之消失 */
    fun end() {
        running = false
        done = 0
        total = 0
    }
}
