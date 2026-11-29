package com.nho.upscaler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun compareVersions_detectsNewerMinorAndPatch() {
        assertTrue(AppUpdater.compareVersions("v1.1.0", "1.0.99") > 0)
        assertTrue(AppUpdater.compareVersions("v1.1.1", "1.1.0") > 0)
        assertTrue(AppUpdater.compareVersions("v2.0.0", "1.9.99") > 0)
        assertTrue(AppUpdater.compareVersions("V1.2.3", "1.2.2") > 0)
    }

    @Test
    fun compareVersions_handlesEqualAndOlderVersions() {
        assertEquals(0, AppUpdater.compareVersions("v1.1.1", "1.1.1"))
        assertEquals(0, AppUpdater.compareVersions("v1.1.1-dev", "1.1.1"))
        assertEquals(0, AppUpdater.compareVersions("1.1", "1.1.0"))
        assertTrue(AppUpdater.compareVersions("v1.0.99", "1.1.0") < 0)
    }

    @Test
    fun formatSizeMb_formatsCorrectly() {
        assertEquals("", AppUpdater.formatSizeMb(0L))
        assertEquals("", AppUpdater.formatSizeMb(-100L))
        assertEquals("1.0 MB", AppUpdater.formatSizeMb(1024L * 1024L))
        assertEquals("1.9 MB", AppUpdater.formatSizeMb(2_000_000L))
    }
}
