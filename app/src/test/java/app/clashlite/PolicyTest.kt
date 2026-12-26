package app.clashlite

import app.clashlite.vpn.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PolicyTest {
    private fun preset(id: Int): List<String> {
        val file = if (id == 1) "mainland" else "overseas"
        return File("src/main/res/raw/$file.yaml").useLines {
            compileRules(0, 2, Policy(id, 5, groups = mapOf(5 to 1)), SourceRules(), it)
        }
    }

    @Test fun fullBundledRules() {
        val domestic = preset(1)
        val overseas = preset(2)
        for (rules in listOf(domestic, overseas)) {
            assertEquals(1506, rules.size)
            assertFalse(rules.any { it.startsWith("GEO") || it.endsWith(",PROXY") })
            assertEquals(1, rules.count { it.startsWith("MATCH,") })
            assertTrue("IP-CIDR,10.0.0.0/8,DIRECT,no-resolve" in rules)
        }
        assertTrue("DOMAIN-SUFFIX,bilibili.com,DIRECT" in domestic)
        assertTrue("DOMAIN-SUFFIX,bilibili.com,Node-1" in overseas)
        assertEquals("MATCH,Node-1", domestic.last())
        assertEquals("MATCH,DIRECT", overseas.last())
    }

    @Test fun customPriorityAndSelection() {
        val policy = Policy(routes = linkedMapOf("word:news" to 1, "site:example.org" to 0,
            "app:org.example" to 0, "site:news.example.org" to 5, "host:a.news.example.org" to 2),
            groups = mapOf(5 to -1))
        val rules = compileRules(0, 2, policy, SourceRules(listOf("MATCH,DIRECT")))
        assertEquals(listOf("DOMAIN,a.news.example.org,REJECT","DOMAIN-SUFFIX,news.example.org,LiteSelect",
            "DOMAIN-SUFFIX,example.org,DIRECT","DOMAIN-KEYWORD,news,LiteSelect"), rules.drop(1).take(4))
        assertEquals("PROCESS-NAME,org.example,DIRECT", rules.first())
        assertEquals("MATCH,DIRECT", rules.last())
    }

    @Test fun appOwnerIsUniqueAndExplicit() {
        val apps = setOf("org.example.a")
        assertEquals("org.example.a", uniqueApp(arrayOf("org.example.a"), apps))
        assertNull(uniqueApp(null, apps))
        assertNull(uniqueApp(arrayOf("org.example.a", "org.example.b"), apps))
        assertNull(uniqueApp(arrayOf("org.example.b"), apps))
        assertNull(uniqueApp(arrayOf("org.example.A"), apps))
    }

    @Test fun appRulesUseValidatedPackagesAndTargets() {
        val policy = Policy(routes = mapOf("app:org.example.a" to 4, "app:org.example.b" to 2),
            groups = mapOf(4 to 1))
        val source = SourceRules(listOf("PROCESS-NAME,org.example.c,DIRECT","MATCH,REJECT"))
        val rules = compileRules(0,2,policy,source)
        assertEquals(listOf("PROCESS-NAME,org.example.a,Node-1","PROCESS-NAME,org.example.b,REJECT"),rules.take(2))
        assertEquals("PROCESS-NAME,org.example.c,DIRECT",rules[rules.lastIndex-1])
        assertEquals(listOf("MATCH,DIRECT"),compileRules(2,2,policy,source))
        for (bad in listOf("org.example.*", "org.example,REJECT", "org..example","")) {
            assertThrows(UnsupportedPolicy::class.java) {
                compileRules(0,2,Policy(routes = mapOf("app:$bad" to 1)),SourceRules())
            }
        }
    }

    @Test fun originalMapsNamesWithoutCopyingUntrustedTargets() {
        val source = SourceRules(listOf("DOMAIN,one.test,Node A","IP-CIDR,192.0.2.0/24,REJECT,no-resolve",
            "FINAL,Auto"), mapOf("Node A" to 0), setOf("Auto"))
        assertEquals(listOf("DOMAIN,one.test,Node-0","IP-CIDR,192.0.2.0/24,REJECT,no-resolve","MATCH,LiteSelect"),
            compileRules(0,1,Policy(),source).takeLast(3))
    }

    @Test fun unsupportedRulesNeverSilentlyChangeDestination() {
        for (line in listOf("RULE-SET,remote,DIRECT","MATCH,unknown","DOMAIN,one.test,DIRECT,REJECT",
            "IP-CIDR,400.2.3.4/24,DIRECT","IP-CIDR6,example.org/64,DIRECT","DOMAIN,one.test,Node-0",
            "DOMAIN-KEYWORD,a\nb,REJECT","GEOSITE,cn,DIRECT")) {
            assertThrows(UnsupportedPolicy::class.java) {
                compileRules(0,1,Policy(),SourceRules(listOf(line)))
            }
        }
        for (id in listOf(-2,3)) assertThrows(UnsupportedPolicy::class.java) {
            compileRules(0,1,Policy(routes = mapOf("site:test.org" to 3),groups = mapOf(3 to id)),SourceRules())
        }
    }

    @Test fun globalAndDirectSkipPolicies() {
        val source = SourceRules(listOf("RULE-SET,remote,DIRECT"))
        assertEquals(listOf("MATCH,LiteSelect"), compileRules(1,1,Policy(1),source))
        assertEquals(listOf("MATCH,DIRECT"), compileRules(2,1,Policy(2),source))
        assertEquals("MATCH,LiteSelect",compileRules(0,1,Policy(),SourceRules()).last())
        assertThrows(UnsupportedPolicy::class.java) { compileRules(0,1,Policy(1),source) }
    }
}
