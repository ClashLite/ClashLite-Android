package app.clashlite

import app.clashlite.demo.*
import app.clashlite.vpn.*
import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class ProviderTest {
    private val origin = URI("https://lab.invalid/sub")
    private val inline = """
        proxy-providers:
          pool:
            type: inline
            payload:
              - {name: Lab, type: trojan, password: '00123', server: lab.invalid, port: 443}
        rule-providers:
          a: {type: inline, behavior: domain, payload: ['+.test.invalid', example.invalid]}
          b: {type: inline, behavior: ipcidr, payload: [192.0.2.0/24]}
          c: {type: inline, behavior: classical, payload: ['DOMAIN-KEYWORD,search']}
        rules:
          - RULE-SET,a,Lab
          - RULE-SET,b,DIRECT,no-resolve
          - RULE-SET,c,REJECT
          - MATCH,PROXY
    """.trimIndent()

    @Test fun inlineProviderBecomesOrderedStaticConfig() {
        val doc = snapshot(inline)
        assertEquals("Lab", parseDocument(doc)!!.entries.single().name)
        nodeDocument(doc, 1) { root ->
            assertEquals("00123", ((root["proxies"] as List<*>).single() as Map<*, *>)["password"])
            val source = SourceRules((root["rules"] as List<*>).map { it as String }, mapOf("Lab" to 0))
            assertEquals(listOf("DOMAIN-SUFFIX,test.invalid,Node-0", "DOMAIN,example.invalid,Node-0",
                "IP-CIDR,192.0.2.0/24,DIRECT,no-resolve", "DOMAIN-KEYWORD,search,REJECT",
                "MATCH,LiteSelect"), compileRules(0, 1, Policy(), source).takeLast(5))
        }
    }

    private val remote = """
        proxy-providers:
          pool: {type: http, url: 'https://lab.invalid/nodes', path: ../../danger}
        rule-providers:
          a: {type: http, behavior: domain, format: text, url: 'https://lab.invalid/set'}
          b: {type: http, behavior: classical, url: 'https://lab.invalid/list'}
        rules: ['RULE-SET,a,DIRECT', 'RULE-SET,a,REJECT', 'RULE-SET,b,PROXY']
    """.trimIndent()

    @Test fun sameOriginDownloadedOnceAndPathsDiscarded() {
        val requests = mutableListOf<String>()
        val doc = snapshot(remote, origin) { uri, _ ->
            requests.add(uri.path)
            when (uri.path) {
                "/nodes" -> "proxies: [{name: Lab, type: http}]"
                "/set" -> "# comment\n+.test.invalid"
                else -> "payload: ['DOMAIN,lab.invalid']"
            }
        }
        assertEquals(listOf("/nodes", "/set", "/list"), requests)
        assertFalse(doc.contains("danger") || doc.contains("https://"))
        assertEquals(3, (yamlRoot(doc)["rules"] as List<*>).size)
    }

    @Test fun localYamlCanLoadAnAuthorizedRemoteProvider() {
        val doc = snapshot(remote, null, setOf("https://lab.invalid:443")) { uri, _ ->
            when (uri.path) {
                "/nodes" -> "proxies: [{name: Lab, type: http}]"
                "/set" -> "+.test.invalid"
                else -> "payload: ['DOMAIN,lab.invalid']"
            }
        }
        assertEquals("Lab", parseDocument(doc)!!.entries.single().name)
        assertFalse(doc.contains("https://") || doc.contains("path:"))
    }

    @Test fun blockedSourcesNeverMakeRequests() {
        for (url in listOf("http://lab.invalid", "https://lab.invalid:8443", "https://lab.invalid.other",
            "https://user@lab.invalid", "https://lab.invalid/#f", "file:///bad")) {
            assertThrows(IllegalArgumentException::class.java) {
                snapshot(remote.replace("https://lab.invalid/nodes", url), origin) { _, _ -> throw AssertionError() }
            }
        }
        assertThrows(IllegalArgumentException::class.java) { snapshot(remote) }
        assertThrows(IllegalArgumentException::class.java) { snapshot(remote.replace("type: http","type: file"), origin) }
    }

    @Test fun rejectsInvalidAndOversizePayloads() {
        for (bad in listOf(inline.replace("DOMAIN-KEYWORD,search", "MATCH,REJECT"),
            inline.replace("test.invalid", "test.invalid,DIRECT"), inline.replace("192.0.2.0/24","192.0.2.0/99"),
            inline.replace("RULE-SET,a", "RULE-SET,missing"), inline.replace("type: inline", "type: file"))) {
            assertTrue(runCatching { snapshot(bad) }.isFailure)
        }
        assertThrows(IllegalArgumentException::class.java) {
            snapshot(remote, origin) { _, limit -> "x".repeat(limit + 1) }
        }
    }
}
