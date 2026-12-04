package io.github.mangi.eta.pixel

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PixelAuditLogTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun log(): PixelAuditLog =
        PixelAuditLog(File(temporaryFolder.newFolder(), "audit.jsonl"))

    @Test
    fun recordsWhitelistedFieldsOnly() {
        val audit = log()
        audit.appendBlocking(
            PixelAuditEvent(tool = "tap", result = "stop:SensitivePayment", arg = "node:3", ms = 12),
        )
        val line = audit.snapshot().single()
        val json = JSONObject(line)
        assertEquals("tap", json.getString("tool"))
        assertEquals("stop:SensitivePayment", json.getString("result"))
        assertEquals("node:3", json.getString("arg"))
        assertEquals(12, json.getLong("ms"))
        assertTrue(json.has("t"))
        assertEquals(5, json.length())
    }

    @Test
    fun omitsEmptyArgumentAndDuration() {
        val audit = log()
        audit.appendBlocking(PixelAuditEvent(tool = "observe_screen", result = "ok"))
        val json = JSONObject(audit.snapshot().single())
        assertFalse(json.has("arg"))
        assertFalse(json.has("ms"))
    }

    @Test
    fun clearRemovesFile() {
        val audit = log()
        audit.appendBlocking(PixelAuditEvent(tool = "observe_screen", result = "ok"))
        assertTrue(audit.clear())
        assertTrue(audit.snapshot().isEmpty())
    }
}
