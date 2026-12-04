package com.a3.teleprompter.adapter

import com.tencent.kuikly.core.render.android.adapter.IKRThreadAdapter
import java.util.concurrent.Executors

class KRThreadAdapter : IKRThreadAdapter {

  override fun executeOnSubThread(task: () -> Unit) {
    subThreadPool.execute(task)
  }
}

private val subThreadPool = Executors.newFixedThreadPool(2)
