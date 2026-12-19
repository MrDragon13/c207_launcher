package com.c207.drive.vdlab

import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Isolated prototype for testing VirtualDisplay + SurfaceView app embedding
 * with UID 1000 (android.uid.system). Does not alter MainActivity or Freeform scenes.
 */
class VirtualDisplayLabActivity : Activity() {
    companion object {
        private const val FLAG_PUBLIC = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
        private const val FLAG_OWN_CONTENT_ONLY = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        private const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        private const val FLAG_TRUSTED = 1 shl 10
        private const val FLAG_OWN_FOCUS = 1 shl 14
        private const val INJECT_INPUT_EVENT_MODE_ASYNC = 0

        private const val PKG_YANDEX_NAVI = "ru.yandex.yandexnavi"
        private const val PKG_YANDEX_MUSIC = "ru.yandex.music"
        private const val PKG_SETTINGS = "com.android.settings"
    }

    private lateinit var displayManager: DisplayManager
    private var virtualDisplay: VirtualDisplay? = null
    private var currentDisplayId: Int = -1
    private var surfaceW = 0
    private var surfaceH = 0
    private lateinit var statusView: TextView
    private lateinit var surfaceView: SurfaceView

    private var touchInjectedCount = 0
    private var lastTouchError: String? = null
    private var currentFlagsDesc = ""

    private val setDisplayIdMethod by lazy {
        runCatching {
            InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
        }.getOrNull()
    }

    private val injectInputEventMethod by lazy {
        runCatching {
            val im = getSystemService(INPUT_SERVICE) as InputManager
            im to im.javaClass.getMethod(
                "injectInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
        }.getOrNull()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0F14"))
            setPadding(24, 126, 24, 24)
        }

        // Top control bar
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 16)
        }

        bar.addView(makeBtn("← Back VD") { sendKeyToVd(KeyEvent.KEYCODE_BACK) })
        bar.addView(makeBtn("Я.Навигатор") { launchPackage(PKG_YANDEX_NAVI) })
        bar.addView(makeBtn("Я.Музыка") { launchPackage(PKG_YANDEX_MUSIC) })
        bar.addView(makeBtn("Настройки") { launchPackage(PKG_SETTINGS) })
        bar.addView(makeBtn("Resize 70%") { resizeSurfaceFraction(0.7f) })
        bar.addView(makeBtn("Resize 100%") { resizeSurfaceFraction(1.0f) })
        bar.addView(makeBtn("Закрыть") { finish() })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#C4A77A"))
            textSize = 13f
            text = "VirtualDisplay Lab: ожидание Surface..."
            setPadding(8, 0, 8, 12)
        }
        root.addView(statusView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Embedded SurfaceView container with real rounded corners
        surfaceView = SurfaceView(this).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 26f)
                }
            }
            clipToOutline = true
            setOnTouchListener { _, event -> forwardTouch(event) }
        }

        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                surfaceW = width
                surfaceH = height
                ensureVirtualDisplay(holder, width, height)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                releaseVirtualDisplay()
            }
        })

        val surfaceParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        )
        root.addView(surfaceView, surfaceParams)
        setContentView(root)
    }

    private fun makeBtn(label: String, onClick: () -> Unit): Button {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#18202B"))
            cornerRadius = 14f
            setStroke(2, Color.parseColor("#2E3A4A"))
        }
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor("#EDF1F3"))
            textSize = 13f
            background = bg
            setPadding(24, 10, 24, 10)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = 12 }
            setOnClickListener { onClick() }
        }
    }

    private fun ensureVirtualDisplay(holder: SurfaceHolder, width: Int, height: Int) {
        val dpi = resources.displayMetrics.densityDpi
        val existing = virtualDisplay
        if (existing != null) {
            existing.surface = holder.surface
            runCatching { existing.resize(width, height, dpi) }
            updateStatus("VD resized")
            return
        }

        val fullFlags = FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or
            FLAG_DESTROY_CONTENT_ON_REMOVAL or FLAG_TRUSTED or FLAG_OWN_FOCUS
        val fallbackFlags = FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or
            FLAG_DESTROY_CONTENT_ON_REMOVAL or FLAG_TRUSTED
        val minFlags = FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY

        val attempts = listOf(
            "TRUSTED+OWN_FOCUS" to fullFlags,
            "TRUSTED" to fallbackFlags,
            "PUBLIC_ONLY" to minFlags
        )

        var lastErr: Throwable? = null
        for ((name, flags) in attempts) {
            val created = runCatching {
                displayManager.createVirtualDisplay(
                    "C207_VD_Lab",
                    width,
                    height,
                    dpi,
                    holder.surface,
                    flags
                )
            }
            if (created.isSuccess) {
                virtualDisplay = created.getOrNull()
                currentDisplayId = virtualDisplay?.display?.displayId ?: -1
                currentFlagsDesc = name
                updateStatus("Создан VD #$currentDisplayId ($width×$height @ ${dpi}dpi, $name)")
                return
            } else {
                lastErr = created.exceptionOrNull()
            }
        }
        updateStatus("ОШИБКА createVirtualDisplay: ${lastErr?.javaClass?.simpleName}: ${lastErr?.message}")
    }

    private fun launchPackage(packageName: String) {
        val did = currentDisplayId
        if (did <= 0) {
            updateStatus("VD ещё не создан (displayId=$did)")
            return
        }
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) {
            updateStatus("Пакет не установлен: $packageName")
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(did)
        val res = runCatching { startActivity(intent, opts.toBundle()) }
        if (res.isSuccess) {
            updateStatus("Запущен $packageName на VD #$did (${surfaceW}×${surfaceH})")
        } else {
            val e = res.exceptionOrNull()
            updateStatus("ОШИБКА запуска $packageName: ${e?.javaClass?.simpleName}: ${e?.message}")
        }
    }

    private fun forwardTouch(event: MotionEvent): Boolean {
        val did = currentDisplayId
        val setter = setDisplayIdMethod
        val injector = injectInputEventMethod
        if (did <= 0 || setter == null || injector == null) {
            lastTouchError = "inject_unavailable(did=$did, setter=${setter != null}, inj=${injector != null})"
            updateStatus("Touch skip: $lastTouchError")
            return false
        }
        val copy = MotionEvent.obtain(event)
        return try {
            setter.invoke(copy, did)
            val ok = injector.second.invoke(injector.first, copy, INJECT_INPUT_EVENT_MODE_ASYNC) as? Boolean ?: false
            touchInjectedCount++
            if (!ok) lastTouchError = "injectInputEvent returned false"
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_DOWN) {
                updateStatus("VD #$did | $currentFlagsDesc | touches=$touchInjectedCount | err=${lastTouchError ?: "none"}")
            }
            true
        } catch (t: Throwable) {
            lastTouchError = "${t.cause?.javaClass?.simpleName ?: t.javaClass.simpleName}: ${t.cause?.message ?: t.message}"
            updateStatus("Touch ERR: $lastTouchError")
            false
        } finally {
            copy.recycle()
        }
    }

    private fun sendKeyToVd(keyCode: Int) {
        val did = currentDisplayId
        val setter = setDisplayIdMethod
        val injector = injectInputEventMethod
        if (did <= 0 || setter == null || injector == null) {
            updateStatus("Key skip: inject unavailable")
            return
        }
        val now = SystemClock.uptimeMillis()
        runCatching {
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
            setter.invoke(down, did)
            setter.invoke(up, did)
            injector.second.invoke(injector.first, down, INJECT_INPUT_EVENT_MODE_ASYNC)
            injector.second.invoke(injector.first, up, INJECT_INPUT_EVENT_MODE_ASYNC)
            updateStatus("Отправлен Key($keyCode) в VD #$did")
        }.onFailure {
            updateStatus("Key ERR: ${it.cause?.message ?: it.message}")
        }
    }

    private fun resizeSurfaceFraction(fraction: Float) {
        val parent = surfaceView.parent as? View ?: return
        val targetW = (parent.width * fraction).toInt().coerceAtLeast(300)
        surfaceView.layoutParams = (surfaceView.layoutParams as LinearLayout.LayoutParams).apply {
            width = targetW
        }
        surfaceView.requestLayout()
    }

    private fun updateStatus(msg: String) {
        statusView.text = "VD Lab (UID ${android.os.Process.myUid()}) · $msg"
    }

    private fun releaseVirtualDisplay() {
        virtualDisplay?.release()
        virtualDisplay = null
        currentDisplayId = -1
    }

    override fun onDestroy() {
        releaseVirtualDisplay()
        super.onDestroy()
    }
}
