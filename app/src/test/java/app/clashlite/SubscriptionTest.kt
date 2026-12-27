package app.clashlite

import app.clashlite.demo.*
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
        assertEquals(9L, result.usage!!.used)
        assertEquals("Osaka", result.entries.last().name)
        assertTrue(result.remote)
        listOf(Response(302, SAMPLE_YAML), Response(200, "x".repeat(YAML_LIMIT+1)), Response(200, "<html/>")).forEach {
            assertThrows(IllegalArgumentException::class.java) { requestSubscription("https://example.invalid") { _ -> it } }
            assertTrue(it.closed)
        }
        assertThrows(IllegalArgumentException::class.java) { requestSubscription("http://example.invalid") { fake } }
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
}
