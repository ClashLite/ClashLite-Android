package app.clashlite

import app.clashlite.vpn.nextMember
import org.junit.Assert.*
import org.junit.Test

class NodeCycleTest {
    @Test fun respectsGroupOrderingAndWraps() {
        val group = intArrayOf(7, 1, 4)
        assertEquals(1, nextMember(group, 7, false))
        assertEquals(4, nextMember(group, 1, false))
        assertEquals(7, nextMember(group, 4, false))
    }

    @Test fun ignoresUnavailableSelections() {
        assertNull(nextMember(intArrayOf(), 0, false))
        assertNull(nextMember(intArrayOf(3), 3, false))
        assertNull(nextMember(intArrayOf(3,5), 3, true))
        assertNull(nextMember(intArrayOf(3,5), 2, false))
    }
}
