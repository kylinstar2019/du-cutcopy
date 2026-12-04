package com.a3.teleprompter.adapter

import android.app.Activity
import android.content.Context
import com.a3.teleprompter.TeleprompterActivity
import com.tencent.kuikly.core.render.android.adapter.IKRRouterAdapter
import org.json.JSONObject

class KRRouterAdapter : IKRRouterAdapter {

  override fun openPage(context: Context, pageName: String, pageData: JSONObject) {
    TeleprompterActivity.start(context, pageName, pageData)
  }

  override fun closePage(context: Context) {
    (context as? Activity)?.finish()
  }
}
