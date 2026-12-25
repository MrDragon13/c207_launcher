package com.c207.drive.windowing

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Hosts a hidden, trusted VirtualDisplay on which Yandex Music can be launched and kept
 * playing in the background. The display is backed by an [ImageReader] whose images are closed
 * immediately, so no Music frames are ever shown on screen.
 */
class WarmMusicDisplayHost(private val context: Context) {
    companion object {
        // Default matches the 70/30 media zone widget; MainActivity refines this from
        // the actual media zone surface before the first warm launch.
        const val WARM_WIDTH = 586
        const val WARM_HEIGHT = 756
        const val WARM_DENSITY_DPI = 300

        private const val TAG = "C207AutoStart"
        private const val DISPLAY_NAME = "C207_music_warm"
        private const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        private const val FLAG_TRUSTED = 1 shl 10
    }

    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var displayId = -1
    private var targetWidth = WARM_WIDTH
    private var targetHeight = WARM_HEIGHT
    private var targetDensityDpi = WARM_DENSITY_DPI

    /** Sets the launch size to the visible media-zone surface before the warm display exists. */
    fun setTargetSize(width: Int, height: Int, densityDpi: Int) {
        if (virtualDisplay != null) return
        if (width <= 0 || height <= 0 || densityDpi <= 0) return
        targetWidth = width
        targetHeight = height
        targetDensityDpi = densityDpi
    }

    /**
     * Ensures the warm VirtualDisplay exists and launches [packageName] on it, moving an
     * existing task first when one is already running. Returns true when startActivity succeeded.
     */
    fun ensureLaunched(packageName: String): Boolean {
        if (virtualDisplay == null) {
            val reader = runCatching {
                ImageReader.newInstance(targetWidth, targetHeight, PixelFormat.RGBA_8888, 2)
            }.onFailure {
                Log.w(TAG, "WarmMusic ImageReader failed: ${it.javaClass.simpleName}")
            }.getOrNull() ?: return false
            reader.setOnImageAvailableListener({ r ->
                runCatching { r.acquireLatestImage()?.close() }
            }, mainHandler)
            val vd = runCatching {
                displayManager.createVirtualDisplay(
                    DISPLAY_NAME,
                    targetWidth,
                    targetHeight,
                    targetDensityDpi,
                    reader.surface,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                        FLAG_DESTROY_CONTENT_ON_REMOVAL or
                        FLAG_TRUSTED
                )
            }.onFailure {
                Log.w(TAG, "WarmMusic display failed: ${it.javaClass.simpleName}")
            }.getOrNull()
            if (vd == null) {
                runCatching { reader.close() }
                return false
            }
            imageReader = reader
            virtualDisplay = vd
            displayId = vd.display.displayId
            runCatching {
                vd.javaClass.getMethod("setDisplayState", Boolean::class.javaPrimitiveType).invoke(vd, true)
            }.onFailure {
                Log.w(TAG, "WarmMusic display state: ${it.javaClass.simpleName}")
            }
        }

        val vdId = displayId
        if (vdId <= 0) return false
        TaskDisplayMover.moveExistingTaskToDisplay(packageName, vdId)
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val options = ActivityOptions.makeBasic()
        options.launchDisplayId = vdId
        // Always launch VirtualDisplay apps in FULLSCREEN mode (1) so stale freeform
        // caption bars (← / □ / ×) never appear inside VirtualDisplay surfaces.
        runCatching {
            options.javaClass.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(options, 1)
        }
        return runCatching {
            context.startActivity(intent, options.toBundle())
            true
        }.onFailure {
            Log.w(TAG, "WarmMusic launch failed: ${it.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    /**
     * Moves the warm task for [packageName] to [targetDisplayId], e.g. display 0 before a
     * fullscreen launch from the launcher. Only tasks currently on the warm display are moved.
     */
    fun moveTaskToDisplay(packageName: String, targetDisplayId: Int): Boolean {
        val sourceDisplayId = displayId
        if (sourceDisplayId <= 0) return false
        return TaskDisplayMover.moveExistingTaskToDisplay(
            packageName,
            targetDisplayId,
            fromDisplayId = sourceDisplayId
        )
    }

    /** True while the warm VirtualDisplay exists and has a valid display ID. */
    fun isDisplayAlive(): Boolean = virtualDisplay != null && displayId > 0

    /** Releases the warm VirtualDisplay and its ImageReader surface. */
    fun release() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        displayId = -1
        runCatching { imageReader?.close() }
        imageReader = null
    }
}
