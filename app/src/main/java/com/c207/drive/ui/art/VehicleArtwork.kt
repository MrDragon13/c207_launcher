package com.c207.drive.ui.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import com.c207.drive.R
import com.c207.drive.vehicle.VehicleStatus
import java.util.concurrent.Executors
import kotlin.math.abs

/** Discrete appearance inputs. A change in RPM or temperature cannot schedule a render. */
internal data class VehicleAppearance(
    val position: Boolean = false,
    val daytime: Boolean = false,
    val low: Boolean = false,
    val high: Boolean = false,
    val left: Boolean = false,
    val right: Boolean = false,
    val driver: Boolean = false,
    val passenger: Boolean = false,
    val trunk: Boolean = false,
    val hood: Boolean = false,
    val mirrorsFolded: Boolean = false,
    val cabin: Boolean = false,
    val brake: Boolean = false,
    val reverse: Boolean = false,
    val rearFog: Boolean = false,
    val steering: Int = 0
) {
    fun layers(front: Boolean): List<String> = buildList {
        // Back-to-front: a near door may occlude the rear light and far door.
        if (trunk) add("trunk")
        if (front && passenger) add("passenger")
        if (hood) add("hood")
        if (cabin) add("cabin")
        if (driver) add("driver")
        if (mirrorsFolded && !driver && !passenger) add("mirrors_folded")
        if (front) when (steering) {
            -1 -> add("steer_right_large")
            1 -> add("steer_left_large")
        }
        if (position) {
            add("position")
            if (front && !driver) add("rear_position")
        }
        if (daytime) add("drl")
        if (high) {
            if (front) add("high_floor")
            add("high")
        } else if (low) {
            if (front) add("low_floor")
            add("low")
        }
        if (!front) {
            if (rearFog) add("rear_fog")
            when {
                brake && reverse -> add("brake_reverse")
                brake -> add("brake")
                reverse -> add("reverse")
            }
        }
        if (left) {
            add("turn_left")
            if (!front || !driver) add("turn_rear")
            if (!mirrorsFolded) {
                if (!driver) add("turn_mirror")
                else if (front) add("turn_mirror_open")
            }
        }
        if (front && right) add("turn_right")
    }

    /** A blink or discrete steering update should track the car immediately. */
    fun mechanicalOrLightChange(previous: VehicleAppearance): Boolean =
        copy(left = previous.left, right = previous.right, steering = previous.steering) != previous

    companion object {
        fun from(
            status: VehicleStatus,
            previousSteering: Int = 0,
            showSteering: Boolean = true,
            steeringThresholdDeg: Int = 15
        ): VehicleAppearance = VehicleAppearance(
            position = status.smallLight == true,
            low = status.lowBeam == true,
            high = status.highBeam == true,
            left = status.leftTurn == true,
            right = status.rightTurn == true,
            driver = status.driverDoorOpen == true,
            passenger = status.passengerDoorOpen == true,
            trunk = status.trunkOpen == true,
            hood = status.hoodOpen == true,
            mirrorsFolded = status.mirrorsFolded == true,
            brake = status.brakeActive == true,
            reverse = status.gearLabel == "R" && status.ignitionState != "OFF",
            rearFog = status.rearFogOn == true,
            steering = if (showSteering) steeringStep(status.steeringAngleDeg, previousSteering, steeringThresholdDeg) else 0
        )

        /** 3 discrete road-wheel states: full left (-1), straight (0), full right (+1).
         * Uses a small hysteresis band to prevent flickering near the configured threshold.
         */
        internal fun steeringStep(angle: Float?, previous: Int, thresholdDeg: Int = 15): Int {
            if (angle == null || !angle.isFinite()) return 0
            val enter = thresholdDeg.coerceIn(5, 60).toFloat()
            val exit = (enter - 3f).coerceAtLeast(2f)
            val direction = if (angle < 0) -1 else 1
            val magnitude = abs(angle)
            val sameDirActive = previous * direction > 0
            return if (magnitude >= enter || (sameDirActive && magnitude >= exit)) direction else 0
        }
    }
}

/**
 * Renders independently masked replacement regions over the registered A1 master.
 * The right half of each patch PNG contains its coverage mask. Alpha is replaced
 * as well as color, so opened panels can remove pixels and extend the silhouette.
 * Decode and composition run on one worker; both front views share one immutable bitmap.
 */
internal class VehicleArtworkRenderer(
    context: Context,
    private val onRendered: (Bitmap, Bitmap, Boolean) -> Unit
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val guard = Any()
    private var requested = VehicleAppearance()
    private var generation = 0L
    private var scheduled = false
    private var closed = false
    private var appeared: VehicleAppearance? = null
    private val front by lazy { Artwork(app, "front", R.drawable.modern_atlas_front_base) }
    private val side by lazy { Artwork(app, "side", R.drawable.modern_atlas_side_base) }

    fun update(status: VehicleStatus, showSteering: Boolean, steeringThresholdDeg: Int = 15) {
        synchronized(guard) {
            if (closed) return
            val next = VehicleAppearance.from(status, requested.steering, showSteering, steeringThresholdDeg)
            if (next == requested && generation > 0) return
            requested = next
            generation++
            if (scheduled) return
            scheduled = true
        }
        worker.execute { renderLatest() }
    }

    private fun renderLatest() {
        while (true) {
            val (state, ticket) = synchronized(guard) {
                if (closed) { scheduled = false; return }
                requested to generation
            }
            val images = runCatching {
                front.render(state.layers(true)) to side.render(state.layers(false))
            }.onFailure { Log.e("C207VehicleArt", "Vehicle artwork composition failed", it) }.getOrNull()
            val done = synchronized(guard) {
                if (closed) { scheduled = false; return }
                if (ticket == generation) {
                    scheduled = false
                    true
                } else false
            }
            if (!done) continue
            if (images != null) main.post {
                synchronized(guard) {
                    if (closed || ticket != generation) return@post
                }
                val animate = appeared?.let(state::mechanicalOrLightChange) == true
                appeared = state
                onRendered(images.first, images.second, animate)
            }
            return
        }
    }

    fun close() {
        synchronized(guard) { closed = true }
        main.removeCallbacksAndMessages(null)
        worker.shutdownNow()
    }

    private class Artwork(context: Context, private val name: String, resource: Int) {
        private val assets = context.assets
        private val base = requireNotNull(BitmapFactory.decodeResource(context.resources, resource))
        private val width = base.width
        private val height = base.height
        private val basePixels = IntArray(width * height).also { base.getPixels(it, 0, width, 0, 0, width, height) }
        private val entries = assets.open("vehicle_artwork/$name/patches.csv").bufferedReader().useLines { lines ->
            lines.filter(String::isNotBlank).associate { line ->
                val (key, x, y) = line.split(',')
                key to (x.toInt() to y.toInt())
            }
        }
        private val masks = HashMap<String, Patch>()
        // Front center and widget share this cache, so blinking doesn't allocate repeatedly.
        private val cache = LruCache<List<String>, Bitmap>(3)

        fun render(layers: List<String>): Bitmap {
            if (layers.isEmpty()) return base
            cache.get(layers)?.let { return it }
            val pixels = basePixels.clone()
            layers.forEach { key -> masks.getOrPut(key) { load(key) }.apply(pixels, width) }
            val result = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
            cache.put(layers, result)
            return result
        }

        private fun load(key: String): Patch {
            val (x, y) = requireNotNull(entries[key]) { "Missing $name patch $key" }
            val bitmap = assets.open("vehicle_artwork/$name/$key.png").use {
                requireNotNull(BitmapFactory.decodeStream(it))
            }
            val w = bitmap.width / 2
            val h = bitmap.height
            require(bitmap.width == 2 * w && x >= 0 && y >= 0 && x + w <= width && y + h <= height)
            val target = IntArray(w * h)
            val coverage = IntArray(w * h)
            bitmap.getPixels(target, 0, w, 0, 0, w, h)
            bitmap.getPixels(coverage, 0, w, w, 0, w, h)
            bitmap.recycle()
            return Patch(x, y, w, h, target, ByteArray(coverage.size) { (coverage[it] and 255).toByte() })
        }
    }

    private class Patch(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val target: IntArray,
        val mask: ByteArray
    ) {
        fun apply(pixels: IntArray, canvasWidth: Int) {
            for (row in 0 until height) {
                val start = row * width
                val destination = (y + row) * canvasWidth + x
                for (column in 0 until width) {
                    val i = start + column
                    val coverage = mask[i].toInt() and 255
                    if (coverage == 0) continue
                    val d = destination + column
                    pixels[d] = blend(pixels[d], target[i], coverage)
                }
            }
        }
    }

    companion object {
        /** Straight ARGB input, interpolation in premultiplied space. */
        internal fun blend(old: Int, next: Int, weight: Int): Int {
            if (weight == 0) return old
            if (weight == 255) return next
            val oldAlpha = (old ushr 24) * (255 - weight)
            val nextAlpha = (next ushr 24) * weight
            val total = oldAlpha + nextAlpha
            if (total == 0) return 0
            fun channel(shift: Int): Int =
                (((old ushr shift) and 255) * oldAlpha + ((next ushr shift) and 255) * nextAlpha + total / 2) / total
            return ((total + 127) / 255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }
    }
}
