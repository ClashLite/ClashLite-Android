package app.clashlite

import app.clashlite.demo.*
import app.clashlite.vpn.*
import org.junit.Assert.*
import org.junit.Test
import java.net.URI
import java.util.Base64

/** 回归本地导入和 Android 分流边界，全部使用合成节点与保留地址。 */
class LocalImportRoutingMatrixTest {
    @Test fun localYamlAndDuplicateNamesAreValidated() {
        val yaml = """
            proxies:
              - {name: JP-01, type: trojan, server: 192.0.2.1, port: 443}
              - {name: US-01, type: vmess, server: 192.0.2.2, port: 443}
        """.trimIndent()
        assertEquals(listOf("JP-01", "US-01"), parseDocument(yaml, true)!!.entries.map { it.name })
        assertNull(parseDocument(yaml.replace("US-01", "JP-01"), true))
        assertNull(parseDocument(yaml.replace("type: vmess", "type: unsupported"), true))
    }

    @Test fun base64AndSingleShareLinkRemainSeparateFormats() {
        val lines = "trojan://secret@192.0.2.3:443#JP-01\nss://secret@192.0.2.4:443#US-01"
        val parsed = parseDocument(Base64.getEncoder().encodeToString(lines.toByteArray()), true)!!
        assertEquals(2, parsed.count)
        assertEquals(1, parseDocument("ss://secret@192.0.2.5:443#SG-01", true)!!.count)
        assertNull(parseDocument("not-a-node", true))
    }

    @Test fun inlineAndAuthorizedRemoteProvidersAreMaterialized() {
        val inline = """
            proxy-providers:
              pool: {type: inline, payload: [{name: Inline, type: http, server: 192.0.2.6, port: 8080}]}
            proxy-groups: [{name: PROXY, type: select, use: [pool]}]
        """.trimIndent()
        assertEquals("Inline", parseDocument(snapshot(inline), true)!!.entries.single().name)

        val remote = """
            proxy-providers: {pool: {type: http, url: https://provider.invalid/nodes}}
            proxy-groups: [{name: PROXY, type: select, use: [pool]}]
        """.trimIndent()
        val site = assertThrows(ProviderConsent::class.java) { snapshot(remote) }.site
        val materialized = snapshot(remote, null, setOf(site)) { _, _ ->
            "proxies: [{name: Remote, type: http, server: 192.0.2.7, port: 8080}]"
        }
        assertEquals("Remote", parseDocument(materialized, true)!!.entries.single().name)
    }

    @Test fun applicationAndWebsiteRulesCompileForAllRouteModes() {
        val source = SourceRules(listOf("DOMAIN-SUFFIX,example.test,PROXY", "MATCH,DIRECT"))
        val policy = Policy(routes = mapOf("app:org.example.reader" to 0, "site:example.test" to 1),
            groups = mapOf(1 to -1))
        val rules = compileRules(0, 1, policy, source)
        assertEquals("PROCESS-NAME,org.example.reader,DIRECT", rules.first())
        assertTrue("DOMAIN-SUFFIX,example.test,LiteSelect" in rules)
        assertEquals(listOf("MATCH,LiteSelect"), compileRules(1, 1, policy, source))
        assertEquals(listOf("MATCH,DIRECT"), compileRules(2, 1, policy, source))
    }

    @Test fun packageMatchingIsExtractedOnlyFromValidatedConditions() {
        assertEquals(listOf("org.example.reader"), rulePackages(
            "AND,((NETWORK,TCP),(PROCESS-NAME,org.example.reader)),DIRECT"))
        assertEquals(emptyList<String>(), rulePackages("PROCESS-NAME,org.example.* ,DIRECT"))
        assertEquals(emptyList<String>(), rulePackages("DOMAIN,org.example.reader,DIRECT"))
    }

    @Test fun smartRoutingCoversApplicationsAndWebsites() {
        val policy = Policy(preset = 1, smartApps = true, routes = mapOf("site:example.test" to 0))
        val preset = sequenceOf("- DOMAIN-SUFFIX,example.test,DIRECT", "- GEOSITE,cn,DIRECT",
            "- GEOIP,CN,DIRECT", "- MATCH,PROXY")
        val rules = compileRules(0, 1, policy, SourceRules(), preset, geo = true)
        assertTrue("DOMAIN-SUFFIX,example.test,DIRECT" in rules)
        assertTrue(rules.any { it == "PROCESS-NAME,com.tencent.mm,DIRECT" })
        assertTrue(rules.any { it == "PROCESS-NAME,com.spotify.music,LiteSelect" })
        assertEquals("MATCH,LiteSelect", rules.last())
    }
}
