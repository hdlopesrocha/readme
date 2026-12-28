package com.pdfreader.feature.spatial.scene

import com.pdfreader.core.common.model.PageOrientation
import com.pdfreader.core.common.model.PagePosture
import com.pdfreader.core.common.model.SpatialArrangement
import com.pdfreader.core.common.model.SpatialLayoutMode
import com.pdfreader.feature.spatial.math.OrientationMath
import com.pdfreader.feature.spatial.math.Pose
import com.pdfreader.feature.spatial.math.Quat
import com.pdfreader.feature.spatial.math.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Per-page spatial overrides (session state): position, rotation, resize, height and distance. */
data class PageTransformOverride(
    val offsetRightMeters: Float = 0f,
    val offsetUpMeters: Float = 0f,
    val offsetForwardMeters: Float = 0f,
    val yawDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val scale: Float = 1f,
) {
    val isDefault: Boolean
        get() = offsetRightMeters == 0f && offsetUpMeters == 0f && offsetForwardMeters == 0f &&
            yawDegrees == 0f && pitchDegrees == 0f && rollDegrees == 0f && scale == 1f

    fun moved(right: Float = 0f, up: Float = 0f, forward: Float = 0f): PageTransformOverride =
        copy(
            offsetRightMeters = offsetRightMeters + right,
            offsetUpMeters = offsetUpMeters + up,
            offsetForwardMeters = offsetForwardMeters + forward,
        )

    fun rotated(yaw: Float = 0f, pitch: Float = 0f, roll: Float = 0f): PageTransformOverride =
        copy(
            yawDegrees = ((yawDegrees + yaw + 180f) % 360f + 360f) % 360f - 180f,
            pitchDegrees = (pitchDegrees + pitch).coerceIn(-85f, 85f),
            rollDegrees = ((rollDegrees + roll + 180f) % 360f + 360f) % 360f - 180f,
        )

    fun scaled(factor: Float): PageTransformOverride =
        copy(scale = (scale * factor).coerceIn(0.2f, 4f))
}

enum class PageSlotKind { CURRENT, PARTNER, PREVIOUS, NEXT, RING }

/** A page placed in workspace coordinates (reader origin at the workspace pose). */
data class SpatialPagePlacement(
    val pageIndex: Int,
    val localPosition: Vec3,
    val localOrientation: Quat,
    val localRollDegrees: Float,
    val widthMeters: Float,
    val heightMeters: Float,
    val slot: PageSlotKind,
)

data class SpatialLayoutRequest(
    val currentPage: Int,
    val pageCount: Int,
    val aspectFor: (Int) -> Float,
    val layoutMode: SpatialLayoutMode,
    val arrangement: SpatialArrangement,
    val rotationalActive: Boolean,
    val distanceMeters: Float,
    val heightMeters: Float,
    val pageScale: Float,
    val zoom: Float,
    val pageOrientation: PageOrientation,
    val degreesPerPage: Float,
    val ringNeighbors: Int = 2,
)

/** Resolved page in world space, ready for rendering or ray picking. */
data class PageWorldTransform(
    val pageIndex: Int,
    val position: Vec3,
    val orientation: Quat,
    val widthMeters: Float,
    val heightMeters: Float,
)

data class PageHit(
    val pageIndex: Int,
    val u: Float,
    val v: Float,
    val distanceMeters: Float,
)

data class Ray(val origin: Vec3, val direction: Vec3)

object SpatialLayoutEngine {
    const val PAGE_GAP_METERS = 0.06f

    fun aspectFor(request: SpatialLayoutRequest, page: Int): Float =
        request.aspectFor(page).coerceIn(0.2f, 8f)

    fun pageDimensions(request: SpatialLayoutRequest, page: Int, overrideScale: Float = 1f): Pair<Float, Float> {
        val aspect = aspectFor(request, page)
        val height = (request.heightMeters.coerceAtLeast(0.15f) *
            request.pageScale.coerceIn(0.2f, 3f) *
            request.zoom.coerceIn(0.25f, 4f) *
            overrideScale.coerceIn(0.2f, 4f)).coerceAtLeast(0.05f)
        val width = (height / aspect).coerceAtLeast(0.02f)
        return width to height
    }

    fun spreadPages(page: Int, pageCount: Int): List<Int> {
        if (pageCount <= 0) return emptyList()
        if (pageCount == 1) return listOf(0)
        val p = page.coerceIn(0, pageCount - 1)
        return when {
            p == 0 -> listOf(0)
            p % 2 == 1 -> if (p + 1 < pageCount) listOf(p, p + 1) else listOf(p)
            else -> listOf(p - 1, p)
        }
    }

    fun sign(delta: Int): Int = when {
        delta > 0 -> 1
        delta < 0 -> -1
        else -> 0
    }

    /** Pages to instantiate/request for the active spatial window. */
    fun windowPages(request: SpatialLayoutRequest): List<Int> {
        if (request.pageCount <= 0) return emptyList()
        val current = request.currentPage.coerceIn(0, request.pageCount - 1)
        val circular = request.arrangement == SpatialArrangement.CIRCULAR || request.rotationalActive
        return when {
            circular -> ringWindow(current, request.pageCount, request.ringNeighbors)
            request.layoutMode == SpatialLayoutMode.DOUBLE_PAGE -> spreadPages(current, request.pageCount)
            request.layoutMode == SpatialLayoutMode.CONTINUOUS -> buildList {
                for (delta in -1..1) {
                    val p = current + delta
                    if (p in 0 until request.pageCount) add(p)
                }
            }
            else -> listOf(current)
        }.distinct().sortedWith(compareBy<Int> { abs(pageDelta(it, current, request.pageCount, circular)) })
    }

    /** Signed circular delta of [page] relative to [current] in [-pageCount/2, pageCount/2]. */
    fun pageDelta(page: Int, current: Int, pageCount: Int, circular: Boolean = true): Int {
        if (pageCount <= 0) return 0
        if (!circular) return page - current
        var d = (page - current) % pageCount
        if (d > pageCount / 2) d -= pageCount
        if (d < -(pageCount / 2)) d += pageCount
        return d
    }

    fun ringWindow(current: Int, pageCount: Int, radius: Int = 2): List<Int> {
        if (pageCount <= 0) return emptyList()
        val seen = LinkedHashMap<Int, Int>()
        for (delta in -radius..radius) {
            val p = ((current + delta) % pageCount + pageCount) % pageCount
            if (!seen.containsKey(p)) seen[p] = delta
        }
        return seen.entries.sortedBy { it.value }.map { it.key }
    }

    /** Builds the page placements around the workspace reader origin. */
    fun layout(request: SpatialLayoutRequest, overrides: Map<Int, PageTransformOverride> = emptyMap()): List<SpatialPagePlacement> {
        if (request.pageCount <= 0) return emptyList()
        val current = request.currentPage.coerceIn(0, request.pageCount - 1)
        val circular = request.arrangement == SpatialArrangement.CIRCULAR || request.rotationalActive
        val landscapeRoll = if (request.pageOrientation == PageOrientation.LANDSCAPE) -90f else 0f
        val distance = request.distanceMeters.coerceAtLeast(0.35f)
        val heightOffset = 0f

        if (circular) {
            val pages = ringWindow(current, request.pageCount, request.ringNeighbors)
            var maxWidth = 0.05f
            for (p in pages) {
                val (w, _) = pageDimensions(request, p, overrides[p]?.scale ?: 1f)
                if (w > maxWidth) maxWidth = w
            }
            val angleDeg = request.degreesPerPage.coerceIn(10f, 180f)
            val clampedRad = Math.toRadians(minOf(angleDeg, 170f).toDouble())
            val chordFactor = 2.0 * sin(clampedRad / 2.0)
            val radiusByChord = if (chordFactor > 1e-4) ((maxWidth + PAGE_GAP_METERS) / chordFactor).toFloat() else distance
            val radius = maxOf(distance, radiusByChord)
            return pages.mapIndexed { _, page ->
                val delta = pageDelta(page, current, request.pageCount, circular = true)
                val thetaDeg = delta * angleDeg
                val theta = Math.toRadians(thetaDeg.toDouble())
                val (w, h) = pageDimensions(request, page, overrides[page]?.scale ?: 1f)
                val local = Vec3(
                    (radius * sin(theta)).toFloat(),
                    heightOffset,
                    (-radius * cos(theta)).toFloat(),
                )
                val facing = Quat.fromAxisAngle(Vec3.UP, (-thetaDeg).toFloat())
                SpatialPagePlacement(
                    pageIndex = page,
                    localPosition = local,
                    localOrientation = facing,
                    localRollDegrees = landscapeRoll,
                    widthMeters = w,
                    heightMeters = h,
                    slot = when {
                        delta == 0 -> PageSlotKind.CURRENT
                        delta < 0 -> PageSlotKind.PREVIOUS
                        else -> PageSlotKind.NEXT
                    },
                )
            }
        }

        if (request.layoutMode == SpatialLayoutMode.DOUBLE_PAGE) {
            val pair = spreadPages(current, request.pageCount)
            val dims = pair.map { p -> p to pageDimensions(request, p, overrides[p]?.scale ?: 1f) }
            val totalWidth = dims.sumOf { (_, d) -> d.first.toDouble() }.toFloat() + PAGE_GAP_METERS * (pair.size - 1).coerceAtLeast(0)
            var cursor = -totalWidth / 2f
            return dims.map { (page, d) ->
                val (w, h) = d
                val x = cursor + w / 2f
                cursor += w + PAGE_GAP_METERS
                SpatialPagePlacement(
                    pageIndex = page,
                    localPosition = Vec3(x, heightOffset, -distance),
                    localOrientation = Quat.IDENTITY,
                    localRollDegrees = landscapeRoll,
                    widthMeters = w,
                    heightMeters = h,
                    slot = if (page == current) PageSlotKind.CURRENT else PageSlotKind.PARTNER,
                )
            }
        }

        if (request.layoutMode == SpatialLayoutMode.CONTINUOUS) {
            val pages = windowPages(request)
            val dims = pages.associateWith { p -> pageDimensions(request, p, overrides[p]?.scale ?: 1f) }
            val order = pages.sortedBy { it }
            // Center the current page on x = 0; other pages offset by the widths between them.
            val currentDims = dims.getValue(current)
            val result = ArrayList<SpatialPagePlacement>(order.size)
            for (page in order) {
                val delta = page - current
                val (w, h) = dims.getValue(page)
                val x = when {
                    delta == 0 -> 0f
                    delta > 0 -> {
                        var cursor = currentDims.first / 2f + PAGE_GAP_METERS
                        var p = current + 1
                        while (p < page) {
                            cursor += dims[p]?.first ?: currentDims.first
                            cursor += PAGE_GAP_METERS
                            p++
                        }
                        cursor + w / 2f
                    }
                    else -> {
                        var cursor = -(currentDims.first / 2f + PAGE_GAP_METERS)
                        var p = current - 1
                        while (p > page) {
                            cursor -= dims[p]?.first ?: currentDims.first
                            cursor -= PAGE_GAP_METERS
                            p--
                        }
                        cursor - w / 2f
                    }
                }
                result.add(
                    SpatialPagePlacement(
                        pageIndex = page,
                        localPosition = Vec3(x, heightOffset, -distance - abs(delta) * 0.04f),
                        localOrientation = Quat.IDENTITY,
                        localRollDegrees = landscapeRoll,
                        widthMeters = w,
                        heightMeters = h,
                        slot = when {
                            delta == 0 -> PageSlotKind.CURRENT
                            delta < 0 -> PageSlotKind.PREVIOUS
                            else -> PageSlotKind.NEXT
                        },
                    ),
                )
            }
            return result
        }

        val (w, h) = pageDimensions(request, current, overrides[current]?.scale ?: 1f)
        return listOf(
            SpatialPagePlacement(
                pageIndex = current,
                localPosition = Vec3(0f, heightOffset, -distance),
                localOrientation = Quat.IDENTITY,
                localRollDegrees = landscapeRoll,
                widthMeters = w,
                heightMeters = h,
                slot = PageSlotKind.CURRENT,
            ),
        )
    }

    /**
     * Resolves a workspace-local placement into a world transform, applying per-page
     * overrides and the World-Locked / Reader-Facing posture. Reader-facing pages turn about
     * the vertical axis toward the reader while keeping text upright.
     */
    fun resolveWorld(
        placement: SpatialPagePlacement,
        workspace: Pose,
        override: PageTransformOverride?,
        posture: PagePosture,
        cameraPose: Pose,
    ): PageWorldTransform {
        val ov = override ?: PageTransformOverride()
        val local = placement.localPosition + Vec3(
            ov.offsetRightMeters,
            ov.offsetUpMeters,
            -ov.offsetForwardMeters,
        )
        val position = workspace.position + workspace.orientation.rotate(local)
        val baseWorld = (workspace.orientation * placement.localOrientation).normalized()
        val orientation = if (posture == PagePosture.READER_FACING) {
            val dx = cameraPose.position.x - position.x
            val dz = cameraPose.position.z - position.z
            val yawRad = if (sqrt(dx * dx + dz * dz) > 1e-4f) atan2(dx, dz) else 0f
            val yawQuat = Quat.fromAxisAngle(Vec3.UP, Math.toDegrees(yawRad.toDouble()).toFloat())
            yawQuat *
                Quat.fromAxisAngle(Vec3(0f, 0f, 1f), placement.localRollDegrees - ov.rollDegrees)
        } else {
            var q = baseWorld
            if (ov.yawDegrees != 0f) q = Quat.fromAxisAngle(Vec3.UP, -ov.yawDegrees) * q
            if (ov.pitchDegrees != 0f) q = q * Quat.fromAxisAngle(Vec3.RIGHT, -ov.pitchDegrees)
            if (placement.localRollDegrees != 0f || ov.rollDegrees != 0f) {
                q = q * Quat.fromAxisAngle(Vec3(0f, 0f, 1f), placement.localRollDegrees - ov.rollDegrees)
            }
            q.normalized()
        }
        return PageWorldTransform(
            pageIndex = placement.pageIndex,
            position = position,
            orientation = orientation,
            widthMeters = placement.widthMeters,
            heightMeters = placement.heightMeters,
        )
    }
}

/** Ray construction and page ray-plane intersection for touch/gaze spatial picking. */
object SpatialPicker {
    fun screenRay(
        ndcX: Float,
        ndcY: Float,
        cameraPose: Pose,
        tanHalfFovX: Float,
        tanHalfFovY: Float,
    ): Ray {
        val dirLocal = Vec3(
            ndcX.coerceIn(-1f, 1f) * tanHalfFovX,
            ndcY.coerceIn(-1f, 1f) * tanHalfFovY,
            -1f,
        ).normalized()
        return Ray(cameraPose.position, cameraPose.orientation.rotate(dirLocal).normalized())
    }

    fun intersect(ray: Ray, page: PageWorldTransform): PageHit? {
        val inv = page.orientation.normalized().conjugate()
        val originLocal = inv.rotate(ray.origin - page.position)
        val dirLocal = inv.rotate(ray.direction.normalized())
        if (abs(dirLocal.z) < 1e-5f) return null
        val t = -originLocal.z / dirLocal.z
        if (t <= 0f) return null
        val x = originLocal.x + dirLocal.x * t
        val y = originLocal.y + dirLocal.y * t
        val halfW = page.widthMeters / 2f
        val halfH = page.heightMeters / 2f
        if (abs(x) > halfW || abs(y) > halfH) return null
        val u = (x / page.widthMeters + 0.5f).coerceIn(0f, 1f)
        val v = (0.5f - y / page.heightMeters).coerceIn(0f, 1f)
        return PageHit(page.pageIndex, u, v, t * if (ray.direction.length() > 1.001f || ray.direction.length() < 0.999f) ray.direction.length() else 1f)
    }

    fun pick(pages: List<PageWorldTransform>, ray: Ray): PageHit? {
        var best: PageHit? = null
        for (page in pages) {
            val hit = intersect(ray, page) ?: continue
            if (best == null || hit.distanceMeters < best.distanceMeters) best = hit
        }
        return best
    }
}

data class PlacementCandidate(
    val surfacePosition: Vec3,
    val surfaceNormal: Vec3,
    val tracking: Boolean,
    val distanceMeters: Float,
)

data class PlacementResult(
    val valid: Boolean,
    val pageCenter: Vec3? = null,
    val reason: String? = null,
)

/** Plane-based AR placement validation; never claims arbitrary collision detection. */
object PlacementValidator {
    const val MIN_DISTANCE_METERS = 0.25f
    const val MAX_DISTANCE_METERS = 5.0f
    const val SURFACE_CLEARANCE_METERS = 0.03f

    fun validate(candidate: PlacementCandidate, pageHeightMeters: Float, cameraPosition: Vec3): PlacementResult {
        if (!candidate.tracking) {
            return PlacementResult(false, reason = "The surface is not tracked yet. Move the device to scan the area.")
        }
        if (!candidate.surfacePosition.isFinite() || candidate.surfaceNormal.length() < 0.5f) {
            return PlacementResult(false, reason = "Invalid surface hit.")
        }
        if (candidate.distanceMeters < MIN_DISTANCE_METERS || candidate.distanceMeters > MAX_DISTANCE_METERS) {
            return PlacementResult(false, reason = "Point at a surface between 0.25 m and 5 m away.")
        }
        val normal = candidate.surfaceNormal.normalized()
        val center = if (normal.y > 0.7f) {
            // Horizontal floor: stand the page upright with its bottom edge above the surface.
            candidate.surfacePosition + Vec3.UP * (pageHeightMeters / 2f + SURFACE_CLEARANCE_METERS)
        } else {
            // Vertical surface: offset slightly toward the camera so the page is not embedded in the wall.
            val towardCamera = Vec3(cameraPosition.x - candidate.surfacePosition.x, 0f, cameraPosition.z - candidate.surfacePosition.z)
            val dir = if (towardCamera.length() > 1e-4f) towardCamera.normalized() else Vec3(0f, 0f, 1f)
            candidate.surfacePosition + dir * SURFACE_CLEARANCE_METERS
        }
        val horizontalDistance = kotlin.math.hypot((center.x - cameraPosition.x).toDouble(), (center.z - cameraPosition.z).toDouble())
        if (horizontalDistance < MIN_DISTANCE_METERS) {
            return PlacementResult(false, reason = "That surface is too close to place the page.")
        }
        return PlacementResult(true, pageCenter = center)
    }
}
