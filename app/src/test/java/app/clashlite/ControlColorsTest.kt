package app.clashlite

import androidx.compose.ui.graphics.luminance
import app.clashlite.ui.*
import org.junit.Assert.*
import org.junit.Test

class ControlColorsTest {
    @Test fun readableActions() {
        val accents = listOf(0L, 0xff087c77, 0xff735ac7, 0xffbf4c75, 0xffb76416,
            0xff000000, 0xffffffff, 0xffffff00, 0xff0000ff, 0xff00ff00)
        for (dark in listOf(false, true)) for (accent in accents) {
            val scheme = liteColors(dark, accent.toInt())
            for (tone in Tone.entries) {
                val (fill, ink) = scheme.controlColors(tone, true)
                val a = fill.luminance() + .05f
                val b = ink.luminance() + .05f
                val ratio = maxOf(a,b) / minOf(a,b)
                val id = "dark=$dark accent=${accent.toString(16)} $tone"
                assertEquals(id, 1f, fill.alpha, 0f)
                assertNotEquals(id, scheme.surface, fill)
                assertTrue("$id contrast=$ratio", ratio >= 4.5f)
                assertNotEquals(id, ink, scheme.controlColors(tone, false).second)
            }
        }
    }
}
