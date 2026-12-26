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

    @Test fun rollingRateAndEta() {
        val meter = DownloadMeter(1000)
        val first = meter.sample(500, 1500)
        assertEquals(1000L, first.rate)
        assertEquals(2L, first.remainingSeconds(1501))
        assertEquals(0L, first.remainingSeconds(500))
        assertEquals(2000L, meter.sample(2000, 2000).rate)
        val paused = meter.sample(2000, 4000)
        assertEquals(0L, paused.rate)
        assertNull(paused.remainingSeconds(3000))
        assertEquals(0L, meter.sample(10, 4500).rate)
    }

    @Test fun debugGateFailsClosed() {
        assertFalse(app.clashlite.pages.verifyDebugAccess("sample".toCharArray(), ""))
        assertFalse(app.clashlite.pages.verifyDebugAccess("sample".toCharArray(), "invalid"))
        assertEquals(30, app.clashlite.pages.remainingWait(31000, 1000))
        assertEquals(1, app.clashlite.pages.remainingWait(31000, 30999))
        assertEquals(0, app.clashlite.pages.remainingWait(31000, 31000))
        assertEquals(0, app.clashlite.pages.remainingWait(31000, 0))
    }

    @Test fun debugNeedsFiveConsecutiveTaps() {
        val taps = app.clashlite.pages.DebugTaps()
        repeat(4) { assertFalse(taps.tap(100L * it)) }
        repeat(4) { assertFalse(taps.tap(2000L + it * 100)) }
        assertTrue(taps.tap(2400))
        assertFalse(taps.tap(2500))
    }

    @Test fun tileActionsFollowServiceState() {
        assertEquals(R.string.start, app.clashlite.vpn.tileAction(false, false, false))
        assertEquals(R.string.stop, app.clashlite.vpn.tileAction(true, false, false))
        assertEquals(R.string.vpn_connecting, app.clashlite.vpn.tileAction(true, true, false))
        assertEquals(R.string.vpn_settings, app.clashlite.vpn.tileAction(true, false, true))
    }

    @Test fun vpnRatesShowUpThenDown() {
        val flow = app.clashlite.vpn.Flow(1024, 2048, 1)
        assertEquals("↑ 1.00 KB/s    ↓ 2.00 KB/s", app.clashlite.vpn.notificationRates(flow))
    }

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

    @Test fun updateFeedbackIsQuietUnlessRequestedOrNew() {
        for (result in listOf(R.string.release_error, R.string.up_to_date, R.string.no_android)) {
            assertTrue(shouldNotifyUpdate(true, result, null, null))
            assertFalse(shouldNotifyUpdate(false, result, null, null))
        }
        assertTrue(shouldNotifyUpdate(false, R.string.release_available, null, release))
        assertFalse(shouldNotifyUpdate(false, R.string.release_available, release, release.copy(size = 5)))
        assertTrue(shouldNotifyUpdate(true, R.string.release_available, release, release))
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
