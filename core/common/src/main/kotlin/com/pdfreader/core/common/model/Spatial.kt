package com.pdfreader.core.common.model

/** The three independent reading environments. Standard reading remains the default. */
enum class ReadingMode(val label: String) {
    STANDARD("Standard reading"),
    AR("Augmented Reality (AR)"),
    VIRTUAL_IMMERSIVE("Virtual immersive"),
}

/** How pages are navigated in a spatial environment. */
enum class SpatialNavigationMode(val label: String) {
    STANDARD("Standard / touch"),
    SWIPE("Swipe"),
    DIRECTIONAL("Directional"),
    ROTATIONAL_360("Rotational navigation — 360°"),
}

/**
 * Physical tracking preference. [AUTOMATIC] uses 6-DoF world tracking when the active
 * environment provides it and falls back to 3-DoF orientation otherwise. Simulated/software
 * locomotion is never reported as physical tracking.
 */
enum class PhysicalTrackingMode(val label: String) {
    AUTOMATIC("Automatic"),
    SIX_DOF("Six degrees of freedom where supported"),
    ORIENTATION_ONLY("Orientation-only fallback"),
}

/** World-locked pages keep their world orientation; reader-facing pages look at the reader. */
enum class PagePosture(val label: String) {
    WORLD_LOCKED("World-locked"),
    READER_FACING("Reader-facing"),
}

/** Spatial page layouts. */
enum class SpatialLayoutMode(val label: String) {
    SINGLE_PAGE("Single page"),
    DOUBLE_PAGE("Double page"),
    CONTINUOUS("Continuous shelf"),
}

/** Standard reading positions or a circular ring around the reader. */
enum class SpatialArrangement(val label: String) {
    STANDARD("Standard"),
    CIRCULAR("Circular ring"),
}

/** Page orientation preference (0° or rotated 90°). */
enum class PageOrientation(val label: String) {
    UPRIGHT("Upright"),
    LANDSCAPE("Landscape (90°)"),
}

/** Position of the collapsible spatial interaction menu. */
enum class SpatialMenuPosition(val label: String) {
    START("Left"),
    END("Right"),
    TOP("Top"),
    BOTTOM("Bottom"),
}

/** What recentring aligns the current page to. */
enum class RecenterBehavior(val label: String) {
    FACE_READER("Face current heading"),
    WORLD_FORWARD("Default reading position"),
}

/** Camera-less virtual background. No photographic or decorative environment is offered. */
enum class SpatialBackground(val label: String) {
    BLACK("Black"),
    DEEP_BLUE("Deep blue"),
    DARK_GREY("Dark grey"),
}

/** Persisted spatial reading preferences, stored in the existing Preferences DataStore. */
data class SpatialPreferences(
    val readingMode: ReadingMode = ReadingMode.STANDARD,
    val navigationMode: SpatialNavigationMode = SpatialNavigationMode.STANDARD,
    val trackingMode: PhysicalTrackingMode = PhysicalTrackingMode.AUTOMATIC,
    val defaultDistanceMeters: Float = 1.40f,
    val defaultHeightMeters: Float = 0.75f,
    val pageScale: Float = 1f,
    val pageOrientation: PageOrientation = PageOrientation.UPRIGHT,
    val pagePosture: PagePosture = PagePosture.WORLD_LOCKED,
    val layoutMode: SpatialLayoutMode = SpatialLayoutMode.SINGLE_PAGE,
    val arrangement: SpatialArrangement = SpatialArrangement.STANDARD,
    val degreesPerPage: Float = 30f,
    val rotationSensitivity: Float = 1f,
    val navigationSpeed: Float = 1f,
    val transitionDurationMs: Int = 250,
    val hapticFeedback: Boolean = true,
    val menuVisible: Boolean = true,
    val menuPosition: SpatialMenuPosition = SpatialMenuPosition.END,
    val contextualControls: Boolean = true,
    val recenterBehavior: RecenterBehavior = RecenterBehavior.FACE_READER,
    val background: SpatialBackground = SpatialBackground.BLACK,
) {
    fun sanitized(): SpatialPreferences = copy(
        defaultDistanceMeters = defaultDistanceMeters.coerceIn(0.35f, 4f),
        defaultHeightMeters = defaultHeightMeters.coerceIn(0.2f, 2.0f),
        pageScale = pageScale.coerceIn(0.25f, 3f),
        degreesPerPage = degreesPerPage.coerceIn(10f, 180f),
        rotationSensitivity = rotationSensitivity.coerceIn(0.25f, 2f),
        navigationSpeed = navigationSpeed.coerceIn(0.25f, 3f),
        transitionDurationMs = transitionDurationMs.coerceIn(0, 1000),
    )
}
