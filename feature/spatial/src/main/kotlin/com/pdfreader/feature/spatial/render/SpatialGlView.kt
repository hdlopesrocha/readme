package com.pdfreader.feature.spatial.render

import android.content.Context
import android.opengl.GLSurfaceView
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import com.pdfreader.feature.spatial.ar.ArSessionManager
import com.pdfreader.feature.spatial.tracking.SpatialTrackingState
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * GLSurfaceView hosting the spatial renderer and translating touch/gamepad input into
 * normalised spatial gestures. Compose overlays sit above this view; tracking updates never
 * recompose the Compose tree.
 */
class SpatialGlView(
    context: Context,
    renderState: SpatialRenderState,
    trackingState: SpatialTrackingState,
    cache: SpatialPageCache,
    arSessionManager: ArSessionManager,
    renderListener: SpatialRenderListener,
    private val inputListener: SpatialInputListener,
) : GLSurfaceView(context) {

    private val renderer = SpatialGlRenderer(context, renderState, trackingState, cache, arSessionManager, renderListener)
    private val state = renderState

    private var activePointers = 0
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var multiTouchOccurred = false
    private var lastPinchSpan = 0f
    private var lastTwoFingerAngle = 0f
    private var hasTwoFingerAngle = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (detector.scaleFactor.isFinite() && detector.scaleFactor > 0f && detector.scaleFactor != 1f) {
                    inputListener.onPinch(detector.scaleFactor)
                }
                return true
            }
        },
    )

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun releaseRenderer() {
        queueEvent { renderer.release() }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointers = 1
                downX = event.x; downY = event.y
                lastX = downX; lastY = downY
                downTime = event.eventTime
                moved = false
                multiTouchOccurred = false
                hasTwoFingerAngle = false
                lastPinchSpan = 0f
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                activePointers = event.pointerCount
                multiTouchOccurred = true
                hasTwoFingerAngle = false
                if (event.pointerCount >= 2) {
                    lastPinchSpan = hypot(
                        (event.getX(1) - event.getX(0)).toDouble(),
                        (event.getY(1) - event.getY(0)).toDouble(),
                    ).toFloat()
                    lastTwoFingerAngle = atan2(
                        (event.getY(1) - event.getY(0)).toDouble(),
                        (event.getX(1) - event.getX(0)).toDouble(),
                    ).toFloat()
                    hasTwoFingerAngle = true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    multiTouchOccurred = true
                    val span = hypot(
                        (event.getX(1) - event.getX(0)).toDouble(),
                        (event.getY(1) - event.getY(0)).toDouble(),
                    ).toFloat()
                    val angle = atan2(
                        (event.getY(1) - event.getY(0)).toDouble(),
                        (event.getX(1) - event.getX(0)).toDouble(),
                    ).toFloat()
                    if (hasTwoFingerAngle && lastPinchSpan > 1f && span > 1f) {
                        val deltaDeg = Math.toDegrees((angle - lastTwoFingerAngle).toDouble()).toFloat()
                        if (deltaDeg.isFinite() && kotlin.math.abs(deltaDeg) > 0.3f) {
                            inputListener.onTwoFingerRotate(deltaDeg)
                        }
                    }
                    lastPinchSpan = span
                    lastTwoFingerAngle = angle
                    hasTwoFingerAngle = true
                } else if (event.pointerCount == 1) {
                    val x = event.x
                    val y = event.y
                    val dx = x - lastX
                    val dy = y - lastY
                    if (hypot((x - downX).toDouble(), (y - downY).toDouble()) > touchSlopScaled()) moved = true
                    lastX = x; lastY = y
                    if (moved && state.movePageMode) {
                        // Drag in normalised units relative to view height.
                        inputListener.onDragNdc(dx / height.coerceAtLeast(1), -dy / height.coerceAtLeast(1))
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                activePointers = max(1, event.pointerCount - 1)
                hasTwoFingerAngle = false
            }
            MotionEvent.ACTION_UP -> {
                val x = event.x
                val y = event.y
                val dt = event.eventTime - downTime
                val totalDx = (x - downX) / width.coerceAtLeast(1)
                val totalDy = (y - downY) / height.coerceAtLeast(1)
                if (!multiTouchOccurred) {
                    if (!moved && dt < 500L) {
                        val ndcX = (x / width.coerceAtLeast(1)) * 2f - 1f
                        val ndcY = 1f - (y / height.coerceAtLeast(1)) * 2f
                        inputListener.onTapNdc(ndcX, ndcY)
                    } else if (!state.movePageMode && (kotlin.math.abs(totalDx) > 0.12f || kotlin.math.abs(totalDy) > 0.12f)) {
                        inputListener.onSwipeNdc(totalDx, totalDy)
                    }
                }
                activePointers = 0
            }
            MotionEvent.ACTION_CANCEL -> {
                activePointers = 0
                multiTouchOccurred = false
            }
        }
        return true
    }

    private fun touchSlopScaled(): Float = 12f * resources.displayMetrics.density

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_MOVE) {
            val x = event.getAxisValue(MotionEvent.AXIS_X) + event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val y = event.getAxisValue(MotionEvent.AXIS_Y) + event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            if (kotlin.math.abs(x) > 0.15f || kotlin.math.abs(y) > 0.15f) {
                inputListener.onGamepadMove(x.coerceIn(-1f, 1f), y.coerceIn(-1f, 1f))
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_R1 -> {
                inputListener.onPageStep(1); true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_BUTTON_L1 -> {
                inputListener.onPageStep(-1); true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                inputListener.onTapNdc(0f, 0f); true
            }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_START -> {
                inputListener.onToggleMenu(); true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun min(a: Float, b: Float) = kotlin.math.min(a, b)
}
