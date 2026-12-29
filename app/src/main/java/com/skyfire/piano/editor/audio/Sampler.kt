package com.skyfire.piano.editor.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.skyfire.piano.editor.core.Note
import com.skyfire.piano.editor.core.Sheet
import com.skyfire.piano.editor.core.Wav
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 轻量采样器：AudioTrack + 软件混音。
 *
 * 为什么不用 SoundPool：它只支持 0.5x~2.0x 速率，移调范围不够；
 * 这里自己按 rate = 2^(semitones/12) 线性插值，任意移调都能用。
 */
/** 采样从哪来：随包的 assets、用户导入的文件、或者别的地方 */
fun interface SampleLoader {
    fun load(instrument: String, key: Int): ByteArray
}

class Sampler(private val loader: SampleLoader) {

    companion object {
        const val SR = 44100
        private const val CHUNK = 1024

        /**
         * 音符在本块内的起始帧。
         *
         * 混音块是 1024 帧 = 23.2ms，以前命中条件放宽 6ms、且 Voice 一律从块首开始出声，
         * 音符实际落点被吸到 23.2ms 网格上（误差 [-6, +17.2]ms），快速走句和装饰音
         * 对不齐谱面。改成按「音符时间 - 块起点」算块内偏移，误差只剩 <1 帧。
         */
        internal fun startFrameFor(noteTimeMs: Long, blockMs: Long): Int {
            val off = ((noteTimeMs - blockMs) * SR / 1000L).toInt()
            return off.coerceIn(0, CHUNK - 1)
        }
    }

    private class Voice(
        val data: FloatArray,
        var pos: Double,
        val rate: Double,
        val gain: Float,
        /** 第一次混音时从本块第几帧开始（之后归零） */
        var frame: Int = 0,
    )

    /**
     * 采样缓存：有界 + 线程安全。
     *
     * 以前是普通 HashMap 且无上限：preview() 在主线程、混音线程也会 sample()，
     * 并发写有损坏风险；换调性试听时每个半音 15 份 FloatArray（约 5.2MB），
     * 12 个调性可以涨到 60MB。改成 LRU 32 项（约 11MB 上限）。
     */
    private val cache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, FloatArray>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean =
                size > 32
        },
    )
    private val voices = CopyOnWriteArrayList<Voice>()
    private val mixBuf = FloatArray(CHUNK)

    @Volatile private var track: AudioTrack? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var running = false
    @Volatile var positionMs: Int = 0
        private set
    @Volatile var isPlaying: Boolean = false
        private set

    /** 上一次停下来的原因，给界面显示用 */
    @Volatile var stopReason: String? = null
        private set

    private var plan: List<Note> = emptyList()
    private var planIndex = 0
    @Volatile private var baseMs = 0          // 跳转后的基准毫秒
    @Volatile private var pendingSeek = -1    // UI 线程请求跳转
    private var semitones = 0
    private var stopWhenSilent = false

    // ---------------------------------------------------------- 采样

    fun sample(instrument: String, key: Int, semis: Int = 0): FloatArray {
        val id = "$instrument/$key/$semis"
        cache[id]?.let { return it }
        val raw = loader.load(instrument, key)
        val audio = Wav.decode(raw)
        var data = Wav.resample(audio.samples, audio.rate, SR)
        data = Wav.fade(data, SR)
        if (semis != 0) data = resampleRate(data, 2.0.pow(semis / 12.0))
        cache[id] = data
        return data
    }

    private fun resampleRate(src: FloatArray, rate: Double): FloatArray {
        if (rate == 1.0) return src
        val n = max(1, (src.size / rate).toInt())
        val out = FloatArray(n)
        for (i in 0 until n) {
            val p = i * rate
            val i0 = p.toInt()
            if (i0 >= src.size - 1) { out[i] = src.last(); continue }
            val f = (p - i0).toFloat()
            out[i] = src[i0] * (1 - f) + src[i0 + 1] * f
        }
        return out
    }

    /**
     * 预热当前调性的 15 个采样。
     *
     * 必须带 [semis]：缓存键是 instrument/key/semis，转调谱面如果只预热 semis=0，
     * 播放时全部 miss，解码（15 次 ≈ 30–50ms、10–15MB 垃圾）会落到混音线程上，
     * 而输出缓冲只有 93ms，起播首秒极易 underrun/丢音。
     */
    fun preload(instrument: String, semis: Int = 0) {
        for (k in 0..14) runCatching { sample(instrument, k, semis) }
    }

    // ---------------------------------------------------------- 播放

    /** [fromMs] > 0 时从谱面中间开始（编辑器里「从本页播放」） */
    fun play(sheet: Sheet, instrument: String = sheet.instrument, fromMs: Int = 0) {
        stop()
        // 先立住「正在播」：preload 要几十毫秒，这期间 isPlaying 还是 false，
        // 界面那边一看到 false 就当播完了 —— 表现就是「只出声、不显示播放、不翻页」
        isPlaying = true
        semitones = sheet.pitch
        preload(instrument, semitones)
        plan = sheet.notes.sortedBy { it.time }
        stopReason = null
        val start = fromMs.coerceAtLeast(0)
        planIndex = plan.indexOfFirst { it.time >= start }.let { if (it < 0) plan.size else it }
        positionMs = start
        baseMs = start
        pendingSeek = -1
        stopWhenSilent = false
        startEngine()
    }

    /** 播放中跳到某个毫秒（拖进度条）：线程里就地重排计划，不重建 AudioTrack */
    fun seek(ms: Int) {
        pendingSeek = ms.coerceAtLeast(0)
    }

    /** 单音试听（编辑时点一下）。 */
    fun preview(instrument: String, key: Int, semis: Int = 0) {
        runCatching {
            val data = sample(instrument, key, semis)
            voices.add(Voice(data, 0.0, 1.0, 0.9f))
            if (!running) { stopWhenSilent = true; startEngine() }
        }
    }

    fun stop() {
        running = false
        isPlaying = false
        voices.clear()
        val t = track
        track = null
        runCatching { t?.pause(); t?.flush(); t?.release() }
        runCatching { worker?.join(400) }
        worker = null
    }

    private fun startEngine() {
        val minBuf = AudioTrack.getMinBufferSize(
            SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = max(minBuf, CHUNK * 2 * 4)
        val at = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SR)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = at
        running = true
        isPlaying = true
        at.play()

        worker = Thread({ loop(at) }, "skystudio-mixer").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    private fun loop(at: AudioTrack) {
        val out = ShortArray(CHUNK)
        var frames = 0L
        var silentChunks = 0
        try {
            while (running) {
                val jump = pendingSeek
                if (jump >= 0) {
                    pendingSeek = -1
                    baseMs = jump
                    frames = 0L
                    voices.clear()
                    planIndex = plan.indexOfFirst { it.time >= jump }.let { if (it < 0) plan.size else it }
                }
                val ms = baseMs + frames * 1000L / SR
                positionMs = ms.toInt()
                // 把「落在本块内」的音符都排进来，按块内偏移起音；
                // 不再用 +6ms 的提前量，那只是没有块内偏移时的补偿。
                val blockEnd = ms + CHUNK * 1000L / SR
                while (planIndex < plan.size && plan[planIndex].time < blockEnd) {
                    val n = plan[planIndex]
                    val data = runCatching { sample(currentInstrument(), n.key, semitones) }.getOrNull()
                    if (data != null && data.isNotEmpty()) {
                        voices.add(Voice(data, 0.0, 1.0, 0.85f, startFrameFor(n.time.toLong(), ms)))
                    }
                    planIndex++
                }
                mixInto(out)
                val wrote = at.write(out, 0, out.size)
        if (wrote <= 0) { stopReason = "write 返回 $wrote @ ${positionMs}ms"; break }
                frames += out.size
                if (plan.isEmpty() && voices.isEmpty()) {
                    silentChunks++
                    if (stopWhenSilent && silentChunks > 8) break
                } else silentChunks = 0
                if (plan.isNotEmpty() && planIndex >= plan.size && voices.isEmpty()) {
                    stopReason = "演完 ${positionMs}ms / ${plan.size} 音符"
                    break
                }
            }
        } catch (e: Throwable) {
            stopReason = "异常 ${e::class.simpleName}: ${e.message} @ ${positionMs}ms"
        } finally {
            // 走到这儿还没原因，说明是外面 stop() 把 running 关掉的
            if (stopReason == null) {
                stopReason = "线程退出 @ ${positionMs}ms（谱面最后一个音符 ${plan.lastOrNull()?.time}ms）"
            }
            running = false
            isPlaying = false
            runCatching { at.stop() }
            if (track === at) track = null
        }
    }

    private var instrument = "Piano"
    private fun currentInstrument() = instrument

    fun setInstrument(name: String) { instrument = name }

    private fun mixInto(out: ShortArray) {
        java.util.Arrays.fill(mixBuf, 0f)
        // 不能用 iterator().remove()：voices 是 CopyOnWriteArrayList，
        // 它的迭代器不支持 remove（会抛 UnsupportedOperationException，
        // 采样一放完就整条播放线程挂掉 —— 表现就是「放一半自己停了」）。
        var dead: ArrayList<Voice>? = null
        for (v in voices) {
            val data = v.data
            var pos = v.pos
            var i = v.frame
            while (i < CHUNK && pos < data.size - 1) {
                val i0 = pos.toInt()
                val f = (pos - i0).toFloat()
                mixBuf[i] += (data[i0] * (1 - f) + data[i0 + 1] * f) * v.gain
                pos += v.rate
                i++
            }
            v.pos = pos
            v.frame = 0
            if (pos >= data.size - 1) {
                if (dead == null) dead = ArrayList()
                dead.add(v)
            }
        }
        if (dead != null) voices.removeAll(dead)
        for (i in 0 until CHUNK) {
            var s = mixBuf[i]
            if (s > 1f) s = 1f else if (s < -1f) s = -1f
            out[i] = (s * 32767f).toInt().toShort()
        }
    }
}
