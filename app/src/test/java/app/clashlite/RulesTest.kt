package app.clashlite

import app.clashlite.demo.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RulesTest {
    private fun resolve(file: String, host: String) =
        File("src/main/res/raw/$file.yaml").useLines { matchSuffix(it, host)?.second }

    @Test fun oppositeDirections() {
        assertEquals(0, resolve("mainland", "www.bilibili.com"))
        assertEquals(1, resolve("overseas", "www.bilibili.com"))
        assertEquals(1, resolve("mainland", "github.com"))
        assertEquals(0, resolve("overseas", "github.com"))
    }

    @Test fun domainBoundaryAndOrder() {
        val lines = sequenceOf("- DOMAIN-SUFFIX,example.org,DIRECT", "- DOMAIN-SUFFIX,www.example.org,PROXY")
        assertNull(matchSuffix(lines, "badexample.org"))
        assertEquals(0, matchSuffix(lines, "www.example.org")?.second)
        assertEquals("example.org", routeKey("Example.ORG.", false))
        assertNull(routeKey("https://example.org/a", false))
        assertNull(routeKey("example.org:443", false))
    }

    @Test fun packageNames() {
        assertEquals("com.example_App.Reader", routeKey("com.example_App.Reader", true))
        assertNull(routeKey("not..valid", true))
        assertNull(routeKey("com.example.*", true))
    }

    @Test fun addresses() {
        assertTrue(validDns(""))
        assertTrue(validDns("192.0.2.1"))
        assertFalse(validDns("1.2.3.256"))
        assertFalse(validDns("1.2.3"))
        assertFalse(validDns("1.2.3.04"))
    }

    @Test fun timeoutRemainsDistinct() {
        assertEquals(0, catalog.last().delay(3))
        assertTrue(catalog.first().delay(3) > 0)
    }
}
