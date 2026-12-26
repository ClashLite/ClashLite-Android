package app.clashlite

import app.clashlite.home.*
import org.junit.Assert.*
import org.junit.Test

class RegionMapTest {
    @Test fun exitLabels() {
        assertEquals("洛杉矶", cityLabel("Los Angeles", true))
        assertEquals("Los Angeles", cityLabel("Los Angeles", false))
        assertEquals("未收录", cityLabel("未收录", true))
        assertEquals("🇺🇸", countryFlag("US"))
        assertEquals("", countryFlag("0!"))
    }

    @Test fun maskedValuesKeepNoAddressDigits() {
        assertEquals("***.***.***.***", maskedAddress("192.0.2.123"))
        assertEquals("****:****:****:****", maskedAddress("2001:db8::9"))
    }

    @Test fun mapData() {
        assertEquals(48, landMask.size)
        assertTrue(landMask.all { it.length == 96 && it.all { c -> c == '.' || c == '#' } })
        assertTrue("US" in regionCenters && "CN" in regionCenters && "JP" in regionCenters)
        assertTrue(regionCenters.values.all { (x,y) -> x in -180f..180f && y in -90f..90f })
    }
}
