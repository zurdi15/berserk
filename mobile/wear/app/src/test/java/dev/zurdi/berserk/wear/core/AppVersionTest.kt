package dev.zurdi.berserk.wear.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {
    @Test
    fun `compara por numero y no por texto`() {
        assertTrue(AppVersion.isNewer("0.50.0", "0.9.9"))
        assertTrue(AppVersion.isNewer("v1.0.0", "0.99.99"))
        assertFalse(AppVersion.isNewer("0.49.0", "0.49.0"))
        assertFalse(AppVersion.isNewer("0.48.9", "0.49.0"))
    }

    @Test
    fun `una compilacion local no se actualiza`() {
        assertFalse(AppVersion.isNewer("0.50.0", "dev"))
        assertFalse(AppVersion.isNewer("nightly", "0.49.0"))
    }

    @Test
    fun `acepta el tag con v y rechaza lo que no es semver`() {
        assertEquals(AppVersion(0, 49, 0), AppVersion.parse("v0.49.0"))
        assertNull(AppVersion.parse("0.49"))
        assertNull(AppVersion.parse("0.49.0-rc1"))
    }
}
