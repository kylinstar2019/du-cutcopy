package com.a3.teleprompter.camera

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.a3.teleprompter.TeleprompterActivity
import com.tencent.kuikly.core.render.android.export.KuiklyRenderBaseModule
import com.tencent.kuikly.core.render.android.export.KuiklyRenderCallback

private const val TAG = "TeleprompterCamera"

private val mainHandler = Handler(Looper.getMainLooper())

/** Kuikly 的异步 Module 调用在主线程，同步调用在 Kuikly 线程；相机状态统一在主线程访问 */
private inline fun runOnMain(crossinline block: () -> Unit) {
  if (Looper.myLooper() == Looper.getMainLooper()) {
    block()
  } else {
    mainHandler.post { block() }
  }
}

/**
 * 提词器相机 Module，方法名、参数名和回调字段名以《原生扩展契约》为准。
 * 入参支持具名参数的 JSON 字符串，或按契约参数顺序排列的基本类型数组。
 * 每个带回调的方法都保证恰好回调一次，失败时回调用 false 或空值表示。
 */
internal class TeleprompterCameraModule : KuiklyRenderBaseModule() {

  override fun call(method: String, params: Any?, callback: KuiklyRenderCallback?): Any? {
    when (params) {
      is Array<*> -> {
        dispatch(method, ModuleParams.fromOrderedArgs(params.toList()), callback)
        return null
      }

      is List<*> -> {
        dispatch(method, ModuleParams.fromOrderedArgs(params), callback)
        return null
      }

      // JVM 模式下 core 侧的 JSONObject 会原样传进来，基类对非 String 参数是静默丢弃，必须在此转成 JSON 文本
      is com.tencent.kuikly.core.nvi.serialization.json.JSONObject -> {
        dispatch(method, ModuleParams.fromJson(params.toString()), callback)
        return null
      }

      else -> return super.call(method, params, callback)
    }
  }

  override fun call(method: String, params: String?, callback: KuiklyRenderCallback?): Any? {
    dispatch(method, ModuleParams.fromJson(params), callback)
    return null
  }

  private fun dispatch(method: String, params: ModuleParams, callback: KuiklyRenderCallback?) {
    runOnMain {
      val controller = (activity as? TeleprompterActivity)?.cameraController
      val reply = controller?.createReply(callback, getFailureResult(method))
      if (controller == null || reply == null) {
        callback?.invoke(getFailureResult(method))
        return@runOnMain
      }
      when (method) {
        METHOD_REQUEST_PERMISSIONS -> controller.requestPermissions(reply)
        METHOD_START_PREVIEW -> controller.startPreview(
          params.readBoolean("front", 0, true),
          params.readInt("ratioIndex", 1, DEFAULT_RATIO_INDEX),
          reply
        )
        METHOD_SWITCH_CAMERA -> controller.switchCamera(params.readBoolean("front", 0, true), reply)
        METHOD_SET_ASPECT_RATIO -> controller.setAspectRatio(params.readInt("ratioIndex", 0, DEFAULT_RATIO_INDEX), reply)
        METHOD_SET_ZOOM -> {
          controller.setZoom(params.readFloat("ratio", 0, 1f))
          reply.reply(mapOf("result" to true))
        }
        METHOD_FOCUS -> {
          controller.focus(
            params.readFloat("xPercent", 0, 50f).coerceIn(0f, 100f),
            params.readFloat("yPercent", 1, 50f).coerceIn(0f, 100f)
          )
          reply.reply(mapOf("result" to true))
        }
        METHOD_START_RECORDING -> controller.startRecording(reply)
        METHOD_STOP_RECORDING -> controller.stopRecording(reply)
        METHOD_LIST_SEGMENTS -> controller.listSegments(reply)
        METHOD_DELETE_SEGMENT -> controller.deleteSegment(params.readString("path", 0), reply)
        METHOD_SAVE_TO_GALLERY -> controller.saveToGallery(params.readStringList("paths", 0), reply)
        else -> {
          Log.w(TAG, "未知的 Module 方法: $method")
          reply.replyFailure()
        }
      }
    }
  }

  /** 各方法失败时的回调内容，字段与契约一致 */
  private fun getFailureResult(method: String): Map<String, Any> {
    return when (method) {
      METHOD_REQUEST_PERMISSIONS -> mapOf("granted" to false)
      METHOD_LIST_SEGMENTS -> mapOf("segments" to emptyList<String>())
      METHOD_SAVE_TO_GALLERY -> mapOf("success" to false, "count" to 0)
      METHOD_STOP_RECORDING -> mapOf("result" to false, "path" to "", "durationMs" to 0)
      else -> mapOf("result" to false)
    }
  }

  companion object {
    const val MODULE_NAME = "TeleprompterCameraModule"

    private const val METHOD_REQUEST_PERMISSIONS = "requestPermissions"
    private const val METHOD_START_PREVIEW = "startPreview"
    private const val METHOD_SWITCH_CAMERA = "switchCamera"
    private const val METHOD_SET_ASPECT_RATIO = "setAspectRatio"
    private const val METHOD_SET_ZOOM = "setZoom"
    private const val METHOD_FOCUS = "focus"
    private const val METHOD_START_RECORDING = "startRecording"
    private const val METHOD_STOP_RECORDING = "stopRecording"
    private const val METHOD_LIST_SEGMENTS = "listSegments"
    private const val METHOD_DELETE_SEGMENT = "deleteSegment"
    private const val METHOD_SAVE_TO_GALLERY = "saveToGallery"
  }
}
