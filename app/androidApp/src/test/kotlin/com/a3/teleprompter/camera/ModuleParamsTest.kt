package com.a3.teleprompter.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModuleParamsTest {

  @Test
  fun readNamedValuesFromJson() {
    val params = ModuleParams.fromJson("""{"front":false,"ratioIndex":2,"ratio":1.5,"path":"/a/b.mp4"}""")
    assertEquals(false, params.readBoolean("front", 0, true))
    assertEquals(2, params.readInt("ratioIndex", 1, 3))
    assertEquals(1.5f, params.readFloat("ratio", 0, 1f), 0f)
    assertEquals("/a/b.mp4", params.readString("path", 0))
  }

  @Test
  fun readOrderedValuesFromArray() {
    val params = ModuleParams.fromOrderedArgs(listOf(true, 1, "1.25", "/c/d.mp4"))
    assertEquals(true, params.readBoolean("front", 0, false))
    assertEquals(1, params.readInt("ratioIndex", 1, 3))
    assertEquals(1.25f, params.readFloat("ratio", 2, 1f), 0f)
    assertEquals("/c/d.mp4", params.readString("path", 3))
  }

  @Test
  fun acceptLooselyTypedArrayValues() {
    val params = ModuleParams.fromOrderedArgs(listOf(0, "2"))
    assertEquals(false, params.readBoolean("front", 0, true))
    assertEquals(2, params.readInt("ratioIndex", 1, 3))
  }

  @Test
  fun returnDefaultsWhenValuesAreMissing() {
    val emptyParams = ModuleParams.fromJson(null)
    assertEquals(true, emptyParams.readBoolean("front", 0, true))
    assertEquals(3, emptyParams.readInt("ratioIndex", 1, 3))
    assertNull(emptyParams.readString("path", 0))

    val jsonWithNull = ModuleParams.fromJson("""{"front":null}""")
    assertEquals(true, jsonWithNull.readBoolean("front", 0, true))
  }

  @Test
  fun treatNonJsonStringAsSingleOrderedValue() {
    val params = ModuleParams.fromJson("/data/video-cache-1.mp4")
    assertEquals("/data/video-cache-1.mp4", params.readString("path", 0))
  }

  @Test
  fun readPathListFromJsonArrayAndJoinedString() {
    val fromArray = ModuleParams.fromJson("""{"paths":["/a.mp4","/b.mp4"]}""")
    assertEquals(listOf("/a.mp4", "/b.mp4"), fromArray.readStringList("paths", 0))

    val fromJoinedString = ModuleParams.fromOrderedArgs(listOf("/a.mp4\t/b.mp4\n/c.mp4"))
    assertEquals(listOf("/a.mp4", "/b.mp4", "/c.mp4"), fromJoinedString.readStringList("paths", 0))
  }
}
