package io.github.mangi.eta.pixel

import java.util.ArrayDeque
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelOpenWlanTest {

    private class FakeGui(vararg screens: String) : PixelGuiDevice {
        private val queue = ArrayDeque(screens.toList())
        private var last: String? = null
        val taps = mutableListOf<Pair<Int, Int>>()

        override fun observe(): String? {
            queue.pollFirst()?.let { last = it }
            return last
        }

        override fun tap(x: Int, y: Int): Boolean {
            taps += x to y
            return true
        }

        override fun waitMs(ms: Int) = Unit
    }

    @Test
    fun alreadyOnOnlyReadsTheSwitchAndEndsOnTheWlanPage() {
        val gui = FakeGui(
            screen("网络和互联网"),
            screen("互联网"),
            wlanPage(checked = true),
        )
        val result = PixelOpenWlan(gui, openSettings = { true }).run()

        assertTrue(result.getBoolean("ok"))
        assertEquals("already_on", result.getString("result"))
        assertEquals("WLAN", result.getString("page"))
        assertEquals(2, gui.taps.size)
        assertEquals(listOf(200, 200), gui.taps[0].toList())
        assertEquals(listOf(200, 200), gui.taps[1].toList())
    }

    @Test
    fun turnsOnWlanAndFinishesOnTheWlanPage() {
        val gui = FakeGui(
            screen("网络和互联网"),
            screen("互联网"),
            wlanPage(checked = false),
            wlanPage(checked = true),
        )
        val result = PixelOpenWlan(gui, openSettings = { true }).run()

        assertTrue(result.getBoolean("ok"))
        assertEquals("turned_on", result.getString("result"))
        assertEquals(3, gui.taps.size)
        assertEquals(listOf(300, 350), gui.taps.last().toList())
        assertTrue(result.getJSONArray("steps").toString().contains("tapped_switch"))
    }

    @Test
    fun missingSwitchNodeFallsBackToSystemState() {
        val gui = FakeGui(
            screen("网络和互联网"),
            screen("互联网"),
            screen("WLAN"),
        )
        val result = PixelOpenWlan(gui, { true }, wifiEnabled = { true }, enableWifi = { false }).run()

        assertTrue(result.getBoolean("ok"))
        assertEquals("already_on", result.getString("result"))
        assertEquals(true, result.getBoolean("switch_checked"))
        assertEquals(2, gui.taps.size)
    }

    @Test
    fun missingSwitchNodeCanEnableWifiThroughTheFixedFallback() {
        val gui = FakeGui(
            screen("网络和互联网"),
            screen("互联网"),
            screen("WLAN"),
            screen("WLAN"),
        )
        var enabledCalls = 0
        val result = PixelOpenWlan(
            gui,
            { true },
            wifiEnabled = { false },
            enableWifi = { enabledCalls += 1; true },
        ).run()

        assertTrue(result.getBoolean("ok"))
        assertEquals("turned_on", result.getString("result"))
        assertEquals(1, enabledCalls)
        assertEquals(2, gui.taps.size)
    }

    @Test
    fun missingRowReportsTheStepWithoutTapping() {
        val gui = FakeGui(screen("设置"))
        val result = PixelOpenWlan(gui, openSettings = { true }).run()

        assertFalse(result.getBoolean("ok"))
        assertEquals("UNEXPECTED_SCREEN", result.getString("code"))
        assertEquals(1, result.getInt("step"))
        assertTrue(gui.taps.isEmpty())
    }

    @Test
    fun settingsFailureDoesNotObserveOrTap() {
        val gui = FakeGui(wlanPage(checked = true))
        val result = PixelOpenWlan(gui, openSettings = { false }).run()

        assertFalse(result.getBoolean("ok"))
        assertEquals("OPEN_SETTINGS_FAILED", result.getString("code"))
        assertTrue(gui.taps.isEmpty())
    }

    private fun node(
        text: String = "",
        viewId: String = "",
        clickable: Boolean = false,
        className: String = "android.widget.TextView",
        checked: Boolean? = null,
        bounds: String = "[100,100][300,300]",
    ): JSONObject = JSONObject()
        .put("text", text)
        .put("desc", "")
        .put("class", className)
        .put("package", "com.android.settings")
        .put("view_id", viewId)
        .put("bounds", bounds)
        .put("center", JSONObject().put("x", 200).put("y", 200))
        .put("clickable", clickable)
        .apply { if (checked != null) put("checked", checked) }

    private fun screen(vararg texts: String): String {
        val nodes = JSONArray()
        for (text in texts) nodes.put(node(text = text, clickable = true))
        return JSONObject()
            .put("ui_tree_status", "available")
            .put("ui_nodes", nodes)
            .toString()
    }

    private fun wlanPage(checked: Boolean): String {
        val nodes = JSONArray()
        nodes.put(node(text = "WLAN"))
        nodes.put(
            node(
                clickable = true,
                className = "android.widget.LinearLayout",
                bounds = "[0,250][600,450]",
            ).put("center", JSONObject().put("x", 300).put("y", 350)),
        )
        nodes.put(
            node(
                viewId = PixelOpenWlan.SWITCH_ID,
                className = "android.widget.Switch",
                checked = checked,
                bounds = "[300,300][400,400]",
            ).put("center", JSONObject().put("x", 300).put("y", 300)),
        )
        return JSONObject()
            .put("ui_tree_status", "available")
            .put("ui_nodes", nodes)
            .toString()
    }
}
