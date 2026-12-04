package com.skyfire.piano.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile

data class AppIconEntry(
    val id: String,
    val name: String,
    val fileName: String,
)

data class AppIconPack(
    val id: String,
    val name: String,
    val importedAt: Long,
    val icons: List<AppIconEntry>,
)

/**
 * 自定义图标包：用户导入一个装图片的 ZIP，每张图居中裁方、缩到 512px 存进私有目录。
 *
 * Android 不允许把任意图片当 launcher 图标，所以这些图最终只能做成桌面快捷方式；
 * 存成 512px PNG 是为了预览和快捷方式都能直接拿到合适尺寸，不用每次重解码原图。
 */
object AppIconPacks {

    private const val TAG = "AppIconPacks"
    private const val DIR = "app_icons"
    private const val INDEX = "index.json"
    private const val ICON_SIZE = 512
    private const val MAX_ICONS = 64
    private const val MAX_ZIP = 64L * 1024 * 1024
    private const val MAX_ENTRY = 16L * 1024 * 1024
    private const val MAX_TOTAL = 128L * 1024 * 1024
    private const val MAX_SOURCE_DIM = 8192
    private const val MAX_SCANNED = 512
    private val imageExts = setOf("png", "webp", "jpg", "jpeg")

    /** 同一时间只允许一个导入/删除，避免 index.json 被并发写坏。 */
    private val lock = Mutex()

    suspend fun load(context: Context): List<AppIconPack> = withContext(Dispatchers.IO) {
        readIndex(context).filter { it.icons.isNotEmpty() && packDir(context, it.id).isDirectory }
    }

    suspend fun import(context: Context, uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching { importArchive(context, uri) }
                .onFailure { Log.w(TAG, "cannot import icon pack", it) }
        }
    }

    suspend fun delete(context: Context, packId: String): Result<Unit> = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching {
                val packs = readIndex(context)
                if (packs.none { it.id == packId }) return@runCatching
                writeIndex(context, packs.filterNot { it.id == packId })
                packDir(context, packId).deleteRecursively()
            }.onFailure { Log.w(TAG, "cannot delete icon pack $packId", it) }
        }
    }

    fun iconFile(context: Context, pack: AppIconPack, entry: AppIconEntry): File =
        File(packDir(context, pack.id), entry.fileName)

    suspend fun loadBitmap(context: Context, pack: AppIconPack, entry: AppIconEntry): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(iconFile(context, pack, entry).absolutePath) }
                .getOrNull()
        }

    private fun importArchive(context: Context, uri: Uri): Int {
        val tempZip = File.createTempFile("app_icon_pack_", ".zip", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("打不开这个压缩包")
            input.use { source ->
                tempZip.outputStream().use { target -> copyLimited(source, target) }
            }

            val packId = randomId()
            val dir = packDir(context, packId)
            if (!dir.mkdirs()) error("建不了图标包目录")

            val entries = ArrayList<AppIconEntry>()
            var budget = MAX_TOTAL
            try {
                ZipFile(tempZip).use { zip ->
                    var scanned = 0
                    for (entry in zip.entries()) {
                        if (entries.size >= MAX_ICONS || scanned >= MAX_SCANNED || budget <= 0) break
                        scanned++
                        if (entry.isDirectory || !isImage(entry.name)) continue
                        val bytes = zip.getInputStream(entry).use { readLimited(it, budget) } ?: continue
                        budget -= bytes.size
                        val bitmap = normalize(bytes) ?: continue
                        val iconId = randomId()
                        val fileName = "$iconId.png"
                        val file = File(dir, fileName)
                        val saved = runCatching {
                            file.outputStream().buffered().use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                            }
                        }.getOrDefault(false)
                        bitmap.recycle()
                        if (!saved) {
                            file.delete()
                            continue
                        }
                        entries += AppIconEntry(
                            id = iconId,
                            name = displayName(context, entry.name, entries.size),
                            fileName = fileName,
                        )
                    }
                }
                if (entries.isEmpty()) error("这个压缩包里没有能用的图片")
            } catch (t: Throwable) {
                runCatching { dir.deleteRecursively() }
                throw t
            }

            val pack = AppIconPack(
                id = packId,
                name = resolvePackName(context, uri),
                importedAt = System.currentTimeMillis(),
                icons = entries,
            )
            writeIndex(context, readIndex(context) + pack)
            return entries.size
        } finally {
            tempZip.delete()
        }
    }

    private fun isImage(name: String): Boolean {
        if (name.startsWith("__MACOSX/") || name.startsWith(".")) return false
        val base = name.substringAfterLast('/')
        return !base.startsWith(".") && base.substringAfterLast('.', "").lowercase(Locale.ROOT) in imageExts
    }

    private fun displayName(context: Context, entryName: String, index: Int): String {
        val base = entryName.substringAfterLast('/').substringBeforeLast('.').trim()
        return base.take(48).ifEmpty { "图标 ${index + 1}" }
    }

    private fun resolvePackName(context: Context, uri: Uri): String {
        val display = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
        return display
            ?.substringBeforeLast('.', display)
            ?.trim()
            ?.take(48)
            ?.takeIf { it.isNotEmpty() }
            ?: "自定义图标包"
    }

    /** 解码 → 居中裁方 → 缩到 512px；太大的图直接当垃圾丢掉。 */
    private fun normalize(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth > MAX_SOURCE_DIM || bounds.outHeight > MAX_SOURCE_DIM) return null

        var sample = 1
        while (bounds.outWidth / sample > ICON_SIZE * 2 || bounds.outHeight / sample > ICON_SIZE * 2) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null

        val side = minOf(decoded.width, decoded.height)
        if (side <= 0) {
            decoded.recycle()
            return null
        }
        val cropped = if (decoded.width == side && decoded.height == side) {
            decoded
        } else {
            Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
        }
        val scaled = if (side == ICON_SIZE) cropped else Bitmap.createScaledBitmap(cropped, ICON_SIZE, ICON_SIZE, true)
        if (cropped !== decoded) decoded.recycle()
        if (scaled !== cropped) cropped.recycle()
        return scaled
    }

    private fun copyLimited(input: InputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_ZIP) error("压缩包太大了")
            output.write(buffer, 0, read)
        }
    }

    private fun readLimited(input: InputStream, budget: Long): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_ENTRY || total > budget) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun randomId(): String = UUID.randomUUID().toString().replace("-", "").take(16)

    private fun root(context: Context): File = File(context.filesDir, DIR)

    private fun packDir(context: Context, id: String): File = File(root(context), id)

    private fun indexFile(context: Context): File = File(root(context), INDEX)

    private fun readIndex(context: Context): List<AppIconPack> {
        val file = indexFile(context)
        if (!file.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val iconsArray = obj.optJSONArray("icons") ?: JSONArray()
                val icons = (0 until iconsArray.length()).mapNotNull { j ->
                    val icon = iconsArray.optJSONObject(j) ?: return@mapNotNull null
                    val id = icon.optString("id")
                    val name = icon.optString("name")
                    val fileName = icon.optString("fileName")
                    if (id.isEmpty() || fileName.isEmpty()) null else AppIconEntry(id, name, fileName)
                }
                AppIconPack(
                    id = obj.optString("id"),
                    name = obj.optString("name", "自定义图标包"),
                    importedAt = obj.optLong("importedAt"),
                    icons = icons,
                )
            }
        }.getOrElse {
            Log.w(TAG, "cannot read the icon pack index", it)
            emptyList()
        }
    }

    private fun writeIndex(context: Context, packs: List<AppIconPack>) {
        val file = indexFile(context)
        file.parentFile?.mkdirs()
        val array = JSONArray()
        packs.sortedBy { it.importedAt }.forEach { pack ->
            val icons = JSONArray()
            pack.icons.forEach { icon ->
                icons.put(
                    JSONObject()
                        .put("id", icon.id)
                        .put("name", icon.name)
                        .put("fileName", icon.fileName),
                )
            }
            array.put(
                JSONObject()
                    .put("id", pack.id)
                    .put("name", pack.name)
                    .put("importedAt", pack.importedAt)
                    .put("icons", icons),
            )
        }
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(array.toString())
        if (!temp.renameTo(file)) {
            file.delete()
            if (!temp.renameTo(file)) error("写不了图标包索引")
        }
    }
}
