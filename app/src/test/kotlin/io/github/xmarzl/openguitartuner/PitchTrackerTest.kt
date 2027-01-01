package io.github.xmarzl.openguitartuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PitchTrackerTest {
    private val tracker = PitchTracker()

    private fun ring(hz: Float, frames: Int, rms: Float = 0.05f): Float? {
        var last: Float? = null
        repeat(frames) { last = tracker.update(hz, rms) }
        return last
    }

    @Test
    fun overtonesOfARingingNoteAreFoldedBack() {
        assertEquals(69.3f, ring(69.3f, 10)!!, 0.01f)
        assertEquals(69.3f, ring(138.6f, 10, 0.04f)!!, 0.01f)
        assertEquals(69.3f, ring(207.9f, 10, 0.03f)!!, 0.01f)
    }

    @Test
    fun aFreshPluckMayJumpAnOctave() {
        ring(69.3f, 10, 0.02f)
        assertEquals(138.6f, ring(138.6f, 3, 0.08f)!!, 0.01f)
        assertEquals(138.6f, ring(138.6f, 10, 0.07f)!!, 0.01f)
    }

    @Test
    fun singleOutliersAreIgnoredAndRealChangesFollowed() {
        ring(110f, 10)
        assertEquals(110f, ring(171f, 1)!!, 0.01f)
        assertEquals(110f, ring(110f, 1)!!, 0.01f)
        assertEquals(146.8f, ring(146.8f, 2)!!, 0.01f)
    }

    @Test
    fun aWrongHighStartIsCorrectedDownwards() {
        ring(138.6f, 4)
        assertEquals(69.3f, ring(69.3f, 2)!!, 0.01f)
    }

    @Test
    fun silenceClearsAfterAMoment() {
        ring(110f, 5)
        assertEquals(110f, tracker.update(null, 0f)!!, 0.01f)
        repeat(20) { tracker.update(null, 0f) }
        assertNull(tracker.update(null, 0f))
    }
}
