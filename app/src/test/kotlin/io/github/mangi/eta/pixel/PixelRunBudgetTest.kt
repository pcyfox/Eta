package io.github.mangi.eta.pixel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelRunBudgetTest {

    @Test
    fun defaultBudgetCountsUpToEachLimit() {
        val budget = PixelRunBudget()
        repeat(PixelRunBudget.OBSERVATION_LIMIT) {
            assertTrue(budget.canObserve())
            budget.recordObservation()
        }
        assertFalse(budget.canObserve())

        repeat(PixelRunBudget.ACTION_LIMIT) {
            assertTrue(budget.canAct())
            budget.recordAction()
        }
        assertFalse(budget.canAct())

        repeat(PixelRunBudget.REQUEST_LIMIT) {
            assertTrue(budget.canRequest())
            budget.recordRequest()
        }
        assertFalse(budget.canRequest())
    }

    @Test
    fun fromPrefsSelectsStrictLimits() {
        val strict = PixelRunBudget.fromPrefs(strict = true)
        assertEquals(PixelRunBudget.STRICT_OBSERVATION_LIMIT, strict.observationLimit)
        assertEquals(PixelRunBudget.STRICT_ACTION_LIMIT, strict.actionLimit)
        assertEquals(PixelRunBudget.STRICT_REQUEST_LIMIT, strict.requestLimit)
        assertEquals(27, strict.observationLimit)
        assertEquals(24, strict.actionLimit)
        assertEquals(25, strict.requestLimit)

        val normal = PixelRunBudget.fromPrefs(strict = false)
        assertEquals(PixelRunBudget.OBSERVATION_LIMIT, normal.observationLimit)
        assertEquals(PixelRunBudget.ACTION_LIMIT, normal.actionLimit)
        assertEquals(PixelRunBudget.REQUEST_LIMIT, normal.requestLimit)
    }
}
