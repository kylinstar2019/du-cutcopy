package com.a3.teleprompter.shared

import com.tencent.kuikly.core.module.Module
import com.tencent.kuikly.core.nvi.serialization.json.JSONArray
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject

/** 一个已录制的片段 */
class Segment(val path: String, val durationMs: Int, val thumbnailPath: String) {
  /** 列表里显示的时长，如「3秒」 */
  val durationText: String
    get() = "${((durationMs + 500) / 1000).coerceAtLeast(1)}秒"
}

/**
 * 原生相机能力的 Kuikly 侧封装。方法名、参数名、回调字段名都以《原生扩展契约》为准，
 * 入参统一用 JSON 对象传递，回调参数是一个 JSON 对象
 */
class TeleprompterCameraModule : Module() {
  override fun moduleName(): String = MODULE_NAME

  /** 申请相机和麦克风权限 */
  fun requestPermissions(callback: (granted: Boolean) -> Unit) {
    toNative(methodName = "requestPermissions", param = null, callback = { data ->
      callback(data?.optBoolean("granted") == true)
    })
  }

  /** 启动预览，[front] 为真用前置摄像头 */
  fun startPreview(front: Boolean, ratioIndex: Int, callback: (result: Boolean) -> Unit) {
    callForResult(
      "startPreview",
      JSONObject().apply {
        put("front", front)
        put("ratioIndex", ratioIndex)
      },
      callback
    )
  }

  fun switchCamera(front: Boolean, callback: (result: Boolean) -> Unit) {
    callForResult("switchCamera", JSONObject().apply { put("front", front) }, callback)
  }

  /** 切换画幅，[ratioIndex] 的取值见契约 */
  fun setAspectRatio(ratioIndex: Int, callback: (result: Boolean) -> Unit) {
    callForResult("setAspectRatio", JSONObject().apply { put("ratioIndex", ratioIndex) }, callback)
  }

  /**
   * 变焦，[ratio] 1.0 为不变焦。录制页的捏合变焦由原生 View 内部完成（契约 1 节），
   * 此入口保留给有其他变焦来源的调用方
   */
  fun setZoom(ratio: Float) {
    toNative(methodName = "setZoom", param = JSONObject().apply { put("ratio", ratio) })
  }

  /** 点击对焦，坐标 0 ~ 100，相对预览画面 */
  fun focus(xPercent: Float, yPercent: Float) {
    toNative(
      methodName = "focus",
      param = JSONObject().apply {
        put("xPercent", xPercent)
        put("yPercent", yPercent)
      }
    )
  }

  fun startRecording(callback: (result: Boolean) -> Unit) {
    callForResult("startRecording", null, callback)
  }

  /** 停止录制，等文件落盘后才回调；不足 500 毫秒的片段回调 result=false */
  fun stopRecording(callback: (result: Boolean, path: String, durationMs: Int, thumbnailPath: String) -> Unit) {
    toNative(methodName = "stopRecording", param = null, callback = { data ->
      val path = data?.optString("path") ?: ""
      // 契约没有约定缩略图字段：回调里带了就用，没带就按「与片段同名、后缀 .jpg」推算
      val thumbnailPath = data?.optString("thumbnailPath")?.takeIf { thumbnail -> thumbnail.isNotEmpty() }
        ?: path.substringBeforeLast('.') + ".jpg"
      callback(data?.optBoolean("result") == true, path, data?.optInt("durationMs") ?: 0, thumbnailPath)
    })
  }

  /** 读取当前会话已保存的片段，按录制先后 */
  fun listSegments(callback: (segments: List<Segment>) -> Unit) {
    toNative(methodName = "listSegments", param = null, callback = { data ->
      val items = data?.optJSONArray("segments")
      val segments = mutableListOf<Segment>()
      if (items != null) {
        // 每一项的格式是「路径\t时长毫秒\t缩略图路径」
        for (index in 0 until items.length()) {
          val fields = (items.optString(index) ?: "").split('\t')
          if (fields.size == 3) {
            segments.add(Segment(fields[0], fields[1].toIntOrNull() ?: 0, fields[2]))
          }
        }
      }
      callback(segments)
    })
  }

  /** 删除片段文件与缩略图 */
  fun deleteSegment(path: String, callback: (result: Boolean) -> Unit) {
    callForResult("deleteSegment", JSONObject().apply { put("path", path) }, callback)
  }

  /** 保存到相册：单段直接写入，多段先拼接 */
  fun saveToGallery(paths: List<String>, callback: (success: Boolean, count: Int) -> Unit) {
    val param = JSONObject().apply {
      put("paths", JSONArray().apply {
        paths.forEach { put(it) }
      })
    }
    toNative(methodName = "saveToGallery", param = param, callback = { data ->
      callback(data?.optBoolean("success") == true, data?.optInt("count") ?: 0)
    })
  }

  /** 调用回调里只有 result 一个字段的方法 */
  private fun callForResult(methodName: String, param: Any?, callback: (Boolean) -> Unit) {
    toNative(methodName = methodName, param = param, callback = { data ->
      callback(data?.optBoolean("result") == true)
    })
  }

  companion object {
    const val MODULE_NAME = "TeleprompterCameraModule"
  }
}
