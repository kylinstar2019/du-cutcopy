package com.a3.teleprompter.adapter

import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import com.tencent.kuikly.core.render.android.adapter.HRImageLoadOption
import com.tencent.kuikly.core.render.android.adapter.IKRImageAdapter

// 占位实现：未接入图片库，所有图片都回调加载失败（callback(null)）
object KRImageAdapter : IKRImageAdapter {

  private val mainHandler = Handler(Looper.getMainLooper())

  override fun fetchDrawable(imageLoadOption: HRImageLoadOption, callback: (drawable: Drawable?) -> Unit) {
    mainHandler.post { callback(null) }
  }
}
