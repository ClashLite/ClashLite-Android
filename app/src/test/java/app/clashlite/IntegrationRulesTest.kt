package app.clashlite

import app.clashlite.demo.*
import app.clashlite.vpn.*
import org.junit.Assert.*
import org.junit.Test
import java.net.URI

class IntegrationRulesTest {
    @Test fun corruptGeoNeverReplacesExistingFile() = kotlinx.coroutines.runBlocking {
        val home = java.nio.file.Files.createTempDirectory("geo-corrupt").toFile()
        try {
            val old = home.resolve("GeoSite.dat").apply { writeText("existing") }
            val result = runCatching { prepareGeo(home) { "bad".byteInputStream() } }
            assertTrue(result.exceptionOrNull() is MissingGeo)
            assertEquals("existing", old.readText())
            assertEquals(listOf("GeoSite.dat"), home.list()!!.toList())
        } finally {
            home.deleteRecursively()
        }
    }

    @Test fun offlineGeoBootstrapAndRepair() = kotlinx.coroutines.runBlocking {
        val home = java.nio.file.Files.createTempDirectory("geo-test").toFile()
        try {
            val assets = java.io.File("src/main/assets/geo")
            prepareGeo(home) { assets.resolve(it).inputStream() }
            prepareGeo(home) { error("Already verified") }
            home.resolve("Country.mmdb").writeText("invalid")
            prepareGeo(home) {
                assertEquals("Country.mmdb", it)
                assets.resolve(it).inputStream()
            }
            prepareGeo(home) { error("Repair failed") }
            assertEquals(2, home.list()!!.size)
        } finally {
            home.deleteRecursively()
        }
    }

    @Test fun renameAndRefresh() {
        val data = Subscription(listOf(importedNode("A","http",false)), encryptedLink = "synthetic")
        val original = Profile(1,"Old",inventory=listOf(0),subscription=data)
        val renamed = original.copy(name="New")
        assertFalse(renamed.matchesName(listOf(original)))
        assertTrue(renamed.matchesName(listOf(Profile(2,"NEW"))))
        assertSame(data,renamed.subscription)
        assertEquals("New",renamed.refreshed(data,10)!!.name)
    }

    @Test fun nestedMatchAndTarget() {
        val line = "AND,((NETWORK,TCP),(OR,((DST-PORT,80/443),(PROCESS-NAME,org.example.lab)))),Lab"
        val compiled = compileRules(0, 1, Policy(), SourceRules(listOf(line), mapOf("Lab" to 0)))
        assertEquals(line.removeSuffix("Lab") + "Node-0", compiled[4])
        assertEquals(listOf("org.example.lab"), rulePackages(compiled[4]))
    }

    @Test fun malformedRulesFailClosed() {
        for (line in listOf("NOT,((NETWORK,UDP),(DST-PORT,80)),DIRECT",
            "AND,((NETWORK,TCP),(DST-PORT,1,DIRECT)),REJECT", "NETWORK,ICMP,REJECT",
            "DST-PORT,8000-7999,DIRECT", "SRC-PORT,65536,REJECT", "DSCP,64,REJECT")) {
            assertThrows(UnsupportedPolicy::class.java) { compileRules(0, 1, Policy(), SourceRules(listOf(line))) }
        }
    }

    @Test fun routeRoundTripAndPreview() {
        val p = Profile(7,"Local")
        val text = "DOMAIN-WILDCARD,*.lab.test,REJECT\nIP-CIDR,192.0.2.0/25,DIRECT\nIP-CIDR6,2001:db8::/32,REJECT\nDST-PORT,80/443/8000-8100,PROXY\nNETWORK,UDP,REJECT"
        val next = p.copy(routes = p.parseBatch(text).rules)
        assertEquals(text, next.exportText())
        assertEquals(2, next.localHit("one.lab.test",false)?.second)
        assertNull(next.localHit("lab.test",false))
        assertEquals(0, next.endpointHit(literalAddress("192.0.2.127"),80,"UDP")?.second)
        assertEquals(1, next.endpointHit(literalAddress("192.0.2.128"),8100,"UDP")?.second)
        assertEquals(2, next.endpointHit(literalAddress("2001:db8::1"),null,null)?.second)
        assertNull(literalAddress("lab.invalid"))
    }

    @Test fun templateAndLimits() {
        val template = "base: &base {type: http, server: lab.invalid, port: 80}\nproxies: [{<<: *base, name: Lab, port: 443}]"
        assertEquals(1, parseDocument(template,true)?.count)
        assertEquals(443, ((yamlRoot(template)["proxies"] as List<*>).first() as Map<*, *>)["port"])
        assertNull(parseDocument(template.replace("443","99999"),true))
        assertNull(parseDocument(template.replace("port: 80","<<: *base"), true))
        assertNull(parseDocument(template + "\n---\nother: true"))
    }

    @Test fun crossOriginRequiresGrantAndAppliesOverrides() {
        val doc = """proxy-providers:
  one:
    type: http
    url: https://assets.invalid/nodes
    override:
      additional-prefix: 'A-'
      udp: true
      proxy-name: [{pattern: '^Lab', target: JP}]
proxy-groups: [{name: Main, type: select, use: [one]}]"""
        val origin = URI("https://example.invalid/sub")
        val ask = assertThrows(ProviderConsent::class.java) { snapshot(doc,origin) }
        assertEquals("https://assets.invalid:443", ask.site)
        val out = snapshot(doc,origin,setOf(ask.site)) { _, _ ->
            "proxies: [{name: Lab1, type: http, server: lab.invalid, port: 8080}]"
        }
        val result = requireNotNull(parseDocument(out,true))
        assertTrue(result.entries.single().udp)
        assertEquals(listOf("A-JP1"),result.selectors.single().members)
    }

    @Test fun migrateSelections() {
        val nodes = listOf("A","B").map { importedNode(it,"http",false) }
        val data = Subscription(nodes,selectors=listOf(Selector("G",listOf("A","B"),"B")))
        val p = Profile(4,"Lab",node=1,inventory=listOf(0,1),subscription=data)
        val next = p.refreshed(Subscription(nodes.reversed(),selectors=listOf(Selector("G",listOf("B","A")))),10)!!
        assertEquals(0,next.node)
        assertEquals("B",next.subscription!!.selectors.single().chosen)
    }

    @Test fun geoAndLoadBalance() {
        val policy = Policy(routes=mapOf("port:443" to 3), groups=mapOf(3 to -3), balances=mapOf(3 to listOf(1,0)))
        val result = compileRules(0,2,policy,SourceRules(listOf("GEOIP,CN,DIRECT,no-resolve")),geo=true)
        assertEquals("DST-PORT,443,Balance-3", result.first())
        assertTrue(result.contains("GEOIP,CN,DIRECT,no-resolve"))
        assertThrows(UnsupportedPolicy::class.java) { policy.balanceName(3,1) }
    }
}
