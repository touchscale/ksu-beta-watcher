package com.ksu.betawatch.util

import android.content.ContentValues
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.InputStream

/**
 * 把文件保存到公共 Download/<subdir>/。Android 10+ 用 MediaStore（无需存储权限），
 * 10 以下用公共下载目录（需 WRITE_EXTERNAL_STORAGE）。返回可用于删除的 URI。
 */
object DownloadStore {

    fun saveToDownloads(context: Context, subdir: String, fileName: String, input: InputStream): Uri? {
        val sub = subdir.trim().trim('/').ifBlank { "KSU" }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.RELATIVE_PATH, "Download/$sub/")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                val ok = resolver.openOutputStream(uri)?.use { out -> input.use { it.copyTo(out) } } != null
                if (!ok) {
                    resolver.delete(uri, null, null)
                    return null
                }
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                    null, null
                )
                uri
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), sub
                )
                dir.mkdirs()
                val f = File(dir, fileName)
                f.outputStream().use { out -> input.use { it.copyTo(out) } }
                Uri.fromFile(f)
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 本应用更新包安装完成后，删除 Download/<subdir>/ 下残留的 KSUBetaWatcher-*.apk。 */
    fun deleteAppUpdateFiles(context: Context, subdir: String): Int {
        val sub = subdir.trim().trim('/').ifBlank { "KSU" }
        var deleted = 0
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val cols = arrayOf(MediaStore.MediaColumns._ID)
                val sel = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND " +
                    "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
                val args = arrayOf("Download/$sub/%", "KSUBetaWatcher-%.apk")
                resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cols, sel, args, null)?.use { c ->
                    while (c.moveToNext()) {
                        val uri = ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)
                        )
                        if (resolver.delete(uri, null, null) > 0) deleted++
                    }
                }
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), sub
                )
                dir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("KSUBetaWatcher-") && f.name.endsWith(".apk", true)) {
                        if (f.delete()) deleted++
                    }
                }
            }
        } catch (e: Exception) {
        }
        return deleted
    }

    fun delete(context: Context, uri: Uri?): Boolean {
        if (uri == null) return false
        return try {
            if (uri.scheme == "content") {
                context.contentResolver.delete(uri, null, null) > 0
            } else {
                val p = uri.path ?: return false
                File(p).delete()
            }
        } catch (e: Exception) {
            false
        }
    }
}
