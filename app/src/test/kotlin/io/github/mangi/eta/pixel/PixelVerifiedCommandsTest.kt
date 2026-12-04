package io.github.mangi.eta.pixel

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelVerifiedCommandsTest {

    private val build = PixelVerifiedCommands.VERIFIED_BUILD

    private fun reject(id: String, args: JSONObject = JSONObject(), buildId: String = build): JSONObject {
        val prepared = PixelVerifiedCommands.prepare(id, args, buildId)
        assertTrue("expected rejection for $id", prepared is PixelPrepared.Rejected)
        return (prepared as PixelPrepared.Rejected).json
    }

    private fun ready(id: String, args: JSONObject = JSONObject()): PixelPrepared.Ready {
        val prepared = PixelVerifiedCommands.prepare(id, args, build)
        assertTrue("expected ready for $id", prepared is PixelPrepared.Ready)
        return prepared as PixelPrepared.Ready
    }

    @Test
    fun rejectsUnknownCommandId() {
        val json = reject("reboot_now")
        assertEquals("UNKNOWN_COMMAND", json.getString("code"))
        assertTrue(json.getString("message").contains("reboot_now"))
    }

    @Test
    fun rejectsBuildOutsideTheVerifiedOne() {
        val json = reject(PixelCommandId.PressHome.id, buildId = "CP3A.999999.001")
        assertEquals("BUILD_MISMATCH", json.getString("code"))
    }

    @Test
    fun rendersTapWithinScreenBounds() {
        val prepared = ready(PixelCommandId.Tap.id, JSONObject().put("x", 540).put("y", 1200))
        assertEquals("input tap 540 1200", prepared.line)
    }

    @Test
    fun rejectsMissingExtraAndNonNumericArguments() {
        assertEquals("INVALID_ARGUMENT", reject(PixelCommandId.Tap.id).getString("code"))
        assertEquals(
            "INVALID_ARGUMENT",
            reject(PixelCommandId.Tap.id, JSONObject().put("x", 1).put("y", 2).put("z", 3)).getString("code"),
        )
        assertEquals(
            "INVALID_ARGUMENT",
            reject(PixelCommandId.Tap.id, JSONObject().put("x", "1").put("y", 2)).getString("code"),
        )
    }

    @Test
    fun rejectsOutOfRangeArguments() {
        assertEquals(
            "INVALID_ARGUMENT",
            reject(
                PixelCommandId.Swipe.id,
                JSONObject().put("x1", 1).put("y1", 1).put("x2", 2).put("y2", 2).put("durationMs", 60_000),
            ).getString("code"),
        )
        assertEquals(
            "INVALID_ARGUMENT",
            reject(PixelCommandId.WriteBrightness.id, JSONObject().put("value", 101)).getString("code"),
        )
    }

    @Test
    fun onlyAllowsVerifiedPackagesAndComponents() {
        assertEquals(
            "INVALID_ARGUMENT",
            reject(PixelCommandId.ResolveActivity.id, JSONObject().put("package", "com.example.evil")).getString("code"),
        )
        assertEquals(
            "INVALID_ARGUMENT",
            reject(
                PixelCommandId.StartActivity.id,
                JSONObject().put("component", "com.example.evil/.Main"),
            ).getString("code"),
        )
        val settings = ready(
            PixelCommandId.ResolveActivity.id,
            JSONObject().put("package", "com.android.settings"),
        )
        assertEquals("cmd package resolve-activity --brief com.android.settings", settings.line)
        val clock = ready(
            PixelCommandId.StartActivity.id,
            JSONObject().put("component", "com.google.android.deskclock/com.android.deskclock.DeskClock"),
        )
        assertEquals(
            "am start -W -n com.google.android.deskclock/com.android.deskclock.DeskClock",
            clock.line,
        )
    }

    @Test
    fun catalogKeepsFifteenVerifiedCommands() {
        assertEquals(15, PixelVerifiedCommands.all.size)
        assertEquals(15, PixelVerifiedCommands.all.map { it.id }.toSet().size)
    }
}
