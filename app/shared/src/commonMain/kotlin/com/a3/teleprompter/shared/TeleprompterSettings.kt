package com.a3.teleprompter.shared

import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.module.SharedPreferencesModule
import com.tencent.kuikly.core.reactive.handler.observable
import kotlin.math.ceil

/** 提词器的设置项，持久化键名沿用原 App */
class TeleprompterSettings(private val sp: SharedPreferencesModule) {
  /** 9 个固定色块，第 1 个是默认高亮色 */
  val colorOptions: List<Color> = listOf(
    0xFFFEFFFEL, 0xFF434343L, 0xFF000000L, 0xFFFE767DL, 0xFFFF6C00L,
    0xFFFED800L, 0xFF5EE76BL, 0xFF37C5EFL, 0xFF968BFFL
  ).map { Color(it) }

  /** 跟随模式开关：界面上保留，但复刻版固定按滚动模式工作 */
  var followMode by observable(readInt(KEY_TOGGLE, 1) == 1)
    private set

  /** 提词速度，取值 10 ~ 50 */
  var speed by observable(readInt(KEY_SPEED, DEFAULT_SPEED))
    private set

  /** 字号，单位 dp，取值 10 ~ 50 */
  var fontSize by observable(readInt(KEY_TEXT_SIZE, DEFAULT_FONT_SIZE))
    private set

  /** 背景透明：黑色背景的不透明度，取值 0 ~ 100 */
  var bgAlphaPercent by observable(readInt(KEY_BG, DEFAULT_BG_ALPHA))
    private set

  /** 字体颜色在 [colorOptions] 里的下标 */
  var colorIndex by observable(readColorIndex())
    private set

  /** 台词高亮色 */
  val highlightColor: Color
    get() = colorOptions[colorIndex]

  /** 未高亮文字的颜色：高亮色的 60% 不透明度 */
  val dimColor: Color
    get() = highlightColor.opacity(DIM_OPACITY)

  /** 提词容器的背景色 */
  val bgColor: Color
    get() = Color.BLACK.opacity(bgAlphaPercent / 100f)

  /** 滚动模式每个 tick 的间隔（毫秒）：取整(900 ÷ 速度值) */
  val intervalMs: Int
    get() = BASE_INTERVAL_MS / speed

  /** 预计拍摄秒数：字数 × 0.24 秒 ÷ 速度倍数，向上取整 */
  fun estimateSeconds(charCount: Int): Int {
    return ceil(charCount * SECONDS_PER_CHAR / (speed / DEFAULT_SPEED.toFloat())).toInt()
  }

  fun updateFollowMode(on: Boolean) {
    followMode = on
    writeInt(KEY_TOGGLE, if (on) 1 else 0)
  }

  fun updateSpeed(value: Int) {
    speed = value.coerceIn(MIN_VALUE, MAX_VALUE)
    writeInt(KEY_SPEED, speed)
  }

  fun updateFontSize(value: Int) {
    fontSize = value.coerceIn(MIN_VALUE, MAX_VALUE)
    writeInt(KEY_TEXT_SIZE, fontSize)
  }

  fun updateBgAlphaPercent(value: Int) {
    bgAlphaPercent = value.coerceIn(0, 100)
    writeInt(KEY_BG, bgAlphaPercent)
  }

  fun updateColorIndex(value: Int) {
    colorIndex = value.coerceIn(0, colorOptions.lastIndex)
    // 存的是颜色值本身
    writeInt(KEY_COLOR, highlightColor.hexColor.toInt())
  }

  /** 恢复默认：字号 30、速度 30、背景 20、默认颜色 */
  fun resetDefaults() {
    updateSpeed(DEFAULT_SPEED)
    updateFontSize(DEFAULT_FONT_SIZE)
    updateBgAlphaPercent(DEFAULT_BG_ALPHA)
    updateColorIndex(0)
  }

  private fun readColorIndex(): Int {
    val defaultColor = colorOptions[0].hexColor.toInt()
    return colorOptions.indexOfFirst { it.hexColor.toInt() == readInt(KEY_COLOR, defaultColor) }.coerceAtLeast(0)
  }

  private fun readInt(key: String, default: Int): Int {
    return sp.getInt(key) ?: default
  }

  private fun writeInt(key: String, value: Int) {
    sp.setInt(key, value)
  }

  private companion object {
    const val KEY_TOGGLE = "teleprompter_controller_toggle"
    const val KEY_SPEED = "teleprompter_controller_scroll_speed"
    const val KEY_TEXT_SIZE = "teleprompter_controller_text_size"
    const val KEY_BG = "teleprompter_text_color_bg"
    const val KEY_COLOR = "teleprompter_controller_text_color"

    const val MIN_VALUE = 10
    const val MAX_VALUE = 50
    const val DEFAULT_SPEED = 30
    const val DEFAULT_FONT_SIZE = 30
    const val DEFAULT_BG_ALPHA = 20
    const val BASE_INTERVAL_MS = 900
    const val DIM_OPACITY = 0.6f
    const val SECONDS_PER_CHAR = 0.24
  }
}
