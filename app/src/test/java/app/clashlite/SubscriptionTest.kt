package app.clashlite

import app.clashlite.demo.*
import app.clashlite.vpn.*
import org.junit.Assert.*
import org.junit.Test
import java.net.URL
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import java.security.cert.Certificate

class SubscriptionTest {
    private val entries = listOf("JP-01", "US-02", "SG-03").map { importedNode(it, "vless", false) }
    private val profile = Profile(9, "Lab", node = 1, favorites = setOf(2), inventory = listOf(0, 1, 2),
        subscription = Subscription(entries, encryptedLink = "fixture"), groups = listOf(Pool(3, "Relay", CHAIN, listOf(0,2), 2)))

    @Test fun usesAllNodesAndNoSampleQuota() {
        val doc = "proxies:\n" + (1..42).joinToString("\n") { "  - {name: JP-$it, type: trojan, udp: true}" }
        val result = parseDocument(doc)!!
        assertEquals(42, result.entries.size)
        assertEquals("JP-42", result.entries.last().name)
        assertEquals("TROJAN · UDP", result.entries.last().transport)
        assertEquals(-1, profile.delay(4))
        assertEquals("—", profile.quota)
        assertEquals("—", profile.expiry)
        assertNull(resolveImport("proxy-providers: {foo: {type: http}}", 1))
    }

    @Test fun base64ListKeepsNamesAndExcludesCredentials() {
        val links = "trojan://synthetic@example.invalid:443#HK%20Lab\nss://demo@example.invalid:443#HK%20Lab"
        val parsed = parseDocument(Base64.getEncoder().encodeToString(links.toByteArray()))!!
        assertEquals(listOf("HK Lab", "HK Lab #2"), parsed.entries.map { it.name })
        assertFalse(parsed.toString().contains("synthetic"))
        assertNull(parseDocument("https://example.invalid/x"))
    }

    @Test fun shareNameAllowsRawSeparatorsAndDecodesOnce() {
        val link = "trojan://demo@127.0.0.1:443#香港 [01] | A+B%20%2520"
        for (input in listOf(link, Base64.getEncoder().encodeToString(link.toByteArray()))) {
            assertEquals("香港 [01] | A+B %20", parseDocument(input, true)?.entries?.single()?.name)
        }
        assertNull(parseDocument("trojan://bad host:443#Lab"))
        assertNull(parseDocument("trojan://demo@127.0.0.1:443#Lab%0A01"))
    }

    @Test fun httpProxyWithoutCredentialsIsALocalNode() {
        val link = "http://127.0.0.1:8080#Local [01] | HTTP"
        assertEquals("HTTP", inspect(link, 2)?.entries?.single()?.transport)
        val links = "$link\ntrojan://demo@127.0.0.1:443#Lab"
        for (input in listOf(links, Base64.getEncoder().encodeToString(links.toByteArray()))) {
            assertEquals(listOf("Local [01] | HTTP", "Lab"), parseDocument(input, true)?.entries?.map { it.name })
        }
        assertNull(resolveImport(link, 0))
        assertTrue(inspect("https://127.0.0.1:8080#Lab", 2)!!.remote)
        for (endpoint in listOf("127.0.0.1", "127.0.0.1:0", "127.0.0.1:65536", ":8080", "127.0.0.1:8080/sub")) {
            assertNull(parseDocument("http://$endpoint"))
        }
    }

    @Test fun desktopUsageHeader() {
        val usage = parseUsage("upload=1024; download=2.5e3; total=1073741824; expire=0")!!
        assertEquals(3524L, usage.used)
        assertEquals("3.44 KB / 1 GB", usage.label)
        assertNull(usage.date)
        assertNull(parseUsage("upload=-2; expire=NaN; foo=1"))
        assertEquals(1f, parseUsage("download=100;total=50")!!.fraction, 0f)
    }

    @Test fun remapsSelectionAndRejectsBrokenChain() {
        val changed = profile.refreshed(Subscription(listOf(entries[2], entries[0], entries[1])), 99)!!
        assertEquals(2, changed.node)
        assertEquals(setOf(0), changed.favorites)
        assertEquals(listOf(1,0), changed.groups.single().members)
        assertNull(profile.refreshed(Subscription(entries.take(2)), 123))
        assertEquals(0L, profile.updated)
    }

    @Test fun refreshIntervalAndMerge() {
        assertFalse(profile.updateDue(100000))
        assertTrue(profile.copy(interval = 1).updateDue(60000))
        val combined = merged(11,"Mix",listOf(profile, profile.copy(id = 10)))
        assertEquals(6, combined.directory.map { it.name }.distinct().size)
        assertEquals(setOf(2,5), combined.favorites)
        assertNull(combined.subscription?.encryptedLink)
    }

    private class Response(val status: Int, val data: String): HttpsURLConnection(URL("https://example.invalid")) {
        var closed = false
        val headers = mutableMapOf<String, String>()
        override fun setRequestProperty(key: String?, value: String?) {
            if (key != null && value != null) headers[key] = value
            super.setRequestProperty(key, value)
        }
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun connect() = Unit
        override fun getResponseCode() = status
        override fun getContentLengthLong() = -1L
        override fun getHeaderField(name: String?) = if (name == "subscription-userinfo") "download=9;total=70" else null
        override fun getInputStream() = data.byteInputStream()
        override fun getCipherSuite() = "fixture"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }

    @Test fun fetchWithoutRealNetwork() {
        val fake = Response(200, SAMPLE_YAML)
        val result = requestSubscription("https://example.invalid/config") { fake }
        assertTrue(fake.closed && !fake.instanceFollowRedirects && !fake.useCaches)
        assertEquals("ClashLite/Android clash.meta", fake.headers["User-Agent"])
        assertEquals(9L, result.usage!!.used)
        assertEquals("Osaka", result.entries.last().name)
        assertTrue(result.remote)
        listOf(Response(302, SAMPLE_YAML), Response(200, "x".repeat(YAML_LIMIT+1)), Response(200, "<html/>")).forEach {
            assertThrows(IllegalArgumentException::class.java) { requestSubscription("https://example.invalid") { _ -> it } }
            assertTrue(it.closed)
        }
        assertThrows(IllegalArgumentException::class.java) { requestSubscription("http://example.invalid") { fake } }
    }

    @Test fun subscriptionFragmentIsDroppedBeforeRequest() {
        for (link in listOf("https://example.invalid/sub?token=x#Lab%20Network", "https://example.invalid/sub?token=x#Lab Network | 备注")) {
            var requested: java.net.URI? = null
            val result = requestSubscription(link) { uri -> requested = uri; Response(200, SAMPLE_YAML) }
            assertEquals("Osaka", result.entries.last().name)
            assertNull(requested!!.rawFragment)
            assertEquals("token=x", requested!!.rawQuery)
            assertEquals("/sub", requested!!.path)
        }
        assertThrows(IllegalArgumentException::class.java) {
            requestSubscription("https://user@example.invalid/sub#Lab") { Response(200, SAMPLE_YAML) }
        }
    }

    @Test fun metaAwarePanelReturnsModernProtocolsForSubscriptionUserAgent() {
        val panel = object : HttpsURLConnection(URL("https://example.invalid")) {
            private var userAgent = ""
            override fun setRequestProperty(key: String?, value: String?) {
                if (key.equals("User-Agent", true) && value != null) userAgent = value
                super.setRequestProperty(key, value)
            }
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun connect() = Unit
            override fun getResponseCode() = 200
            override fun getContentLengthLong() = -1L
            override fun getInputStream() = (
                if (userAgent.contains("clash.meta", ignoreCase = true))
                    "proxies:\n  - {name: Meta-01, type: anytls, server: 192.0.2.12, port: 443, password: test}"
                else
                    "proxies: []"
            ).byteInputStream()
            override fun getCipherSuite() = "fixture"
            override fun getLocalCertificates(): Array<Certificate>? = null
            override fun getServerCertificates(): Array<Certificate> = emptyArray()
        }
        val result = requestSubscription("https://example.invalid/sub", keepNodes = false) { panel }
        assertEquals("Meta-01", result.entries.single().name)
        assertEquals("ANYTLS", result.entries.single().protocol)
    }
    @Test fun providerFetchUsesSameLimitsAndPreservesMainUsage() {
        val raw = "proxy-providers: {pool: {type: http, url: 'https://example.invalid/list'}}"
        for (status in listOf(200, 302, 404)) {
            val parent = Response(200, raw)
            val child = Response(status, "proxies: [{name: test, type: http, server: lab.invalid, port: 8080}]")
            val result = runCatching {
                requestSubscription("https://example.invalid/main") { uri ->
                    if (uri.path == "/main") parent else child
                }
            }
            assertTrue(parent.closed && child.closed && !child.instanceFollowRedirects && !child.useCaches)
            if (status == 200) assertEquals("test", result.getOrThrow().entries.single().name)
            else assertTrue(result.exceptionOrNull() is InvalidProvider)
        }
    }

    @Test fun localRemoteReferenceProvidesSafeFeedback() {
        var reported = false
        val raw = "proxy-providers: {pool: {type: http, url: 'https://example.invalid/list'}}"
        assertNull(resolveImport(raw, 1, ask = { reported = true }))
        assertTrue(reported)
    }

    @Test fun sameYamlWithSharedMembersAndRuleSetsWorksInBothImportPaths() {
        val raw = """
            members: &list [Lab, DIRECT]
            proxies: [{name: Lab, type: http, server: lab.invalid, port: 8080}]
            proxy-groups:
              - {name: PROXY, type: select, proxies: *list}
              - {name: Other, type: select, proxies: *list}
            rule-providers:
              news: {type: inline, behavior: domain, payload: ['+.example.invalid']}
            rules: ['RULE-SET,news,PROXY', 'MATCH,Other']
        """.trimIndent()
        val local = snapshot(raw)
        val parsed = requireNotNull(inspectDocument(local, 1, true))
        assertEquals(listOf("PROXY", "Other"), parsed.selectors.map { it.name })
        assertTrue(parsed.selectors.all { it.members == listOf("Lab","DIRECT") })
        assertEquals(listOf("DOMAIN-SUFFIX,example.invalid,PROXY", "MATCH,Other"), yamlRoot(local)["rules"])
        val remote = requestSubscription("https://example.invalid/main") { Response(200, raw) }
        assertEquals(parsed.selectors, remote.selectors)
        assertThrows(InvalidProvider::class.java) { snapshot(raw.replace("[Lab, DIRECT]", "[*list]")) }
    }

    @Test fun ninthSmallRuleSourceDoesNotRejectEntireSubscription() {
        val raw = "proxies: [{name: Lab, type: http, server: lab.invalid, port: 8080}]\nrule-providers:\n" +
            (1..9).joinToString("\n") { "  r$it: {type: http, behavior: domain, url: https://example.invalid/$it}" } +
            "\nrules:\n" + (1..9).joinToString("\n") { "  - RULE-SET,r$it,DIRECT" }
        val doc = snapshot(raw, java.net.URI("https://example.invalid/main")) { uri, _ ->
            "payload: ['site${uri.path.drop(1)}.invalid']"
        }
        assertEquals((1..9).map { "DOMAIN,site$it.invalid,DIRECT" }, yamlRoot(doc)["rules"])
    }

    @Test fun everyYamlProtocolWithEveryGroupAndSupportedRule() {
        val raw = requireNotNull(javaClass.getResource("/protocols.yaml")).readText().replace("\r\n", "\n")
        val rows = raw.substringBefore("proxy-groups:").lines().drop(1).filter { it.isNotBlank() }
        val complete = requireNotNull(parseDocument(snapshot(raw), true))
        assertEquals(supportedProxyTypes.size, complete.count)
        assertEquals(complete.entries.map { it.name }, complete.selectors.single().members)
        val tail = "proxy-groups:" + raw.substringAfter("proxy-groups:")
        val expected = (yamlRoot(raw)["rules"] as List<*>).drop(3).dropLast(1).map { it as String }
        val tested = mutableSetOf<String>()
        for (row in rows) {
            val input = "proxies:\n$row\n$tail"
            val doc = snapshot(input)
            val local = requireNotNull(inspectDocument(doc, 1, true))
            val remote = requestSubscription("https://example.invalid/main") { Response(200, input) }
            assertEquals(local.entries, remote.entries)
            assertEquals(local.selectors, remote.selectors)
            val node = local.entries.single()
            val type = node.protocol.lowercase()
            tested.add(type)
            assertEquals(listOf(node.name), local.selectors.single().members)
            val root = yamlRoot(doc)
            val nodes = mapOf(node.name to 0)
            val groups = mutableListOf<String>()
            val aliases = resolveGroups(root["proxy-groups"] as List<*>, nodes, mapOf(node.name to type)) {
                _, kind, options, _, _ ->
                groups.add(kind)
                assertTrue(type, "Node-0" in options)
            }
            assertEquals(listOf("select", "url-test", "fallback", "load-balance"), groups)
            val rules = (root["rules"] as List<*>).map { it as String }
            val source = SourceRules(rules, nodes, aliases.keys, aliases)
            val compiled = compileRules(0, 1, Policy(), source, geo = true)
            assertEquals(type, listOf("DOMAIN-SUFFIX,example.invalid,Source-0",
                "IP-CIDR,192.0.2.0/24,Source-1,no-resolve", "DOMAIN,news.invalid,Source-2") +
                expected.map { it.replace(",PROXY", ",Source-0") } + "MATCH,Source-3", compiled.drop(4))
            assertEquals("MATCH,Node-0", compileRules(0, 1, Policy(),
                source.copy(rules = listOf("FINAL,${node.name}"))).last())
            for ((preset, table) in listOf(1 to "mainland", 2 to "overseas")) {
                val policy = Policy(preset = preset, smartApps = true,
                    routes = mapOf("app:org.example.custom" to 1, "host:blocked.invalid" to 2))
                val smart = java.io.File("src/main/res/raw/$table.yaml").useLines {
                    compileRules(0, 1, policy, source, it, geo = true)
                }
                val domestic = if (preset == 1) "DIRECT" else GROUP
                val abroad = if (preset == 1) GROUP else "DIRECT"
                assertEquals(GROUP, PreviewInput(pkg = "org.example.custom").inspect(smart)?.target)
                assertEquals("REJECT", PreviewInput(host = "blocked.invalid").inspect(smart)?.target)
                assertEquals(domestic, PreviewInput(pkg = "com.tencent.mm").inspect(smart)?.target)
                assertEquals(abroad, PreviewInput(pkg = "com.spotify.music").inspect(smart)?.target)
                assertEquals(domestic, PreviewInput(host = "www.bilibili.com").inspect(smart)?.target)
                assertEquals("MATCH,$abroad", smart.last())
                assertEquals(listOf("MATCH,$GROUP"), compileRules(1, 1, policy, source))
                assertEquals(listOf("MATCH,DIRECT"), compileRules(2, 1, policy, source))
            }
        }
        assertEquals(supportedProxyTypes, tested)
        assertEquals(22, expected.size)
    }

    @Test fun everyShareSchemeInPlainBase64AndRemoteLists() {
        val links = requireNotNull(javaClass.getResource("/links.txt")).readText().trim()
        val expected = listOf("SS", "SSR", "VMESS", "VLESS", "TROJAN", "HYSTERIA", "TUIC", "MIERU",
            "HYSTERIA2", "HYSTERIA2", "ANYTLS", "HYSTERIA2", "HYSTERIA2", "SOCKS5", "SOCKS5",
            "SOCKS5", "HTTP", "HTTP", "NAIVE", "NAIVE")
        for (body in listOf(links, Base64.getEncoder().encodeToString(links.toByteArray()))) {
            val parsed = requireNotNull(parseDocument(body, true))
            assertEquals(expected, parsed.entries.map { it.protocol })
            val remote = requestSubscription("https://example.invalid/list") { Response(200, body) }
            assertEquals(parsed.entries, remote.entries)
            assertEquals(links.lines(), nodeDocument(body, expected.size) { fail() }.links)
        }
    }

    @Test fun providerErrorsIdentifyStageWithoutLeakingInput() {
        val yaml = """
            proxies: [{name: Lab, type: http, server: lab.invalid, port: 8080}]
            rule-providers: {a: {type: http, url: 'https://example.invalid/private', behavior: domain}}
            rules: ['RULE-SET,a,PROXY']
        """.trimIndent()
        fun errorFor(input: String, status: Int) = assertThrows(InvalidProvider::class.java) {
            requestSubscription("https://example.invalid/main") { uri ->
                if (uri.path == "/main") Response(200, input) else Response(status, "invalid")
            }
        }.also { assertNull(it.message); assertNull(it.cause) }.reason
        assertEquals(R.string.import_rule_network, errorFor(yaml, 404))
        assertEquals(R.string.import_rule_content, errorFor(yaml, 200))
        assertEquals(R.string.import_rule_missing, errorFor(yaml.replace("SET,a", "SET,b"), 200))
        assertEquals(R.string.import_yaml_error, errorFor(yaml + "\ninvalid: [", 200))
    }
}
