package com.pdfreader.feature.spatial.render

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import com.google.ar.core.Anchor
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.pdfreader.core.common.model.PagePosture
import com.pdfreader.core.common.model.ReadingMode
import com.pdfreader.core.common.model.SpatialBackground
import com.pdfreader.feature.spatial.ar.ArPlaneHit
import com.pdfreader.feature.spatial.ar.ArSessionManager
import com.pdfreader.feature.spatial.ar.ArWorldTracker
import com.pdfreader.feature.spatial.math.Mat4
import com.pdfreader.feature.spatial.math.Pose
import com.pdfreader.feature.spatial.math.Quat
import com.pdfreader.feature.spatial.math.Vec3
import com.pdfreader.feature.spatial.scene.PageWorldTransform
import com.pdfreader.feature.spatial.scene.SpatialLayoutEngine
import com.pdfreader.feature.spatial.tracking.SpatialTrackingState
import com.pdfreader.feature.spatial.tracking.TrackingCapability
import com.pdfreader.feature.spatial.tracking.TrackingStatus
import com.pdfreader.feature.spatial.tracking.YawSample
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.tan

private class TextureEntry(var id: Int, var version: Long)

class SpatialGlRenderer(
    private val context: Context,
    private val renderState: SpatialRenderState,
    private val trackingState: SpatialTrackingState,
    private val cache: SpatialPageCache,
    private val arSessionManager: ArSessionManager,
    private val listener: SpatialRenderListener,
) : GLSurfaceView.Renderer {

    private var pageProgram = 0
    private var colorProgram = 0
    private var backgroundProgram = 0
    private var pagePosLoc = 0
    private var pageTexLoc = 0
    private var pageMvpLoc = 0
    private var colorLoc = 0

    private var pageQuad: FloatBuffer? = null
    private var colorQuad: FloatBuffer? = null
    private var bgPositions: FloatBuffer? = null
    private var bgNdcQuad: FloatBuffer? = null
    private var bgTexCoords: FloatBuffer? = null
    private var planeBuffer: FloatBuffer? = null

    private var cameraTextureId = 0
    private var viewportWidth = 1
    private var viewportHeight = 1
    private var displayWidth = 0
    private var displayHeight = 0
    private var displayRotation = 0
    private var lastFrameNanos = 0L
    private var lastArYawEmitNanos = 0L
    private var lastTrackingMessage: String? = null
    private var lastTrackingActive: Boolean? = null

    private val textures = HashMap<String, TextureEntry>()
    private var lastPageIndices: List<Int> = emptyList()
    private var boundSession: Session? = null

    private var arAnchor: Anchor? = null
    private var anchorYawDeg = 0f
    private var anchorDistance = 1.4f
    private var anchorHeightOffset = 0f
    private var lastAnchorPose: Vec3? = null

    private val pageTransforms = HashMap<Int, PageWorldTransform>()
    private var projection = Mat4.identity()
    private var view = Mat4.identity()
    private var viewProjection = Mat4.identity()
    private val arProjectionArray = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        pageProgram = buildProgram(PAGE_VERTEX_SHADER, PAGE_FRAGMENT_SHADER)
        colorProgram = buildProgram(COLOR_VERTEX_SHADER, COLOR_FRAGMENT_SHADER)
        backgroundProgram = buildProgram(BACKGROUND_VERTEX_SHADER, BACKGROUND_FRAGMENT_SHADER)
        pagePosLoc = GLES20.glGetAttribLocation(pageProgram, "aPos")
        pageTexLoc = GLES20.glGetAttribLocation(pageProgram, "aTex")
        pageMvpLoc = GLES20.glGetUniformLocation(pageProgram, "uMvp")
        colorLoc = GLES20.glGetUniformLocation(colorProgram, "uColor")

        pageQuad = floatBuffer(
            floatArrayOf(
                -0.5f, -0.5f, 0f, 0f, 1f,
                0.5f, -0.5f, 0f, 1f, 1f,
                0.5f, 0.5f, 0f, 1f, 0f,
                -0.5f, -0.5f, 0f, 0f, 1f,
                0.5f, 0.5f, 0f, 1f, 0f,
                -0.5f, 0.5f, 0f, 0f, 0f,
            ),
        )
        colorQuad = floatBuffer(
            floatArrayOf(
                -0.5f, -0.5f, 0f,
                0.5f, -0.5f, 0f,
                0.5f, 0.5f, 0f,
                -0.5f, -0.5f, 0f,
                0.5f, 0.5f, 0f,
                -0.5f, 0.5f, 0f,
            ),
        )
        bgPositions = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        bgNdcQuad = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        bgTexCoords = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        planeBuffer = ByteBuffer.allocateDirect(MAX_PLANE_FLOATS * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        cameraTextureId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        boundSession = null
        textures.clear()
        lastPageIndices = emptyList()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
        trackingState.viewportWidth = viewportWidth
        trackingState.viewportHeight = viewportHeight
        displayRotation = ArSessionManager.rotationDegrees(context)
        displayWidth = viewportWidth
        displayHeight = viewportHeight
        if (renderState.mode == ReadingMode.AR) {
            arSessionManager.updateDisplayGeometry(viewportWidth, viewportHeight, displayRotation)
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        if (lastFrameNanos != 0L) {
            val dt = (now - lastFrameNanos) / 1_000_000_000f
            if (dt > 0f) renderState.renderFps = 1f / dt
        }
        lastFrameNanos = now

        val mode = renderState.mode
        // Consume deferred input requests on the GL thread.
        val pendingHit = renderState.pendingHitTest
        if (pendingHit != null) renderState.pendingHitTest = null
        val clearAnchor = renderState.arClearAnchor
        if (clearAnchor) renderState.arClearAnchor = false
        val anchorRequest = renderState.arAnchorRequest
        if (anchorRequest != null) renderState.arAnchorRequest = null

        var cameraPose: Pose
        var frame: Frame? = null

        if (mode == ReadingMode.AR) {
            val session = arSessionManager.session
            if (session != null && boundSession !== session) {
                arSessionManager.bindCameraTexture(cameraTextureId)
                boundSession = session
            }
            if (session != null && viewportWidth > 1 && viewportHeight > 1) {
                val rotation = ArSessionManager.rotationDegrees(context)
                if (rotation != displayRotation || viewportWidth != displayWidth || viewportHeight != displayHeight) {
                    displayRotation = rotation
                    displayWidth = viewportWidth
                    displayHeight = viewportHeight
                    arSessionManager.updateDisplayGeometry(viewportWidth, viewportHeight, rotation)
                }
            }
            frame = arSessionManager.updateFrame()
            val arCamera = frame?.camera
            val arTracking = arCamera?.trackingState == TrackingState.TRACKING
            if (frame != null && arCamera != null) {
                val newPose = ArWorldTracker.toPose(arCamera.pose)
                if (arTracking) {
                    trackingState.arPose = newPose
                } else if (trackingState.arPose == null) {
                    trackingState.arPose = newPose
                }
                cameraPose = trackingState.arPose ?: newPose
                trackingState.arTracking = arTracking
                trackingState.capability = TrackingCapability.AR_WORLD_6DOF
                trackingState.capabilityActive = arTracking
                trackingState.arStatusMessage = ArWorldTracker.trackingMessage(frame)
                if (viewportWidth > 1 && viewportHeight > 1) {
                    projection = try {
                        arCamera.getProjectionMatrix(arProjectionArray, 0, 0.05f, 100f)
                        arProjectionArray.copyOf()
                    } catch (t: Throwable) {
                        Mat4.perspective(60f, viewportWidth.toFloat() / viewportHeight.toFloat(), 0.05f, 100f)
                    }
                    val p00 = projection[0]
                    val p11 = projection[5]
                    trackingState.tanHalfFovX = if (kotlin.math.abs(p00) > 1e-5f) 1f / p00 else 0.577f
                    trackingState.tanHalfFovY = if (kotlin.math.abs(p11) > 1e-5f) 1f / p11 else 0.577f
                }
                notifyTrackingStatus(
                    TrackingStatus(
                        TrackingCapability.AR_WORLD_6DOF,
                        active = arTracking,
                        message = trackingState.arStatusMessage ?: "ARCore 6-DoF world tracking active.",
                    ),
                )
                if (arTracking) {
                    val t = android.os.SystemClock.elapsedRealtimeNanos()
                    if (t - lastArYawEmitNanos >= 20_000_000L) {
                        lastArYawEmitNanos = t
                        listener.onYawSample(YawSample(cameraPose.yawDegrees(), t))
                    }
                }
            } else {
                cameraPose = trackingState.arPose ?: Pose()
                trackingState.arTracking = false
                trackingState.capabilityActive = false
                notifyTrackingStatus(
                    TrackingStatus(
                        TrackingCapability.AR_WORLD_6DOF,
                        active = false,
                        message = arSessionManager.lastError ?: "Waiting for the AR camera…",
                    ),
                )
            }
            handleArAnchor(session, clearAnchor, anchorRequest)
            updateAnchorPoseFromArCore()

            val effective = if (arAnchor != null) {
                val center = lastAnchorPose ?: anchorRequest?.pageCenter
                if (center != null) {
                    val yawRad = Math.toRadians(anchorYawDeg.toDouble())
                    val forward = Vec3(kotlin.math.sin(yawRad).toFloat(), 0f, -kotlin.math.cos(yawRad).toFloat())
                    val workspacePos = center - forward * anchorDistance - Vec3.UP * anchorHeightOffset
                    Pose(workspacePos, Quat.fromYawPitchRoll(anchorYawDeg, 0f, 0f))
                } else renderState.workspacePose
            } else renderState.workspacePose
            renderState.effectiveWorkspacePose = effective

            if (pendingHit != null) {
                val hit = if (frame != null && trackingState.arTracking) {
                    ArWorldTracker.hitTest(frame, pendingHit.pixelX, pendingHit.pixelY)
                } else {
                    ArPlaneHit(valid = false, reason = "AR tracking is not ready yet. Move the device to scan the area.")
                }
                listener.onArHitResult(hit)
            }
        } else {
            // Camera-less virtual environment: never touch the camera or ARCore.
            trackingState.arPose = null
            trackingState.arTracking = false
            cameraPose = Pose(trackingState.locomotionPosition, trackingState.orientation)
            val aspect = viewportWidth.toFloat() / viewportHeight.toFloat()
            projection = Mat4.perspective(60f, aspect, 0.05f, 100f)
            val tanHalf = tan(Math.toRadians(60.0) / 2.0).toFloat()
            trackingState.tanHalfFovY = tanHalf
            trackingState.tanHalfFovX = tanHalf * aspect
            renderState.effectiveWorkspacePose = renderState.workspacePose
            if (pendingHit != null) {
                listener.onArHitResult(ArPlaneHit(valid = false, reason = "AR placement is only available in AR reading mode."))
            }
        }

        view = Mat4.view(cameraPose)
        viewProjection = Mat4.multiply(projection, view)

        // ---- clear + background
        if (mode == ReadingMode.AR && frame != null && cameraTextureId != 0) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            drawArBackground(frame)
        } else {
            val bg = backgroundColors(renderState.background)
            GLES20.glClearColor(bg[0], bg[1], bg[2], 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        }
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)

        // ---- AR detected-plane outlines (subtle placement feedback, not scenery)
        if (mode == ReadingMode.AR && arSessionManager.session != null) {
            drawPlaneOutlines()
        }

        // ---- pages
        pageTransforms.clear()
        val zoom = renderState.pages
        val newIndices = zoom.map { it.placement.pageIndex }
        if (newIndices != lastPageIndices) {
            cleanupTextures(newIndices.toSet())
            lastPageIndices = newIndices
        }
        val docId = renderState.documentId
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDepthMask(true)
        val stride = 5 * 4
        for (rp in zoom) {
            val placement = rp.placement
            val transform = if (rp.previewInFront) {
                val center = cameraPose.position + cameraPose.forward() * renderState.arPreviewDistanceMeters
                PageWorldTransform(
                    pageIndex = placement.pageIndex,
                    position = center,
                    orientation = cameraPose.orientation,
                    widthMeters = placement.widthMeters,
                    heightMeters = placement.heightMeters,
                )
            } else {
                SpatialLayoutEngine.resolveWorld(
                    placement = placement,
                    workspace = renderState.effectiveWorkspacePose,
                    override = rp.override,
                    posture = renderState.posture,
                    cameraPose = cameraPose,
                )
            }
            pageTransforms[placement.pageIndex] = transform
            val cached = cache.get(docId, placement.pageIndex)
            val texId = if (cached != null) uploadIfNeeded(docId, placement.pageIndex, cached) else 0
            if (texId == 0) {
                // Loading placeholder: a dark translucent rectangle at the page's world transform.
                drawColorQuad(
                    model = Mat4.model(transform.position, transform.orientation, transform.widthMeters, transform.heightMeters, 1f),
                    r = 0.15f, g = 0.15f, b = 0.18f, a = 0.35f,
                )
                continue
            }
            val model = Mat4.model(transform.position, transform.orientation, transform.widthMeters, transform.heightMeters, 1f)
            val mvp = Mat4.multiply(viewProjection, model)
            GLES20.glUseProgram(pageProgram)
            GLES20.glEnableVertexAttribArray(pagePosLoc)
            GLES20.glEnableVertexAttribArray(pageTexLoc)
            GLES20.glUniformMatrix4fv(pageMvpLoc, 1, false, mvp, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(pageProgram, "uTex"), 0)
            pageQuad?.position(0)
            GLES20.glVertexAttribPointer(pagePosLoc, 3, GLES20.GL_FLOAT, false, stride, pageQuad)
            pageQuad?.position(3)
            GLES20.glVertexAttribPointer(pageTexLoc, 2, GLES20.GL_FLOAT, false, stride, pageQuad)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
            GLES20.glDisableVertexAttribArray(pagePosLoc)
            GLES20.glDisableVertexAttribArray(pageTexLoc)
        }

        // ---- overlays (annotations, search hits, TTS highlight)
        if (renderState.overlays.isNotEmpty()) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            for (ov in renderState.overlays) {
                val page = pageTransforms[ov.pageIndex] ?: continue
                val localX = (ov.rect.centerX - 0.5f) * page.widthMeters
                val localY = (0.5f - ov.rect.centerY) * page.heightMeters
                val worldPos = page.position + page.orientation.rotate(Vec3(localX, localY, 0.006f))
                val w = (ov.rect.width * page.widthMeters).coerceAtLeast(0.001f)
                val h = (ov.rect.height * page.heightMeters).coerceAtLeast(0.001f)
                drawColorQuad(
                    model = Mat4.model(worldPos, page.orientation, w, h, 1f),
                    r = ov.red, g = ov.green, b = ov.blue, a = ov.alpha,
                )
            }
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun handleArAnchor(session: Session?, clearAnchor: Boolean, request: ArAnchorRequest?) {
        if (clearAnchor) {
            arAnchor?.let { runCatching { it.detach() } }
            arAnchor = null
            lastAnchorPose = null
        }
        if (request == null) return
        val s = session
        if (s == null) {
            listener.onArAnchorCreated(false, "ARCore session is not available.")
            return
        }
        runCatching { arAnchor?.detach() }
        try {
            val anchor = s.createAnchor(ArWorldTracker.toArPose(Pose(request.pageCenter, Quat.IDENTITY)))
            arAnchor = anchor
            anchorYawDeg = request.workspaceYawDeg
            anchorDistance = request.distanceMeters
            anchorHeightOffset = request.heightOffsetMeters
            lastAnchorPose = request.pageCenter
            listener.onArAnchorCreated(true, null)
        } catch (t: Throwable) {
            arAnchor = null
            lastAnchorPose = null
            listener.onArAnchorCreated(false, "Could not anchor the page: ${t.message ?: "unknown error"}")
        }
        // Refresh anchor pose immediately if available.
        if (arAnchor != null) {
            updateAnchorPoseFromArCore()
        }
    }

    private fun updateAnchorPoseFromArCore() {
        val anchor = arAnchor ?: return
        try {
            if (anchor.trackingState == TrackingState.TRACKING) {
                lastAnchorPose = ArWorldTracker.toPose(anchor.pose).position
            }
        } catch (_: Throwable) {
        }
    }

    private fun notifyTrackingStatus(status: TrackingStatus) {
        if (status.active == lastTrackingActive && status.message == lastTrackingMessage) return
        lastTrackingActive = status.active
        lastTrackingMessage = status.message
        listener.onTrackingStatus(status)
    }

    private fun uploadIfNeeded(docId: String, pageIndex: Int, cached: SpatialPageCache.CachedPage): Int {
        val key = "$docId:$pageIndex"
        val existing = textures[key]
        if (existing != null && existing.version == cached.version) return existing.id
        val entry = existing ?: run {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            TextureEntry(ids[0], -1L).also { textures[key] = it }
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, entry.id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        try {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, cached.bitmap, 0)
            entry.version = cached.version
        } catch (t: Throwable) {
            return 0
        }
        return entry.id
    }

    private fun cleanupTextures(activePages: Set<Int>) {
        val prefix = "${renderState.documentId}:"
        val iterator = textures.entries.iterator()
        while (iterator.hasNext()) {
            val e = iterator.next()
            val page = e.key.substringAfterLast(':').toIntOrNull()
            if (!e.key.startsWith(prefix) || page == null || page !in activePages) {
                GLES20.glDeleteTextures(1, intArrayOf(e.value.id), 0)
                iterator.remove()
            }
        }
    }

    private fun drawColorQuad(model: FloatArray, r: Float, g: Float, b: Float, a: Float) {
        GLES20.glUseProgram(colorProgram)
        val mvp = Mat4.multiply(viewProjection, model)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(colorProgram, "uMvp"), 1, false, mvp, 0)
        GLES20.glUniform4f(colorLoc, r, g, b, a)
        val pos = GLES20.glGetAttribLocation(colorProgram, "aPos")
        GLES20.glEnableVertexAttribArray(pos)
        colorQuad?.position(0)
        GLES20.glVertexAttribPointer(pos, 3, GLES20.GL_FLOAT, false, 12, colorQuad)
        if (a < 1f) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glDisableVertexAttribArray(pos)
        if (a < 1f) GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun drawArBackground(frame: Frame) {
        try {
            val session = arSessionManager.session ?: return
            bgNdcQuad?.position(0)
            bgTexCoords?.position(0)
            val ndc = bgNdcQuad ?: return
            val tex = bgTexCoords ?: return
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                ndc,
                Coordinates2d.TEXTURE_NORMALIZED,
                tex,
            )
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glUseProgram(backgroundProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
            val texUniform = GLES20.glGetUniformLocation(backgroundProgram, "uTex")
            GLES20.glUniform1i(texUniform, 0)
            val pos = GLES20.glGetAttribLocation(backgroundProgram, "aPos")
            val texCoord = GLES20.glGetAttribLocation(backgroundProgram, "aTex")
            GLES20.glEnableVertexAttribArray(pos)
            GLES20.glEnableVertexAttribArray(texCoord)
            bgPositions?.position(0)
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 8, bgPositions)
            bgTexCoords?.position(0)
            GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 8, bgTexCoords)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(pos)
            GLES20.glDisableVertexAttribArray(texCoord)
            GLES20.glDepthMask(true)
        } catch (t: Throwable) {
            // If the background texture cannot be drawn, fall back to the clear colour.
        }
    }

    private fun drawPlaneOutlines() {
        val session = arSessionManager.session ?: return
        val outlines = ArWorldTracker.planeOutlines(session)
        if (outlines.isEmpty()) return
        val buffer = planeBuffer ?: return
        buffer.clear()
        for (outline in outlines) {
            var prev: Vec3? = null
            for (p in outline.points) {
                val q = prev
                if (q != null) {
                    if (buffer.remaining() < 6) break
                    buffer.put(q.x); buffer.put(q.y); buffer.put(q.z)
                    buffer.put(p.x); buffer.put(p.y); buffer.put(p.z)
                }
                prev = p
            }
            if (buffer.remaining() < 6) break
        }
        buffer.flip()
        val count = buffer.remaining() / 3
        if (count < 2) return
        GLES20.glUseProgram(colorProgram)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(colorProgram, "uMvp"), 1, false, viewProjection, 0)
        GLES20.glUniform4f(colorLoc, 0.75f, 0.82f, 1f, 0.38f)
        val pos = GLES20.glGetAttribLocation(colorProgram, "aPos")
        GLES20.glEnableVertexAttribArray(pos)
        buffer.position(0)
        GLES20.glVertexAttribPointer(pos, 3, GLES20.GL_FLOAT, false, 12, buffer)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        GLES20.glLineWidth(2f)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, count)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisableVertexAttribArray(pos)
    }

    fun release() {
        arAnchor?.let { runCatching { it.detach() } }
        arAnchor = null
        for (e in textures.values) GLES20.glDeleteTextures(1, intArrayOf(e.id), 0)
        textures.clear()
        val programs = intArrayOf(pageProgram, colorProgram, backgroundProgram)
        for (p in programs) if (p != 0) GLES20.glDeleteProgram(p)
        pageProgram = 0
        colorProgram = 0
        backgroundProgram = 0
    }

    private fun backgroundColors(background: SpatialBackground): FloatArray = when (background) {
        SpatialBackground.BLACK -> floatArrayOf(0f, 0f, 0f)
        SpatialBackground.DEEP_BLUE -> floatArrayOf(0.02f, 0.04f, 0.09f)
        SpatialBackground.DARK_GREY -> floatArrayOf(0.10f, 0.10f, 0.12f)
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(values)
            position(0)
        }

    private fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw IllegalStateException("GL program link failed: $log")
        }
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("GL shader compile failed: $log")
        }
        return shader
    }

    companion object {
        private const val MAX_PLANE_FLOATS = 16 * 64 * 2 * 3

        private const val PAGE_VERTEX_SHADER = """
            uniform mat4 uMvp;
            attribute vec3 aPos;
            attribute vec2 aTex;
            varying vec2 vTex;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vTex = aTex;
            }
        """

        private const val PAGE_FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTex;
            varying vec2 vTex;
            void main() {
                gl_FragColor = texture2D(uTex, vTex);
            }
        """

        private const val COLOR_VERTEX_SHADER = """
            uniform mat4 uMvp;
            attribute vec3 aPos;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val COLOR_FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                gl_FragColor = uColor;
            }
        """

        private const val BACKGROUND_VERTEX_SHADER = """
            attribute vec2 aPos;
            attribute vec2 aTex;
            varying vec2 vTex;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                vTex = aTex;
            }
        """

        private const val BACKGROUND_FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTex;
            varying vec2 vTex;
            void main() {
                gl_FragColor = texture2D(uTex, vTex);
            }
        """
    }
}
