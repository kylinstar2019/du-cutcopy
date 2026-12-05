package com.a3.teleprompter.camera

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Kuikly 传入的方法参数。
 * 兼容两种写法：具名参数的 JSON 字符串（如 {"front":true,"ratioIndex":3}），
 * 或按契约参数顺序排列的基本类型数组（如 arrayOf(true, 3)）。
 */
internal class ModuleParams private constructor(
  private val json: JSONObject?,
  private val orderedArgs: List<Any?>
) {

  fun readBoolean(name: String, index: Int, defaultValue: Boolean): Boolean {
    return when (val value = readRawValue(name, index)) {
      is Boolean -> value
      is Number -> value.toInt() != 0
      is String -> value == "true" || value == "1"
      else -> defaultValue
    }
  }

  fun readInt(name: String, index: Int, defaultValue: Int): Int {
    return when (val value = readRawValue(name, index)) {
      is Number -> value.toInt()
      is Boolean -> if (value) 1 else 0
      is String -> value.toIntOrNull() ?: defaultValue
      else -> defaultValue
    }
  }

  fun readFloat(name: String, index: Int, defaultValue: Float): Float {
    return when (val value = readRawValue(name, index)) {
      is Number -> value.toFloat()
      is String -> value.toFloatOrNull() ?: defaultValue
      else -> defaultValue
    }
  }

  fun readString(name: String, index: Int): String? {
    return readRawValue(name, index) as? String
  }

  /** 字符串数组：支持 JSON 数组，也支持用换行或制表符拼接的字符串 */
  fun readStringList(name: String, index: Int): List<String> {
    return when (val value = readRawValue(name, index)) {
      is JSONArray -> List(value.length()) { value.optString(it) }
      is Array<*> -> value.mapNotNull { it as? String }
      is List<*> -> value.mapNotNull { it as? String }
      is String -> value.split('\n', '\t').map { it.trim() }.filter { it.isNotEmpty() }
      else -> emptyList()
    }
  }

  private fun readRawValue(name: String, index: Int): Any? {
    if (json != null) {
      return if (json.isNull(name)) null else json.opt(name)
    }
    return orderedArgs.getOrNull(index)
  }

  companion object {
    fun fromJson(jsonString: String?): ModuleParams {
      if (jsonString.isNullOrBlank()) {
        return ModuleParams(null, emptyList())
      }
      return try {
        ModuleParams(JSONObject(jsonString), emptyList())
      } catch (e: JSONException) {
        // 不是 JSON 对象时当作单个位置参数，例如直接传入片段路径
        ModuleParams(null, listOf(jsonString))
      }
    }

    fun fromOrderedArgs(args: List<Any?>): ModuleParams {
      return ModuleParams(null, args)
    }
  }
}
