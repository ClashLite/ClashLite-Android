package app.clashlite

import app.clashlite.demo.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class AppUpdatesTest {
    private val version = "0.1.0-beta.1"
    private val url = "https://github.com/ClashLite/ClashLite-Android/releases/download/v$version/ClashLite-arm64.apk"
    private val release = Release(version, url, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 3)

    @Test fun channelsAndOrder() {
        assertFalse(acceptsChannel(version, setOf("beta"), false))
        assertTrue(acceptsChannel(version, setOf("beta"), true))
        assertTrue(acceptsChannel("0.1.0", setOf("stable","beta"), true))
        assertFalse(acceptsChannel("0.1.0-beta.01", null, true))
        assertTrue(compareVersions("0.1.0-rc.10", "0.1.0-rc.2") > 0)
        assertTrue(compareVersions("0.1.0", version) > 0)
        assertFalse(release.newerThan(version))
    }

    @Test fun onlyOfficialAssets() {
        assertEquals(url, release.downloadUrl("direct"))
        assertEquals("https://gh-proxy.org/$url", release.downloadUrl("gh-proxy.org"))
        assertThrows(IllegalArgumentException::class.java) { release.downloadUrl("example.org") }
        for (bad in listOf(url.replace("github.com","example.org"), url.replace(version,"1.0.0"), "$url.exe"))
            assertThrows(IllegalArgumentException::class.java) { release.copy(url = bad).downloadUrl("direct") }
    }

    @Test fun releaseContract() {
        val apk = url.replace("ClashLite-arm64.apk", "ClashLite-$version-android-arm64-v8a.apk")
        fun candidate(beta: Boolean, link: String = apk, digest: String = "sha256:" + release.sha) =
            androidAsset("v$version", true, beta, link, digest, 3)
        assertEquals(version, candidate(true)?.version)
        assertNull(candidate(false))
        assertNull(candidate(true, apk.replace("arm64-v8a", "x86")))
        assertNull(candidate(true, digest = ""))
    }

    @Test fun digestRequired() {
        val output = ByteArrayOutputStream()
        runBlocking { release.verifyCopy("abc".byteInputStream(), output) }
        assertEquals("abc", output.toString())
        assertThrows(DigestMismatch::class.java) {
            runBlocking { release.verifyCopy("bad".byteInputStream(), ByteArrayOutputStream()) }
        }
    }

    @Test fun builtinsPreserveManualChoiceAndCustomPools() {
        val original = Profile(1, "test", node = 1, inventory = listOf(0,1,12))
            .withPool(Pool(3,"custom",0,listOf(1),1))
        val auto = original.activateGroup(AUTO_GROUP, "Auto")
        assertEquals(0, auto.exit)
        assertEquals(300, auto.pool!!.probeInterval(0))
        val balance = auto.activateGroup(BALANCED_GROUP, "Balance")
        assertEquals(BALANCE, balance.pool!!.kind)
        assertEquals(original.nodes, balance.pool!!.members)
        val manual = balance.activateGroup(0, "PROXY")
        assertEquals(1, manual.exit)
        assertEquals(3, manual.activateGroup(AUTO_GROUP,"Auto").groups.size)
        assertTrue(manual.consistent())
    }
}
