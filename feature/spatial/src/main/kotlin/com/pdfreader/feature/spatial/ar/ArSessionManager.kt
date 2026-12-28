package com.pdfreader.feature.spatial.ar

import android.app.Activity
import android.content.Context
import android.view.Surface
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import javax.inject.Inject
import javax.inject.Singleton

enum class ArAvailability { SUPPORTED, NEEDS_INSTALL, UNSUPPORTED, UNKNOWN }

data class ArSessionResult(val ok: Boolean, val message: String? = null)

/**
 * ARCore session lifecycle manager. All state transitions are explicit and idempotent so
 * pause/resume/disposal of the hosting Activity or GL surface never leaks a session. The
 * [Session] itself is created on the UI thread, camera texture binding and frame updates
 * happen on the GL thread, and pause/close are forwarded exactly once.
 */
@Singleton
class ArSessionManager @Inject constructor() {

    @Volatile var session: Session? = null
        private set

    @Volatile var lastError: String? = null
        private set

    @Volatile private var resumed = false

    fun availability(context: Context): ArAvailability {
        return try {
            when (ArCoreApk.getInstance().checkAvailability(context)) {
                ArCoreApk.Availability.SUPPORTED_INSTALLED -> ArAvailability.SUPPORTED
                ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED,
                ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD -> ArAvailability.NEEDS_INSTALL
                ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE -> ArAvailability.UNSUPPORTED
                else -> ArAvailability.UNKNOWN
            }
        } catch (t: Throwable) {
            ArAvailability.UNKNOWN
        }
    }

    /** Requests ARCore installation through the platform/Play Store flow. Returns true if installed. */
    fun requestInstall(activity: Activity): Boolean {
        return try {
            val status = ArCoreApk.getInstance().requestInstall(activity, true)
            status == ArCoreApk.InstallStatus.INSTALLED
        } catch (e: UnavailableUserDeclinedInstallationException) {
            lastError = "ARCore installation was declined."
            false
        } catch (e: UnavailableDeviceNotCompatibleException) {
            lastError = "This device is not compatible with ARCore."
            false
        } catch (t: Throwable) {
            lastError = "ARCore is not available: ${t.message ?: "unknown error"}"
            false
        }
    }

    fun ensureSession(context: Context): ArSessionResult {
        session?.let { return ArSessionResult(true) }
        return try {
            val newSession = Session(context.applicationContext)
            val config = Config(newSession).apply {
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                lightEstimationMode = Config.LightEstimationMode.DISABLED
                focusMode = Config.FocusMode.AUTO
            }
            newSession.configure(config)
            session = newSession
            lastError = null
            ArSessionResult(true)
        } catch (e: UnavailableArcoreNotInstalledException) {
            lastError = "ARCore is not installed. Install ARCore from the Play Store or use virtual immersive reading."
            ArSessionResult(false, lastError)
        } catch (e: UnavailableApkTooOldException) {
            lastError = "The installed ARCore version is too old. Update ARCore or use virtual immersive reading."
            ArSessionResult(false, lastError)
        } catch (e: UnavailableSdkTooOldException) {
            lastError = "This ARCore SDK version is not supported on the device."
            ArSessionResult(false, lastError)
        } catch (e: UnavailableDeviceNotCompatibleException) {
            lastError = "This device does not support ARCore. Use virtual immersive reading instead."
            ArSessionResult(false, lastError)
        } catch (e: Throwable) {
            lastError = "ARCore could not start: ${e.message ?: "unknown error"}"
            ArSessionResult(false, lastError)
        }
    }

    fun bindCameraTexture(textureId: Int) {
        runCatching { session?.setCameraTextureName(textureId) }
    }

    fun updateDisplayGeometry(width: Int, height: Int, rotationDegrees: Int) {
        if (width <= 0 || height <= 0) return
        runCatching { session?.setDisplayGeometry(rotationDegrees, width, height) }
    }

    fun resume(): ArSessionResult {
        val s = session ?: return ArSessionResult(false, lastError ?: "AR session is not created.")
        if (resumed) return ArSessionResult(true)
        return try {
            s.resume()
            resumed = true
            lastError = null
            ArSessionResult(true)
        } catch (e: CameraNotAvailableException) {
            lastError = "The camera is not available. Close other camera apps and try again."
            ArSessionResult(false, lastError)
        } catch (e: Throwable) {
            lastError = "AR session could not resume: ${e.message ?: "unknown error"}"
            ArSessionResult(false, lastError)
        }
    }

    fun pause() {
        val s = session ?: return
        if (!resumed) return
        runCatching { s.pause() }
        resumed = false
    }

    fun updateFrame(): Frame? {
        if (!resumed) return null
        val s = session ?: return null
        return try {
            s.update()
        } catch (e: CameraNotAvailableException) {
            lastError = "Camera became unavailable."
            null
        } catch (e: Throwable) {
            lastError = "AR frame update failed: ${e.message ?: "unknown error"}"
            null
        }
    }

    fun close() {
        val s = session ?: return
        runCatching { if (resumed) s.pause() }
        resumed = false
        runCatching { s.close() }
        session = null
    }

    companion object {
        fun rotationDegrees(context: Context): Int {
            val rotation = runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    context.display?.rotation ?: Surface.ROTATION_0
                } else {
                    @Suppress("DEPRECATION")
                    (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
                        .defaultDisplay.rotation
                }
            }.getOrDefault(Surface.ROTATION_0)
            return when (rotation) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
        }
    }
}
