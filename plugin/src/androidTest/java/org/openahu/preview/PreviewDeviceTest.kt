package org.openahu.preview

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ahu.ahutong.core.plugin.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PreviewDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun View.labels(): List<TextView> = when (this) {
        is TextView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).labels() }
        else -> emptyList()
    }

    @Test fun previewRendersAllScenarios() {
        val context = instrumentation.targetContext
        val intent = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        val activity: Activity = instrumentation.startActivitySync(intent)
        try {
            fun checkScreen(button: String, expected: String) {
                instrumentation.runOnMainSync {
                    activity.window.decorView.labels().first { it.text.toString() == button }.performClick()
                }
                instrumentation.waitForIdleSync()
                var found = false
                instrumentation.runOnMainSync {
                    found = activity.window.decorView.labels().any { it.text.toString().contains(expected) }
                }
                assertTrue("$button: missing $expected", found)
            }
            checkScreen("示例数据", "本学期")
            instrumentation.runOnMainSync {
                activity.window.decorView.labels().first { it.contentDescription?.endsWith("点击显示全部") == true }.performClick()
            }
            instrumentation.waitForIdleSync()
            checkScreen("下一个", "周一")
            checkScreen("空列表", "没有课")
            checkScreen("无缓存", "暂无课表缓存")
            checkScreen("拒绝授权", "页面未加载")
            checkScreen("示例数据", "本学期")
            instrumentation.runOnMainSync {
                activity.window.decorView.labels().first { it.contentDescription?.endsWith("点击显示全部") == true }.performClick()
            }
            instrumentation.waitForIdleSync()
            checkScreen("示例数据", "高等数学")
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @Test fun releasePayloadUsesHostContractAndCreatesAView() {
        val context = instrumentation.targetContext
        val payload = java.io.File.createTempFile("release-", ".apk", context.codeCacheDir)
        try {
            payload.outputStream().use { out ->
                check(payload.setReadOnly())
                instrumentation.context.assets.open("payload.apk").use { it.copyTo(out) }
            }
            val api = AhuPlugin::class.java.classLoader
            val loader = object : dalvik.system.DexClassLoader(payload.path, null, null, api) {
                override fun loadClass(name: String, resolve: Boolean): Class<*> {
                    if (name.startsWith("com.ahu.ahutong.core.plugin.") || name.startsWith("java.") || name.startsWith("android.")) {
                        return super.loadClass(name, resolve)
                    }
                    return findLoadedClass(name) ?: try { findClass(name) } catch (_: ClassNotFoundException) {
                        super.loadClass(name, resolve)
                    }
                }
            }
            val spec = org.json.JSONObject(context.assets.open("manifest.json").bufferedReader().use { it.readText() })
            val type = loader.loadClass(spec.getString("entryClass"))
            assertSame(loader, type.classLoader)
            val page = type.asSubclass(AhuPlugin::class.java).getConstructor().newInstance()
            assertEquals(spec.getString("id"), page.meta.id)
            val preview = PreviewHost(context, page, Scenario.SAMPLE, emptySet(), {}, {})
            lateinit var root: View
            instrumentation.runOnMainSync {
                root = page.createContentView(context, preview)
                preview.lifecycle.resume()
            }
            instrumentation.waitForIdleSync()
            var ready = false
            instrumentation.runOnMainSync {
                ready = root.labels().any { it.text.toString() == "本学期" }
                preview.release()
            }
            assertTrue(ready)
        } finally { payload.delete() }
    }

    @Test fun servicesAreGatedAndSnapshotsStopAfterRelease() {
        val context = instrumentation.targetContext
        val plugin = object : AhuPlugin {
            override val meta = PluginMeta("test", "Test", "", PluginIcon.Resource(0), 0L, "1", "test")
            override val capabilities = PluginCapability.entries.toSet()
            override fun createContentView(context: android.content.Context, host: PluginHostServices) = View(context)
            override fun onDestroy() = Unit
        }
        fun host(scenario: Scenario) = PreviewHost(context, plugin, scenario, setOf("api.example.org"), { it.onResult(null) }, {})
        val preview = host(Scenario.SAMPLE)
        val denied = host(Scenario.DENIED)
        val types = listOf(PluginHttpClient::class.java, PluginCameraService::class.java, PluginImagePicker::class.java,
            PluginStorage::class.java, PluginScheduleService::class.java, PluginGradeService::class.java, PluginExamService::class.java)
        types.forEach { assertNotNull(preview.service(it)); assertNull(denied.service(it)) }
        val reader = checkNotNull(preview.service(PluginScheduleService::class.java))
        val done = CountDownLatch(1)
        reader.read { if (it?.size == 4) done.countDown() }
        assertTrue(done.await(3, TimeUnit.SECONDS))
        val client = preview.http()
        fun request(host: String) = PluginHttpRequest("GET", "https://$host/", emptyMap(), null, 500, 500)
        assertEquals(200, client.execute(request("api.example.org")).code)
        assertTrue(runCatching { client.execute(request("other.example.org")) }.isFailure)
        val store = preview.storage()
        store.putLong("filter", 5L)
        assertEquals(5L, store.getLong("filter"))
        store.clear()
        var delivered = false
        instrumentation.runOnMainSync {
            reader.read { delivered = true }
            preview.release()
            denied.release()
        }
        instrumentation.waitForIdleSync()
        assertFalse(delivered)
        assertTrue(runCatching { store.getLong("filter") }.exceptionOrNull() is PluginCapabilityDeniedException)
    }
}
