package com.a3.teleprompter.camera

import android.content.Context
import android.content.ContextWrapper
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import androidx.camera.view.PreviewView
import com.a3.teleprompter.TeleprompterActivity
import com.tencent.kuikly.core.render.android.export.IKuiklyRenderViewExport

/**
 * 提词器相机预览视图：只负责显示 CameraX 画面，预览的启停与手势都通过 Module 驱动。
 * PreviewView 是 final 无法继承，改为外层 FrameLayout 组合一个铺满的 PreviewView。
 */
internal class TeleprompterCameraView(context: Context) : FrameLayout(context), IKuiklyRenderViewExport {

  // 用 TextureView 显示，层级和裁剪行为与普通 View 一致，不会盖住上层的 Kuikly 视图
  private val previewView = PreviewView(context).apply {
    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    // 等比放大到铺满整个视图，超出部分裁掉
    scaleType = PreviewView.ScaleType.FILL_CENTER
  }

  private var controller: TeleprompterCameraController? = null

  // 捏合变焦：Android 渲染层没有 pinch 事件，在 View 内部监听多指缩放后直接调控制器
  private var pinchZoom = ZOOM_MIN
  private val scaleDetector = ScaleGestureDetector(
    context,
    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
      override fun onScale(detector: ScaleGestureDetector): Boolean {
        pinchZoom = (pinchZoom * detector.scaleFactor).coerceIn(ZOOM_MIN, ZOOM_MAX)
        controller?.setZoom(pinchZoom)
        return true
      }
    }
  )

  override fun dispatchTouchEvent(event: MotionEvent): Boolean {
    scaleDetector.onTouchEvent(event)
    return super.dispatchTouchEvent(event)
  }

  init {
    addView(previewView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    controller = context.findHostActivity()?.cameraController
    controller?.attachPreviewView(previewView)
  }

  override fun onDetachedFromWindow() {
    detachFromController()
    super.onDetachedFromWindow()
  }

  override fun onDestroy() {
    detachFromController()
    super.onDestroy()
  }

  private fun detachFromController() {
    controller?.detachPreviewView(previewView)
    controller = null
  }

  companion object {
    const val VIEW_NAME = "TeleprompterCameraView"

    // 可捏合的倍率区间，实际会被相机的最小/最大变焦再截一次
    private const val ZOOM_MIN = 1f
    private const val ZOOM_MAX = 8f

    // Kuikly 传入的是包了一层 Activity 的 ContextWrapper，需要逐层找到宿主 Activity
    private fun Context.findHostActivity(): TeleprompterActivity? {
      var currentContext: Context = this
      while (currentContext is ContextWrapper && currentContext !is TeleprompterActivity) {
        currentContext = currentContext.baseContext
      }
      return currentContext as? TeleprompterActivity
    }
  }
}
