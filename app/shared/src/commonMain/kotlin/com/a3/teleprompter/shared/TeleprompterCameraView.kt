package com.a3.teleprompter.shared

import com.tencent.kuikly.core.base.Attr
import com.tencent.kuikly.core.base.DeclarativeBaseView
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.base.event.Event

/**
 * 原生相机预览面。只负责显示画面，预览、录制等操作都通过 [TeleprompterCameraModule] 完成
 */
class TeleprompterCameraView : DeclarativeBaseView<Attr, Event>() {
  override fun createAttr(): Attr = Attr()

  override fun createEvent(): Event = Event()

  override fun viewName(): String = VIEW_NAME

  companion object {
    const val VIEW_NAME = "TeleprompterCameraView"
  }
}

fun ViewContainer<*, *>.TeleprompterCameraView(init: TeleprompterCameraView.() -> Unit) {
  addChild(TeleprompterCameraView(), init)
}
