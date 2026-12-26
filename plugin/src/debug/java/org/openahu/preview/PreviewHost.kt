package org.openahu.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.TextView
import com.ahu.ahutong.core.plugin.*
import java.io.File
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal enum class Scenario(val title: String) {
    SAMPLE("示例数据"), EMPTY("空列表"), MISSING("无缓存"), DENIED("拒绝授权")
}

internal class PreviewHost(
    override val pluginContext: Context,
    private val plugin: AhuPlugin,
    private val scenario: Scenario,
    private val domains: Set<String>,
    private val pick: (PluginUriCallback) -> Unit,
    private val exit: () -> Unit
) : PluginHostServices, PluginServices {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var active = true
    override val lifecycle = PreviewLifecycle()
    private val prefs = pluginContext.getSharedPreferences("preview.${plugin.meta.id}", Context.MODE_PRIVATE)
    private val storage = object : PluginStorage {
        private val data get() = prefs.also { requireGrant(PluginCapability.PLUGIN_STORAGE) }
        override fun getString(key: String) = data.getString(key, null)
        override fun getBoolean(key: String) = if (data.contains(key)) data.getBoolean(key, false) else null
        override fun getLong(key: String) = if (data.contains(key)) data.getLong(key, 0) else null
        override fun putString(key: String, value: String) = data.edit().putString(key, value).apply()
        override fun putLong(key: String, value: Long) = data.edit().putLong(key, value).apply()
        override fun putBoolean(key: String, value: Boolean) = data.edit().putBoolean(key, value).apply()
        override fun remove(key: String) = data.edit().remove(key).apply()
        override fun clear() = data.edit().clear().apply()
    }

    override fun granted(capability: PluginCapability) = active && scenario != Scenario.DENIED && capability in plugin.capabilities
    private fun requireGrant(cap: PluginCapability) {
        if (!granted(cap)) throw PluginCapabilityDeniedException(cap, plugin.meta.id)
    }

    private fun <T> snapshot(cap: PluginCapability, rows: List<T>, deliver: (List<T>?) -> Unit) {
        requireGrant(cap)
        main.post {
            if (granted(cap)) deliver(when (scenario) {
                Scenario.SAMPLE -> rows
                Scenario.EMPTY -> emptyList()
                else -> null
            })
        }
    }

    private val schedule = object : PluginScheduleService {
        override fun read(callback: PluginScheduleCallback) = snapshot(PluginCapability.SCHEDULE_READ, listOf(
            PluginCourse("高等数学", "博学楼 A201", 1, 1),
            PluginCourse("大学英语", "文典楼 B305", 1, 5),
            PluginCourse("数据结构", "计算中心 302", 3, 3),
            PluginCourse("摄影基础", "艺术楼 101", 5, 7)
        ), callback::onResult)
    }
    private val exams = PluginExamService { callback ->
        snapshot(PluginCapability.EXAM_READ, listOf(PluginExam("高等数学", "2027-01-12 09:00", "A201")), callback::onResult)
    }
    private val grades = PluginGradeService { callback ->
        snapshot(PluginCapability.GRADE_READ, listOf(PluginGrade("2026-2027", "1", "数据结构", "88", "3", "3.7")), callback::onResult)
    }
    private val network = object : PluginHttpClient {
        override fun execute(request: PluginHttpRequest): PluginHttpResponse {
            requireGrant(PluginCapability.NETWORK)
            check(Looper.myLooper() != Looper.getMainLooper()) { "Call execute on a worker thread" }
            val uri = URI(request.url)
            require(uri.scheme == "https" && uri.host in domains && uri.port in setOf(-1, 443) && uri.userInfo == null)
            require(request.headers.keys.none { it.equals("Host", ignoreCase = true) })
            val body = when (scenario) {
                Scenario.SAMPLE -> "{\"items\":[{\"title\":\"示例公告\"}]}"
                Scenario.EMPTY -> "{\"items\":[]}"
                else -> "{\"error\":\"offline\"}"
            }
            return PluginHttpResponse(if (scenario == Scenario.MISSING) 503 else 200,
                mapOf("Content-Type" to listOf("application/json")), body.encodeToByteArray())
        }
    }
    private val picker = PluginImagePicker(::pickImage)
    private val camera = SyntheticCamera(pluginContext) { granted(PluginCapability.CAMERA) }

    override fun <T : Any> service(type: Class<T>): T? {
        val (cap, api) = when (type) {
            PluginScheduleService::class.java -> PluginCapability.SCHEDULE_READ to schedule
            PluginExamService::class.java -> PluginCapability.EXAM_READ to exams
            PluginGradeService::class.java -> PluginCapability.GRADE_READ to grades
            PluginStorage::class.java -> PluginCapability.PLUGIN_STORAGE to storage
            PluginHttpClient::class.java -> PluginCapability.NETWORK to network
            PluginImagePicker::class.java -> PluginCapability.PICK_IMAGE to picker
            PluginCameraService::class.java -> PluginCapability.CAMERA to camera
            else -> return null
        }
        return if (granted(cap)) type.cast(api) else null
    }
    override fun http(): PluginHttpClient = network.also { requireGrant(PluginCapability.NETWORK) }
    override fun storage(): PluginStorage = storage.also { requireGrant(PluginCapability.PLUGIN_STORAGE) }
    override fun camera(): PluginCameraService = camera.also { requireGrant(PluginCapability.CAMERA) }
    override fun filesDir(): File {
        requireGrant(PluginCapability.PLUGIN_STORAGE)
        return File(pluginContext.filesDir, plugin.meta.id).apply { mkdirs() }
    }
    override fun pickImage(callback: PluginUriCallback) {
        requireGrant(PluginCapability.PICK_IMAGE)
        main.post { if (granted(PluginCapability.PICK_IMAGE)) pick(PluginUriCallback { uri: Uri? ->
            if (granted(PluginCapability.PICK_IMAGE)) callback.onResult(uri)
        }) }
    }
    override fun themeTokens() = PluginThemeTokens(false, 0xFF126556, 0xFFFFFFFF, 0xFFF0F5F3,
        0xFFFFFFFF, 0xFF132E2A, 0xFF536A66, 28f, 14f)
    override fun close() { main.post { if (active) exit() } }
    fun release() {
        if (!active) return
        active = false
        main.removeCallbacksAndMessages(null)
        lifecycle.stop()
        camera.close()
        plugin.onDestroy()
    }
}

internal class PreviewLifecycle : PluginLifecycle {
    private val observers = linkedSetOf<PluginLifecycleObserver>()
    private var started = false
    private var resumed = false
    override fun addObserver(observer: PluginLifecycleObserver) {
        if (!observers.add(observer)) return
        if (started) observer.onStart()
        if (resumed && observer in observers) observer.onResume()
    }
    override fun removeObserver(observer: PluginLifecycleObserver) { observers.remove(observer) }
    fun start() {
        if (started) return
        started = true
        observers.toList().forEach { it.onStart() }
    }
    fun resume() {
        if (resumed) return
        start()
        resumed = true
        observers.toList().forEach { it.onResume() }
    }
    fun pause() {
        if (!resumed) return
        resumed = false
        observers.toList().forEach { it.onPause() }
    }
    fun stop() {
        pause()
        if (!started) return
        started = false
        observers.toList().forEach { it.onStop() }
    }
    fun back() = observers.toList().asReversed().any { it in observers && it.onBackPressed() }
}

private class SyntheticCamera(private val context: Context, private val allowed: () -> Boolean) : PluginCameraService {
    private val main = Handler(Looper.getMainLooper())
    private var current: PluginCameraService.CameraSession? = null
    override fun hasPermission() = allowed()
    override fun requestPermission(callback: PluginBooleanCallback) { main.post { callback.onResult(allowed()) } }
    override fun createPreviewView(): View = TextView(context).apply {
        text = "模拟相机 · 未使用摄像头"
        gravity = Gravity.CENTER
        setBackgroundColor(Color.DKGRAY)
        setTextColor(Color.WHITE)
    }
    private fun frame() = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawColor(Color.rgb(18, 101, 86))
    }
    override fun startSession(previewView: View, analyzer: PluginBitmapConsumer?): PluginCameraService.CameraSession {
        check(allowed())
        close()
        return object : PluginCameraService.CameraSession {
            @Volatile private var closed = false
            private val worker = analyzer?.let { consumer ->
                Executors.newSingleThreadScheduledExecutor().apply {
                    scheduleWithFixedDelay({ if (!closed && allowed()) consumer.onBitmap(frame()) }, 0, 300, TimeUnit.MILLISECONDS)
                }
            }
            override fun capture(callback: PluginBitmapCallback) {
                main.post {
                    if (!closed && allowed()) callback.onSuccess(frame()) else callback.onError("相机会话不可用")
                }
            }
            override fun setTorch(on: Boolean) {
                if (!closed && allowed()) previewView.alpha = if (on) 1f else .7f
            }
            override fun close() { closed = true; worker?.shutdownNow() }
        }.also { current = it }
    }
    fun close() { current?.close(); current = null }
}
