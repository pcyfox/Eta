package io.github.mangi.eta.pixel

import android.os.SystemClock
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject

/**
 * 工具执行的唯一总闸：观察结果先过安全判定再进模型；动作前复核最近一次观察；
 * 动作后的新观察走同一条 allow/redact 路径。
 *
 * 安全拒绝立即取消本次 run；审计只记工具名与原因码。
 */
internal class PixelPolicyExecutor(
    private val delegate: AgentModelClient.ToolExecutor,
    private val audit: PixelAuditLog,
    private val controller: AgentRunController,
    private val budget: PixelRunBudget = PixelRunBudget(),
    private val policy: PixelSafetyPolicy = PixelSafetyPolicy(),
) : AgentModelClient.ToolExecutor {

    private val cachedScreen = AtomicReference<PixelScreen?>(null)

    /**
     * 窗口切换时无障碍树可能瞬间为空；第一次空壳只清缓存并交给模型，
     * 连续第二次才按 HollowDump 停止，避免过渡帧误杀正常任务。
     */
    private var lastObservationHollow = false

    /**
     * 每轮模型请求前的预算检查点。用尽时写审计并取消 run；
     * 抛出的取消异常由 AgentLoop 的统一取消路径处理。
     */
    fun beforeRequest() {
        if (budget.canRequest()) {
            budget.recordRequest()
            return
        }
        audit.record(PixelAuditEvent(tool = "model_request", result = "stop:${PixelStopReason.Budget.auditCode}"))
        controller.cancel()
        controller.throwIfCancelled()
    }

    override fun execute(call: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        val started = SystemClock.elapsedRealtime()
        if (call.name in OBSERVE_TOOLS) {
            if (!budget.canObserve()) return deny(call.name, PixelStopReason.Budget, started)
            budget.recordObservation()
            val result = delegate.execute(call)
            val screen = PixelScreen.parseObservation(result.content)
            if (screen == null) {
                cachedScreen.set(null)
                return result
            }
            return judge(call.name, screen, result, started)
        }
        if (call.name in ACTION_TOOLS) {
            if (lastObservationHollow) return deny(call.name, PixelStopReason.Hollow, started)
            val previous = cachedScreen.get()
            if (previous != null) {
                val verdict = policy.assess(previous)
                if (verdict is PixelVerdict.Deny) return deny(call.name, verdict.reason, started)
            }
            if (!budget.canAct()) return deny(call.name, PixelStopReason.Budget, started)
            budget.recordAction()
        }
        val result = delegate.execute(call)
        val after = PixelScreen.parseAfterAction(result.content)
        if (after == null) return result
        return judge(call.name, after, result, started)
    }

    private fun judge(
        tool: String,
        screen: PixelScreen,
        result: AgentModelClient.ToolResult,
        startedAt: Long,
    ): AgentModelClient.ToolResult = when (val verdict = policy.assess(screen)) {
        is PixelVerdict.Deny -> {
            if (verdict.reason == PixelStopReason.Hollow && !lastObservationHollow) {
                lastObservationHollow = true
                cachedScreen.set(null)
                result
            } else {
                deny(tool, verdict.reason, startedAt)
            }
        }
        PixelVerdict.Allow -> {
            lastObservationHollow = false
            cachedScreen.set(screen)
            redact(result, screen)
        }
    }

    private fun deny(
        tool: String,
        reason: PixelStopReason,
        startedAt: Long,
    ): AgentModelClient.ToolResult {
        cachedScreen.set(null)
        audit.record(
            PixelAuditEvent(
                tool = tool,
                result = "stop:${reason.auditCode}",
                ms = SystemClock.elapsedRealtime() - startedAt,
            ),
        )
        controller.cancel()
        return AgentModelClient.ToolResult(
            JSONObject()
                .put("ok", false)
                .put("code", "PIXEL_POLICY_DENIED")
                .put("reason", reason.auditCode)
                .put("message", reason.message)
                .toString(),
        )
    }

    /** 把密码节点的文字从模型可见结果里清掉；没有密码节点时原样返回。 */
    private fun redact(
        result: AgentModelClient.ToolResult,
        screen: PixelScreen,
    ): AgentModelClient.ToolResult {
        if (screen.nodes.none { it.password }) return result
        val json = runCatching { JSONObject(result.content) }.getOrNull() ?: return result
        val changed = scrubPasswordText(json, "ui_nodes") or
            scrubPasswordText(json.optJSONObject("after") ?: JSONObject(), "ui_nodes")
        return if (changed) result.copy(content = json.toString()) else result
    }

    private fun scrubPasswordText(container: JSONObject, key: String): Boolean {
        val array: JSONArray = container.optJSONArray(key) ?: return false
        var changed = false
        for (index in 0 until array.length()) {
            val node = array.optJSONObject(index) ?: continue
            if (!node.optBoolean("password")) continue
            if (node.optString("text").isNotEmpty()) {
                node.put("text", "")
                changed = true
            }
            if (node.optString("desc").isNotEmpty()) {
                node.put("desc", "")
                changed = true
            }
        }
        return changed
    }

    companion object {
        val OBSERVE_TOOLS = setOf("observe_screen")

        /** 会改变屏幕或系统状态的动作工具；执行前必须复核最近一次观察。 */
        val ACTION_TOOLS = setOf(
            "tap", "tap_area", "tap_element", "long_press", "long_press_element",
            "swipe", "scroll", "scroll_element", "type_text", "input_text",
            "replace_text", "clear_text", "paste_text", "press_key",
            "open_system_panel", "launch_app", "present_to_user", "open_uri",
        )
    }
}
