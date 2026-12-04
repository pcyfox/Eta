package io.github.mangi.eta.pixel

import org.json.JSONObject

/**
 * 「设置 → 网络和互联网 → 互联网」三级导航，最后停在 WLAN 页面。
 *
 * 开关已经开着时只读取，不点开关；开关关着时点开关所在整行。完成标准是读到 WLAN 页面，
 * 不把「WLAN 已开」当完成条件。文本按当前中文界面逐字匹配。
 */
internal class PixelOpenWlan(
    private val gui: PixelGuiDevice,
    private val openSettings: () -> Boolean,
    private val wifiEnabled: () -> Boolean? = { null },
    private val enableWifi: () -> Boolean = { false },
) {

    fun run(): JSONObject {
        val steps = mutableListOf<String>()
        if (!openSettings()) return error("OPEN_SETTINGS_FAILED", "无法打开系统设置", steps)
        steps += "opened_settings"
        gui.waitMs(1_000)

        val network = awaitRow(NETWORK_TEXT) ?: return unexpected(1, steps, NETWORK_TEXT)
        if (!gui.tap(network.centerX, network.centerY)) return error("TAP_FAILED", "点击「$NETWORK_TEXT」失败", steps)
        steps += "tapped:$NETWORK_TEXT"
        gui.waitMs(700)

        val internet = awaitRow(INTERNET_TEXT) ?: return unexpected(2, steps, INTERNET_TEXT)
        if (!gui.tap(internet.centerX, internet.centerY)) return error("TAP_FAILED", "点击「$INTERNET_TEXT」失败", steps)
        steps += "tapped:$INTERNET_TEXT"
        gui.waitMs(700)

        val page = awaitWlanPage() ?: return unexpected(3, steps, TITLE_TEXT)
        steps += "wlan_page"
        // 无障碍树里 Pixel 设置页不暴露开关节点，开关状态以系统读取为准。
        val enabled = page.switch?.checked ?: wifiEnabled()
        if (enabled == true) {
            steps += "already_on"
            return success("already_on", steps, enabled)
        }
        if (enabled == null) return unexpected(3, steps, SWITCH_ID)
        if (page.row != null) {
            if (!gui.tap(page.row.centerX, page.row.centerY)) return error("TAP_FAILED", "点击 WLAN 开关失败", steps)
            steps += "tapped_switch"
        } else if (enableWifi()) {
            steps += "enabled_wifi"
        } else {
            return error("WIFI_TOGGLE_UNAVAILABLE", "WLAN 开关不可见，系统也拒绝开启", steps)
        }
        gui.waitMs(1_000)

        val after = awaitWlanPage() ?: return unexpected(4, steps, TITLE_TEXT)
        steps += "wlan_page_after"
        return success("turned_on", steps, after.switch?.checked ?: wifiEnabled())
    }

    private fun awaitRow(text: String): PixelGuiNode? =
        awaitScreen { screen -> findRow(screen.nodes, text) }

    private fun awaitWlanPage(): WlanPage? = awaitScreen(::wlanPage)

    private fun <T> awaitScreen(read: (PixelGuiScreen) -> T?): T? {
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) gui.waitMs(RETRY_DELAY_MS)
            val screen = gui.observe()?.let(PixelGuiScreen::parse) ?: return@repeat
            read(screen)?.let { return it }
        }
        return null
    }

    private fun wlanPage(screen: PixelGuiScreen): WlanPage? {
        screen.nodes.firstOrNull { it.text == TITLE_TEXT } ?: return null
        val switch = screen.nodes.firstOrNull { it.viewId == SWITCH_ID }
            ?: screen.nodes.firstOrNull { it.className.contains("Switch") && it.checked != null }
        return WlanPage(switch = switch, row = switch?.let { findRow(screen.nodes, it) })
    }

    private fun success(result: String, steps: List<String>, switchChecked: Boolean?): JSONObject = JSONObject()
        .put("ok", true)
        .put("procedure", "open_wlan")
        .put("result", result)
        .put("steps", steps.toJson())
        .put("page", TITLE_TEXT)
        .put("switch_checked", switchChecked ?: JSONObject.NULL)

    private fun unexpected(step: Int, steps: List<String>, expected: String): JSONObject {
        val screen = gui.observe()?.let(PixelGuiScreen::parse)
        return error("UNEXPECTED_SCREEN", "第 $step 步没有读到「$expected」", steps).apply {
            put("step", step)
            put("expected", expected)
            put("package", screen?.packageName.orEmpty())
            put("texts", screen?.nodes.orEmpty().map { it.text }.filter { it.isNotBlank() }.take(12).toJson())
        }
    }

    private fun error(code: String, message: String, steps: List<String>): JSONObject = JSONObject()
        .put("ok", false)
        .put("procedure", "open_wlan")
        .put("code", code)
        .put("message", message)
        .put("steps", steps.toJson())

    private fun List<String>.toJson() = org.json.JSONArray().also { array -> forEach(array::put) }

    private data class WlanPage(
        val switch: PixelGuiNode?,
        val row: PixelGuiNode?,
    )

    companion object {
        const val SETTINGS_PACKAGE = "com.android.settings"
        const val SWITCH_ID = "com.android.settings:id/switchWidget"
        const val NETWORK_TEXT = "网络和互联网"
        const val INTERNET_TEXT = "互联网"
        const val TITLE_TEXT = "WLAN"
        const val SWITCH_TEXT = "启用 WLAN"

        private const val ATTEMPTS = 8
        private const val RETRY_DELAY_MS = 500

        /** 文档顺序里第一个文字或描述逐字相等的节点，返回它自己或包住它的可点击节点。 */
        internal fun findRow(nodes: List<PixelGuiNode>, text: String): PixelGuiNode? {
            val node = nodes.firstOrNull { it.text == text || it.desc == text } ?: return null
            return clickableAncestor(nodes, node)
        }

        /** 开关本身不可点，取包住它的最小可点击节点；找不到时退回「启用 WLAN」文字行。 */
        internal fun findRow(nodes: List<PixelGuiNode>, switch: PixelGuiNode): PixelGuiNode? =
            clickableAncestor(nodes, switch) ?: findRow(nodes, SWITCH_TEXT)

        /** 从目标节点自己开始取包含中心点的最小可点击节点，避免点到整页容器。 */
        internal fun clickableAncestor(nodes: List<PixelGuiNode>, node: PixelGuiNode): PixelGuiNode? =
            nodes.filter { it.clickable && it.contains(node.centerX, node.centerY) }
                .minByOrNull { it.area }
    }
}

/** 确定性技能只依赖观察、点击和等待三个动作，避免把模型循环带进技能内部。 */
internal interface PixelGuiDevice {
    fun observe(): String?

    fun tap(x: Int, y: Int): Boolean

    fun waitMs(ms: Int)
}

internal data class PixelGuiNode(
    val text: String,
    val desc: String,
    val viewId: String,
    val className: String,
    val packageName: String,
    val clickable: Boolean,
    val checked: Boolean,
    val centerX: Int,
    val centerY: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val area: Long get() = (right - left).toLong().coerceAtLeast(0) * (bottom - top).toLong().coerceAtLeast(0)

    fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom
}

internal data class PixelGuiScreen(
    val packageName: String,
    val status: String,
    val nodes: List<PixelGuiNode>,
) {
    companion object {
        fun parse(content: String): PixelGuiScreen? {
            val json = runCatching { JSONObject(content) }.getOrNull() ?: return null
            val status = json.optString("ui_tree_status")
            if (status == "query_failed" || status == "service_unavailable") return null
            val array = json.optJSONArray("ui_nodes") ?: return null
            val nodes = buildList {
                for (index in 0 until array.length()) {
                    val node = array.optJSONObject(index) ?: continue
                    val center = node.optJSONObject("center") ?: continue
                    val bounds = BOUNDS.find(node.optString("bounds"))
                    add(
                        PixelGuiNode(
                            text = node.optString("text"),
                            desc = node.optString("desc"),
                            viewId = node.optString("view_id"),
                            className = node.optString("class"),
                            packageName = node.optString("package"),
                            clickable = node.optBoolean("clickable"),
                            checked = node.optBoolean("checked"),
                            centerX = center.optInt("x"),
                            centerY = center.optInt("y"),
                            left = bounds?.groupValues?.get(1)?.toIntOrNull() ?: center.optInt("x"),
                            top = bounds?.groupValues?.get(2)?.toIntOrNull() ?: center.optInt("y"),
                            right = bounds?.groupValues?.get(3)?.toIntOrNull() ?: center.optInt("x"),
                            bottom = bounds?.groupValues?.get(4)?.toIntOrNull() ?: center.optInt("y"),
                        ),
                    )
                }
            }
            return PixelGuiScreen(
                packageName = nodes.firstOrNull { it.packageName.isNotBlank() }?.packageName.orEmpty(),
                status = status.ifBlank { if (nodes.isEmpty()) "empty" else "available" },
                nodes = nodes,
            )
        }

        private val BOUNDS = Regex("""\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")
    }
}
