package app.clashlite

import app.clashlite.vpn.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CounterTest {
    private val day = LocalDate.of(2026,12,31)

    @Test fun totalsOnlyCountDeltas() {
        val c = Counter()
        c.begin(0)
        for (total in listOf(50L,50L,110L,119L)) c.record(day,total)
        assertEquals(119L, c.summary(day).today)
        c.record(day,5L)
        assertEquals(124L,c.summary(day).month)
        c.begin(0)
        c.record(day,3L)
        assertEquals(127L,c.summary(day).month)
    }

    @Test fun resumeAcrossCalendarBoundary() {
        val c = Counter(mapOf(day.toEpochDay() to 500L))
        c.begin(0)
        val tomorrow = day.plusDays(1)
        c.record(tomorrow,103L)
        assertEquals(103L,c.summary(tomorrow).month)
        assertEquals(listOf(103L,500L,0L,0L,0L,0L,0L),c.summary(tomorrow).week)
        assertEquals(500L,c.summary(day).today)
        assertEquals(103L,Counter(c.daily).summary(tomorrow).today)
    }

    @Test fun formatsBytesAndBoundsHistory() {
        assertEquals("0 B",bytesLabel(0))
        assertEquals("1.50 KB",bytesLabel(1536L))
        assertEquals("1.00 GB",bytesLabel(1L shl 30))
        val c = Counter(mapOf(day.minusDays(90).toEpochDay() to 10L))
        c.begin(0)
        c.record(day,0L)
        assertTrue(c.daily.isEmpty())
    }
}
