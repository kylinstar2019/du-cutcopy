package com.a3.teleprompter

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.tencent.kuikly.core.render.android.css.ktx.toMap
import com.tencent.kuikly.core.render.android.expand.KuiklyRenderViewBaseDelegator
import com.tencent.kuikly.core.render.android.expand.KuiklyRenderViewBaseDelegatorDelegate
import org.json.JSONObject

class TeleprompterActivity : AppCompatActivity() {

  private lateinit var kuiklyRenderViewDelegator: KuiklyRenderViewBaseDelegator

  private val pageName: String
    get() = intent.getStringExtra(KEY_PAGE_NAME) ?: DEFAULT_PAGE_NAME

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val pageContainer = FrameLayout(this)
    // Android 15+ 强制沉浸式，容器避让系统栏，避免页面标题被状态栏遮挡
    pageContainer.fitsSystemWindows = true
    setContentView(pageContainer)
    kuiklyRenderViewDelegator = KuiklyRenderViewBaseDelegator(object : KuiklyRenderViewBaseDelegatorDelegate {})
    kuiklyRenderViewDelegator.onAttach(pageContainer, "", pageName, readPageData())
  }

  override fun onResume() {
    super.onResume()
    kuiklyRenderViewDelegator.onResume()
  }

  override fun onPause() {
    super.onPause()
    kuiklyRenderViewDelegator.onPause()
  }

  override fun onDestroy() {
    super.onDestroy()
    kuiklyRenderViewDelegator.onDetach()
  }

  private fun readPageData(): Map<String, Any> {
    val pageDataJson = intent.getStringExtra(KEY_PAGE_DATA) ?: return emptyMap()
    return JSONObject(pageDataJson).toMap()
  }

  companion object {
    private const val KEY_PAGE_NAME = "pageName"
    private const val KEY_PAGE_DATA = "pageData"
    private const val DEFAULT_PAGE_NAME = "teleprompter"

    fun start(context: Context, pageName: String, pageData: JSONObject) {
      val intent = Intent(context, TeleprompterActivity::class.java)
        .putExtra(KEY_PAGE_NAME, pageName)
        .putExtra(KEY_PAGE_DATA, pageData.toString())
      context.startActivity(intent)
    }
  }
}
