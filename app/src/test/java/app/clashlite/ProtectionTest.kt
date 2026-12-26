package app.clashlite

import app.clashlite.demo.*
import app.clashlite.vpn.*
import org.junit.Assert.*
import org.junit.Test

class ProtectionTest {
    private val profile = Profile(9, "Lab", node = 1, inventory = listOf(0,1),
        subscription = Subscription(listOf(importedNode("A","http",false), importedNode("B","http",false)),
            sealedNodes = "fixture"))

    @Test fun restoreNeedsCurrentProfileAndUsableConfig() {
        for (mode in 0..2) assertTrue(profile.canRestore(9,mode))
        assertFalse(profile.canRestore(8,0))
        assertFalse(profile.canRestore(9,3))
        assertFalse(profile.copy(subscription=null).canRestore(9,0))
        assertFalse(profile.copy(node=2).canRestore(9,0))
        assertFalse(profile.copy(subscription=profile.subscription!!.copy(sealedNodes="")).canRestore(9,0))
    }

    @Test fun restoreRejectsUnavailableGroups() {
        val chain = Pool(3,"Lab chain",CHAIN,listOf(0,1),1)
        assertTrue(profile.copy(groups=listOf(chain),active=3).canRestore(9,0))
        assertFalse(profile.copy(active=5).canRestore(9,0))
        assertTrue(profile.copy(groups=listOf(chain.copy(kind=0)),active=3).canRestore(9,0))
    }

    @Test fun unknownStatusDoesNotClaimProtection() {
        assertNull(Protection().lockdown)
        assertFalse(Protection(false,false).managed)
        assertTrue(Protection(true,false).managed)
        assertTrue(Protection(null,true).managed)
    }
}
