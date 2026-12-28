package io.github.nathanbland.passandplay.updates

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    @Test fun laterVersionsAreNewer() {
        assertTrue("2.6".isNewerThan("2.5"))
        assertTrue("2.10".isNewerThan("2.9"))
        assertTrue("3.0".isNewerThan("2.10"))
        assertTrue("2.6.1".isNewerThan("2.6"))
        assertTrue("v2.6".isNewerThan("2.5"))
    }

    @Test fun sameAndEarlierVersionsAreNot() {
        assertFalse("2.6".isNewerThan("2.6"))
        assertFalse("2.6.0".isNewerThan("2.6"))
        assertFalse("2.5".isNewerThan("2.6"))
        assertFalse("2.9".isNewerThan("2.10"))
        assertFalse("latest".isNewerThan("2.6"))
    }
}
