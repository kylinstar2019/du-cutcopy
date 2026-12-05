package com.a3.teleprompter

import android.app.Application
import com.a3.teleprompter.adapter.KRImageAdapter
import com.a3.teleprompter.adapter.KRLogAdapter
import com.a3.teleprompter.adapter.KRRouterAdapter
import com.a3.teleprompter.adapter.KRThreadAdapter
import com.a3.teleprompter.adapter.KRUncaughtExceptionHandlerAdapter
import com.tencent.kuikly.core.render.android.adapter.KuiklyRenderAdapterManager

class TeleprompterApplication : Application() {

  override fun onCreate() {
    super.onCreate()
    KRImageAdapter.init(this)
    setupKuiklyAdapters()
  }

  private fun setupKuiklyAdapters() {
    with(KuiklyRenderAdapterManager) {
      krImageAdapter = KRImageAdapter
      krLogAdapter = KRLogAdapter
      krUncaughtExceptionHandlerAdapter = KRUncaughtExceptionHandlerAdapter
      krRouterAdapter = KRRouterAdapter()
      krThreadAdapter = KRThreadAdapter()
    }
  }
}
