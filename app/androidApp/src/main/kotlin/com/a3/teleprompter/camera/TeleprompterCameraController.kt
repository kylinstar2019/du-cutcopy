package com.a3.teleprompter.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.Observer
import androidx.camera.core.ZoomState
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "TeleprompterCamera"
private const val REQUEST_CODE_PERMISSIONS = 7301

// 短于该时长的片段视为误触，直接丢弃
private const val MIN_SEGMENT_DURATION_MS = 500

internal const val DEFAULT_RATIO_INDEX = 3

private const val SEGMENT_FILE_PREFIX = "video-cache-"
private const val SEGMENT_FILE_EXTENSION = ".mp4"
private const val SEGMENT_THUMBNAIL_EXTENSION = ".jpg"
private const val GALLERY_FILE_PREFIX = "Teleprompter_"

// 这些结束原因下文件已被编码器正常收尾，可以保留
private val RECOVERABLE_FINALIZE_ERRORS = setOf(
  VideoRecordEvent.Finalize.ERROR_NONE,
  VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE
)

// 优先 1080p，不支持时退到 720p、480p，不会超过 1080p
// 惰性初始化：避免 JVM 单元测试加载文件时触发 CameraX 的 Android 依赖
private val RECORDER_QUALITY_SELECTOR by lazy {
  QualitySelector.fromOrderedList(
    listOf(Quality.FHD, Quality.HD, Quality.SD),
    FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD)
  )
}

/** 已保存的录制片段 */
internal data class VideoSegment(val path: String, val durationMs: Int, val thumbnailPath: String)

/**
 * 包装 Kuikly 回调，保证只触发一次。
 * Kuikly 侧的回调触发一次后即销毁，重复触发或静默不触发都会让页面状态出错，
 * 所以每条调用路径都必须且只能调用一次 reply。
 * Kuikly 的回调内部会切到自己的上下文队列，因此可以在任意线程调用。
 */
internal class KuiklyReply(
  private val callback: ((Any?) -> Unit)?,
  private val failureResult: Any,
  private val pendingReplies: MutableSet<KuiklyReply>
) {
  private val fired = AtomicBoolean(false)

  fun reply(result: Any) {
    if (fired.compareAndSet(false, true)) {
      pendingReplies.remove(this)
      callback?.invoke(result)
    }
  }

  fun replyFailure() {
    reply(failureResult)
  }
}

/**
 * 画幅下标对应的录制画幅族。
 * CameraX 的 Recorder 只支持 16:9 和 4:3 两种画幅族，
 * 0（9:18）、1（1:1）没有原生档位，取长宽比最接近的一族。
 */
internal fun recorderAspectRatioFor(ratioIndex: Int): Int? {
  return when (ratioIndex) {
    0, 3, 4 -> AspectRatio.RATIO_16_9
    1, 2, 5 -> AspectRatio.RATIO_4_3
    else -> null
  }
}

/**
 * 录制页相机能力的宿主实现：预览、录制、片段管理与保存。
 * 自身的方法与状态只在主线程访问；耗时操作交给 [ioExecutor]。
 */
internal class TeleprompterCameraController(private val activity: FragmentActivity) :
  LifecycleOwner, DefaultLifecycleObserver {

  /**
   * 相机实际绑定的生命周期。由宿主 Activity 驱动，
   * 这样可以先停录制再让 CameraX 关闭相机，录制不会因为相机关闭被打断。
   */
  private val cameraLifecycle = LifecycleRegistry(this)
  private val mainExecutor = ContextCompat.getMainExecutor(activity)
  private val ioExecutor = Executors.newSingleThreadExecutor()
  private val pendingReplies: MutableSet<KuiklyReply> = ConcurrentHashMap.newKeySet()
  private val pendingPermissionResults = mutableListOf<() -> Unit>()
  private val providerReadyTasks = mutableListOf<() -> Unit>()
  private val segments = mutableListOf<VideoSegment>()

  private var cameraProvider: ProcessCameraProvider? = null
  private var providerFuture: ListenableFuture<ProcessCameraProvider>? = null
  private var preview: Preview? = null
  private var videoCapture: VideoCapture<Recorder>? = null
  private var camera: Camera? = null
  private var previewView: PreviewView? = null
  // 只给同一个相机对象登记一次缩放监听，避免反复绑定时累积监听

  private var isFront = true
  // 当前已绑定到相机上的摄像头方向，用于判断切换时能否复用预览
  private var boundIsFront: Boolean? = null
  private var ratioIndex = DEFAULT_RATIO_INDEX
  private var zoomRatio = 1f
  private var recording: RecordingSession? = null
  private var destroyed = false

  private class RecordingSession(
    val file: File,
    val thumbnailFile: File,
    val startReply: KuiklyReply?,
    var stopReply: KuiklyReply? = null,
    var recording: Recording? = null,
    var started: Boolean = false
  )

  // 本模块解析到的 lifecycle 是 2.5.x 的 Java 接口版本，只能覆写 getLifecycle()
  override fun getLifecycle(): Lifecycle {
    return cameraLifecycle
  }

  init {
    activity.lifecycle.addObserver(this)
  }

  override fun onStart(owner: LifecycleOwner) {
    cameraLifecycle.currentState = Lifecycle.State.STARTED
  }

  override fun onStop(owner: LifecycleOwner) {
    recording?.recording?.stop()
    cameraLifecycle.currentState = Lifecycle.State.CREATED
  }

  override fun onDestroy(owner: LifecycleOwner) {
    destroyed = true
    cameraLifecycle.currentState = Lifecycle.State.DESTROYED
    pendingPermissionResults.clear()
    // 还没完成的调用统一回失败，避免 Kuikly 侧一直等待
    pendingReplies.toList().forEach { it.replyFailure() }
    ioExecutor.shutdown()
  }

  fun createReply(callback: ((Any?) -> Unit)?, failureResult: Any): KuiklyReply? {
    if (destroyed) {
      callback?.invoke(failureResult)
      return null
    }
    return KuiklyReply(callback, failureResult, pendingReplies).also { pendingReplies.add(it) }
  }

  fun attachPreviewView(view: PreviewView) {
    previewView = view
    preview?.setSurfaceProvider(view.surfaceProvider)
  }

  fun detachPreviewView(view: PreviewView) {
    if (previewView === view) {
      previewView = null
      preview?.setSurfaceProvider(null)
    }
  }

  /** 申请相机、麦克风权限；Android 9 及以下同时申请写入媒体库所需的存储权限 */
  fun requestPermissions(reply: KuiklyReply) {
    val missingPermissions = getRequiredPermissions().filter { !isPermissionGranted(it) }
    if (missingPermissions.isEmpty()) {
      reply.reply(mapOf("granted" to true))
      return
    }
    // granted 只反映录制所需的相机和麦克风；存储权限被拒只影响保存
    waitForPermissionResult(missingPermissions) {
      val hasRecordingPermissions = isPermissionGranted(Manifest.permission.CAMERA) &&
        isPermissionGranted(Manifest.permission.RECORD_AUDIO)
      reply.reply(mapOf("granted" to hasRecordingPermissions))
    }
  }

  fun onRequestPermissionsResult(requestCode: Int) {
    if (requestCode != REQUEST_CODE_PERMISSIONS) {
      return
    }
    val waiters = pendingPermissionResults.toList()
    pendingPermissionResults.clear()
    waiters.forEach { it() }
  }

  /** 启动预览；相机与画幅和当前一致时不重复绑定 */
  fun startPreview(isFront: Boolean, ratioIndex: Int, reply: KuiklyReply) {
    applyPreviewConfig(isFront, ratioIndex, reply)
  }

  fun switchCamera(isFront: Boolean, reply: KuiklyReply) {
    if (recording != null) {
      reply.replyFailure()
      return
    }
    applyPreviewConfig(isFront, ratioIndex, reply)
  }

  fun setAspectRatio(ratioIndex: Int, reply: KuiklyReply) {
    if (recording != null || recorderAspectRatioFor(ratioIndex) == null) {
      reply.replyFailure()
      return
    }
    applyPreviewConfig(isFront, ratioIndex, reply)
  }

  private fun applyPreviewConfig(isFront: Boolean, ratioIndex: Int, reply: KuiklyReply) {
    val isCurrentConfig = videoCapture != null && this.isFront == isFront && this.ratioIndex == ratioIndex
    if (isCurrentConfig) {
      // 相机和画幅都没变，不重复绑定，避免预览闪断
      reply.reply(mapOf("result" to true))
      return
    }
    val session = recording
    if (session != null) {
      // 录制期间不能改相机和画幅
      reply.replyFailure()
      return
    }
    if (!isPermissionGranted(Manifest.permission.CAMERA)) {
      reply.replyFailure()
      return
    }
    this.isFront = isFront
    this.ratioIndex = ratioIndex
    runWhenProviderReady {
      reply.reply(mapOf("result" to bindCamera()))
    }
  }

  fun startRecording(reply: KuiklyReply) {
    val capture = videoCapture
    if (capture == null || recording != null || !isPermissionGranted(Manifest.permission.CAMERA)) {
      reply.replyFailure()
      return
    }
    val file = createSegmentFile()
    val session = RecordingSession(file, getThumbnailFile(file), reply)
    try {
      val pendingRecording = capture.output.prepareRecording(activity, FileOutputOptions.Builder(file).build())
      // 没有麦克风权限时录制无声视频，而不是直接失败
      if (isPermissionGranted(Manifest.permission.RECORD_AUDIO)) {
        pendingRecording.withAudioEnabled()
      }
      recording = session
      session.recording = pendingRecording.start(mainExecutor) { event -> onRecordEvent(session, event) }
    } catch (e: Exception) {
      Log.w(TAG, "开始录制失败: ${e.message}")
      recording = null
      file.delete()
      reply.replyFailure()
    }
  }

  fun stopRecording(reply: KuiklyReply) {
    val session = recording
    val activeRecording = session?.recording
    if (session == null || activeRecording == null || session.stopReply != null) {
      reply.reply(mapOf("result" to false, "path" to "", "durationMs" to 0))
      return
    }
    session.stopReply = reply
    activeRecording.stop()
  }

  fun listSegments(reply: KuiklyReply) {
    // Kuikly 把 Map 转成 JSON 时只识别 List，不识别 Array，所以这里用 List
    val items = segments.map { "${it.path}\t${it.durationMs}\t${it.thumbnailPath}" }
    reply.reply(mapOf("segments" to items))
  }

  fun deleteSegment(path: String?, reply: KuiklyReply) {
    val file = resolveSegmentFile(path)
    // 正在录制的文件不允许删除
    if (file == null || recording?.file == file) {
      reply.replyFailure()
      return
    }
    val thumbnailFile = getThumbnailFile(file)
    val isDeleted = (file.delete() || !file.exists()) && (thumbnailFile.delete() || !thumbnailFile.exists())
    segments.removeAll { it.path == file.absolutePath }
    reply.reply(mapOf("result" to isDeleted))
  }

  /** 把片段保存到系统媒体库；多段先拼成一个文件，拼接失败时退化为逐段保存 */
  fun saveToGallery(paths: List<String>, reply: KuiklyReply) {
    val files = paths.mapNotNull { resolveSegmentFile(it) }
    val areAllFound = files.size == paths.size && files.all { it.isFile }
    if (files.isEmpty() || !areAllFound) {
      reply.reply(mapOf("success" to false, "count" to 0))
      return
    }
    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && !isPermissionGranted(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
      waitForPermissionResult(listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
        saveSegmentsToGallery(files, reply)
      }
      return
    }
    saveSegmentsToGallery(files, reply)
  }

  fun setZoom(ratio: Float) {
    if (ratio.isNaN() || ratio.isInfinite() || ratio <= 0f) {
      return
    }
    zoomRatio = ratio
    applyZoom()
  }

  fun focus(xPercent: Float, yPercent: Float) {
    val view = previewView ?: return
    val control = camera?.cameraControl ?: return
    val point = view.meteringPointFactory.createPoint(
      xPercent / 100f * view.width,
      yPercent / 100f * view.height
    )
    val action = FocusMeteringAction.Builder(
      point,
      FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
    ).build()
    control.startFocusAndMetering(action)
  }

  private fun getRequiredPermissions(): List<String> {
    val permissions = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
      permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
    return permissions
  }

  private fun isPermissionGranted(permission: String): Boolean {
    return ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED
  }

  /** 登记授权结果的等待者；已有授权弹窗在显示时只登记，不重复发起请求 */
  private fun waitForPermissionResult(permissions: List<String>, action: () -> Unit) {
    val isRequestInFlight = pendingPermissionResults.isNotEmpty()
    pendingPermissionResults.add(action)
    if (!isRequestInFlight) {
      ActivityCompat.requestPermissions(activity, permissions.toTypedArray(), REQUEST_CODE_PERMISSIONS)
    }
  }

  private fun runWhenProviderReady(task: () -> Unit) {
    if (cameraProvider != null) {
      task()
      return
    }
    providerReadyTasks.add(task)
    val future = providerFuture ?: ProcessCameraProvider.getInstance(activity).also { providerFuture = it }
    future.addListener({
      try {
        cameraProvider = future.get()
      } catch (e: Exception) {
        Log.w(TAG, "初始化相机失败: ${e.message}")
      }
      val tasks = providerReadyTasks.toList()
      providerReadyTasks.clear()
      tasks.forEach { it() }
    }, mainExecutor)
  }

  /**
   * 按摄像头和画幅绑定预览与录制用例。
   * 摄像头没变时保留正在显示的预览、只更换录制用例，切换画幅不会打断预览；
   * 首选画幅族绑定失败时退到相机默认画幅。
   */
  private fun bindCamera(): Boolean {
    val provider = cameraProvider ?: return false
    val cameraSelector = if (isFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
    val currentPreview = preview
    if (currentPreview != null && boundIsFront == isFront) {
      videoCapture?.let { provider.unbind(it) }
      try {
        val newVideoCapture = createVideoCapture(recorderAspectRatioFor(ratioIndex))
        val boundCamera = provider.bindToLifecycle(this, cameraSelector, currentPreview, newVideoCapture)
        camera = boundCamera
        videoCapture = newVideoCapture
        applyZoomAfterReady()
        return true
      } catch (e: Exception) {
        Log.w(TAG, "更换录制用例失败: ${e.message}")
      }
    }

    provider.unbindAll()
    camera = null
    preview = null
    videoCapture = null
    for (usesPreferredAspectRatio in listOf(true, false)) {
      try {
        val newPreview = if (usesPreferredAspectRatio) createPreview() else Preview.Builder().build()
        previewView?.let { newPreview.setSurfaceProvider(it.surfaceProvider) }
        val newVideoCapture = createVideoCapture(if (usesPreferredAspectRatio) recorderAspectRatioFor(ratioIndex) else null)
        val boundCamera = provider.bindToLifecycle(this, cameraSelector, newPreview, newVideoCapture)
        camera = boundCamera
        preview = newPreview
        videoCapture = newVideoCapture
        boundIsFront = isFront
        applyZoomAfterReady()
        return true
      } catch (e: Exception) {
        Log.w(TAG, "绑定相机失败: ${e.message}")
        provider.unbindAll()
      }
    }
    return false
  }

  /**
   * 预览固定使用 4:3 画幅族（通常是相机传感器的完整取景范围）。
   * PreviewView 以 FILL_CENTER 铺满所选画幅时显示的是居中裁切，与成片居中裁到该画幅的结果一致，
   * 因此切换画幅时不需要更换预览。
   */
  private fun createPreview(): Preview {
    return Preview.Builder()
      .setResolutionSelector(
        ResolutionSelector.Builder()
          .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
          .build()
      )
      .build()
  }

  private fun createVideoCapture(recorderAspectRatio: Int?): VideoCapture<Recorder> {
    val recorderBuilder = Recorder.Builder().setQualitySelector(RECORDER_QUALITY_SELECTOR)
    if (recorderAspectRatio != null) {
      recorderBuilder.setAspectRatio(recorderAspectRatio)
    }
    return VideoCapture.withOutput(recorderBuilder.build())
  }

  /**
   * bind 后 zoomState 可能还没就绪，等第一次状态变化时应用一次目标倍率。
   * 注意绝不能持续观察 zoomState 并在回调里 setZoomRatio——那会形成
   * “观察→setZoom→状态变化→再观察回调”的自激循环导致 OOM（已在模拟器复现）。
   */
  private fun applyZoomAfterReady() {
    val info = camera?.cameraInfo ?: return
    val pending = object : Observer<ZoomState> {
      override fun onChanged(state: ZoomState) {
        info.zoomState.removeObserver(this)
        applyZoom()
      }
    }
    info.zoomState.observe(this, pending)
  }

  private fun applyZoom() {
    val zoomState = camera?.cameraInfo?.zoomState?.value ?: return
    camera?.cameraControl?.setZoomRatio(zoomRatio.coerceIn(zoomState.minZoomRatio, zoomState.maxZoomRatio))
  }

  private fun onRecordEvent(session: RecordingSession, event: VideoRecordEvent) {
    if (recording !== session) {
      return
    }
    when (event) {
      is VideoRecordEvent.Start -> {
        session.started = true
        session.startReply?.reply(mapOf("result" to true))
      }

      is VideoRecordEvent.Finalize -> finalizeRecording(session, event)
    }
  }

  /** 录制文件已落盘：时长达标才登记为片段，否则删除 */
  private fun finalizeRecording(session: RecordingSession, event: VideoRecordEvent.Finalize) {
    recording = null
    val durationMs = (event.recordingStats.recordedDurationNanos / 1_000_000).toInt()
    val isUsable = session.started && durationMs >= MIN_SEGMENT_DURATION_MS && event.error in RECOVERABLE_FINALIZE_ERRORS
    if (!isUsable) {
      Log.w(TAG, "丢弃录制片段，error=${event.error} durationMs=$durationMs")
      session.file.delete()
      session.thumbnailFile.delete()
      // startReply 若已回过 true，这里不会重复触发
      session.startReply?.replyFailure()
      session.stopReply?.reply(mapOf("result" to false, "path" to "", "durationMs" to durationMs))
      return
    }
    if (destroyed) {
      return
    }
    ioExecutor.execute {
      val hasThumbnail = createVideoThumbnail(session.file.absolutePath, session.thumbnailFile.absolutePath)
      val thumbnailPath = if (hasThumbnail) session.thumbnailFile.absolutePath else ""
      mainExecutor.execute { addSegment(session, durationMs, thumbnailPath) }
    }
  }

  private fun addSegment(session: RecordingSession, durationMs: Int, thumbnailPath: String) {
    if (destroyed) {
      return
    }
    segments.add(VideoSegment(session.file.absolutePath, durationMs, thumbnailPath))
    session.stopReply?.reply(mapOf("result" to true, "path" to session.file.absolutePath, "durationMs" to durationMs))
  }

  /** 在 [ioExecutor] 中执行：多段拼成一个文件写入，拼接失败则逐段写入 */
  private fun saveSegmentsToGallery(files: List<File>, reply: KuiklyReply) {
    ioExecutor.execute {
      val timestamp = System.currentTimeMillis()
      var savedCount = 0
      var areAllSaved = false
      if (files.size == 1) {
        areAllSaved = GalleryVideoWriter.write(activity, files[0], getGalleryFileName(timestamp, 1))
      } else {
        val mergedFile = File(activity.cacheDir, "video-merge-$timestamp.mp4")
        val isMerged = VideoConcatenator.concat(files.map { it.absolutePath }, mergedFile)
        areAllSaved = isMerged && GalleryVideoWriter.write(activity, mergedFile, getGalleryFileName(timestamp, 1))
        mergedFile.delete()
      }
      if (areAllSaved) {
        savedCount = 1
      } else if (files.size > 1) {
        // 拼接或写入合并文件失败：退化为逐段写入媒体库
        savedCount = files.indices.count { GalleryVideoWriter.write(activity, files[it], getGalleryFileName(timestamp, it + 1)) }
        areAllSaved = savedCount == files.size
      }
      reply.reply(mapOf("success" to areAllSaved, "count" to savedCount))
    }
  }

  private fun createSegmentFile(): File {
    var timestamp = System.currentTimeMillis()
    while (getSegmentFile(timestamp).exists()) {
      timestamp++
    }
    return getSegmentFile(timestamp)
  }

  private fun getSegmentFile(timestamp: Long): File {
    return File(activity.cacheDir, "$SEGMENT_FILE_PREFIX$timestamp$SEGMENT_FILE_EXTENSION")
  }

  private fun getThumbnailFile(segmentFile: File): File {
    return File(segmentFile.parentFile, segmentFile.nameWithoutExtension + SEGMENT_THUMBNAIL_EXTENSION)
  }

  private fun getGalleryFileName(timestamp: Long, index: Int): String {
    return "$GALLERY_FILE_PREFIX${timestamp}_$index$SEGMENT_FILE_EXTENSION"
  }

  /** 只接受应用缓存目录下本模块命名的片段文件，避免误删其他文件 */
  private fun resolveSegmentFile(path: String?): File? {
    if (path.isNullOrBlank()) {
      return null
    }
    return try {
      val file = File(path).canonicalFile
      val isOwnedSegment = file.parentFile == activity.cacheDir.canonicalFile &&
        file.name.startsWith(SEGMENT_FILE_PREFIX) &&
        file.name.endsWith(SEGMENT_FILE_EXTENSION)
      if (isOwnedSegment) file else null
    } catch (e: IOException) {
      null
    }
  }
}
