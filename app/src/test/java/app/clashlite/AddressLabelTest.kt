package app.clashlite

import app.clashlite.demo.Profile
import app.clashlite.pages.*
import org.junit.Assert.*
import org.junit.Test

class AddressLabelTest {
    @Test fun labelOnlyNetworkAddresses() {
        for (type in listOf("DOMAIN","DOMAIN-SUFFIX","DOMAIN-KEYWORD","DOMAIN-WILDCARD","IP-CIDR","IP-CIDR6"))
            assertTrue(type, isAddressRule(type))
        for (type in listOf("PROCESS-NAME","NETWORK","DST-PORT","RULE-SET","MATCH"))
            assertFalse(type, isAddressRule(type))
    }

    @Test fun separateAssignedAndUnset() {
        val addresses = listOf("host:example.org","v4:192.0.2.0/24","v6:2001:db8::/32")
        val assigned = addresses + "app:org.example.demo"
        val p = Profile(1,"Local",routes = (assigned + "port:443").associateWith { 1 })
        val apps = listOf(AppRow("Demo","org.example.demo",true), AppRow("Lab","org.example.lab",false))
        val configured = buildRuleCatalog(p,emptyList(),apps,"",1)
        assertEquals(assigned.toSet(),configured.custom.toSet())
        assertTrue(configured.apps.isEmpty())
        val unset = buildRuleCatalog(p,emptyList(),apps,"",2)
        assertTrue(unset.custom.isEmpty())
        assertEquals(listOf(apps.last()),unset.apps)
    }
}
