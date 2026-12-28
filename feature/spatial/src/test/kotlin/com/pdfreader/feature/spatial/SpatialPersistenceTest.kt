package com.pdfreader.feature.spatial

import com.pdfreader.core.common.model.PageOrientation
import com.pdfreader.core.common.model.PagePosture
import com.pdfreader.core.common.model.PhysicalTrackingMode
import com.pdfreader.core.common.model.ReadingMode
import com.pdfreader.core.common.model.SpatialArrangement
import com.pdfreader.core.common.model.SpatialBackground
import com.pdfreader.core.common.model.SpatialLayoutMode
import com.pdfreader.core.common.model.SpatialMenuPosition
import com.pdfreader.core.common.model.SpatialNavigationMode
import com.pdfreader.core.common.model.SpatialPreferences
import com.pdfreader.core.testing.FakePreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialPersistenceTest {

    @Test
    fun defaultsAreComfortableAndSafe() {
        val defaults = SpatialPreferences()
        assertEquals(ReadingMode.STANDARD, defaults.readingMode)
        assertEquals(SpatialNavigationMode.STANDARD, defaults.navigationMode)
        assertEquals(PhysicalTrackingMode.AUTOMATIC, defaults.trackingMode)
        assertEquals(PagePosture.WORLD_LOCKED, defaults.pagePosture)
        assertEquals(SpatialLayoutMode.SINGLE_PAGE, defaults.layoutMode)
        assertEquals(SpatialArrangement.STANDARD, defaults.arrangement)
        assertEquals(1.4f, defaults.defaultDistanceMeters, 0.001f)
        assertEquals(0.75f, defaults.defaultHeightMeters, 0.001f)
        assertEquals(30f, defaults.degreesPerPage, 0.001f)
        assertFalse(defaults.readingMode == ReadingMode.AR)
        assertTrue(defaults.hapticFeedback)
        assertTrue(defaults.menuVisible)
    }

    @Test
    fun sanitizedClampsEveryBoundedSetting() {
        val wild = SpatialPreferences(
            defaultDistanceMeters = 99f,
            defaultHeightMeters = -5f,
            pageScale = 0f,
            degreesPerPage = 999f,
            rotationSensitivity = 0f,
            navigationSpeed = 100f,
            transitionDurationMs = 9999,
        ).sanitized()
        assertEquals(4f, wild.defaultDistanceMeters, 0.001f)
        assertEquals(0.2f, wild.defaultHeightMeters, 0.001f)
        assertEquals(0.25f, wild.pageScale, 0.001f)
        assertEquals(180f, wild.degreesPerPage, 0.001f)
        assertEquals(0.25f, wild.rotationSensitivity, 0.001f)
        assertEquals(3f, wild.navigationSpeed, 0.001f)
        assertEquals(1000, wild.transitionDurationMs)
    }

    @Test
    fun spatialPreferencesPersistThroughRepository() = runBlocking {
        val repo = FakePreferencesRepository()
        val updated = SpatialPreferences(
            readingMode = ReadingMode.AR,
            navigationMode = SpatialNavigationMode.ROTATIONAL_360,
            trackingMode = PhysicalTrackingMode.ORIENTATION_ONLY,
            defaultDistanceMeters = 2.0f,
            defaultHeightMeters = 0.9f,
            pageScale = 1.2f,
            pageOrientation = PageOrientation.LANDSCAPE,
            pagePosture = PagePosture.READER_FACING,
            layoutMode = SpatialLayoutMode.DOUBLE_PAGE,
            arrangement = SpatialArrangement.CIRCULAR,
            degreesPerPage = 45f,
            rotationSensitivity = 1.5f,
            navigationSpeed = 1.25f,
            transitionDurationMs = 400,
            hapticFeedback = false,
            menuVisible = false,
            menuPosition = SpatialMenuPosition.START,
            contextualControls = false,
            background = SpatialBackground.DEEP_BLUE,
        )
        repo.setSpatialPreferences(updated)
        val loaded = repo.preferences.first().spatial
        assertEquals(updated, loaded)
        // Session recovery: reading mode and page navigation settings survive a fresh read.
        assertEquals(ReadingMode.AR, loaded.readingMode)
        assertEquals(SpatialNavigationMode.ROTATIONAL_360, loaded.navigationMode)
        assertEquals(45f, loaded.degreesPerPage, 0.001f)
        assertEquals(SpatialBackground.DEEP_BLUE, loaded.background)
    }
}
