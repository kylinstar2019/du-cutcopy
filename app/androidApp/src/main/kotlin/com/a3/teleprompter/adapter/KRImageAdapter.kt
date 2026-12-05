package com.a3.teleprompter.adapter

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.tencent.kuikly.core.render.android.adapter.HRImageLoadOption
import com.tencent.kuikly.core.render.android.adapter.IKRImageAdapter
import org.json.JSONObject
import java.io.File

private const val TAG = "KRImageAdapter"

private const val FILE_SCHEME = "file://"

/**
 * Kuikly 图片适配器：只支持加载本地文件路径的图片（例如录制片段的缩略图），其他来源一律回调加载失败。
 */
object KRImageAdapter : IKRImageAdapter {

  private val mainHandler = Handler(Looper.getMainLooper())

  // Glide 的请求入口需要应用级 Context
  private var appContext: Context? = null

  fun init(context: Context) {
    appContext = context.applicationContext
  }

  // 框架未重写新方法时才会回调到这里，保留原有行为
  override fun fetchDrawable(imageLoadOption: HRImageLoadOption, callback: (drawable: Drawable?) -> Unit) {
    mainHandler.post { callback(null) }
  }

  override fun fetchDrawable(
    imageLoadOption: HRImageLoadOption,
    imageParams: JSONObject?,
    callback: (drawable: Drawable?) -> Unit
  ) {
    val file = toLocalFile(imageLoadOption.src)
    if (file == null) {
      mainHandler.post { callback(null) }
      return
    }
    // Glide 的加载与回调必须在主线程发起
    mainHandler.post { loadFile(file, imageLoadOption, callback) }
  }

  /** 把 file:// 前缀或绝对路径解析为存在的文件；不是本地文件时返回 null */
  private fun toLocalFile(src: String?): File? {
    if (src.isNullOrBlank()) {
      return null
    }
    val path = if (src.startsWith(FILE_SCHEME)) src.removePrefix(FILE_SCHEME) else src
    if (!path.startsWith("/")) {
      return null
    }
    return File(path).takeIf { it.isFile }
  }

  private fun loadFile(file: File, imageLoadOption: HRImageLoadOption, callback: (drawable: Drawable?) -> Unit) {
    val context = appContext
    if (context == null) {
      callback(null)
      return
    }
    try {
      val request = Glide.with(context).load(file)
        // 统一解码为软件位图：硬件位图只能在 GPU 上绘制，读取像素时会抛异常
        .disallowHardwareConfig()
      // 按视图尺寸解码，避免列表里的大图占用过多内存
      val sizedRequest = if (imageLoadOption.requestWidth > 0 && imageLoadOption.requestHeight > 0) {
        request.override(imageLoadOption.requestWidth, imageLoadOption.requestHeight)
      } else {
        request
      }
      sizedRequest.into(object : CustomTarget<Drawable>() {
        override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
          callback(resource)
        }

        override fun onLoadCleared(placeholder: Drawable?) {
        }

        override fun onLoadFailed(errorDrawable: Drawable?) {
          callback(null)
        }
      })
    } catch (e: Exception) {
      Log.w(TAG, "加载本地图片失败: ${e.message}")
      callback(null)
    }
  }
}
