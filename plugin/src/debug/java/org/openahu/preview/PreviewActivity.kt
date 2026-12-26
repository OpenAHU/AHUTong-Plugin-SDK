package org.openahu.preview

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Parcel
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.ahu.ahutong.core.plugin.*
import org.json.JSONObject
import org.openahu.example.R

class PreviewActivity : ComponentActivity() {
    private lateinit var frame: FrameLayout
    private lateinit var title: TextView
    private lateinit var options: List<Button>
    private var scenario = Scenario.SAMPLE
    private var host: PreviewHost? = null
    private var plugin: AhuPlugin? = null
    private var pending: PluginUriCallback? = null
    private var started = false
    private var resumed = false
    private val manifest by lazy {
        assets.open("manifest.json").bufferedReader().use { JSONObject(it.readText()) }
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(19, 57, 51))
            if (Build.VERSION.SDK_INT >= 30) {
                setOnApplyWindowInsetsListener { view, insets ->
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    insets
                }
            }
        }
        title = TextView(this).apply {
            setPadding(dp(18), dp(16), dp(18), dp(6))
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            textSize = 17f
        }
        root.addView(title)
        val strip = LinearLayout(this).apply { setPadding(dp(10), 0, dp(10), dp(8)) }
        options = Scenario.entries.map { mode ->
            Button(this).apply {
                text = mode.title
                textSize = 13f
                minWidth = 0
                setOnClickListener { render(mode, null) }
                strip.addView(this, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)))
            }
        }
        root.addView(HorizontalScrollView(this).apply { addView(strip) })
        frame = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(frame, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (host?.lifecycle?.back() != true) finish()
            }
        })
        render(Scenario.entries[state?.getInt("scenario") ?: 0], state?.getBundle("plugin"))
    }

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val callback = pending
        pending = null
        callback?.onResult(uri)
    }

    private fun pick(callback: PluginUriCallback) {
        if (pending != null) { callback.onResult(null); return }
        pending = callback
        try {
            picker.launch("image/*")
        } catch (_: android.content.ActivityNotFoundException) {
            pending = null
            callback.onResult(null)
        }
    }

    private fun render(mode: Scenario, saved: Bundle?) {
        host?.release()
        host = null
        plugin = null
        frame.removeAllViews()
        scenario = mode
        options.forEachIndexed { index, button ->
            button.isSelected = index == mode.ordinal
            button.setTextColor(if (button.isSelected) Color.rgb(12, 67, 56) else Color.WHITE)
            button.backgroundTintList = android.content.res.ColorStateList.valueOf(
                if (button.isSelected) Color.rgb(177, 239, 210) else Color.rgb(43, 85, 76))
        }
        title.text = getString(R.string.preview_title, "插件", PLUGIN_API_LEVEL)
        try {
            val entry = Class.forName(manifest.getString("entryClass")).asSubclass(AhuPlugin::class.java)
                .getConstructor().newInstance()
            val caps = manifest.getJSONArray("capabilities")
            val domains = manifest.optJSONArray("domains")
            val allowed = (0 until (domains?.length() ?: 0)).map { domains!!.getString(it) }.toSet()
            check(entry.meta.id == manifest.getString("id")) { "meta.id 和 manifest.id 不一致" }
            check(entry.meta.version == manifest.getString("version")) { "版本号不一致" }
            check(entry.capabilities.map { it.name }.toSet() == (0 until caps.length()).map { caps.getString(it) }.toSet()) {
                "capabilities 与清单不一致"
            }
            check((PluginCapability.NETWORK in entry.capabilities) == allowed.isNotEmpty()) { "请核对 NETWORK 和 domains" }
            title.text = getString(R.string.preview_title, entry.meta.title, PLUGIN_API_LEVEL)
            if (mode == Scenario.DENIED && entry.capabilities.isNotEmpty()) {
                message("插件权限未授予，页面未加载。")
                return
            }
            val services = PreviewHost(this, entry, mode, allowed, ::pick, ::finish)
            host = services
            plugin = entry
            val view = if (entry is PluginActivity) entry.createContentView(this, services, saved)
                else entry.createContentView(this, services)
            frame.addView(view, MATCH_PARENT, MATCH_PARENT)
            if (started) services.lifecycle.start()
            if (resumed) services.lifecycle.resume()
        } catch (failure: Exception) {
            host?.release()
            plugin = null
            host = null
            message("预览失败：${failure.message ?: failure.javaClass.simpleName}")
        }
    }

    private fun message(value: String) {
        frame.addView(TextView(this).apply {
            text = value
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
            setPadding(dp(22), dp(12), dp(22), dp(12))
        }, MATCH_PARENT, MATCH_PARENT)
    }

    override fun onStart() { super.onStart(); started = true; host?.lifecycle?.start() }
    override fun onResume() { super.onResume(); resumed = true; host?.lifecycle?.resume() }
    override fun onPause() { resumed = false; host?.lifecycle?.pause(); super.onPause() }
    override fun onStop() { started = false; host?.lifecycle?.stop(); super.onStop() }
    override fun onDestroy() { pending = null; host?.release(); super.onDestroy() }

    @Suppress("DEPRECATION")
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("scenario", scenario.ordinal)
        val page = plugin as? PluginActivity ?: return
        val snapshot = Bundle().also(page::onSaveInstanceState)
        if (snapshot.keySet().any { key ->
            when (snapshot[key]) {
                is String, is Boolean, is Int, is Long, is Float, is Double -> false
                else -> true
            }
        }) return
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(snapshot)
            if (parcel.dataSize() <= 32 * 1024) outState.putBundle("plugin", snapshot)
        } finally { parcel.recycle() }
    }
}
