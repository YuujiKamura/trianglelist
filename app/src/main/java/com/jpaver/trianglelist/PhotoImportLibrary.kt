package com.jpaver.trianglelist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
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
    private const val THUMBNAIL_MAX_SIDE = 240
    internal const val MAX_SAVED_PHOTOS = 50

    internal fun libraryDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { mkdirs() }

    /**
     * 向き補正・縮小済みの Bitmap をアプリ内ライブラリへ登録する。
     * 上限 ([MAX_SAVED_PHOTOS]) を超えた古い写真は自動で整理する。
     */
    internal fun registerBitmap(
        context: Context,
        bitmap: Bitmap,
        nowMillis: Long = System.currentTimeMillis(),
    ): File {
        val dir = libraryDir(context)
        val target = allocateFile(dir, nowMillis)
        val tmp = File(dir, "${target.name}.tmp")
        try {
            tmp.outputStream().use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) { "failed to compress photo" }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
        pruneOldPhotos(dir)
        return target
    }

    /** 登録済み写真を新しい順で返す。壊れたファイルはスキップする。 */
    internal fun loadSavedEntries(context: Context): List<SavedPhotoEntry> {
        val dir = File(context.filesDir, DIR_NAME)
        if (!dir.isDirectory) return emptyList()
        val files = listPhotoFilesDescending(dir)
        return files.mapNotNull { file ->
            val thumb = decodeThumbnail(file) ?: return@mapNotNull null
            SavedPhotoEntry(
                id = file.name,
                label = formatLabel(file),
                thumbnail = thumb,
            )
        }
    }

    /** ID に対応する実ファイルを取得する（不正なパスは null）。 */
    internal fun fileFor(context: Context, id: String): File? {
        if (!isValidPhotoId(id)) return null
        val file = File(File(context.filesDir, DIR_NAME), id)
        return file.takeIf { it.isFile }
    }

    /** 登録済み写真を 1 件削除する。 */
    internal fun delete(context: Context, id: String): Boolean {
        val file = fileFor(context, id) ?: return false
        return file.delete()
    }

    internal fun count(context: Context): Int {
        val dir = File(context.filesDir, DIR_NAME)
        if (!dir.isDirectory) return 0
        return listPhotoFilesDescending(dir).size
    }

    private fun isValidPhotoId(id: String): Boolean =
        id.startsWith(FILE_PREFIX) && id.endsWith(FILE_EXT) && File(id).name == id

    private fun listPhotoFilesDescending(dir: File): List<File> =
        dir.listFiles { f -> f.isFile && isValidPhotoId(f.name) }
            .orEmpty()
            .sortedWith(compareByDescending<File> { parseTimestamp(it.name) ?: it.lastModified() }.thenByDescending { it.name })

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

    private fun pruneOldPhotos(dir: File) {
        val files = listPhotoFilesDescending(dir)
        if (files.size <= MAX_SAVED_PHOTOS) return
        files.drop(MAX_SAVED_PHOTOS).forEach { it.delete() }
    }

    private fun parseTimestamp(name: String): Long? {
        if (!isValidPhotoId(name)) return null
        val body = name.removePrefix(FILE_PREFIX).removeSuffix(FILE_EXT)
        val millisPart = body.substringBefore('_')
        return millisPart.toLongOrNull()
    }

    private fun formatLabel(file: File): String {
        val ts = parseTimestamp(file.name) ?: file.lastModified()
        return SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(ts))
    }

    private fun decodeThumbnail(file: File): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val options = BitmapFactory.Options().apply {
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= THUMBNAIL_MAX_SIDE) {
                sample *= 2
            }
            inSampleSize = sample
        }
        BitmapFactory.decodeFile(file.path, options)
    }.getOrNull()
}
