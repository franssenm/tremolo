package app.tremolo.shared

import app.tremolo.shared.stats.GuidedSessions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidedSessionsTest {
    private val minute = 60_000L

    @Test
    fun noRecordingsMeansNoSession() {
        assertTrue(GuidedSessions.spans(emptyList()).isEmpty())
    }

    @Test
    fun recordingsCloseTogetherAreOneSessionWithAMargin() {
        val spans = GuidedSessions.spans(listOf(100 * minute, 101 * minute, 109 * minute))
        assertEquals(listOf(98 * minute..111 * minute), spans)
    }

    @Test
    fun aLongPauseStartsANewSession() {
        val spans = GuidedSessions.spans(listOf(300 * minute, 100 * minute, 105 * minute))
        assertEquals(listOf(98 * minute..107 * minute, 298 * minute..302 * minute), spans)
    }

    @Test
    fun aCheckInsideASessionIsDuringItAndOneWellAfterIsNot() {
        val spans = GuidedSessions.spans(listOf(100 * minute, 104 * minute))
        assertTrue(GuidedSessions.during(102 * minute, spans))
        assertTrue(GuidedSessions.during(99 * minute, spans))
        assertFalse(GuidedSessions.during(110 * minute, spans))
    }
}
