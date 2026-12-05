package com.a3.teleprompter.camera

import androidx.camera.core.AspectRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class CameraContractLogicTest {

  @Test
  fun mapRatioIndexToNearestRecorderAspectRatio() {
    // 9:16、16:9 以及没有原生档位的 9:18 归到 16:9
    assertEquals(AspectRatio.RATIO_16_9, recorderAspectRatioFor(0))
    assertEquals(AspectRatio.RATIO_16_9, recorderAspectRatioFor(3))
    assertEquals(AspectRatio.RATIO_16_9, recorderAspectRatioFor(4))
    // 3:4、4:3 以及没有原生档位的 1:1 归到 4:3
    assertEquals(AspectRatio.RATIO_4_3, recorderAspectRatioFor(1))
    assertEquals(AspectRatio.RATIO_4_3, recorderAspectRatioFor(2))
    assertEquals(AspectRatio.RATIO_4_3, recorderAspectRatioFor(5))
    assertNull(recorderAspectRatioFor(-1))
    assertNull(recorderAspectRatioFor(6))
  }

  @Test
  fun replyOnlyOnceAcrossThreads() {
    val pendingReplies = ConcurrentHashMap.newKeySet<KuiklyReply>()
    val invokeCount = AtomicInteger(0)
    val reply = KuiklyReply({ invokeCount.incrementAndGet() }, mapOf("result" to false), pendingReplies)
    pendingReplies.add(reply)

    val threadCount = 8
    val startLatch = CountDownLatch(1)
    val doneLatch = CountDownLatch(threadCount)
    val executor = Executors.newFixedThreadPool(threadCount)
    repeat(threadCount) {
      executor.execute {
        startLatch.await()
        reply.reply(mapOf("result" to true))
        doneLatch.countDown()
      }
    }
    startLatch.countDown()
    assertTrue(doneLatch.await(5, TimeUnit.SECONDS))
    executor.shutdownNow()

    assertEquals(1, invokeCount.get())
    assertTrue(pendingReplies.isEmpty())
  }

  @Test
  fun replyFailureAfterSuccessIsIgnored() {
    val pendingReplies = ConcurrentHashMap.newKeySet<KuiklyReply>()
    val results = mutableListOf<Any>()
    val reply = KuiklyReply({ value -> value?.let { results.add(it) } }, mapOf("result" to false), pendingReplies)
    pendingReplies.add(reply)

    reply.reply(mapOf("result" to true))
    reply.replyFailure()

    assertEquals(1, results.size)
    assertEquals(mapOf("result" to true), results.first())
    assertFalse(pendingReplies.contains(reply))
  }
}
