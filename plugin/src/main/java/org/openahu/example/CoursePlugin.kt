package org.openahu.example

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ahu.ahutong.core.plugin.PluginActivity
import com.ahu.ahutong.core.plugin.PluginCapability
import com.ahu.ahutong.core.plugin.PluginCourse
import com.ahu.ahutong.core.plugin.PluginIcon
import com.ahu.ahutong.core.plugin.PluginMeta
import com.ahu.ahutong.core.plugin.PluginScheduleService
import com.ahu.ahutong.core.plugin.PluginStorage

class CoursePlugin : PluginActivity() {
    override val meta = PluginMeta(
        "org.openahu.example.courses", "课程速览", "按星期查看本学期课程",
        PluginIcon.Resource(R.drawable.plugin_icon), 0xFF126556L, "1.0.0", "OpenAHU"
    )
    override val capabilities = setOf(PluginCapability.SCHEDULE_READ, PluginCapability.PLUGIN_STORAGE)

    private var day = 0
    private var courses: List<PluginCourse>? = null
    private lateinit var content: LinearLayout
    private lateinit var filters: LinearLayout
    private lateinit var rows: LinearLayout
    private val colors get() = host.themeTokens()
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density + .5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        val store = service(PluginStorage::class.java)
        day = (savedInstanceState?.getInt("day") ?: store?.getLong("day")?.toInt() ?: 0).coerceIn(0, 7)
        content = column().apply { setPadding(dp(20), dp(20), dp(20), dp(32)) }
        setContentView(ScrollView(context).apply {
            setBackgroundColor(colors.background.toInt())
            addView(content, MATCH_PARENT, WRAP_CONTENT)
        })
        content.addView(label("本学期", 26, true))
        content.addView(label("按星期筛选已同步的课程", 14))
        filters = LinearLayout(context).apply { setPadding(0, dp(16), 0, dp(12)) }
        content.addView(filters)
        rows = column()
        content.addView(rows)
        drawFilters()
        rows.addView(label("正在读取课表…", 16))
        val reader = service(PluginScheduleService::class.java)
        if (reader == null) {
            rows.removeAllViews()
            rows.addView(label("课表服务不可用，请检查插件权限。", 16))
            return
        }
        reader.read {
            courses = it
            drawCourses()
        }
    }

    private fun select(next: Int) {
        day = next
        service(PluginStorage::class.java)?.putLong("day", day.toLong())
        drawFilters()
        drawCourses()
    }

    private fun drawFilters() {
        filters.removeAllViews()
        listOf("上一个", dayName(day), "下一个").forEachIndexed { index, title ->
            filters.addView(Button(context).apply {
                text = title
                textSize = 14f
                setTextColor(if (index == 1) colors.onPrimary.toInt() else colors.onSurface.toInt())
                background = tile(if (index == 1) colors.primary else colors.surface)
                contentDescription = if (index == 1) "$title，点击显示全部" else title
                setOnClickListener { select(when (index) { 0 -> (day + 7) % 8; 1 -> 0; else -> (day + 1) % 8 }) }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { if (index > 0) marginStart = dp(6) })
        }
    }

    private fun drawCourses() {
        rows.removeAllViews()
        val visible = courses?.filter { day == 0 || it.weekday == day }
            ?.sortedWith(compareBy({ it.weekday }, { it.section }))
        when {
            visible == null -> rows.addView(label("暂无课表缓存，请先同步课表。", 16))
            visible.isEmpty() -> rows.addView(label(if (day == 0) "本学期暂无课程" else "这一天没有课", 16))
            else -> visible.forEach { course ->
                val period = if (course.section > 0) "第 ${course.section} 节" else "节次待定"
                val weekday = if (course.weekday in 1..7) dayName(course.weekday) else "日期待定"
                rows.addView(column().apply {
                    background = tile(colors.surface)
                    setPadding(dp(16), dp(14), dp(16), dp(14))
                    addView(label(course.name.ifBlank { "未命名课程" }, 18, true))
                    addView(label("$weekday  ·  $period  ·  ${course.room.ifBlank { "教室待定" }}", 14))
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
            }
        }
    }

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun tile(color: Long) = GradientDrawable().apply {
        setColor(color.toInt())
        cornerRadius = dp(16).toFloat()
    }
    private fun label(value: String, sp: Int, strong: Boolean = false) = TextView(context).apply {
        text = value
        textSize = sp.toFloat()
        setTextColor(if (strong) colors.onSurface.toInt() else colors.onSurfaceVariant.toInt())
        if (strong) setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(3), 0, dp(3))
    }
    private fun dayName(n: Int) = if (n == 0) "全部" else "周${"一二三四五六日"[n - 1]}"

    override fun onBackPressed(): Boolean {
        if (day == 0) return false
        select(0)
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) = outState.putInt("day", day)
}
