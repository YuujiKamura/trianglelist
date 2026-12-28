package com.jpaver.trianglelist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class SavedPhotoEntry(
    val id: String,
    val label: String,
    val thumbnail: Bitmap,
)

/**
 * 「写真から作る」で撮影した/選んだ写真をアプリ内に保存・一覧・削除するためのライブラリ。
 * 同じ写真を再撮影なしで何度でも AI へ再送信できるようにする。
 */
internal object PhotoImportLibrary {
    private const val DIR_NAME = "photo_import_library"
    private const val FILE_PREFIX = "photo_"
    private const val FILE_EXT = ".jpg"
    private const val TMP_EXT = ".tmp"
    private const val STALE_TMP_MS = 60_000L
    private const val THUMBNAIL_MAX_SIDE = 240
    private const val SAVED_JPEG_QUALITY = 95
    internal const val MAX_SAVED_PHOTOS = 50

    private val PHOTO_ID_REGEX = Regex("^photo_(\\d+)(?:_(\\d+))?\\.jpg$")
    private val lock = Any()

    /** Android Auto Backup (25MB上限) を圧迫しないよう noBackupFilesDir 配下を使う。 */
    internal fun libraryDir(context: Context): File =
        File(context.noBackupFilesDir, DIR_NAME).apply { mkdirs() }

    /**
     * 向き補正・縮小済みの Bitmap をアプリ内ライブラリへ登録する。
     * 同じ内容の写真が既に登録済みなら重複登録せず既存ファイルを返す。
     * 上限 ([MAX_SAVED_PHOTOS]) を超えた古い写真は自動で整理するが、今回登録した写真は必ず残す。
     */
    internal fun registerBitmap(
        context: Context,
        bitmap: Bitmap,
        nowMillis: Long = System.currentTimeMillis(),
    ): File = synchronized(lock) {
        val dir = libraryDir(context)
        cleanStaleTmpFiles(dir, nowMillis)
        val jpegBytes = ByteArrayOutputStream().use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, SAVED_JPEG_QUALITY, out)) { "failed to compress photo" }
            out.toByteArray()
        }
        val digest = sha256(jpegBytes)
        findDuplicate(dir, jpegBytes.size.toLong(), digest)?.let { return@synchronized it }

        val target = allocateFile(dir, nowMillis)
        val tmp = File(dir, "${target.name}$TMP_EXT")
        try {
            tmp.writeBytes(jpegBytes)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
        pruneOldPhotos(dir, keepFile = target)
        target
    }

    /** 登録済み写真（既に向き補正・縮小済み）をそのまま Bitmap として読み込む。 */
    internal fun decodeFullBitmap(file: File): Bitmap =
        checkNotNull(file.inputStream().use { BitmapFactory.decodeStream(it) }) { "not an image" }

    /** 登録済み写真を新しい順で返す。壊れたファイルは自動削除して上限枠を圧迫しない。 */
    internal fun loadSavedEntries(context: Context): List<SavedPhotoEntry> = synchronized(lock) {
        val dir = File(context.noBackupFilesDir, DIR_NAME)
        if (!dir.isDirectory) return emptyList()
        cleanStaleTmpFiles(dir, System.currentTimeMillis())
        val formatter = SimpleDateFormat("MM/dd HH:mm:ss", Locale.getDefault())
        val files = listPhotoFilesDescending(dir)
        files.mapNotNull { file ->
            val thumb = decodeThumbnail(file)
            if (thumb == null) {
                file.delete()
                return@mapNotNull null
            }
            SavedPhotoEntry(
                id = file.name,
                label = formatLabel(file, formatter),
                thumbnail = thumb,
            )
        }
    }

    /** ID に対応する実ファイルを取得する（不正なパスや形式は null）。 */
    internal fun fileFor(context: Context, id: String): File? {
        if (!isValidPhotoId(id)) return null
        val file = File(File(context.noBackupFilesDir, DIR_NAME), id)
        return file.takeIf { it.isFile }
    }

    /** 登録済み写真を 1 件削除する。 */
    internal fun delete(context: Context, id: String): Boolean = synchronized(lock) {
        val file = fileFor(context, id) ?: return false
        file.delete()
    }

    internal fun count(context: Context): Int = synchronized(lock) {
        val dir = File(context.noBackupFilesDir, DIR_NAME)
        if (!dir.isDirectory) return 0
        listPhotoFilesDescending(dir).size
    }

    internal fun isValidPhotoId(id: String): Boolean =
        File(id).name == id && PHOTO_ID_REGEX.matches(id)

    private fun listPhotoFilesDescending(dir: File): List<File> =
        dir.listFiles { f -> f.isFile && isValidPhotoId(f.name) }
            .orEmpty()
            .sortedWith(
                compareByDescending<File> { parseTimestamp(it.name) ?: it.lastModified() }
                    .thenByDescending { parseSeq(it.name) },
            )

    private fun allocateFile(dir: File, nowMillis: Long): File {
        val base = File(dir, "$FILE_PREFIX$nowMillis$FILE_EXT")
        if (!base.exists()) return base
        var seq = 1
        while (true) {
            val candidate = File(dir, "${FILE_PREFIX}${nowMillis}_${seq}$FILE_EXT")
            if (!candidate.exists()) return candidate
            seq++
        }
    }

    private fun pruneOldPhotos(dir: File, keepFile: File) {
        val files = listPhotoFilesDescending(dir)
        if (files.size <= MAX_SAVED_PHOTOS) return
        var excess = files.size - MAX_SAVED_PHOTOS
        for (candidate in files.asReversed()) {
            if (excess <= 0) break
            if (candidate.name == keepFile.name) continue
            if (candidate.delete()) excess--
        }
    }

    private fun cleanStaleTmpFiles(dir: File, nowMillis: Long) {
        dir.listFiles { f -> f.isFile && f.name.endsWith(TMP_EXT) }
            .orEmpty()
            .filter { nowMillis - it.lastModified() >= STALE_TMP_MS }
            .forEach { it.delete() }
    }

    private fun parseTimestamp(name: String): Long? =
        PHOTO_ID_REGEX.matchEntire(name)?.groupValues?.getOrNull(1)?.toLongOrNull()

    private fun parseSeq(name: String): Int =
        PHOTO_ID_REGEX.matchEntire(name)?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0

    private fun formatLabel(file: File, formatter: SimpleDateFormat): String {
        val ts = parseTimestamp(file.name) ?: file.lastModified()
        return formatter.format(Date(ts))
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun findDuplicate(dir: File, byteLength: Long, targetDigest: ByteArray): File? {
        for (existing in listPhotoFilesDescending(dir)) {
            if (existing.length() != byteLength) continue
            val existingDigest = runCatching { sha256(existing.readBytes()) }.getOrNull() ?: continue
            if (existingDigest.contentEquals(targetDigest)) return existing
        }
        return null
    }

    private fun decodeThumbnail(file: File): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        file.inputStream().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val options = BitmapFactory.Options().apply {
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= THUMBNAIL_MAX_SIDE) {
                sample *= 2
            }
            inSampleSize = sample
        }
        file.inputStream().use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull()
}
