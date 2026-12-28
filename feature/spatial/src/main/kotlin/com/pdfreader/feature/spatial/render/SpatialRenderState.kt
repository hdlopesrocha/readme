package com.pdfreader.feature.spatial.render

import com.pdfreader.core.common.model.PagePosture
import com.pdfreader.core.common.model.ReadingMode
import com.pdfreader.core.common.model.SpatialBackground
import com.pdfreader.feature.spatial.ar.ArPlaneHit
import com.pdfreader.feature.spatial.math.Pose
import com.pdfreader.feature.spatial.math.Vec3
import com.pdfreader.feature.spatial.scene.PageTransformOverride
import com.pdfreader.feature.spatial.scene.SpatialPagePlacement
import com.pdfreader.feature.spatial.tracking.TrackingStatus
import com.pdfreader.feature.spatial.tracking.YawSample

/** A page in the active spatial window, in workspace-local coordinates. */
data class RenderPage(
    val placement: SpatialPagePlacement,
    val override: PageTransformOverride? = null,
    val previewInFront: Boolean = false,
)

/** A translucent highlight overlay in normalised page coordinates. */
data class RenderOverlay(
    val pageIndex: Int,
    val rect: com.pdfreader.core.common.model.PageRect,
    val red: Float,
    val green: Float,
    val blue: Float,
    val alpha: Float,
)

/**
 * Request to bind an ARCore anchor at [pageCenter] (world coordinates) and derive the
 * workspace pose from it with the given yaw, reading distance and height offset. This keeps
 * the current page anchored in world space while the reader moves.
 */
data class ArAnchorRequest(
    val pageCenter: Vec3,
    val workspaceYawDeg: Float,
    val distanceMeters: Float,
    val heightOffsetMeters: Float,
)

data class PendingHitTest(val pixelX: Float, val pixelY: Float)

/** Immutable UI-to-GL update types; the renderer consumes them on the GL thread. */
class SpatialRenderState {
    @Volatile var documentId: String = ""

    @Volatile var mode: ReadingMode = ReadingMode.VIRTUAL_IMMERSIVE

    /** World-space workspace pose for virtual/free-AR rendering; ignored when an AR anchor is bound. */
    @Volatile var workspacePose: Pose = Pose()

    /** Latest workspace pose actually used by the renderer (including AR anchor correction). */
    @Volatile var effectiveWorkspacePose: Pose = Pose()

    @Volatile var posture: PagePosture = PagePosture.WORLD_LOCKED
    @Volatile var pages: List<RenderPage> = emptyList()
    @Volatile var overlays: List<RenderOverlay> = emptyList()
    @Volatile var background: SpatialBackground = SpatialBackground.BLACK
    @Volatile var movePageMode: Boolean = false
    @Volatile var placementMode: Boolean = false
    @Volatile var arPreviewDistanceMeters: Float = 1.4f
    @Volatile var arPreviewHeightMeters: Float = 0f

    @Volatile var arAnchorRequest: ArAnchorRequest? = null
    @Volatile var arClearAnchor: Boolean = false
    @Volatile var pendingHitTest: PendingHitTest? = null

    @Volatile var renderFps: Float = 0f
    @Volatile var lastPageRenderMs: Float = 0f

    fun requestPaddingTopForMenu() = Unit
}

/** Callbacks from the GL/sensor threads into the ViewModel (posted to the main thread there). */
interface SpatialRenderListener {
    fun onYawSample(sample: YawSample)
    fun onTrackingStatus(status: TrackingStatus)
    fun onArHitResult(hit: ArPlaneHit)
    fun onArAnchorCreated(success: Boolean, message: String?)
}

/** Input callbacks from the GLSurfaceView into the ViewModel. */
interface SpatialInputListener {
    fun onTapNdc(ndcX: Float, ndcY: Float)
    fun onSwipeNdc(dxNdc: Float, dyNdc: Float)
    fun onDragNdc(dxNdc: Float, dyNdc: Float)
    fun onPinch(scaleFactor: Float)
    fun onTwoFingerRotate(angleDeltaDegrees: Float)
    fun onGamepadMove(x: Float, y: Float)
    fun onPageStep(delta: Int)
    fun onToggleMenu()
}
