package com.a3.teleprompter.shared

import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.PagerScope
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.directives.vif
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.timer.clearTimeout
import com.tencent.kuikly.core.timer.setTimeout
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/** 提词器的三个页面名 */
object TpPage {
  const val RECORD = "teleprompter"
  const val MANAGER = "teleprompter_manager"
  const val EDIT = "teleprompter_edit"
}

/** 各页面共用的颜色 */
object TpColor {
  val text = Color.WHITE
  val subText = Color(0x99FFFFFFL)
  val pageBg = Color(0xFF1C1C1EL)
  val panelBg = Color(0xF01C1C1EL)
  val mask = Color(0x66000000L)
  val toastBg = Color(0xB3000000L)
  val danger = Color(0xFFFE767DL)
}

/**
 * 页面内的轻提示。Kuikly 没有内建 Toast，这里用盖在页面中央的一块文字代替
 */
class ToastTip(private val scope: PagerScope) {
  var text by scope.observable("")
  private var timerRef: String? = null

  /** 显示提示，2 秒后自动消失 */
  fun show(message: String) {
    timerRef?.let { scope.clearTimeout(it) }
    text = message
    timerRef = scope.setTimeout(2000) {
      text = ""
      timerRef = null
    }
  }
}

/** 只由文字构成的按钮，[onClick] 在点击时触发 */
fun ViewContainer<*, *>.textButton(label: String, fontSize: Float = 16f, color: Color = TpColor.text, onClick: () -> Unit) {
  textButton({ label }, fontSize, color, onClick)
}

/** 同上，但文字由 [label] 提供，内容会随页面状态变化 */
fun ViewContainer<*, *>.textButton(label: () -> String, fontSize: Float = 16f, color: Color = TpColor.text, onClick: () -> Unit) {
  View {
    attr {
      padding(8f)
    }
    event {
      click { onClick() }
    }
    Text {
      attr {
        text(label())
        fontSize(fontSize)
        color(color)
      }
    }
  }
}

/** 显示 [tip] 当前提示的浮层，需要放在页面 body 的最后，保证盖在其他内容之上 */
fun ViewContainer<*, *>.toastTip(tip: ToastTip) {
  vif({ tip.text.isNotEmpty() }) {
    View {
      attr {
        absolutePositionAllZero()
        allCenter()
      }
      View {
        attr {
          backgroundColor(TpColor.toastBg)
          borderRadius(8f)
          margin(32f)
        }
        Text {
          attr {
            text(tip.text)
            fontSize(14f)
            color(TpColor.text)
            margin(12f)
          }
        }
      }
    }
  }
}
