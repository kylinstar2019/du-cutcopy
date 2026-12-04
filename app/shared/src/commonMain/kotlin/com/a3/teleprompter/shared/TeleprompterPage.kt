package com.a3.teleprompter.shared

import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.views.Text

@Page("teleprompter")
internal class TeleprompterPage : Pager() {

  private var clickCount by observable(0)

  override fun body(): ViewBuilder {
    val ctx = this
    return {
      attr {
        allCenter()
        backgroundColor(Color.WHITE)
      }
      Text {
        attr {
          text("提词器")
          fontSize(24f)
          fontWeightBold()
        }
      }
      Text {
        attr {
          text(if (ctx.clickCount == 0) "点我试试" else "已点击 ${ctx.clickCount} 次")
          fontSize(16f)
          color(Color.BLUE)
          marginTop(20f)
        }
        event {
          click {
            ctx.clickCount++
          }
        }
      }
    }
  }
}
