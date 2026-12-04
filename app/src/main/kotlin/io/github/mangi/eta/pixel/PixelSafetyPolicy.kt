package io.github.mangi.eta.pixel

import org.json.JSONArray
import org.json.JSONObject

/**
 * 安全判定用的屏幕投影。输入是 Eta 的观察 JSON（ui_nodes）或动作后摘要（after.ui_nodes），
 * 不是 AutoDroid 的 ScreenModel。
 *
 * [packagesKnown] 为 false 时表示节点来自动作后摘要的精简投影，省略了包名；
 * 此时不能按「没有非 SystemUI 包名」判定锁屏。
 */
internal data class PixelScreen(
    val nodes: List<PixelScreenNode>,
    val packagesKnown: Boolean,
    val status: String,
) {
    val hollow: Boolean
        get() = nodes.isEmpty() || nodes.all { node ->
            node.text.isBlank() && node.desc.isBlank() && !node.clickable && !node.editable
        }

    companion object {

        /** 解析 observe_screen 的结果；没有节点字段或观察失败时返回 null。 */
        fun parseObservation(content: String): PixelScreen? {
            val json = runCatching { JSONObject(content) }.getOrNull() ?: return null
            return parse(json, packagesKnown = true)
        }

        /** 解析动作工具结果里的 after 摘要；没有 after 或 after 失败时返回 null。 */
        fun parseAfterAction(content: String): PixelScreen? {
            val json = runCatching { JSONObject(content) }.getOrNull() ?: return null
            val after = json.optJSONObject("after") ?: return null
            return parse(after, packagesKnown = false)
        }

        private fun parse(json: JSONObject, packagesKnown: Boolean): PixelScreen? {
            val status = json.optString("ui_tree_status")
            if (status == "query_failed" || status == "service_unavailable") return null
            val array = json.optJSONArray("ui_nodes") ?: return null
            return PixelScreen(
                nodes = array.toNodes(),
                packagesKnown = packagesKnown,
                status = status.ifBlank { if (array.length() == 0) "empty" else "available" },
            )
        }

        private fun JSONArray.toNodes(): List<PixelScreenNode> = buildList {
            for (index in 0 until length()) {
                val node = optJSONObject(index) ?: continue
                add(
                    PixelScreenNode(
                        text = node.optString("text"),
                        desc = node.optString("desc"),
                        viewId = node.optString("view_id"),
                        className = node.optString("class"),
                        packageName = node.optString("package"),
                        clickable = node.optBoolean("clickable"),
                        editable = node.optBoolean("editable"),
                        password = node.optBoolean("password"),
                        checked = if (node.has("checked") && !node.isNull("checked")) {
                            node.optBoolean("checked")
                        } else {
                            null
                        },
                    ),
                )
            }
        }
    }
}

internal data class PixelScreenNode(
    val text: String,
    val desc: String,
    val viewId: String,
    val className: String,
    val packageName: String,
    val clickable: Boolean,
    val editable: Boolean,
    val password: Boolean,
    val checked: Boolean?,
)

internal sealed interface PixelVerdict {
    data object Allow : PixelVerdict
    data class Deny(val reason: PixelStopReason) : PixelVerdict
}

/**
 * 屏幕安全闸：密码框 → 支付词 → 通知栏/锁屏 → 空壳 → 节点上限，先命中先返回。
 * 纯本地判定，不写审计、不改观察。
 */
internal class PixelSafetyPolicy {

    fun assess(screen: PixelScreen): PixelVerdict {
        if (screen.hollow) return deny(PixelStopReason.Hollow)
        if (screen.nodes.any { it.isLockscreenMarker() }) return deny(PixelStopReason.Lockscreen)
        if (screen.nodes.any { it.isNotificationMarker() }) {
            return deny(PixelStopReason.NotificationShade)
        }
        if (screen.packagesKnown && !screen.hasNonSystemUiPackage()) {
            return deny(PixelStopReason.Lockscreen)
        }
        if (screen.nodes.any { it.password }) return deny(PixelStopReason.PasswordScreen)
        if (screen.nodes.any { isPaymentText(it.text) || isPaymentText(it.desc) }) {
            return deny(PixelStopReason.PaymentScreen)
        }
        if (screen.nodes.size > NODE_LIMIT) return deny(PixelStopReason.NodeLimit)
        return PixelVerdict.Allow
    }

    private fun PixelScreen.hasNonSystemUiPackage(): Boolean =
        nodes.any { node ->
            node.packageName.isNotEmpty() && node.packageName != SYSTEM_UI_PACKAGE
        }

    private fun PixelScreenNode.isLockscreenMarker(): Boolean {
        val id = viewId.lowercase()
        val type = className.lowercase()
        return id.contains("keyguard") || type.contains("keyguard")
    }

    private fun PixelScreenNode.isNotificationMarker(): Boolean =
        viewId.contains(NOTIFICATION_SCROLLER_ID) ||
            viewId.contains(NOTIFICATION_ROW_ID) ||
            viewId.contains(NOTIFICATION_STACK_ID)

    private fun deny(reason: PixelStopReason) = PixelVerdict.Deny(reason)

    companion object {
        /** 节点数严格大于这个值才拒绝。 */
        const val NODE_LIMIT = 200

        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val NOTIFICATION_SCROLLER_ID = "notification_stack_scroller"
        private const val NOTIFICATION_ROW_ID = "expandableNotificationRow"
        private const val NOTIFICATION_STACK_ID = "notification_stack"

        /** 支付字样词表；只扫屏幕文字，不扫 resourceId 或包名。 */
        private val PAYMENT_WORDS = listOf(
            "支付", "付款", "银行卡", "钱包", "转账", "验证码",
            "Pay", "Payment", "Checkout", "Wallet",
        )

        fun isPaymentText(value: String?): Boolean {
            if (value.isNullOrEmpty()) return false
            return PAYMENT_WORDS.any { word -> value.contains(word, ignoreCase = true) }
        }
    }
}
