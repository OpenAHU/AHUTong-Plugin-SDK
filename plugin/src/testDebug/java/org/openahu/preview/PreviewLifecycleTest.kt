package org.openahu.preview

import com.ahu.ahutong.core.plugin.PluginLifecycleObserver
import org.junit.Assert.*
import org.junit.Test

class PreviewLifecycleTest {
    @Test fun lateObserverReceivesStateOnceAndStopsInOrder() {
        val events = mutableListOf<String>()
        val observer = object : PluginLifecycleObserver {
            override fun onStart() { events += "start" }
            override fun onResume() { events += "resume" }
            override fun onPause() { events += "pause" }
            override fun onStop() { events += "stop" }
        }
        PreviewLifecycle().apply {
            resume(); addObserver(observer); addObserver(observer); stop(); stop()
            removeObserver(observer); resume()
        }
        assertEquals(listOf("start", "resume", "pause", "stop"), events)
    }

    @Test fun mostRecentBackHandlerWins() {
        val lifecycle = PreviewLifecycle()
        val last = object : PluginLifecycleObserver { override fun onBackPressed() = true }
        lifecycle.addObserver(object : PluginLifecycleObserver {
            override fun onBackPressed(): Boolean = error("Back was already consumed")
        })
        lifecycle.addObserver(last)
        assertTrue(lifecycle.back())
        assertFalse(PreviewLifecycle().back())
    }
}
