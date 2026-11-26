package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotModeTest {

    @Test
    fun onlyOffBlocksUploads() {
        assertFalse(ScreenshotMode.OFF.allowsUpload)
        assertTrue(ScreenshotMode.ON_DEMAND.allowsUpload)
        assertTrue(ScreenshotMode.ALWAYS.allowsUpload)
    }

    @Test
    fun parsesPersistedNamesAndFallsBackToPrivacyDefault() {
        assertEquals(ScreenshotMode.ON_DEMAND, ScreenshotMode.fromName("on_demand"))
        assertEquals(ScreenshotMode.ALWAYS, ScreenshotMode.fromName(" ALWAYS "))
        assertEquals(ScreenshotMode.DEFAULT, ScreenshotMode.fromName("garbage"))
        assertEquals(ScreenshotMode.DEFAULT, ScreenshotMode.fromName(null))
        assertEquals(ScreenshotMode.OFF, ScreenshotMode.DEFAULT)
    }
}
