package app.clashlite

import app.clashlite.demo.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class PhaseTwoTest {
    private val base = Profile(1, "A")
    private val chain = Pool(3, "relay", CHAIN, listOf(1, 2), 2)

    @Test fun urlAndShare() {
        assertTrue(inspect(SAMPLE_URL, 0)!!.remote)
        assertNull(inspect("https://", 0))
        assertNull(inspect("file:///tmp/x", 0))
        assertNull(inspect("ss://demo@example.org:443", 0))
        assertEquals(1, inspect("ss://demo@example.org:443", 2)?.count)
        assertNull(inspect("garbage", 3))
    }

    @Test fun yamlChecks() {
        assertEquals(2, inspect(SAMPLE_YAML, 1)?.count)
        assertNull(inspect(SAMPLE_YAML.replace("Osaka", "Tokyo"), 1))
        assertNull(inspect("proxies: []", 1))
        assertNull(inspect("proxies: [", 1))
        assertNull(inspect("proxies: []\n" + SAMPLE_YAML, 1))
        assertNull(inspect("proxies: " + "[".repeat(50) + "]".repeat(50), 1))
        assertNull(inspect("x: &ref [abc]\nother: *ref\n" + SAMPLE_YAML, 1))
        assertEquals(listOf("tun"), inspect(SAMPLE_YAML + "\ntun: {}", 1)?.managed)
    }

    @Test fun boundedInput() {
        assertEquals(12, ByteArrayInputStream(ByteArray(12)).bounded(12).size)
        assertThrows(IllegalArgumentException::class.java) { ByteArrayInputStream(ByteArray(13)).bounded(12) }
    }

    @Test fun groupConflicts() {
        assertTrue(chain.valid(base))
        assertFalse(chain.copy(name = "PROXY").valid(base))
        assertFalse(chain.copy(id = 4).valid(base.withPool(chain)))
        assertFalse(chain.copy(members = listOf(2)).valid(base))
        assertFalse(chain.copy(members = listOf(2, 2)).valid(base))
        assertFalse(chain.copy(members = listOf(0, 2), entry = true).valid(base))
        assertFalse(chain.copy(members = listOf(10, 2)).valid(Profile(2, "B", node = 4)))
    }

    @Test fun pathsAreIsolated() {
        val p = base.withPool(chain.copy(entry = true)).copy(active = 3)
        assertEquals(listOf(0, 1, 2), p.path)
        assertEquals(103, p.delay(0))
        assertEquals(listOf(0), base.path)
        assertEquals(p, p.choose(0))
        assertEquals(base, p.dropPool(3))
        assertEquals(p.groups, p.copy(proxy = 3).dropPool(3).groups)
        assertEquals(listOf(1, 0, 2), p.path.move(1, 0))
        assertTrue(p.consistent())
    }

    @Test fun automaticSelection() {
        val auto = Pool(3, "speed", 1, listOf(12, 1, 0), 12)
        assertEquals(0, auto.pick(0))
        assertEquals(1, auto.copy(kind = 2).pick(0))
        assertEquals(0, auto.copy(kind = 3).pick(1))
    }

    @Test fun mergesAndNaming() {
        val p = merged(4, "M", listOf(base, Profile(2, "B", node = 4)))
        assertEquals(base.nodes, p.nodes)
        assertTrue(p.copy(name = "a").matchesName(listOf(base)))
        assertThrows(IllegalArgumentException::class.java) { merged(4, "M", listOf(base, base)) }
    }

    @Test fun atomicBatchAndExport() {
        val p = base.withPool(chain)
        val data = "DOMAIN-SUFFIX,example.org,relay\nPROCESS-NAME,org.example.app,DIRECT"
        val bad = p.parseBatch(data + "\nDOMAIN,invalid,NONE")
        assertEquals(3, bad.error)
        assertTrue(bad.rules.isEmpty())
        val valid = p.copy(routes = p.parseBatch(data).rules)
        assertEquals(data, valid.exportText())
        assertEquals(3, valid.localHit("a.example.org", false)?.second)
        assertNull(valid.localHit("badexample.org", false))
        assertEquals(0, valid.localHit("org.example.app", true)?.second)
        assertEquals(1, valid.parseBatch(data).error)
        assertEquals(valid, valid.dropPool(3))
    }

    @Test fun dnsServerList() {
        assertTrue(validServers("system, 192.0.2.1:53, https://dns.example.org/dns-query, tls://[2001:db8::1]"))
        assertFalse(validServers("1.2.3.999"))
        assertFalse(validServers("127.0.0.1:65536"))
        assertFalse(validServers("https://abc:secret@example.org"))
        assertFalse(validServers(List(9) { "system" }.joinToString(",")))
    }
}
