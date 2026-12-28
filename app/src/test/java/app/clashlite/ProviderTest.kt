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
        proxy-groups:
          - {name: LabPool, type: select, use: [pool], filter: '(?i)lab'}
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

    @Test fun localImportWithProvidersKeepsNodesAndSelectors() {
        val normalized = snapshot(inline)
        val result = requireNotNull(inspectDocument(normalized, 1, true))
        assertEquals(listOf("Lab"), result.entries.map { it.name })
        assertEquals("LabPool", result.selectors.single().name)
        assertEquals(listOf("Lab"), result.selectors.single().members)
    }

    @Test fun implicitMembersAndEmptyBinarySetsDoNotAliasEachOther() {
        val raw = """
            proxies: [{name: Lab, type: http, server: lab.invalid, port: 8080}]
            proxy-groups: [{name: PROXY, type: select, include-all: true}]
            rule-providers: {a: {type: inline, behavior: domain, payload: [example.invalid]}}
            rules: ['RULE-SET,a,PROXY','MATCH,DIRECT']
        """.trimIndent()
        val doc = snapshot(raw)
        assertFalse(doc.contains("*id"))
        assertEquals(listOf("Lab"), inspectDocument(doc, 1, true)!!.selectors.single().members)
        assertEquals(listOf("DOMAIN,example.invalid,PROXY", "MATCH,DIRECT"), yamlRoot(doc)["rules"])
    }

    @Test fun rejectMissingConcordFieldsAndUnsupportedFilter() {
        for (params in listOf("hysteria, up: 10", "hysteria, down: 10", "mieru, username: test, password: test")) {
            assertNull(parseDocument("proxies: [{name: Lab, type: $params, server: lab.invalid, port: 8080}]", true))
        }
        assertThrows(IllegalArgumentException::class.java) { NodeFilter(mapOf("filter" to "(a+)+")) }
    }

    @Test fun binaryRuleSetIndexesBeyondEightAndBoundedRequests() {
        fun input(n: Int) = "proxies: [{name: Lab, type: http, server: lab.invalid, port: 80}]\nrule-providers:\n" +
            (1..n).joinToString("\n") { "  r$it: {type: http, behavior: domain, format: mrs, url: https://lab.invalid/$it}" } +
            "\nrules:\n" + (1..n).joinToString("\n") { "  - RULE-SET,r$it,REJECT" }
        var requests = 0
        // 只验证二进制快照交接和索引，文件解码由 Concord 执行。
        val fetch = { _: URI, _: Int -> requests++; byteArrayOf(40, -75, 47, -3, 0, 0, 0, 0) }
        val root = yamlRoot(snapshot(input(32), origin, binary = fetch))
        val ids = (root["lite-mrs"] as List<*>).map { (it as Map<*, *>)["id"] as String }
        val source = SourceRules((root["rules"] as List<*>).map { it as String }, binarySets = ids.toSet())
        assertEquals((0..31).map { "RULE-SET,Mrs-$it,REJECT" } + "MATCH,LiteSelect",
            compileRules(0,1,Policy(),source).drop(4))
        requests = 0
        val failure = assertThrows(InvalidProvider::class.java) { snapshot(input(33), origin, binary = fetch) }
        assertEquals(R.string.provider_limit, failure.reason)
        assertEquals(32, requests)
    }

    @Test fun groupsWithNoMatchingFilterDoNotRejectAllNodes() {
        val config = """
            proxies: [{name: Lab, type: http, server: lab.invalid, port: 8080}]
            proxy-groups:
              - {name: MissingRegion, type: select, proxies: [Lab], filter: 'Hong Kong'}
            rules: ['MATCH,DIRECT']
        """.trimIndent()
        assertNotNull(inspectDocument(config, 1, true))
    }

    @Test fun desktopCompatibleGroupFiltersSupportLookaroundAndBackticks() {
        val config = """
            proxies:
              - {name: HK 01, type: http, server: hk.invalid, port: 8080}
              - {name: US 01, type: http, server: us.invalid, port: 8080}
              - {name: Japan 01, type: http, server: jp.invalid, port: 8080}
            proxy-groups:
              - {name: Regions, type: select, include-all: true, filter: '(?i)(?<![a-z])hk(?![a-z])`US'}
            rules: ['MATCH,DIRECT']
        """.trimIndent()
        val result = requireNotNull(inspectDocument(config, 1, true))
        assertEquals(listOf("HK 01", "US 01"), result.selectors.single().members)
    }

    @Test fun base64NodeSubscriptionKeepsAllLinks() {
        val links = "trojan://secret@lab.invalid:443#Lab\n" +
            "vless://00000000-0000-0000-0000-000000000000@lab.invalid:443?type=tcp#Lab2"
        val encoded = java.util.Base64.getEncoder().encodeToString(links.toByteArray())
        val result = requireNotNull(parseDocument(encoded, requireEndpoint = true))
        assertEquals(listOf("Lab", "Lab2"), result.entries.map { it.name })
    }

    @Test fun commonBuiltInGroupTargetsAreAccepted() {
        val config = """
            proxies: [{name: Lab, type: http, server: lab.invalid, port: 8080}]
            proxy-groups:
              - {name: Main, type: select, proxies: [Lab, DIRECT, REJECT, GLOBAL, PASS, BLOCK, COMPATIBLE]}
            rules: ['MATCH,Main']
        """.trimIndent()
        assertNotNull(inspectDocument(config, 1, true))
    }

    @Test fun runtimeGroupsFallbackWhenFilterHasNoMember() {
        for (type in listOf("select", "url-test", "fallback", "load-balance")) {
            val def = mapOf("name" to "MissingRegion", "type" to type, "include-all" to true, "filter" to "HK")
            val aliases = resolveGroups(listOf(def), mapOf("Lab" to 0), mapOf("Lab" to "http")) { _,_,_,_,_ ->
                fail("An empty group must not be emitted")
            }
            assertEquals(GROUP, aliases["MissingRegion"])
        }
    }

    @Test fun filtersKeepExplicitPoliciesAndUnknownReferencesFail() {
        val config = """
            proxies: [{name: Lab, type: http, server: lab.invalid, port: 8080}]
            proxy-groups:
              - {name: GLOBAL, type: select, proxies: [Lab]}
              - {name: Main, type: select, proxies: [GLOBAL, REJECT], include-all: true, filter: HK}
            rules: ['MATCH,Main']
        """.trimIndent()
        assertEquals(listOf("GLOBAL", "REJECT"), parseDocument(config, true)!!.selectors.last().members)
        assertNull(parseDocument(config.replace("[GLOBAL, REJECT]", "[Missing, REJECT]"), true))
        assertNull(parseDocument(config.replace("[Lab]", "[Main]"), true))
    }

    @Test fun declaredProxyIsSelectableAndPassIsNotDirect() {
        val defs = listOf(mapOf("name" to "PROXY", "proxies" to listOf("Lab", "PASS", "PASS-RULE")),
            mapOf("name" to "Main", "proxies" to listOf("PROXY", "REJECT-DROP")))
        val selected = mutableMapOf<String, String>()
        val aliases = resolveGroups(defs, mapOf("Lab" to 0), mapOf("Lab" to "http"), mapOf("PROXY" to "PASS")) {
            name, _, _, target, _ -> selected[name] = target
        }
        assertEquals(mapOf("Source-0" to "PASS", "Source-1" to "Source-0"), selected)
        val source = SourceRules(listOf("DOMAIN,a.invalid,PASS", "MATCH,PROXY"), aliases = aliases)
        assertEquals(listOf("DOMAIN,a.invalid,PASS", "MATCH,Source-0"), compileRules(0,1,Policy(),source).takeLast(2))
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
