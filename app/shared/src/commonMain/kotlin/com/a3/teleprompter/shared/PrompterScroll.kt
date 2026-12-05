package com.a3.teleprompter.shared

import com.tencent.kuikly.core.base.PagerScope
import com.tencent.kuikly.core.base.ViewRef
import com.tencent.kuikly.core.layout.Frame
import com.tencent.kuikly.core.pager.PageData
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.reactive.handler.observableList
import com.tencent.kuikly.core.timer.clearTimeout
import com.tencent.kuikly.core.timer.setTimeout
import com.tencent.kuikly.core.views.ScrollerView

/**
 * 提词视图的状态与滚动逻辑（滚动模式）：按句着色，定时任务驱动匀速滚动
 */
class PrompterScroll(private val scope: PagerScope, private val settings: TeleprompterSettings, private val pageData: PageData) {
  /** 台词按句切开后的列表 */
  val sentences by scope.observableList<String>()

  /** 当前高亮的句子下标，[NOT_STARTED] 表示还没开始，整段暗色 */
  var highlightIndex by scope.observable(NOT_STARTED)
    private set

  private var scrollerRef: ViewRef<ScrollerView<*, *>>? = null
  private var isScrolling = false
  private var timerRef: String? = null
  // 以下都是 dp：sentenceTops 是各句在滚动内容里的纵坐标
  private var sentenceTops = FloatArray(0)
  private var textBottom = 0f
  private var viewHeight = 0f
  private var scrollOffset = 0f
  // 提词视图被重新创建后，需要在第一次布局时回到原来的滚动位置
  private var shouldRestoreOffset = false

  fun setScroller(ref: ViewRef<ScrollerView<*, *>>) {
    scrollerRef = ref
  }

  /** 提词视图重新显示前调用，让它恢复到原来的滚动位置 */
  fun markOffsetRestoreNeeded() {
    shouldRestoreOffset = true
  }

  /** 换一段台词：回到顶部并恢复到未开始的状态 */
  fun setContent(content: String) {
    reset()
    sentences.clear()
    sentences.addAll(splitSentences(content))
    sentenceTops = FloatArray(sentences.size)
  }

  /** 重新着色后回到顶部 */
  fun reset() {
    stopScrolling()
    scrollOffset = 0f
    textBottom = 0f
    highlightIndex = NOT_STARTED
    scrollerRef?.view?.setContentOffset(0f, 0f)
  }

  /** 是否高亮：当前句和它的下一句 */
  fun isHighlighted(index: Int): Boolean {
    return index == highlightIndex || index == highlightIndex + 1
  }

  fun hasPrevious(): Boolean {
    return highlightIndex > 0
  }

  fun hasNext(): Boolean {
    return highlightIndex < sentences.lastIndex
  }

  /** 开始匀速滚动 */
  fun startScrolling() {
    if (isScrolling || sentences.isEmpty()) {
      return
    }
    isScrolling = true
    updateHighlight()
    scheduleTick()
  }

  fun stopScrolling() {
    timerRef?.let { scope.clearTimeout(it) }
    timerRef = null
    isScrolling = false
  }

  /** 跳到上一句的起点 */
  fun jumpToPrevious() {
    if (hasPrevious()) {
      jumpToSentence(highlightIndex - 1)
    }
  }

  /** 跳到下一句的起点；还没开始时跳到第一句 */
  fun jumpToNext() {
    jumpToSentence(highlightIndex + 1)
  }

  /** 跳到第 [index] 句的起点 */
  fun jumpToSentence(index: Int) {
    if (sentences.isEmpty()) {
      return
    }
    val target = index.coerceIn(0, sentences.lastIndex)
    scrollOffset = sentenceTops[target]
    scrollerRef?.view?.setContentOffset(0f, scrollOffset, animated = true)
    updateHighlight()
  }

  /** 手动拖动台词后同步位置；还没开始时保持整段暗色 */
  fun handleUserScroll(offsetY: Float) {
    if (isScrolling || highlightIndex == NOT_STARTED) {
      return
    }
    scrollOffset = offsetY
    updateHighlight()
  }

  /** 记录某一句在滚动内容里的位置，用于定位和判断当前句 */
  fun recordSentenceFrame(index: Int, frame: Frame) {
    if (index >= sentenceTops.size) {
      return
    }
    sentenceTops[index] = frame.y
    textBottom = maxOf(textBottom, frame.y + frame.height)
  }

  fun recordViewHeight(height: Float) {
    viewHeight = height
    if (shouldRestoreOffset) {
      shouldRestoreOffset = false
      scrollerRef?.view?.setContentOffset(0f, scrollOffset)
    }
  }

  private fun scheduleTick() {
    timerRef = scope.setTimeout(settings.intervalMs) {
      timerRef = null
      scrollTick()
    }
  }

  private fun scrollTick() {
    val contentHeight = textBottom + EDGE_SPACE
    // 内容高度不超过「当前滚动位置 + 可视高度」就是滚到底了
    val reachedBottom = textBottom > 0f && viewHeight > 0f && contentHeight <= scrollOffset + viewHeight
    if (reachedBottom) {
      stopScrolling()
      return
    }
    // 原实现每个 tick 滚 2 个物理像素；setContentOffset 的单位是 dp，所以按屏幕密度换算
    scrollOffset += PIXELS_PER_TICK / pageData.density
    scrollerRef?.view?.setContentOffset(0f, scrollOffset)
    updateHighlight()
    scheduleTick()
  }

  private fun updateHighlight() {
    if (sentences.isEmpty()) {
      highlightIndex = NOT_STARTED
      return
    }
    // 取顶边所在的那一句作为当前句，对应原实现里的「scrollY ÷ 行高」
    val currentIndex = sentenceTops.indexOfLast { it <= scrollOffset }.coerceAtLeast(0)
    highlightIndex = currentIndex.coerceAtMost(sentences.lastIndex)
  }

  /** 按句切分：遇到句末标点或换行就断开，标点留在前一句的末尾 */
  private fun splitSentences(content: String): List<String> {
    val result = mutableListOf<String>()
    var start = 0
    for (index in content.indices) {
      if (content[index] in SENTENCE_ENDS) {
        result.add(content.substring(start, index + 1))
        start = index + 1
      }
    }
    if (start < content.length) {
      result.add(content.substring(start))
    }
    return result
  }

  companion object {
    /** 台词开头和结尾的留白，让首句和末句都能滚到容器中部 */
    const val EDGE_SPACE = 190f
    /** 每个 tick 滚动的物理像素数 */
    const val PIXELS_PER_TICK = 2f
    const val NOT_STARTED = -1
    private const val SENTENCE_ENDS = "。！？!?；;\n"
  }
}
