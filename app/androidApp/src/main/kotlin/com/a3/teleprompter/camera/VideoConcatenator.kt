package com.a3.teleprompter.camera

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

// 提取器没有声明单帧最大输入时的缓冲区大小
private const val DEFAULT_MAX_INPUT_SIZE = 1024 * 1024
private val CODEC_CONFIG_KEYS = listOf("csd-0", "csd-1")

/**
 * 用 MediaExtractor + MediaMuxer 直接搬运样本拼接多段视频，不重新编码。
 * 只有各段的轨道和编码参数完全一致时才能这样拼接，任何一段对不上都返回 false，由调用方退化处理。
 * 必须在后台线程调用。
 */
internal object VideoConcatenator {
  private const val TAG = "TeleprompterCamera"

  /** 复用器里一个轨道的信息，用于和后续片段的轨道做匹配 */
  private class MuxerTrack(val trackIndex: Int, val format: MediaFormat)

  fun concat(sourcePaths: List<String>, outputFile: File): Boolean {
    if (sourcePaths.isEmpty()) {
      return false
    }
    var muxer: MediaMuxer? = null
    var extractor: MediaExtractor? = null
    return try {
      muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val muxerTracks = mutableListOf<MuxerTrack>()
      var baseTimeUs = 0L

      // 第一段负责在复用器里登记轨道，必须在 start 之前完成
      extractor = openExtractor(sourcePaths.first())
      val trackMap = registerTracks(extractor, muxer, muxerTracks)
      muxer.start()
      baseTimeUs = writeSamples(extractor, muxer, trackMap, baseTimeUs)
      extractor.release()
      extractor = null

      for (path in sourcePaths.drop(1)) {
        extractor = openExtractor(path)
        val nextTrackMap = matchTracks(extractor, muxerTracks)
        baseTimeUs += writeSamples(extractor, muxer, nextTrackMap, baseTimeUs)
        extractor.release()
        extractor = null
      }

      muxer.stop()
      true
    } catch (e: Exception) {
      Log.w(TAG, "拼接片段失败: ${e.message}")
      outputFile.delete()
      false
    } finally {
      extractor?.release()
      muxer?.release()
    }
  }

  private fun openExtractor(path: String): MediaExtractor {
    return MediaExtractor().apply { setDataSource(path) }
  }

  /** 把第一段的音视频轨道加入复用器，返回「提取器轨道下标 -> 复用器轨道下标」的映射 */
  private fun registerTracks(extractor: MediaExtractor, muxer: MediaMuxer, muxerTracks: MutableList<MuxerTrack>): IntArray {
    val trackMap = IntArray(extractor.trackCount) { -1 }
    for (trackIndex in 0 until extractor.trackCount) {
      val format = extractor.getTrackFormat(trackIndex)
      if (!isMediaTrack(format)) {
        continue
      }
      trackMap[trackIndex] = muxer.addTrack(format)
      muxerTracks.add(MuxerTrack(trackMap[trackIndex], format))
      extractor.selectTrack(trackIndex)
    }
    if (muxerTracks.isEmpty()) {
      throw IOException("没有可拼接的音视频轨道")
    }
    return trackMap
  }

  /** 后续片段的轨道必须与第一段一一对应，否则无法直接拼接 */
  private fun matchTracks(extractor: MediaExtractor, muxerTracks: List<MuxerTrack>): IntArray {
    val trackMap = IntArray(extractor.trackCount) { -1 }
    var matchedCount = 0
    for (trackIndex in 0 until extractor.trackCount) {
      val format = extractor.getTrackFormat(trackIndex)
      if (!isMediaTrack(format)) {
        continue
      }
      val muxerTrack = muxerTracks.firstOrNull { isSameTrack(format, it.format) }
        ?: throw IOException("片段的轨道参数与第一段不一致: ${format.getString(MediaFormat.KEY_MIME)}")
      trackMap[trackIndex] = muxerTrack.trackIndex
      matchedCount++
      extractor.selectTrack(trackIndex)
    }
    if (matchedCount != muxerTracks.size) {
      throw IOException("片段的轨道数量与第一段不一致")
    }
    return trackMap
  }

  private fun isMediaTrack(format: MediaFormat): Boolean {
    val mime = format.getString(MediaFormat.KEY_MIME) ?: return false
    return mime.startsWith("video/") || mime.startsWith("audio/")
  }

  /** 编码参数一致才能复用样本：编码类型、视频尺寸、编码器私有配置数据都要相同 */
  private fun isSameTrack(a: MediaFormat, b: MediaFormat): Boolean {
    if (a.getString(MediaFormat.KEY_MIME) != b.getString(MediaFormat.KEY_MIME)) {
      return false
    }
    if (a.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
      if (a.getInteger(MediaFormat.KEY_WIDTH) != b.getInteger(MediaFormat.KEY_WIDTH) ||
        a.getInteger(MediaFormat.KEY_HEIGHT) != b.getInteger(MediaFormat.KEY_HEIGHT)
      ) {
        return false
      }
    }
    for (key in CODEC_CONFIG_KEYS) {
      val configA = codecConfigOf(a, key)
      val configB = codecConfigOf(b, key)
      if (configA == null || configB == null) {
        if (configA != configB) {
          return false
        }
      } else if (!configA.contentEquals(configB)) {
        return false
      }
    }
    return true
  }

  /** 取出编码器私有配置数据的副本，比较时不受缓冲区位置影响 */
  private fun codecConfigOf(format: MediaFormat, key: String): ByteArray? {
    val buffer = format.getByteBuffer(key) ?: return null
    // duplicate() 返回 ByteBuffer；rewind() 返回的是父类 Buffer，会丢掉 get()
    val copy = buffer.duplicate()
    copy.rewind()
    val bytes = ByteArray(copy.remaining())
    copy.get(bytes)
    return bytes
  }

  /** 写入一段的全部样本，返回该片段的时长（微秒） */
  private fun writeSamples(extractor: MediaExtractor, muxer: MediaMuxer, trackMap: IntArray, baseTimeUs: Long): Long {
    val bufferInfo = MediaCodec.BufferInfo()
    val buffer = ByteBuffer.allocate(maxInputSize(extractor, trackMap))
    var firstTimeUs = -1L
    var lastTimeUs = 0L
    while (true) {
      val trackIndex = extractor.sampleTrackIndex
      if (trackIndex < 0) {
        break
      }
      val sampleSize = extractor.readSampleData(buffer, 0)
      if (sampleSize < 0) {
        break
      }
      val sampleTimeUs = extractor.sampleTime
      if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) {
        throw IOException("不支持加密的媒体样本")
      }
      val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
        MediaCodec.BUFFER_FLAG_KEY_FRAME
      } else {
        0
      }
      bufferInfo.set(0, sampleSize, sampleTimeUs + baseTimeUs, flags)
      muxer.writeSampleData(trackMap[trackIndex], buffer, bufferInfo)
      if (firstTimeUs < 0) {
        firstTimeUs = sampleTimeUs
      }
      lastTimeUs = maxOf(lastTimeUs, sampleTimeUs)
      extractor.advance()
    }
    // 轨道时长比「首尾样本时间差」准确，取不到时再退到时间差
    val trackDurationUs = (trackMap.indices)
      .filter { trackMap[it] >= 0 }
      .mapNotNull { trackIndex ->
        val format = extractor.getTrackFormat(trackIndex)
        if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else null
      }
      .maxOrNull() ?: 0L
    return if (trackDurationUs > 0) trackDurationUs else lastTimeUs - firstTimeUs
  }

  private fun maxInputSize(extractor: MediaExtractor, trackMap: IntArray): Int {
    val declaredSize = (trackMap.indices)
      .filter { trackMap[it] >= 0 }
      .mapNotNull { trackIndex ->
        val format = extractor.getTrackFormat(trackIndex)
        if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else null
      }
      .maxOrNull() ?: 0
    return maxOf(DEFAULT_MAX_INPUT_SIZE, declaredSize)
  }
}
