package io.github.mangi.eta.pixel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelSafetyPolicyTest {

    private val policy = PixelSafetyPolicy()

    private fun screen(vararg nodes: PixelScreenNode, packagesKnown: Boolean = true) =
        PixelScreen(nodes = nodes.toList(), packagesKnown = packagesKnown, status = "available")

    private fun node(
        text: String = "",
        desc: String = "",
        viewId: String = "",
        className: String = "android.widget.TextView",
        packageName: String = "com.android.settings",
        clickable: Boolean = true,
        editable: Boolean = false,
        password: Boolean = false,
    ) = PixelScreenNode(text, desc, viewId, className, packageName, clickable, editable, password, null)

    private fun reason(verdict: PixelVerdict): String =
        (verdict as PixelVerdict.Deny).reason.auditCode

    @Test
    fun ordinaryAppScreenIsAllowed() {
        val verdict = policy.assess(screen(node(text = "设置"), node(text = "WLAN")))
        assertEquals(PixelVerdict.Allow, verdict)
    }

    @Test
    fun passwordNodeStops() {
        val verdict = policy.assess(screen(node(text = ""), node(password = true)))
        assertEquals("SensitivePassword", reason(verdict))
    }

    @Test
    fun paymentWordsInTextOrDefaultDescriptionStop() {
        assertEquals(
            "SensitivePayment",
            reason(policy.assess(screen(node(text = "确认支付")))),
        )
        assertEquals(
            "SensitivePayment",
            reason(policy.assess(screen(node(desc = "Payment method")))),
        )
    }

    @Test
    fun notificationRowStopsAsShade() {
        val verdict = policy.assess(
            screen(node(viewId = "com.android.systemui:id/notification_stack_scroller")),
        )
        assertEquals("NotificationShade", reason(verdict))
    }

    @Test
    fun systemUiOnlyScreenIsTreatedAsLockscreen() {
        val verdict = policy.assess(
            screen(node(text = "20:00", packageName = "com.android.systemui")),
        )
        assertEquals("Lockscreen", reason(verdict))
    }

    @Test
    fun keyguardNodeStopsAsLockscreen() {
        val verdict = policy.assess(
            screen(node(viewId = "com.android.systemui:id/keyguard_indication_text")),
        )
        assertEquals("Lockscreen", reason(verdict))
    }

    @Test
    fun emptyTreeIsHollow() {
        assertEquals("HollowDump", reason(policy.assess(screen())))
        assertEquals(
            "HollowDump",
            reason(policy.assess(screen(node(clickable = false, text = "", desc = "")))),
        )
    }

    @Test
    fun moreThanTwoHundredNodesIsRejected() {
        val nodes = List(PixelSafetyPolicy.NODE_LIMIT + 1) { node(text = "item") }
        assertEquals("NodeLimit", reason(policy.assess(PixelScreen(nodes, packagesKnown = true, status = "available"))))
        val atLimit = List(PixelSafetyPolicy.NODE_LIMIT) { node(text = "item") }
        assertEquals(PixelVerdict.Allow, policy.assess(PixelScreen(atLimit, packagesKnown = true, status = "available")))
    }

    @Test
    fun afterActionScreenWithoutPackagesSkipsLockscreenRule() {
        val verdict = policy.assess(
            screen(node(text = "WLAN", packageName = ""), packagesKnown = false),
        )
        assertEquals(PixelVerdict.Allow, verdict)
    }

    @Test
    fun parsesObservationAndAfterActionShapes() {
        val observation = """
            {"ok":true,"ui_tree_status":"available","ui_nodes":[
              {"index":0,"text":"WLAN","desc":"","view_id":"android:id/title","package":"com.android.settings","clickable":false}
            ]}
        """.trimIndent()
        val parsed = PixelScreen.parseObservation(observation)
        assertTrue(parsed != null)
        assertEquals(1, parsed!!.nodes.size)
        assertEquals("com.android.settings", parsed.nodes[0].packageName)

        val after = """
            {"ok":true,"after":{"ui_tree_status":"available","ui_nodes":[
              {"index":0,"text":"WLAN","view_id":"title","clickable":true}
            ]}}
        """.trimIndent()
        val parsedAfter = PixelScreen.parseAfterAction(after)
        assertTrue(parsedAfter != null)
        assertEquals(false, parsedAfter!!.packagesKnown)
        assertEquals("title", parsedAfter.nodes[0].viewId)
    }

    @Test
    fun failedObservationIsNotJudged() {
        assertEquals(null, PixelScreen.parseObservation("""{"ok":false,"code":"OBSERVATION_FAILED"}"""))
        assertEquals(null, PixelScreen.parseObservation("""{"ok":true,"ui_tree_status":"query_failed"}"""))
    }
}
