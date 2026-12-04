package com.a3.teleprompter.adapter

import android.util.Log
import com.tencent.kuikly.core.render.android.adapter.IKRUncaughtExceptionHandlerAdapter

object KRUncaughtExceptionHandlerAdapter : IKRUncaughtExceptionHandlerAdapter {

  private const val TAG = "KuiklyException"

  override fun uncaughtException(throwable: Throwable) {
    Log.e(TAG, "Kuikly 未捕获异常", throwable)
  }
}
