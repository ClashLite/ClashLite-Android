package app.clashlite

import app.clashlite.demo.*
import app.clashlite.home.quickNodes
import org.junit.Assert.*
import org.junit.Test

class HomePickerTest {
    private val base = Profile(1,"Example",inventory = listOf(0,1,2))
    private val group = Pool(3,"Lab",0,listOf(1,2),1)

    @Test fun manualGroupKeepsItsMembers() {
        val p = base.copy(groups = listOf(group), active = group.id)
        assertEquals(listOf(1,2),p.quickNodes())
        assertEquals(2,p.choose(2).exit)
        assertEquals(1,p.choose(0).exit)
    }

    @Test fun managedGroupsDoNotOfferManualSwitch() {
        for (kind in 1..BALANCE) {
            val p = base.copy(groups = listOf(group.copy(kind = kind)), active = group.id)
            assertTrue(p.quickNodes().isEmpty())
        }
    }

    @Test fun defaultProxySkipsReservedHops() {
        assertEquals(base.nodes,base.quickNodes())
        val p = base.copy(groups = listOf(group.copy(kind = CHAIN, entry = true)))
        assertEquals(listOf(0),p.quickNodes())
    }
}
