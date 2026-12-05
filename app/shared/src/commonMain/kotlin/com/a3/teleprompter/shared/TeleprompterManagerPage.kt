package com.a3.teleprompter.shared

import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewRef
import com.tencent.kuikly.core.directives.vfor
import com.tencent.kuikly.core.directives.vif
import com.tencent.kuikly.core.module.CalendarModule
import com.tencent.kuikly.core.module.NotifyModule
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.module.SharedPreferencesModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.reactive.handler.observableList
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.InputView
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/** 列表项：一条台词加上预先格式化好的修改时间 */
class ScriptRow(val script: Script, val timeText: String)

/** 台词管理页 */
@Page(TpPage.MANAGER)
internal class TeleprompterManagerPage : Pager() {
  private var rows by observableList<ScriptRow>()
  private var isEmpty by observable(true)
  private var menuTarget by observable<Script?>(null)
  private var deleteTarget by observable<Script?>(null)
  private var renameTarget by observable<Script?>(null)
  private var renameText by observable("")
  // 打开重命名浮层前的标题，只在创建输入框时用一次
  private var renameInitialTitle = ""
  private var renameInputRef: ViewRef<InputView>? = null
  private val toast = ToastTip(this)
  private val sp by lazy { acquireModule<SharedPreferencesModule>(SharedPreferencesModule.MODULE_NAME) }
  private val router by lazy { acquireModule<RouterModule>(RouterModule.MODULE_NAME) }

  override fun pageDidAppear() {
    super.pageDidAppear()
    reloadRows()
  }

  override fun body(): ViewBuilder {
    val ctx = this
    return {
      attr {
        flexDirectionColumn()
        backgroundColor(TpColor.pageBg)
      }
      // 顶部：返回 + 标题
      View {
        attr {
          flexDirectionRow()
          alignItemsCenter()
          height(48f)
          marginTop(ctx.pageData.statusBarHeight)
        }
        textButton("返回") { ctx.router.closePage() }
        Text {
          attr {
            text("台词管理")
            fontSize(18f)
            fontWeightBold()
            color(TpColor.text)
            flex(1f)
          }
        }
        // 占位，让标题保持在中间
        View {
          attr {
            width(64f)
          }
        }
      }
      vif({ !ctx.isEmpty }) {
        List {
          attr {
            flex(1f)
            flexDirectionColumn()
          }
          vfor({ ctx.rows }) { row ->
            val script = row.script
            View {
              attr {
                flexDirectionRow()
                alignItemsCenter()
                padding(12f, 16f, 12f, 16f)
              }
              View {
                attr {
                  flex(1f)
                  flexDirectionColumn()
                }
                Text {
                  attr {
                    text(script.title)
                    fontSize(16f)
                    color(TpColor.text)
                    lines(1)
                  }
                }
                Text {
                  attr {
                    text(script.content)
                    fontSize(13f)
                    color(TpColor.subText)
                    lines(2)
                    marginTop(4f)
                  }
                }
                Text {
                  attr {
                    text(row.timeText)
                    fontSize(12f)
                    color(TpColor.subText)
                    marginTop(6f)
                  }
                }
              }
              View {
                attr {
                  flexDirectionColumn()
                }
                textButton("去拍摄") { ctx.pickScript(script) }
                textButton("更多") { ctx.menuTarget = script }
              }
            }
          }
        }
      }
      vif({ ctx.isEmpty }) {
        View {
          attr {
            flex(1f)
            allCenter()
          }
          Text {
            attr {
              text("空空如也~")
              fontSize(15f)
              color(TpColor.subText)
            }
          }
        }
      }
      // 底部：添加台词
      View {
        attr {
          margin(16f)
          height(46f)
          borderRadius(23f)
          backgroundColor(Color.WHITE)
          alignItemsCenter()
          justifyContentCenter()
        }
        event {
          click { ctx.addScript() }
        }
        Text {
          attr {
            text("添加台词")
            fontSize(16f)
            fontWeightBold()
            color(TpColor.pageBg)
          }
        }
      }
      // 「更多」的底部菜单
      vif({ ctx.menuTarget != null }) {
        View {
          attr {
            absolutePositionAllZero()
            backgroundColor(TpColor.mask)
            justifyContentFlexEnd()
          }
          event {
            click { ctx.menuTarget = null }
          }
          View {
            attr {
              flexDirectionColumn()
              backgroundColor(TpColor.panelBg)
            }
            View {
              attr {
                alignItemsCenter()
              }
              textButton("重命名", 17f) { ctx.menuTarget?.let { ctx.openRename(it) } }
            }
            View {
              attr {
                alignItemsCenter()
              }
              textButton("编辑", 17f) { ctx.menuTarget?.let { ctx.openEditor(it.id, it.content) } }
            }
            View {
              attr {
                alignItemsCenter()
              }
              textButton("删除", 17f, TpColor.danger) {
                ctx.menuTarget?.let {
                  ctx.menuTarget = null
                  ctx.deleteTarget = it
                }
              }
            }
          }
        }
      }
      // 删除确认框
      vif({ ctx.deleteTarget != null }) {
        View {
          attr {
            absolutePositionAllZero()
            backgroundColor(TpColor.mask)
            allCenter()
          }
          View {
            attr {
              width(260f)
              backgroundColor(TpColor.panelBg)
              borderRadius(12f)
              alignItemsCenter()
              padding(20f)
            }
            Text {
              attr {
                text("确认删除该台词？")
                fontSize(16f)
                color(TpColor.text)
                textAlignCenter()
              }
            }
            View {
              attr {
                flexDirectionRow()
                marginTop(16f)
              }
              View {
                attr {
                  flex(1f)
                  alignItemsCenter()
                }
                textButton("取消") { ctx.deleteTarget = null }
              }
              View {
                attr {
                  flex(1f)
                  alignItemsCenter()
                }
                textButton("确定", 16f, TpColor.danger) { ctx.confirmDelete() }
              }
            }
          }
        }
      }
      // 重命名浮层
      vif({ ctx.renameTarget != null }) {
        View {
          attr {
            absolutePositionAllZero()
            backgroundColor(TpColor.mask)
            allCenter()
          }
          View {
            attr {
              width(300f)
              backgroundColor(TpColor.panelBg)
              borderRadius(12f)
              padding(20f)
            }
            Text {
              attr {
                text("重命名")
                fontSize(16f)
                fontWeightBold()
                color(TpColor.text)
              }
            }
            View {
              attr {
                flexDirectionRow()
                alignItemsCenter()
                marginTop(16f)
              }
              Input {
                ref {
                  ctx.renameInputRef = it
                }
                attr {
                  flex(1f)
                  height(40f)
                  placeholder("请输入标题")
                  text(ctx.renameInitialTitle)
                  fontSize(16f)
                  color(TpColor.text)
                  backgroundColor(Color(0x33FFFFFFL))
                  borderRadius(6f)
                }
                event {
                  textDidChange { ctx.updateRenameText(it.text) }
                }
              }
              Text {
                attr {
                  text("${ctx.renameText.length}/15")
                  fontSize(13f)
                  color(TpColor.subText)
                  marginLeft(8f)
                }
              }
            }
            View {
              attr {
                flexDirectionRow()
                marginTop(16f)
              }
              View {
                attr {
                  flex(1f)
                  alignItemsCenter()
                }
                textButton("清空") {
                  ctx.renameText = ""
                  ctx.renameInputRef?.view?.setText("")
                }
              }
              View {
                attr {
                  flex(1f)
                  alignItemsCenter()
                }
                textButton("确定") { ctx.confirmRename() }
              }
            }
          }
        }
      }
      toastTip(ctx.toast)
    }
  }

  private fun reloadRows() {
    val calendar = acquireModule<CalendarModule>(CalendarModule.MODULE_NAME)
    rows.clear()
    rows.addAll(ScriptStore.loadScripts(sp).map { ScriptRow(it, calendar.formatTime(it.tick, "yyyy.MM.dd hh:mm")) })
    isEmpty = rows.size == 0
  }

  private fun addScript() {
    if (ScriptStore.loadScripts(sp).size >= ScriptStore.MAX_COUNT) {
      toast.show("台词数量超过限制，请删减后添加")
      return
    }
    openEditor(ScriptStore.EMPTY_ID, "")
  }

  private fun openEditor(id: Int, content: String) {
    menuTarget = null
    router.openPage(TpPage.EDIT, JSONObject().apply {
      put("id", id)
      put("content", content)
    })
  }

  private fun openRename(script: Script) {
    menuTarget = null
    renameInitialTitle = script.title
    renameText = script.title
    renameTarget = script
  }

  private fun updateRenameText(text: String) {
    // 标题最长 15 个字，超出的部分直接丢掉
    renameText = text.take(RENAME_MAX_LENGTH)
    if (renameText != text) {
      renameInputRef?.view?.setText(renameText)
    }
  }

  private fun confirmRename() {
    val target = renameTarget ?: return
    val title = renameText.trim()
    if (title.isEmpty()) {
      toast.show("请输入标题")
      return
    }
    ScriptStore.renameScript(sp, target.id, title)
    renameTarget = null
    reloadRows()
  }

  private fun confirmDelete() {
    val target = deleteTarget ?: return
    ScriptStore.deleteScript(sp, target.id)
    deleteTarget = null
    reloadRows()
  }

  /** 把选中的台词交给录制页，然后关掉自己 */
  private fun pickScript(script: Script) {
    acquireModule<NotifyModule>(NotifyModule.MODULE_NAME).postNotify(
      SCRIPT_PICKED_EVENT,
      JSONObject().apply {
        put("id", script.id)
        put("title", script.title)
        put("content", script.content)
      }
    )
    router.closePage()
  }

  private companion object {
    const val RENAME_MAX_LENGTH = 15
  }
}
