package com.a3.teleprompter.shared

import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.base.event.PanGestureParams
import com.tencent.kuikly.core.base.event.TouchParams
import com.tencent.kuikly.core.base.event.layoutFrameDidChange
import com.tencent.kuikly.core.datetime.DateTime
import com.tencent.kuikly.core.directives.vfor
import com.tencent.kuikly.core.directives.vforIndex
import com.tencent.kuikly.core.directives.vif
import com.tencent.kuikly.core.module.Module
import com.tencent.kuikly.core.module.NotifyModule
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.module.SharedPreferencesModule
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.reactive.handler.observableList
import com.tencent.kuikly.core.timer.clearTimeout
import com.tencent.kuikly.core.timer.setTimeout
import com.tencent.kuikly.core.views.Image
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.Scroller
import com.tencent.kuikly.core.views.Slider
import com.tencent.kuikly.core.views.Switch
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View
import kotlin.math.abs
import kotlin.math.roundToInt

/** 提词器录制页 */
@Page(TpPage.RECORD)
internal class TeleprompterPage : Pager() {
  private val sp by lazy { acquireModule<SharedPreferencesModule>(SharedPreferencesModule.MODULE_NAME) }
  private val router by lazy { acquireModule<RouterModule>(RouterModule.MODULE_NAME) }
  private val camera by lazy { acquireModule<TeleprompterCameraModule>(TeleprompterCameraModule.MODULE_NAME) }
  private val settings by lazy { TeleprompterSettings(sp) }
  private val prompter by lazy { PrompterScroll(this, settings, pageData) }
  private val toast = ToastTip(this)

  private var scriptContent by observable("")
  private var isCountingDown by observable(false)
  private var countdown by observable(COUNTDOWN_SECONDS)
  private var isRecording by observable(false)
  private var recordedSeconds by observable(0)
  private var isFront by observable(true)
  private var ratioIndex by observable(DEFAULT_RATIO_INDEX)
  private val segments by observableList<Segment>()
  private var showSettings by observable(false)
  private var showPreviewPanel by observable(false)
  private var isSaving by observable(false)
  private var prompterOn by observable(true)
  // 提词区域（上下两行工具栏加中间的提词容器）的位置和大小，单位 dp
  private var prompterLeft by observable(0f)
  private var prompterTop by observable(0f)
  private var prompterWidth by observable(0f)
  private var prompterHeight by observable(0f)

  private var pickNotifyRef: String? = null
  private var countdownTimerRef: String? = null
  private var recordTimerRef: String? = null
  private var lastCameraSwitchTime = 0L
  // 拖动手势按下时的位置和提词区域的状态
  private var dragStartPageX = 0f
  private var dragStartPageY = 0f
  private var dragStartTime = 0L
  private var dragStartLeft = 0f
  private var dragStartTop = 0f
  private var dragStartWidth = 0f
  private var dragStartHeight = 0f
  private var isDragging = false

  /** 倒计时或录制进行中 */
  private val isCapturing: Boolean
    get() = isCountingDown || isRecording

  private val ratioLabel: String
    get() = RATIO_LABELS[ratioIndex]

  private val recordTimeText: String
    get() = formatRecordTime(recordedSeconds)

  override fun createExternalModules(): Map<String, Module>? {
    return mapOf(TeleprompterCameraModule.MODULE_NAME to TeleprompterCameraModule())
  }

  override fun created() {
    super.created()
    initPrompterFrame()
    // 进入页面先带最近使用的一条台词
    val latestScript = ScriptStore.loadLatestScript(sp)
    applyScript(latestScript?.content ?: DEFAULT_SCRIPT)
    // 管理页或编辑页选中台词后，通过这个事件把台词带回来
    val notify = acquireModule<NotifyModule>(NotifyModule.MODULE_NAME)
    pickNotifyRef = notify.addNotify(SCRIPT_PICKED_EVENT) { data ->
      val content = data?.optString("content") ?: return@addNotify
      applyScript(content)
    }
    camera.requestPermissions { granted ->
      if (granted) {
        startPreview()
      } else {
        toast.show("未获得相机或麦克风权限，无法拍摄")
      }
    }
    camera.listSegments { list ->
      segments.clear()
      segments.addAll(list)
    }
  }

  override fun pageDidAppear() {
    super.pageDidAppear()
    initPrompterFrame()
  }

  override fun pageDidDisappear() {
    super.pageDidDisappear()
    // 离开页面时取消倒计时、停止录制和滚动
    cancelCountdown()
    prompter.stopScrolling()
    if (isRecording) {
      stopRecording()
    }
  }

  override fun pageWillDestroy() {
    super.pageWillDestroy()
    prompter.stopScrolling()
    cancelCountdown()
    stopRecordTimer()
    pickNotifyRef?.let { acquireModule<NotifyModule>(NotifyModule.MODULE_NAME).removeNotify(SCRIPT_PICKED_EVENT, it) }
  }

  override fun body(): ViewBuilder {
    val ctx = this
    return {
      attr {
        backgroundColor(Color.BLACK)
      }
      ctx.cameraLayer().invoke(this)
      vif({ !ctx.isCapturing }) {
        ctx.controlLayer().invoke(this)
      }
      vif({ ctx.isCountingDown }) {
        ctx.countdownLayer().invoke(this)
      }
      vif({ ctx.isRecording }) {
        ctx.recordingLayer().invoke(this)
      }
      vif({ ctx.showSettings }) {
        ctx.settingsSheet().invoke(this)
      }
      vif({ ctx.showPreviewPanel }) {
        ctx.previewPanel().invoke(this)
      }
      toastTip(ctx.toast)
    }
  }

  /** 最底层的相机预览：点画面对焦，捏合变焦在原生 View 内处理 */
  private fun cameraLayer(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    TeleprompterCameraView {
      attr {
        absolutePositionAllZero()
      }
      event {
        click {
          val width = ctx.pageData.pageViewWidth
          val height = ctx.pageData.pageViewHeight
          if (width > 0f && height > 0f) {
            ctx.camera.focus(it.x / width * 100f, it.y / height * 100f)
          }
        }
      }
    }
  }

  /** 没有在倒计时或录制时显示的全部控件 */
  private fun controlLayer(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        absolutePositionAllZero()
      }
      ctx.topBar().invoke(this)
      View {
        attr {
          flex(1f)
        }
      }
      vif({ ctx.prompterOn }) {
        ctx.prompterArea().invoke(this)
      }
      vif({ !ctx.prompterOn }) {
        ctx.prompterToggleTab().invoke(this)
      }
      ctx.captureBar().invoke(this)
    }
  }

  /** 顶部一行：返回、画幅切换、前后摄切换 */
  private fun topBar(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        flexDirectionRow()
        alignItemsCenter()
        height(TOP_BAR_HEIGHT)
        marginTop(ctx.pageData.statusBarHeight)
        padding(0f, 12f, 0f, 12f)
      }
      textButton("返回") { ctx.router.closePage() }
      textButton({ "画幅 ${ctx.ratioLabel}" }, 14f) { ctx.switchToNextRatio() }
      textButton({ if (ctx.isFront) "前置" else "后置" }, 14f) { ctx.switchCamera() }
    }
  }

  /** 提词区域：上方一行工具、中间的提词容器、下方一行工具 */
  private fun prompterArea(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        absolutePosition(top = ctx.prompterTop, left = ctx.prompterLeft)
        width(ctx.prompterWidth)
      }
      // 上方一行：开关提词器、台词本、移动手柄
      View {
        attr {
          flexDirectionRow()
          alignItemsCenter()
          justifyContentSpaceBetween()
          height(TOOLBAR_HEIGHT)
        }
        toolButton("提词") { ctx.togglePrompter() }
        toolButton("台词本") { ctx.openScriptManager() }
        // 移动手柄是一根横条：拖动移动提词区域，点一下等同于开关提词器
        View {
          attr {
            size(44f, TOOLBAR_HEIGHT)
            alignItemsCenter()
            justifyContentCenter()
          }
          event {
            touchDown { ctx.beginMove(it) }
            touchMove { ctx.movePrompter(it) }
            touchUp { ctx.endMove(it) }
          }
          View {
            attr {
              size(28f, 4f)
              borderRadius(2f)
              backgroundColor(Color.WHITE)
            }
          }
        }
      }
      ctx.prompterBox().invoke(this)
      // 下方一行：设置、上一句、下一句、缩放手柄
      View {
        attr {
          flexDirectionRow()
          alignItemsCenter()
          height(TOOLBAR_HEIGHT)
        }
        toolButton("设置") { ctx.showSettings = true }
        toolButton("上一句", { ctx.prompter.hasPrevious() }) { ctx.prompter.jumpToPrevious() }
        toolButton("下一句", { ctx.prompter.hasNext() }) { ctx.prompter.jumpToNext() }
        View {
          attr {
            flex(1f)
          }
        }
        // 缩放手柄是一个小方块：拖动改变提词容器的宽和高
        View {
          attr {
            size(44f, TOOLBAR_HEIGHT)
            alignItemsCenter()
            justifyContentCenter()
          }
          event {
            pan { ctx.handleResize(it) }
          }
          View {
            attr {
              size(14f, 14f)
              backgroundColor(Color.WHITE)
            }
          }
        }
      }
    }
  }

  /** 提词容器：半透明黑背景，里面是可滚动的台词 */
  private fun prompterBox(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        width(ctx.prompterWidth)
        height(ctx.prompterHeight)
      }
      Scroller {
        ref {
          ctx.prompter.setScroller(it)
        }
        attr {
          absolutePositionAllZero()
          backgroundColor(ctx.settings.bgColor)
        }
        event {
          layoutFrameDidChange { ctx.prompter.recordViewHeight(it.height) }
          scroll { ctx.prompter.handleUserScroll(it.offsetY) }
        }
        // 开头和结尾各留一段空白，让首句和末句都能滚到容器中部
        View {
          attr {
            height(PrompterScroll.EDGE_SPACE)
          }
        }
        vforIndex({ ctx.prompter.sentences }) { sentence, index, _ ->
          Text {
            attr {
              text(sentence)
              fontSize(ctx.settings.fontSize.toFloat())
              lineHeight(ctx.settings.fontSize * 1.5f)
              // 当前句和下一句用高亮色，其余是暗色
              color(if (ctx.prompter.isHighlighted(index)) ctx.settings.highlightColor else ctx.settings.dimColor)
              margin(0f, 16f, 0f, 16f)
            }
            event {
              layoutFrameDidChange { ctx.prompter.recordSentenceFrame(index, it) }
            }
          }
        }
        View {
          attr {
            height(PrompterScroll.EDGE_SPACE)
          }
        }
      }
    }
  }

  /** 提词器关闭后贴着屏幕右缘的小按钮，点一下重新开启 */
  private fun prompterToggleTab(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        absolutePosition(top = ctx.prompterTop, right = 0f)
        backgroundColor(TOOL_BUTTON_BG)
        borderRadius(8f)
        padding(6f, 10f, 6f, 10f)
      }
      event {
        click { ctx.togglePrompter() }
      }
      Text {
        attr {
          text("提词已关闭")
          fontSize(13f)
          color(TpColor.text)
        }
      }
    }
  }

  /** 底部拍摄栏：拍摄按钮、录制计时、片段列表、去预览 */
  private fun captureBar(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        flexDirectionRow()
        alignItemsCenter()
        height(CAPTURE_BAR_HEIGHT + ctx.bottomInset())
      }
      // 拍摄按钮：白色圆环套一个红色圆
      View {
        attr {
          size(SHOOT_BUTTON_SIZE, SHOOT_BUTTON_SIZE)
          borderRadius(SHOOT_BUTTON_SIZE / 2)
          backgroundColor(Color.WHITE)
          alignItemsCenter()
          justifyContentCenter()
          margin(0f, 12f, 0f, 12f)
        }
        event {
          click { ctx.startCountdown() }
        }
        View {
          attr {
            size(30f, 30f)
            borderRadius(15f)
            backgroundColor(TpColor.danger)
          }
        }
      }
      View {
        attr {
          flex(1f)
          flexDirectionColumn()
        }
        View {
          attr {
            flexDirectionRow()
            alignItemsCenter()
          }
          Text {
            attr {
              text(ctx.recordTimeText)
              fontSize(15f)
              color(TpColor.text)
              flex(1f)
              margin(0f, 4f, 0f, 4f)
            }
          }
          textButton("去预览") { ctx.openPreviewPanel() }
        }
        ctx.segmentList().invoke(this)
      }
    }
  }

  /** 横向的片段列表 */
  private fun segmentList(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    List {
      attr {
        flexDirectionRow()
        height(SEGMENT_ROW_HEIGHT)
      }
      vfor({ ctx.segments }) { segment ->
        ctx.segmentItem(segment).invoke(this)
      }
    }
  }

  /** 一个片段：缩略图、时长和删除按钮 */
  private fun segmentItem(segment: Segment): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        margin(4f)
      }
      Image {
        attr {
          size(42f, 52f)
          backgroundColor(Color(0x33FFFFFFL))
          src(segment.thumbnailPath)
        }
      }
      Text {
        attr {
          text(segment.durationText)
          fontSize(11f)
          color(TpColor.text)
        }
      }
      View {
        attr {
          absolutePosition(top = -6f, right = -6f)
          size(18f, 18f)
          borderRadius(9f)
          backgroundColor(Color(0xCC000000L))
          alignItemsCenter()
          justifyContentCenter()
        }
        event {
          click { ctx.deleteSegment(segment) }
        }
        Text {
          attr {
            text("×")
            fontSize(12f)
            color(TpColor.text)
          }
        }
      }
    }
  }

  /** 倒计时数字 */
  private fun countdownLayer(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        absolutePositionAllZero()
        allCenter()
      }
      Text {
        attr {
          text("${ctx.countdown}")
          fontSize(96f)
          fontWeightBold()
          color(TpColor.text)
        }
      }
    }
  }

  /** 录制中只保留计时和停止按钮 */
  private fun recordingLayer(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        absolutePositionAllZero()
        alignItemsCenter()
      }
      Text {
        attr {
          text(ctx.recordTimeText)
          fontSize(28f)
          color(TpColor.danger)
          marginTop(ctx.pageData.statusBarHeight + TOP_BAR_HEIGHT)
        }
      }
      View {
        attr {
          flex(1f)
        }
      }
      // 停止按钮：白色圆环套一个红色方块，位置与拍摄按钮一致
      View {
        attr {
          size(SHOOT_BUTTON_SIZE, SHOOT_BUTTON_SIZE)
          borderRadius(SHOOT_BUTTON_SIZE / 2)
          backgroundColor(Color.WHITE)
          alignItemsCenter()
          justifyContentCenter()
          marginBottom(CAPTURE_BAR_HEIGHT / 2 - SHOOT_BUTTON_SIZE / 2 + ctx.bottomInset())
        }
        event {
          click { ctx.stopRecording() }
        }
        View {
          attr {
            size(24f, 24f)
            borderRadius(4f)
            backgroundColor(TpColor.danger)
          }
        }
      }
    }
  }

  /** 设置弹窗：从底部弹出，点面板以外的位置关闭 */
  private fun settingsSheet(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        absolutePositionAllZero()
        justifyContentFlexEnd()
      }
      event {
        click { ctx.showSettings = false }
      }
      View {
        attr {
          backgroundColor(TpColor.panelBg)
          padding(16f)
          paddingBottom(16f + ctx.bottomInset())
        }
        event {
          // 接住点在面板上的点击，避免因此关闭弹窗
          click { }
        }
        Text {
          attr {
            text("预计拍摄 ${ctx.settings.estimateSeconds(ctx.scriptContent.length)} 秒")
            fontSize(15f)
            color(TpColor.text)
          }
        }
        View {
          attr {
            flexDirectionRow()
            alignItemsCenter()
            height(SETTING_ROW_HEIGHT)
          }
          Text {
            attr {
              text("跟随模式")
              fontSize(15f)
              color(TpColor.text)
              flex(1f)
            }
          }
          Switch {
            attr {
              isOn(ctx.settings.followMode)
            }
            event {
              switchOnChanged { ctx.updateFollowMode(it) }
            }
          }
        }
        sliderRow(
          "提词速度",
          { (ctx.settings.speed - SETTING_MIN) / SETTING_RANGE },
          { "${ctx.settings.speed}" }
        ) { progress ->
          ctx.settings.updateSpeed(SETTING_MIN + (progress * SETTING_RANGE).roundToInt())
        }
        sliderRow(
          "字体大小",
          { (ctx.settings.fontSize - SETTING_MIN) / SETTING_RANGE },
          { "${ctx.settings.fontSize}" }
        ) { progress ->
          ctx.settings.updateFontSize(SETTING_MIN + (progress * SETTING_RANGE).roundToInt())
        }
        sliderRow(
          "背景透明",
          { ctx.settings.bgAlphaPercent / 100f },
          { "${ctx.settings.bgAlphaPercent}" }
        ) { progress ->
          ctx.settings.updateBgAlphaPercent((progress * 100f).roundToInt())
        }
        ctx.colorRow().invoke(this)
        View {
          attr {
            alignItemsCenter()
            marginTop(8f)
          }
          textButton("恢复默认") {
            ctx.settings.resetDefaults()
            ctx.toast.show("已恢复最佳设置")
          }
        }
      }
    }
  }

  /** 9 个色块，选中的那个带一圈白边 */
  private fun colorRow(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        flexDirectionRow()
        alignItemsCenter()
        height(SETTING_ROW_HEIGHT)
      }
      for (index in ctx.settings.colorOptions.indices) {
        View {
          attr {
            size(COLOR_BLOCK_SIZE, COLOR_BLOCK_SIZE)
            margin(0f, 4f, 0f, 4f)
            borderRadius(COLOR_BLOCK_SIZE / 2)
            padding(2f)
            backgroundColor(if (ctx.settings.colorIndex == index) Color.WHITE else Color.TRANSPARENT)
          }
          event {
            click { ctx.settings.updateColorIndex(index) }
          }
          View {
            attr {
              flex(1f)
              borderRadius((COLOR_BLOCK_SIZE - 4f) / 2)
              backgroundColor(ctx.settings.colorOptions[index])
            }
          }
        }
      }
    }
  }

  /** 点「去预览」后弹出的底部操作面板 */
  private fun previewPanel(): ViewBuilder = {
    val ctx = this@TeleprompterPage
    View {
      attr {
        absolutePositionAllZero()
        backgroundColor(TpColor.mask)
        justifyContentFlexEnd()
      }
      event {
        click { ctx.showPreviewPanel = false }
      }
      View {
        attr {
          flexDirectionColumn()
          backgroundColor(TpColor.panelBg)
          paddingBottom(16f + ctx.bottomInset())
        }
        event {
          click { }
        }
        View {
          attr {
            alignItemsCenter()
          }
          textButton({ if (ctx.isSaving) "保存视频中..." else "保存到相册" }, 17f) { ctx.saveSegmentsToGallery() }
        }
        View {
          attr {
            alignItemsCenter()
          }
          textButton("放弃片段", 17f) { ctx.discardSegments() }
        }
      }
    }
  }

  private fun applyScript(content: String) {
    scriptContent = content
    prompter.setContent(content.trim())
  }

  private fun startPreview() {
    com.tencent.kuikly.core.log.KLog.i("TeleprompterPage", "startPreview front=$isFront ratio=$ratioIndex")
    camera.startPreview(isFront, ratioIndex) { result ->
      if (!result) {
        toast.show("拍摄出错，请退出后重试")
      }
    }
  }

  private fun switchToNextRatio() {
    val next = (ratioIndex + 1) % RATIO_LABELS.size
    camera.setAspectRatio(next) { result ->
      if (result) {
        ratioIndex = next
      }
    }
  }

  private fun switchCamera() {
    // 有 800 毫秒防连点
    val now = DateTime.currentTimestamp()
    if (now - lastCameraSwitchTime < CAMERA_SWITCH_INTERVAL_MS) {
      return
    }
    lastCameraSwitchTime = now
    val target = !isFront
    camera.switchCamera(target) { result ->
      if (result) {
        isFront = target
      }
    }
  }

  private fun startCountdown() {
    if (isCapturing) {
      return
    }
    isCountingDown = true
    countdown = COUNTDOWN_SECONDS
    scheduleCountdownTick()
  }

  private fun scheduleCountdownTick() {
    countdownTimerRef = setTimeout(1000) {
      countdownTimerRef = null
      if (countdown > 1) {
        countdown -= 1
        scheduleCountdownTick()
      } else {
        // 倒计时结束才开始录制和滚动
        isCountingDown = false
        beginRecording()
      }
    }
  }

  private fun cancelCountdown() {
    countdownTimerRef?.let { clearTimeout(it) }
    countdownTimerRef = null
    isCountingDown = false
  }

  private fun beginRecording() {
    isRecording = true
    recordedSeconds = 0
    camera.startRecording { result ->
      if (result) {
        prompter.startScrolling()
        scheduleRecordTick()
      } else {
        isRecording = false
        toast.show("拍摄出错，请退出后重试")
      }
    }
  }

  private fun stopRecording() {
    camera.stopRecording { result, path, durationMs, thumbnailPath ->
      isRecording = false
      stopRecordTimer()
      prompter.stopScrolling()
      if (result) {
        segments.add(Segment(path, durationMs, thumbnailPath))
      } else {
        toast.show("录音太短")
      }
    }
  }

  private fun scheduleRecordTick() {
    recordTimerRef = setTimeout(1000) {
      recordTimerRef = null
      if (!isRecording) {
        return@setTimeout
      }
      recordedSeconds += 1
      scheduleRecordTick()
    }
  }

  private fun stopRecordTimer() {
    recordTimerRef?.let { clearTimeout(it) }
    recordTimerRef = null
  }

  private fun deleteSegment(segment: Segment) {
    camera.deleteSegment(segment.path) { result ->
      if (!result) {
        return@deleteSegment
      }
      segments.remove(segment)
      // 片段删光后提词视图回到顶部
      if (segments.isEmpty()) {
        prompter.reset()
      }
    }
  }

  private fun openPreviewPanel() {
    if (segments.isNotEmpty()) {
      showPreviewPanel = true
    }
  }

  private fun saveSegmentsToGallery() {
    if (isSaving) {
      return
    }
    isSaving = true
    camera.saveToGallery(segments.map { it.path }) { success, count ->
      isSaving = false
      showPreviewPanel = false
      toast.show(if (success) "已保存${count}段视频至相册" else "保存失败，请稍后重试")
      if (success) {
        // 保存成功后本地片段已写入相册，清理片段与计时（原 App 行为）
        segments.forEach { camera.deleteSegment(it.path) { _ -> } }
        segments.clear()
        recordedSeconds = 0
        prompter.reset()
      }
    }
  }

  private fun discardSegments() {
    segments.forEach { camera.deleteSegment(it.path) { _ -> } }
    segments.clear()
    showPreviewPanel = false
    prompter.reset()
  }

  private fun openScriptManager() {
    router.openPage(TpPage.MANAGER)
  }

  private fun togglePrompter() {
    prompterOn = !prompterOn
    if (prompterOn) {
      prompter.markOffsetRestoreNeeded()
    }
    toast.show(if (prompterOn) "提词器已开启" else "提词器已关闭")
  }

  private fun updateFollowMode(on: Boolean) {
    settings.updateFollowMode(on)
    toast.show(if (on) "跟随模式已开启" else "跟随模式已关闭")
  }

  /** 提词区域的初始位置和大小：横向留边，在顶部一行和拍摄栏之间垂直居中 */
  private fun initPrompterFrame() {
    val pageWidth = pageData.pageViewWidth
    if (prompterWidth > 0f || pageWidth <= 0f || pageData.pageViewHeight <= 0f) {
      return
    }
    prompterWidth = (pageWidth - PROMPTER_SIDE_MARGIN * 2).coerceAtLeast(PROMPTER_MIN_SIZE)
    prompterHeight = PROMPTER_DEFAULT_HEIGHT
    prompterLeft = (pageWidth - prompterWidth) / 2
    val areaHeight = captureBarTop() - minPrompterTop()
    val wrapperHeight = prompterHeight + TOOLBAR_HEIGHT * 2
    prompterTop = minPrompterTop() + (areaHeight - wrapperHeight).coerceAtLeast(0f) / 2
  }

  /** 拍摄栏顶边的纵坐标 */
  private fun captureBarTop(): Float {
    return pageData.pageViewHeight - CAPTURE_BAR_HEIGHT - bottomInset()
  }

  /** 系统导航栏的高度；拿不到时也留一点边距，避免贴底 */
  private fun bottomInset(): Float {
    return pageData.androidBottomBavBarHeight.coerceAtLeast(16f)
  }

  private fun minPrompterTop(): Float {
    return pageData.statusBarHeight + TOP_BAR_HEIGHT
  }

  private fun beginMove(touch: TouchParams) {
    dragStartPageX = touch.pageX
    dragStartPageY = touch.pageY
    dragStartTime = DateTime.currentTimestamp()
    dragStartLeft = prompterLeft
    dragStartTop = prompterTop
    isDragging = false
  }

  private fun movePrompter(touch: TouchParams) {
    val deltaX = touch.pageX - dragStartPageX
    val deltaY = touch.pageY - dragStartPageY
    // 位移没超过点击范围时不移动，这样点一下不会抖动
    if (!isDragging && abs(deltaX) + abs(deltaY) < tapSlop()) {
      return
    }
    isDragging = true
    val maxLeft = (pageData.pageViewWidth - prompterWidth).coerceAtLeast(0f)
    val minTop = minPrompterTop()
    val maxTop = (captureBarTop() - prompterHeight - TOOLBAR_HEIGHT * 2).coerceAtLeast(minTop)
    prompterLeft = (dragStartLeft + deltaX).coerceIn(0f, maxLeft)
    prompterTop = (dragStartTop + deltaY).coerceIn(minTop, maxTop)
  }

  private fun endMove(touch: TouchParams) {
    // 位移小于 20 像素且按住不超过 1 秒，视为点击，等同于开关提词器
    val held = DateTime.currentTimestamp() - dragStartTime
    if (!isDragging && held <= TAP_MAX_DURATION_MS) {
      togglePrompter()
    }
  }

  /** 20 物理像素换算成 dp */
  private fun tapSlop(): Float {
    return TAP_SLOP_PIXELS / pageData.density
  }

  private fun handleResize(pan: PanGestureParams) {
    when {
      pan.isStart -> {
        dragStartPageX = pan.pageX
        dragStartPageY = pan.pageY
        dragStartWidth = prompterWidth
        dragStartHeight = prompterHeight
      }
      pan.isMove -> {
        // 最小 250dp，最大到屏幕右边缘和拍摄栏顶部
        val maxWidth = (pageData.pageViewWidth - prompterLeft).coerceAtLeast(PROMPTER_MIN_SIZE)
        val maxHeight = (captureBarTop() - prompterTop - TOOLBAR_HEIGHT * 2).coerceAtLeast(PROMPTER_MIN_SIZE)
        prompterWidth = (dragStartWidth + pan.pageX - dragStartPageX).coerceIn(PROMPTER_MIN_SIZE, maxWidth)
        prompterHeight = (dragStartHeight + pan.pageY - dragStartPageY).coerceIn(PROMPTER_MIN_SIZE, maxHeight)
      }
    }
  }

  private companion object {
    const val TOP_BAR_HEIGHT = 44f
    const val TOOLBAR_HEIGHT = 40f
    const val CAPTURE_BAR_HEIGHT = 100f
    const val SHOOT_BUTTON_SIZE = 64f
    const val COLOR_BLOCK_SIZE = 28f
    const val PROMPTER_DEFAULT_HEIGHT = 320f
    const val PROMPTER_MIN_SIZE = 250f
    const val PROMPTER_SIDE_MARGIN = 16f
    const val COUNTDOWN_SECONDS = 3
    const val DEFAULT_RATIO_INDEX = 3
    const val CAMERA_SWITCH_INTERVAL_MS = 800L
    const val TAP_MAX_DURATION_MS = 1000L
    const val TAP_SLOP_PIXELS = 20f
    const val SETTING_MIN = 10
    const val SETTING_RANGE = 40f
    val RATIO_LABELS = listOf("9:18", "1:1", "3:4", "9:16", "16:9", "4:3")
    // 没有保存过台词时显示的引导文字
    const val DEFAULT_SCRIPT = "把台词粘贴到这里，开始拍摄后台词会匀速向上滚动。\n" +
      "点「台词本」可以管理保存过的台词，点「设置」可以调整语速、字号和颜色。"
  }
}

// 以下常量供文件末尾的几个 DSL 辅助函数使用
private const val SETTING_ROW_HEIGHT = 44f
private const val SEGMENT_ROW_HEIGHT = 56f
private const val DISABLED_OPACITY = 0.3f
private val TOOL_BUTTON_BG = Color(0x88000000L)

/** 工具栏上的小按钮：半透明的圆角块加一段文字，[isEnabled] 为假时变淡 */
private fun ViewContainer<*, *>.toolButton(label: String, isEnabled: () -> Boolean = { true }, onClick: () -> Unit) {
  View {
    attr {
      backgroundColor(TOOL_BUTTON_BG)
      borderRadius(6f)
      margin(4f)
      opacity(if (isEnabled()) 1f else DISABLED_OPACITY)
    }
    event {
      click { onClick() }
    }
    Text {
      attr {
        text(label)
        fontSize(13f)
        color(TpColor.text)
        margin(6f, 10f, 6f, 10f)
      }
    }
  }
}

/** 设置弹窗里的一行：名称、滑块和当前值。[progress] 是滑块当前的 0 ~ 1 进度 */
private fun ViewContainer<*, *>.sliderRow(
  name: String,
  progress: () -> Float,
  valueText: () -> String,
  onProgressChanged: (Float) -> Unit
) {
  View {
    attr {
      flexDirectionRow()
      alignItemsCenter()
      height(SETTING_ROW_HEIGHT)
    }
    Text {
      attr {
        text(name)
        fontSize(15f)
        color(TpColor.text)
        width(64f)
      }
    }
    Slider {
      attr {
        flex(1f)
        currentProgress(progress())
      }
      event {
        progressDidChanged { onProgressChanged(it) }
      }
    }
    Text {
      attr {
        text(valueText())
        fontSize(14f)
        color(TpColor.text)
        width(36f)
        textAlignCenter()
      }
    }
  }
}

/** 把秒数格式化成 mm:ss */
private fun formatRecordTime(seconds: Int): String {
  return "${padTwo(seconds / 60)}:${padTwo(seconds % 60)}"
}

private fun padTwo(value: Int): String {
  return if (value < 10) "0$value" else "$value"
}
