package app.clashlite

import app.clashlite.demo.*
import app.clashlite.vpn.*
import org.junit.Assert.*
import org.junit.Test

class SmartPolicyTest {
    private val raw = listOf("DOMAIN,x.test,PROXY", "IP-CIDR,203.0.113.0/24,REJECT-DROP,no-resolve",
        "DOMAIN,y.test,Lab", "GEOIP,CN,Lab", "MATCH,REJECT", "DOMAIN,late.test,DIRECT")
    private val source = SourceRules(raw, mapOf("Lab" to 0), aliases = mapOf("PROXY" to "Source-0"))
    private fun compile(p: Policy, input: SourceRules = source): List<String> {
        val cn = if (p.preset == 1) "DIRECT" else "PROXY"
        val other = if (p.preset == 1) "PROXY" else "DIRECT"
        return compileRules(0, 2, p, input, sequenceOf("- DOMAIN,x.test,$cn", "- GEOSITE,cn,$cn",
            "- GEOIP,CN,$cn", "- MATCH,$other"), geo = true)
    }

    @Test fun preferPreservesOverridesAndRejects() {
        val policy = Policy(1, 1.inv(), overrides = mapOf(overrideKey(2,raw[2]) to 0))
        assertEquals(listOf(raw[1], "DOMAIN,y.test,DIRECT", "DOMAIN,x.test,DIRECT", "DOMAIN,x.test,Source-0",
            "GEOSITE,cn,DIRECT", "GEOIP,CN,DIRECT", "GEOIP,CN,Node-0", "MATCH,Node-1"), compile(policy))
    }

    @Test fun originalOrderAndFinalReplacement() {
        val lines = compile(Policy(2, preferSmart = false))
        assertEquals(listOf("DOMAIN,x.test,Source-0", raw[1], "DOMAIN,y.test,Node-0", "GEOIP,CN,Node-0",
            "DOMAIN,x.test,LiteSelect", "GEOSITE,cn,LiteSelect", "GEOIP,CN,LiteSelect", "MATCH,DIRECT"), lines)
    }

    @Test fun packageFallbackAfterDomain() {
        for (id in 1..2) {
            val p = Policy(id, smartApps = true)
            val rules = compile(p)
            val cn = if (id == 1) "DIRECT" else "LiteSelect"
            val other = if (id == 1) "LiteSelect" else "DIRECT"
            val pos = rules.indexOf("PROCESS-NAME,com.tencent.mm,$cn")
            assertTrue(pos > rules.indexOf("DOMAIN,x.test,$cn") && pos < rules.indexOf("DOMAIN,x.test,Source-0"))
            assertTrue("PROCESS-NAME,com.spotify.music,$other" in rules)
            assertFalse(compile(p.copy(smartApps = false)).any { it.startsWith("PROCESS-NAME,") })
        }
    }

    @Test fun originalOverrideRetainsFlagsAndConditions() {
        val lines = listOf("AND,((NETWORK,TCP),(DST-PORT,443)),Lab", raw[1], "FINAL,REJECT")
        val policy = Policy(overrides = lines.mapIndexed { i, line -> overrideKey(i,line) to 1.inv() }.toMap())
        assertEquals(listOf("AND,((NETWORK,TCP),(DST-PORT,443)),Node-1",
            "IP-CIDR,203.0.113.0/24,Node-1,no-resolve", "MATCH,Node-1"),
            compile(policy,SourceRules(lines)).takeLast(3))
        assertThrows(UnsupportedPolicy::class.java) { compile(policy,SourceRules(lines.reversed())) }
    }

    @Test fun rejectDamagedTailAndUnknownNode() {
        assertThrows(UnsupportedPolicy::class.java) { compile(Policy(1, 2.inv())) }
        assertThrows(UnsupportedPolicy::class.java) {
            compileRules(0,2,Policy(1),SourceRules(),sequenceOf("- MATCH,PROXY"))
        }
    }

    @Test fun fixedTargetRoundTripAndRefresh() {
        val entries = listOf("Lab", "A, B%").map { importedNode(it,"http",false) }
        val p = Profile(4,"Test",inventory=listOf(0,1), subscription=Subscription(entries),
            proxy=1.inv(), routes=mapOf("site:example.org" to 1.inv()), overrides=mapOf("test" to 0.inv()))
        assertEquals(p.routes,p.copy(routes=emptyMap()).parseBatch(p.exportText()).rules)
        val next = p.refreshed(Subscription(entries.reversed()),1)!!
        assertEquals(0.inv(),next.proxy)
        assertEquals(0.inv(),next.routes.values.single())
        assertEquals(1.inv(),next.overrides.values.single())
        assertNull(p.refreshed(Subscription(entries.take(1)),2))
    }

    @Test fun explicitOrderAndCompiledPreview() {
        val routes = mapOf("port:443" to 1, "network:TCP" to 2)
        val p = Policy(routes = routes, routeOrder = listOf("network:TCP", "port:443"))
        val lines = compile(p,SourceRules())
        assertEquals("NETWORK,TCP" to "REJECT",PreviewInput(port=443, network="TCP").first(lines))
        assertEquals("DST-PORT,443" to "LiteSelect",PreviewInput(port=443).first(lines))
        assertEquals("DOMAIN,x.test" to "DIRECT",PreviewInput(host="x.test").first(compile(Policy(1))))
        assertEquals("DOMAIN,x.test" to "Source-0",PreviewInput(host="x.test").first(compile(Policy(1,preferSmart=false))))
    }

    @Test fun nestedPreviewDoesNotNegateUnknown() {
        val lines = compile(Policy(),SourceRules(listOf("NOT,((NETWORK,TCP)),REJECT",
            "AND,((NETWORK,TCP),(DST-PORT,443)),DIRECT", "MATCH,PROXY")))
        assertEquals("LiteSelect", PreviewInput(port=443).first(lines)?.second)
        assertEquals("DIRECT", PreviewInput(port=443,network="TCP").first(lines)?.second)
        assertEquals("REJECT", PreviewInput(port=443,network="UDP").first(lines)?.second)
    }

    @Test fun ruleSetValidationAndLimits() {
        assertEquals(listOf("+.example.org"),parseSet("# comment\n+.example.org","text","domain"))
        assertEquals(listOf("192.0.2.0/24"),parseSet("payload: [192.0.2.0/24]","yaml","ipcidr"))
        assertEquals(listOf("DOMAIN,a.test"),parseSet("payload: ['DOMAIN,a.test']","yaml","classical"))
        for (invalid in listOf("DOMAIN,a.test,REJECT","MATCH,PROXY","RULE-SET,remote","DOMAIN,foo\nMATCH,REJECT")) {
            assertThrows(Exception::class.java) { parseSet(invalid,"text","classical") }
        }
        assertThrows(Exception::class.java) { parseSet("payload: [a.test]\nurl: https://example.invalid","yaml","domain") }
        assertThrows(Exception::class.java) { parseSet("a.test","mrs","domain") }
        assertThrows(Exception::class.java) { parseSet("x.test\n".repeat(8193),"text","domain") }
    }

    @Test fun ruleSetLifecycle() {
        val p = Profile(4,"Lab")
        val item = RuleBundle("Lab","domain","text","encrypted","opaque",1,0)
        val added = p.withSet(item,1)
        assertEquals("RULE-SET,Lab,PROXY",added.exportText())
        assertEquals(1,p.parseBatch(added.exportText()).error)
        val changed = added.withSet(item,2)
        assertEquals(1,changed.ruleSets.size)
        assertEquals(2,changed.routes["set:Lab"])
        assertEquals(p,changed.copy(routeOrder=listOf("set:Lab")).removeSet("Lab"))
        assertThrows(IllegalArgumentException::class.java) { p.withSet(item,888) }
        assertThrows(UnsupportedPolicy::class.java) { compile(Policy(routes = added.routes)) }
    }
}
