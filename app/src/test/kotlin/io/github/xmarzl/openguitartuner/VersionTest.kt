package io.github.xmarzl.openguitartuner

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    @Test
    fun comparesNumerically() {
        assertTrue(Version.isNewer("v1.0.12", "1.0.9"))
        assertTrue(Version.isNewer("v1.1", "1.0.99"))
        assertTrue(Version.isNewer("v1.0.1", "1.0.0-dev"))
        assertFalse(Version.isNewer("v1.0.9", "1.0.9"))
        assertFalse(Version.isNewer("v1.0.8", "1.0.9"))
        assertFalse(Version.isNewer("nightly", "1.0.0"))
    }
}
