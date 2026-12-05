package com.a3.teleprompter.camera

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.FileOutputStream

// 缩略图最长边的像素上限，避免片段列表占用过多内存
private const val THUMBNAIL_MAX_EDGE = 480
private const val THUMBNAIL_JPEG_QUALITY = 80

/**
 * 为视频文件生成 JPEG 缩略图。
 * 取中间位置的关键帧，避开部分编码器首帧发黑的情况。
 * 必须在后台线程调用。
 */
internal fun createVideoThumbnail(videoPath: String, thumbnailPath: String): Boolean {
  val retriever = MediaMetadataRetriever()
  return try {
    retriever.setDataSource(videoPath)
    val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    // getFrameAtTime 的单位是微秒
    val frame = retriever.getFrameAtTime(durationMs * 500, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
      ?: retriever.getFrameAtTime()
    if (frame == null) {
      false
    } else {
      writeThumbnail(frame, thumbnailPath)
    }
  } catch (e: Exception) {
    false
  } finally {
    retriever.release()
  }
}

private fun writeThumbnail(frame: Bitmap, thumbnailPath: String): Boolean {
  val scale = minOf(1f, THUMBNAIL_MAX_EDGE.toFloat() / maxOf(frame.width, frame.height))
  val thumbnail = if (scale < 1f) {
    Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt(), (frame.height * scale).toInt(), true)
  } else {
    frame
  }
  return try {
    FileOutputStream(thumbnailPath).use { output ->
      thumbnail.compress(Bitmap.CompressFormat.JPEG, THUMBNAIL_JPEG_QUALITY, output)
    }
  } catch (e: Exception) {
    false
  } finally {
    if (thumbnail !== frame) {
      thumbnail.recycle()
    }
    frame.recycle()
  }
}
