package app.clashlite

import app.clashlite.demo.*
import org.junit.Assert.*
import org.junit.Test

class SelectionTest {
    private val group = Pool(3, "Lab", 1, listOf(2,0,1), 2)

    @Test fun currentRoundOnly() {
        val values = intArrayOf(90,20,0)
        assertEquals(1,group.afterProbe(values))
        assertEquals(0,group.copy(kind=2).afterProbe(values))
        assertEquals(2,group.copy(kind=0).afterProbe(values))
        assertEquals(2,group.copy(kind=CHAIN).afterProbe(values))
        for (sample in listOf(intArrayOf(0,0,0),intArrayOf(5,-1,7),intArrayOf(1))) {
            assertEquals(2, group.afterProbe(sample))
        }
    }

    @Test fun rotationSkipsTimeoutsAndWraps() {
        val rotation = group.copy(kind=3)
        assertEquals(1,rotation.afterProbe(intArrayOf(0,15,25)))
        assertEquals(2,rotation.copy(selected=1).afterProbe(intArrayOf(0,15,25)))
    }

    @Test fun groupSelectionRequiresMembership() {
        val profile = Profile(3,"Lab",groups=listOf(group),active=3)
        assertEquals(2,profile.choose(1).exit)
        assertEquals(2,profile.confirmSelection(4).exit)
        assertEquals(1,profile.confirmSelection(1).exit)
        assertEquals(0,profile.confirmSelection(1).node)
    }
}
