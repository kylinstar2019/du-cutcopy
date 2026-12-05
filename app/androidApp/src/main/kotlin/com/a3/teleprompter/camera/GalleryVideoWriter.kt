package com.a3.teleprompter.camera

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore.Video.Media
import android.util.Log
import java.io.File

/**
 * 把视频文件写入系统媒体库（Movies 目录）。
 * Android 10 起应用写入自己创建的媒体项不需要存储权限；Android 9 及以下需要 WRITE_EXTERNAL_STORAGE。
 * 必须在后台线程调用。
 */
internal object GalleryVideoWriter {
  private const val TAG = "TeleprompterCamera"
  private const val MIME_TYPE_MP4 = "video/mp4"

  fun write(context: Context, source: File, fileName: String): Boolean {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
      put(Media.DISPLAY_NAME, fileName)
      put(Media.MIME_TYPE, MIME_TYPE_MP4)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      values.put(Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Teleprompter")
      values.put(Media.IS_PENDING, 1)
    } else {
      val legacyDirectory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
      if (!legacyDirectory.exists() && !legacyDirectory.mkdirs()) {
        return false
      }
      values.put(Media.DATA, File(legacyDirectory, fileName).absolutePath)
    }

    val uri = resolver.insert(Media.EXTERNAL_CONTENT_URI, values) ?: return false
    val isWritten = try {
      resolver.openOutputStream(uri)?.use { output ->
        source.inputStream().use { input -> input.copyTo(output) }
      } != null
    } catch (e: Exception) {
      Log.w(TAG, "写入媒体库失败: ${e.message}")
      false
    }
    if (!isWritten) {
      resolver.delete(uri, null, null)
      return false
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      values.clear()
      values.put(Media.IS_PENDING, 0)
      resolver.update(uri, values, null, null)
    }
    return true
  }
}
