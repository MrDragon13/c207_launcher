package com.c207.drive.shell.v3

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.c207.drive.R
import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Symmetrical 2400x112px C207 Top Bar overlay covering the stock ZXW StatusBar
 * without causing 0 <-> 112px inset oscillation across freeform focus changes.
 */
class TopStatusBarOverlay(
    private val context: Context,
    private val onBrandClick: () -> Unit
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    private var rootView: View? = null
    private var attached = false
    private var enabled = true
    private var oemSuspended = false
    private var hostStopped = false

    private var tvClock: TextView? = null
    private var tvScene: TextView? = null
    private var tvSpeed: TextView? = null
    private var tvConn: TextView? = null
    private var vAmberLine: View? = null

    private val clockTicker = object : Runnable {
        override fun run() {
            updateClockAndConn()
            handler.postDelayed(this, 10_000L)
        }
    }

    @SuppressLint("InflateParams")
    fun attach(heightPx: Int = 112) {
        if (attached) return
        val view = LayoutInflater.from(context).inflate(R.layout.view_top_bar_v3, null)
        tvClock = view.findViewById(R.id.tvTopBarClock)
        tvScene = view.findViewById(R.id.tvTopBarScene)
        tvSpeed = view.findViewById(R.id.tvTopBarSpeed)
        tvConn = view.findViewById(R.id.tvTopBarConn)
        vAmberLine = view.findViewById(R.id.vTopBarAmberLine)

        view.findViewById<View>(R.id.topBarBrand).setOnClickListener { onBrandClick() }
        view.findViewById<View>(R.id.btnTopBarShade).setOnClickListener { expandSystemShade() }
        view.findViewById<View>(R.id.topBarClockContainer).setOnClickListener { expandSystemShade() }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            heightPx,
            2024, // TYPE_NAVIGATION_BAR_PANEL: sits above TYPE_STATUS_BAR for system UID 1000
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            title = "C207TopBar"
        }

        val ok = runCatching {
            wm.addView(view, lp)
            true
        }.getOrElse {
            lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            runCatching {
                wm.addView(view, lp)
                true
            }.getOrDefault(false)
        }

        if (ok) {
            rootView = view
            attached = true
            updateClockAndConn()
            handler.postDelayed(clockTicker, 10_000L)
            syncVisibility()
        }
    }

    fun setEnabled(enable: Boolean) {
        enabled = enable
        syncVisibility()
    }

    fun isEnabled(): Boolean = enabled

    fun setOemSuspended(suspended: Boolean) {
        oemSuspended = suspended
        syncVisibility()
    }

    fun setHostStopped(stopped: Boolean) {
        hostStopped = stopped
        syncVisibility()
    }

    fun updateSceneTitle(title: String) {
        tvScene?.text = title.uppercase()
    }

    fun updateAccentColor(color: Int) {
        vAmberLine?.setBackgroundColor(color)
    }

    fun updateVehicleState(vs: VehicleState) {
        val spd = if (vs.speedKmh.value != null && vs.speedKmh.quality != SignalQuality.UNAVAILABLE) {
            "${vs.speedKmh.value} км/ч"
        } else {
            "— км/ч"
        }
        tvSpeed?.text = spd
    }

    private fun syncVisibility() {
        val v = rootView ?: return
        val show = enabled && !oemSuspended && !hostStopped
        v.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun updateClockAndConn() {
        tvClock?.text = timeFmt.format(Date())
        tvConn?.text = queryNetworkLabel()
    }

    private fun queryNetworkLabel(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "—"
        val net = cm.activeNetwork ?: return "Офлайн"
        val caps = cm.getNetworkCapabilities(net) ?: return "Офлайн"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "LTE"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETH"
            else -> "Сеть"
        }
    }

    @SuppressLint("WrongConstant")
    private fun expandSystemShade() {
        runCatching {
            val sbm = context.getSystemService("statusbar") ?: return
            val cls = Class.forName("android.app.StatusBarManager")
            cls.getMethod("expandNotificationsPanel").invoke(sbm)
        }
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        val v = rootView
        if (v != null && attached) {
            runCatching { wm.removeViewImmediate(v) }
            attached = false
        }
        rootView = null
    }
}
