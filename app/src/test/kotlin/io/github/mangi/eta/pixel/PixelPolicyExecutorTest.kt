package io.github.mangi.eta.pixel

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PixelPolicyExecutorTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val allowScreen =
        """{"ui_tree_status":"available","ui_nodes":[{"text":"Clock","desc":"","clickable":true,"package":"com.google.android.deskclock"}]}"""

    private fun executor(
        budget: PixelRunBudget = PixelRunBudget(),
        delegate: AgentModelClient.ToolExecutor = AgentModelClient.ToolExecutor { call ->
            val content = if (call.name == "observe_screen") allowScreen else """{"ok":true}"""
            AgentModelClient.ToolResult(content)
        },
    ): Triple<PixelPolicyExecutor, PixelAuditLog, AgentRunController> {
        val audit = PixelAuditLog(File(temporaryFolder.newFolder(), "audit.jsonl"))
        val controller = AgentRunController()
        return Triple(
            PixelPolicyExecutor(delegate, audit, controller, budget),
            audit,
            controller,
        )
    }

    private fun call(name: String) = AgentModelClient.ToolCall(
        id = "call-${System.nanoTime()}",
        name = name,
        argumentsJson = "{}",
    )

    private fun awaitAudit(audit: PixelAuditLog, expected: Int): List<String> {
        repeat(200) {
            val lines = audit.snapshot()
            if (lines.size >= expected) return lines
            Thread.sleep(10)
        }
        return audit.snapshot()
    }

    @Test
    fun sixtyFirstObservationStopsWithBudgetReason() {
        val (executor, audit, controller) = executor()
        repeat(PixelRunBudget.OBSERVATION_LIMIT) {
            val result = executor.execute(call("observe_screen"))
            assertTrue(JSONObject(result.content).optBoolean("ok", true))
        }
        val denied = executor.execute(call("observe_screen"))

        val json = JSONObject(denied.content)
        assertEquals(false, json.getBoolean("ok"))
        assertEquals("PIXEL_POLICY_DENIED", json.getString("code"))
        assertEquals("Budget", json.getString("reason"))
        assertTrue(controller.isCancelled)
        assertEquals(PixelRunBudget.OBSERVATION_LIMIT, 60)
        val line = JSONObject(awaitAudit(audit, 1).single())
        assertEquals("observe_screen", line.getString("tool"))
        assertEquals("stop:Budget", line.getString("result"))
    }

    @Test
    fun actionBudgetDeniesWithoutRunningTheAction() {
        var delegated = 0
        val budget = PixelRunBudget(observationLimit = 60, actionLimit = 1, requestLimit = 40)
        val (executor, _, controller) = executor(budget) { call ->
            delegated += 1
            AgentModelClient.ToolResult(if (call.name == "observe_screen") allowScreen else """{"ok":true}""")
        }
        executor.execute(call("observe_screen"))
        executor.execute(call("tap"))
        val denied = executor.execute(call("tap"))

        assertEquals(2, delegated)
        assertEquals("Budget", JSONObject(denied.content).getString("reason"))
        assertTrue(controller.isCancelled)
    }

    @Test
    fun transientHollowTreePassesButConsecutiveHollowStops() {
        val hollow = """{"ui_tree_status":"available","ui_nodes":[]}"""
        val (executor, _, controller) = executor { AgentModelClient.ToolResult(hollow) }

        executor.execute(call("observe_screen"))
        assertEquals(false, controller.isCancelled)

        val denied = executor.execute(call("observe_screen"))
        assertEquals("HollowDump", JSONObject(denied.content).getString("reason"))
        assertTrue(controller.isCancelled)
    }

    @Test
    fun actionAfterATransientHollowObservationIsDenied() {
        val hollow = """{"ui_tree_status":"available","ui_nodes":[]}"""
        val (executor, _, controller) = executor { AgentModelClient.ToolResult(hollow) }

        executor.execute(call("observe_screen"))
        val denied = executor.execute(call("tap"))
        assertEquals("HollowDump", JSONObject(denied.content).getString("reason"))
        assertTrue(controller.isCancelled)
    }

    @Test
    fun requestBudgetStopsBeforeTheNextRequest() {
        val budget = PixelRunBudget(observationLimit = 60, actionLimit = 50, requestLimit = 1)
        val (executor, audit, controller) = executor(budget)
        executor.beforeRequest()

        var cancelled = false
        try {
            executor.beforeRequest()
        } catch (_: AgentRunCancelledException) {
            cancelled = true
        }

        assertTrue(cancelled)
        assertTrue(controller.isCancelled)
        val line = JSONObject(awaitAudit(audit, 1).single())
        assertEquals("model_request", line.getString("tool"))
        assertEquals("stop:Budget", line.getString("result"))
    }
}
