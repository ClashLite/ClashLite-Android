package app.clashlite

import app.clashlite.home.riskValue
import app.clashlite.home.selectedFirst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MinimalHomeTest {
    @Test fun matchesDesktopRisk() {
        assertEquals(0, riskValue(0))
        assertEquals(28, riskValue(28))
        assertEquals(100, riskValue(100))
    }

    @Test fun currentNodeLeadsWithoutAddingIneligibleNodes() {
        val nodes = listOf(3, 8, 1)
        assertEquals(listOf(1, 3, 8), selectedFirst(nodes, 1))
        assertEquals(nodes, selectedFirst(nodes, 7))
        assertEquals(nodes, selectedFirst(nodes, 3))
    }

    @Test fun missingRiskIsNotClean() {
        assertNull(riskValue(null))
        assertNull(riskValue(-1))
        assertNull(riskValue(101))
    }
}
