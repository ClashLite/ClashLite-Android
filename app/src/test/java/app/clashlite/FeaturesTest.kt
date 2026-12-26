package app.clashlite

import app.clashlite.demo.*
import app.clashlite.vpn.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class FeaturesTest {
    @get:Rule val dir = TemporaryFolder()
    private fun profile(id: Int) = Profile(id, "Lab$id", inventory = listOf(0), favorites = setOf(0),
        subscription = Subscription(listOf(importedNode("Lab","http",false)),sealedNodes="cipher$id"))

    @Test fun nestedMergePreservesIndependentPayloads() {
        val first = merged(4,"Mix", listOf(profile(1), profile(2)))
        val all = merged(5,"More", listOf(first, profile(3)))
        val payload = requireNotNull(all.subscription?.sealedNodes)
        assertEquals(listOf("cipher1","cipher2","cipher3"), segments(payload,3).map { it.encrypted })
        assertEquals(listOf("Lab","Lab #2","Lab #3"),all.directory.map { it.name })
        assertEquals(setOf(0,1,2),all.favorites)
        assertFalse(all.scheduled())
        assertThrows(IllegalArgumentException::class.java) { segments(payload,4) }
    }

    @Test fun malformedAndOversizeSourcesRejected() {
        assertNull(mergePayload(listOf(profile(1),profile(2).copy(subscription=null))))
        assertNull(mergePayload(listOf(profile(1),profile(2).copy(inventory=List(4096){0}))))
        for (value in listOf("mix1:1.one:1.","mix1:2.one:1.two","mix1:1.one:1.\nbad","mix1:2.one"))
            assertThrows(IllegalArgumentException::class.java) { segments(value,2) }
    }

    @Test fun mixedSourceParserChecksBoundaries() {
        val node = "ss://demo@example.org:443"
        val encoded = Base64.getEncoder().encodeToString(node.toByteArray())
        val first = nodeDocument(SAMPLE_YAML,2) {}
        val second = nodeDocument(encoded,1) { fail() }
        assertEquals(2, first.yaml!!.size)
        assertEquals(listOf(node),second.links)
        assertThrows(IllegalArgumentException::class.java) { nodeDocument(SAMPLE_YAML,1) {} }
        assertThrows(IllegalArgumentException::class.java) { nodeDocument(node,2) {} }
    }

    @Test fun jobsOnlyForConfiguredSources() {
        val p = profile(5)
        assertFalse(p.scheduled())
        assertTrue(p.copy(autoRules=true).scheduled())
        val remote = p.copy(subscription=p.subscription!!.copy(encryptedLink="cipher"),interval=15)
        assertTrue(remote.scheduled())
        assertFalse(remote.copy(source=1).scheduled())
        assertFalse(remote.copy(interval=0).scheduled())
    }

    @Test fun bothPresetTablesAndAtomicRollback() {
        val bytes = listOf("mainland","overseas").map { File("src/main/res/raw/$it.yaml").readBytes() }
        val hashes = listOf("073ae880ba7db13f1307f97124807967c7db8d94fff3194548477bef2fadabef",
            "baef467afc908b237219500c8bb6a17f30f9ee60986d01d91ea08b35f42bf6cb")
        bytes.forEachIndexed { i,b -> validateTable(b,i+1,1508,hashes[i]) }
        val file = dir.newFile()
        publishTables(file,bytes)
        assertThrows(IllegalArgumentException::class.java) { publishTables(file,listOf(bytes[1],byteArrayOf())) }
        assertEquals(hashes,readTables(file).map(::sha256))
        assertThrows(IllegalArgumentException::class.java) { validateTable(bytes[0],1,1508,hashes[1]) }
        assertThrows(IllegalArgumentException::class.java) { validateTable(bytes[0],2,1508,hashes[0]) }
        file.appendBytes(byteArrayOf(0))
        assertThrows(IllegalArgumentException::class.java) { readTables(file) }
    }

    @Test fun scheduledProbesAreOptIn() {
        val group = Pool(3,"Fast",1,listOf(0,1),0,seconds=60)
        assertNull(group.probeInterval(0))
        val enabled = group.copy(periodic=true)
        assertEquals(60,enabled.probeInterval(1))
        assertNull(enabled.probeInterval(2))
        assertNull(enabled.copy(kind=CHAIN).probeInterval(0))
        assertNull(enabled.copy(seconds=0).probeInterval(0))
    }

    @Test fun isolatedChainAndRuleDestination() {
        val p = Policy(chains=mapOf(4 to listOf(2,0,1), 5 to listOf(0,2)), activeChain=4,
            groups=mapOf(5 to -2), routes=mapOf("site:example.org" to 5))
        assertEquals("Relay-4-2",p.activeExit(3))
        assertEquals(listOf(Hop(0,"Relay-4-1","Node-2"),Hop(1,"Relay-4-2","Relay-4-1")),p.chainHops(3,1))
        assertEquals(3,p.chainHops(3,0).size)
        assertEquals("DOMAIN-SUFFIX,example.org,Relay-5-1",compileRules(0,3,p,SourceRules()).first())
        for (path in listOf(listOf(0,0),listOf(1),listOf(0,4)))
            assertThrows(UnsupportedPolicy::class.java) { chainExit(4,path,3) }
    }
}
