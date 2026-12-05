package com.a3.teleprompter.shared

import com.tencent.kuikly.core.datetime.DateTime
import com.tencent.kuikly.core.module.SharedPreferencesModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONArray
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject

/** 选中一条台词准备去拍摄时发出的事件名，参数为 id、title、content */
const val SCRIPT_PICKED_EVENT = "teleprompter_script_picked"

/**
 * 一条台词
 * @property id 本地自增主键，[ScriptStore.EMPTY_ID] 表示还没有入库
 * @property tick 最后修改时间（毫秒）
 */
class Script(val id: Int, val title: String, val content: String, val tick: Long)

/**
 * 台词的本地存储：全部台词序列化成一个 JSON 数组，存在 SharedPreferences 的单个键里
 */
object ScriptStore {
  const val MAX_COUNT = 300
  const val EMPTY_ID = -1
  private const val STORE_KEY = "teleprompter_scripts"
  private const val AUTO_TITLE_LENGTH = 10

  /** 读取全部台词，按修改时间倒序 */
  fun loadScripts(sp: SharedPreferencesModule): List<Script> {
    val raw = sp.getString(STORE_KEY)
    if (raw.isEmpty()) {
      return listOf()
    }
    val array = JSONArray(raw)
    val scripts = mutableListOf<Script>()
    for (index in 0 until array.length()) {
      val item = array.optJSONObject(index)
      if (item != null) {
        scripts.add(Script(item.optInt("id"), item.optString("title"), item.optString("content"), item.optLong("tick")))
      }
    }
    return scripts.sortedByDescending { it.tick }
  }

  /** 取修改时间最新的一条，没有台词时返回 null */
  fun loadLatestScript(sp: SharedPreferencesModule): Script? {
    return loadScripts(sp).firstOrNull()
  }

  /**
   * 保存正文：id 有效则更新该条，否则新增一条。标题一律按正文重新生成
   * @return 入库后的台词；新增时条数已达上限则返回 null
   */
  fun saveContent(sp: SharedPreferencesModule, id: Int, content: String): Script? {
    val scripts = loadScripts(sp).toMutableList()
    val index = scripts.indexOfFirst { it.id == id }
    val tick = DateTime.currentTimestamp()
    if (index < 0) {
      if (scripts.size >= MAX_COUNT) {
        return null
      }
      val script = Script(nextId(scripts), makeTitle(content), content, tick)
      scripts.add(script)
      saveScripts(sp, scripts)
      return script
    }
    val updated = Script(id, makeTitle(content), content, tick)
    scripts[index] = updated
    saveScripts(sp, scripts)
    return updated
  }

  /** 重命名：只改标题和修改时间 */
  fun renameScript(sp: SharedPreferencesModule, id: Int, title: String) {
    val scripts = loadScripts(sp)
    val index = scripts.indexOfFirst { it.id == id }
    if (index < 0) {
      return
    }
    val old = scripts[index]
    val renamed = scripts.toMutableList()
    renamed[index] = Script(id, title, old.content, DateTime.currentTimestamp())
    saveScripts(sp, renamed)
  }

  fun deleteScript(sp: SharedPreferencesModule, id: Int) {
    val rest = loadScripts(sp).filterNot { it.id == id }
    saveScripts(sp, rest)
  }

  /** 标题自动取正文前 10 个字，超过时加「...」 */
  fun makeTitle(content: String): String {
    val plain = content.replace('\n', ' ').replace('\r', ' ')
    return if (plain.length > AUTO_TITLE_LENGTH) plain.take(AUTO_TITLE_LENGTH) + "..." else plain
  }

  private fun saveScripts(sp: SharedPreferencesModule, scripts: List<Script>) {
    val array = JSONArray()
    for (script in scripts) {
      array.put(JSONObject().apply {
        put("id", script.id)
        put("title", script.title)
        put("content", script.content)
        put("tick", script.tick)
      })
    }
    sp.setString(STORE_KEY, array.toString())
  }

  private fun nextId(scripts: List<Script>): Int {
    return (scripts.maxOfOrNull { it.id } ?: 0) + 1
  }
}
