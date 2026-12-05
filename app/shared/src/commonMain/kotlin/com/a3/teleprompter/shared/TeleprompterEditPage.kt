package com.a3.teleprompter.shared

import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.module.NotifyModule
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.module.SharedPreferencesModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.TextArea
import com.tencent.kuikly.core.views.View

/** 台词编辑页：编辑正文，点「去拍摄」把台词交回调用方 */
@Page(TpPage.EDIT)
internal class TeleprompterEditPage : Pager() {
  private var content by observable("")
  // 需要写回输入框的正文：打开页面时带入的内容，或超出上限被截断后的内容
  private var textToApply by observable("")
  private var scriptId = ScriptStore.EMPTY_ID
  private val toast = ToastTip(this)
  private val sp by lazy { acquireModule<SharedPreferencesModule>(SharedPreferencesModule.MODULE_NAME) }
  private val router by lazy { acquireModule<RouterModule>(RouterModule.MODULE_NAME) }

  override fun created() {
    super.created()
    scriptId = pageData.params.optInt("id", ScriptStore.EMPTY_ID)
    val initialContent = pageData.params.optString("content")
    content = initialContent
    textToApply = initialContent
  }

  override fun body(): ViewBuilder {
    val ctx = this
    return {
      attr {
        flexDirectionColumn()
        backgroundColor(TpColor.pageBg)
      }
      // 顶部：返回 + 去拍摄
      View {
        attr {
          flexDirectionRow()
          alignItemsCenter()
          height(48f)
          marginTop(ctx.pageData.statusBarHeight)
        }
        textButton("返回") { ctx.router.closePage() }
        View {
          attr {
            flex(1f)
          }
        }
        textButton("去拍摄", 17f, Color(0xFFFED800L)) { ctx.shootWithContent() }
      }
      TextArea {
        attr {
          flex(1f)
          margin(16f)
          placeholder("请输入或粘贴台词")
          fontSize(18f)
          lineHeight(28f)
          color(TpColor.text)
          // 只在需要写回时设置 text，避免每次输入都重设输入框内容
          if (ctx.textToApply.isNotEmpty()) {
            text(ctx.textToApply)
          }
        }
        event {
          textDidChange { ctx.updateContent(it.text) }
        }
      }
      // 底部：字数计数
      View {
        attr {
          flexDirectionRow()
          justifyContentFlexEnd()
          padding(16f)
        }
        Text {
          attr {
            text("${ctx.content.length}/6000")
            fontSize(14f)
            color(TpColor.subText)
          }
        }
      }
      toastTip(ctx.toast)
    }
  }

  private fun updateContent(text: String) {
    // 正文最长 6000 个字，超出的部分截掉并提示
    if (text.length > MAX_LENGTH) {
      content = text.take(MAX_LENGTH)
      textToApply = content
      toast.show("超出输入上限，已自动截断")
      return
    }
    content = text
  }

  /** 保存台词，把结果交给调用方，然后关掉自己 */
  private fun shootWithContent() {
    val text = content.trim()
    if (text.isEmpty()) {
      toast.show("请输入或粘贴台词")
      return
    }
    val saved = ScriptStore.saveContent(sp, scriptId, text)
    if (saved == null) {
      toast.show("台词数量超过限制，请删减后添加")
      return
    }
    acquireModule<NotifyModule>(NotifyModule.MODULE_NAME).postNotify(
      SCRIPT_PICKED_EVENT,
      JSONObject().apply {
        put("id", saved.id)
        put("title", saved.title)
        put("content", saved.content)
      }
    )
    router.closePage()
  }

  private companion object {
    const val MAX_LENGTH = 6000
  }
}
