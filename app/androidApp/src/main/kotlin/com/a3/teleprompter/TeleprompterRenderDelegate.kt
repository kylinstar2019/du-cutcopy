package com.a3.teleprompter

import com.a3.teleprompter.camera.TeleprompterCameraModule
import com.a3.teleprompter.camera.TeleprompterCameraView
import com.tencent.kuikly.core.render.android.IKuiklyRenderExport
import com.tencent.kuikly.core.render.android.expand.KuiklyRenderViewBaseDelegatorDelegate

/** 向 Kuikly 注册宿主提供的扩展 View 与 Module */
internal class TeleprompterRenderDelegate : KuiklyRenderViewBaseDelegatorDelegate {

  override fun registerExternalRenderView(kuiklyRenderExport: IKuiklyRenderExport) {
    // 尾随 lambda 会绑到最后一个参数 shadowExportCreator，必须按位置传 view 创建器
    kuiklyRenderExport.renderViewExport(
      TeleprompterCameraView.VIEW_NAME,
      { context -> TeleprompterCameraView(context) }
    )
  }

  override fun registerExternalModule(kuiklyRenderExport: IKuiklyRenderExport) {
    kuiklyRenderExport.moduleExport(TeleprompterCameraModule.MODULE_NAME) { TeleprompterCameraModule() }
  }
}
