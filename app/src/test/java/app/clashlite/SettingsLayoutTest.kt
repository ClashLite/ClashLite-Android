package app.clashlite

import app.clashlite.ui.tabColumns
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsLayoutTest {
    @Test fun fitWholeTabs() {
        assertEquals(6, tabColumns(322, 48, 6))
        assertEquals(6, tabColumns(288, 48, 6))
        assertEquals(3, tabColumns(287, 48, 6))
        assertEquals(3, tabColumns(322, 86, 6))
        assertEquals(1, tabColumns(250, 90, 6))
    }
}
