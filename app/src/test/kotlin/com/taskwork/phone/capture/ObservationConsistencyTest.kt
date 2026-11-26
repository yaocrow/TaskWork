package com.taskwork.phone.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservationConsistencyTest {

    @Test
    fun unchangedVersionAndPackageIsCurrent() {
        assertTrue(
            ObservationConsistency.isCurrent(
                expectedVersion = 41L,
                currentVersion = 41L,
                expectedPackage = "com.example.app",
                currentPackage = "com.example.app"
            )
        )
    }

    @Test
    fun structureChangeRejectsMixedTreeAndScreenshot() {
        assertFalse(
            ObservationConsistency.isCurrent(
                expectedVersion = 41L,
                currentVersion = 42L,
                expectedPackage = "com.example.app",
                currentPackage = "com.example.app"
            )
        )
    }

    @Test
    fun foregroundAppChangeRejectsEvenWithoutVersionChange() {
        assertFalse(
            ObservationConsistency.isCurrent(
                expectedVersion = 41L,
                currentVersion = 41L,
                expectedPackage = "com.taskwork",
                currentPackage = "com.android.chromium"
            )
        )
    }

    @Test
    fun missingPackageDoesNotOverrideAnUnchangedStructureVersion() {
        assertTrue(
            ObservationConsistency.isCurrent(
                expectedVersion = 41L,
                currentVersion = 41L,
                expectedPackage = "com.example.app",
                currentPackage = null
            )
        )
    }

    @Test
    fun contentRepaintOnSamePageIsCurrentEvenWhenStructureMoves() {
        assertTrue(
            ObservationConsistency.isPageCurrent(
                expectedPageVersion = 7L,
                currentPageVersion = 7L,
                expectedPackage = "com.baidu.BaiduMap",
                currentPackage = "com.baidu.BaiduMap"
            )
        )
    }

    @Test
    fun pageTransitionRejectsEvenWhenPackageIsUnchanged() {
        assertFalse(
            ObservationConsistency.isPageCurrent(
                expectedPageVersion = 7L,
                currentPageVersion = 8L,
                expectedPackage = "com.baidu.BaiduMap",
                currentPackage = "com.baidu.BaiduMap"
            )
        )
    }
}
