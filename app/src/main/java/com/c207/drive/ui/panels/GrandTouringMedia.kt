package com.c207.drive.ui.panels

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.MarginLayoutParams
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.c207.drive.R

/** Adapts the native media controls to the width of their own scene zone. */
internal class GrandTouringMedia(root: View) {
    private val album = root.findViewById<View>(R.id.ivModernAlbum)
    private val note = root.findViewById<View>(R.id.ivMediaPlaceholder)
    private var hasCenter = false
    fun centerArtwork(enabled: Boolean) {
        if (hasCenter == enabled) return
        hasCenter = enabled
        layout()
    }
    val console: View = root.findViewById(R.id.mediaConsole)
    private val deck = root.findViewById<View>(R.id.mediaControlDeck)
    private val title = root.findViewById<TextView>(R.id.tvTitle)
    private val artist = root.findViewById<TextView>(R.id.tvArtist)
    private val seek = root.findViewById<SeekBar>(R.id.seekTrack)
    private val elapsed = root.findViewById<TextView>(R.id.tvElapsed)
    private val duration = root.findViewById<TextView>(R.id.tvDuration)
    private val play = root.findViewById<View>(R.id.btnPlayPause)
    private val skip = listOf(R.id.btnPrev, R.id.btnNext).map { root.findViewById<View>(it) }
    private val reactions = listOf(R.id.btnLike, R.id.btnDislike).map { root.findViewById<View>(it) }
    private val classicProgress = seek.progressDrawable
    private val classicThumb = seek.thumb
    private val classicTitle = title.textSize
    private val classicArtist = artist.textSize
    private val classicElapsed = elapsed.textSize
    private val classicSplitTrack = seek.splitTrack
    private var modern = false
    private var accent: Int? = null
    private var width = 0

    fun applyTheme(modern: Boolean, color: Int) {
        if (this.modern == modern && accent == color) return
        this.modern = modern
        accent = color
        seek.progressTintList = null
        seek.thumbTintList = null
        seek.progressDrawable = if (modern) progressRail(color) else classicProgress
        seek.thumb = if (modern) progressThumb(color) else classicThumb
        seek.splitTrack = !modern && classicSplitTrack
        if (!modern) {
            seek.progressTintList = ColorStateList.valueOf(color)
            seek.thumbTintList = ColorStateList.valueOf(color)
        }
        title.letterSpacing = if (modern) -0.025f else 0f
        title.setShadowLayer(if (modern) 5f else 0f, 0f, 2f, 0xB008090B.toInt())
        layout()
    }

    fun resize(width: Int) {
        if (width <= 0 || width == this.width) return
        this.width = width
        layout()
    }

    fun updateDuration(milliseconds: Long) {
        seek.isEnabled = milliseconds > 0
        val visibility = if (modern && !seek.isEnabled) View.INVISIBLE else View.VISIBLE
        seek.visibility = visibility
        elapsed.visibility = visibility
        duration.visibility = visibility
    }

    private fun layout() {
        if (width <= 0) return
        val dimensions = when {
            !modern -> Dimensions(28, 22, 102, 100, 88, 72, 14, 12, 12, classicTitle, classicArtist, classicElapsed)
            width <= 520 -> Dimensions(20, 19, 102, 78, 62, 64, 16, 22, 20, 33f, 21f, 18f)
            width <= 760 -> Dimensions(29, 23, 134, 104, 76, 78, 25, 28, 23, 44f, 26f, 21f)
            else -> Dimensions(36, 26, 148, 116, 88, 90, 35, 31, 26, 52f, 29f, 23f)
        }
        val wide = modern && width >= 1120 && (hasCenter || note.visibility == View.VISIBLE)
        val artSize = if (wide) (width * .36f).toInt().coerceAtMost(568) else 280
        val deckWidth = if (wide) (width - artSize - 68).coerceAtMost(1100) else width.coerceAtMost(if (modern) 1040 else 880)
        val inset = (width - artSize - deckWidth) / 2
        deck.layoutParams = (deck.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
            width = deckWidth
            gravity = if (wide) Gravity.CENTER_VERTICAL or Gravity.END else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            marginEnd = if (wide) inset else 0
        }
        for (face in listOf(album, note)) {
            face.layoutParams = (face.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
                width = if (face === album) artSize else if (wide) 198 else 120
                height = width
                gravity = if (wide) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.TOP or Gravity.CENTER_HORIZONTAL
                marginStart = if (wide) inset + (artSize - width) / 2 else 0
                topMargin = if (wide) 0 else if (face === album) 48 else 147
            }
        }
        deck.setPadding(dimensions.inset, 0, dimensions.inset, dimensions.bottom)
        console.layoutParams = (console.layoutParams as MarginLayoutParams).apply {
            height = dimensions.console
            topMargin = dimensions.consoleTop
        }
        val reactionInset = if (modern) 15 else 0
        console.setPadding(reactionInset, 0, reactionInset, 0)
        console.elevation = if (modern) 8f else 0f
        play.layoutParams = (play.layoutParams as MarginLayoutParams).apply {
            width = dimensions.play
            height = dimensions.play
            marginStart = dimensions.playGap
            marginEnd = dimensions.playGap
        }
        for (button in skip + reactions) {
            val width = if (button in reactions) dimensions.reaction else dimensions.skip
            val height = if (modern) width else 88
            button.layoutParams = button.layoutParams.apply { this.width = width; this.height = height }
        }
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, dimensions.title)
        artist.setTextSize(TypedValue.COMPLEX_UNIT_PX, dimensions.artist)
        elapsed.setTextSize(TypedValue.COMPLEX_UNIT_PX, dimensions.time)
        duration.setTextSize(TypedValue.COMPLEX_UNIT_PX, dimensions.time)
        if (modern) {
            title.setTextColor(0xFFF4F0E9.toInt())
            artist.setTextColor(0xFFC7C0B5.toInt())
            elapsed.setTextColor(0xFFD6CEC1.toInt())
            duration.setTextColor(0xFFD6CEC1.toInt())
        }
        seek.setPadding(if (modern) 9 else 0, 0, if (modern) 9 else 0, 0)
        seek.layoutParams = (seek.layoutParams as MarginLayoutParams).apply { topMargin = dimensions.railTop }
    }

    private data class Dimensions(
        val inset: Int, val bottom: Int, val console: Int, val play: Int, val skip: Int, val reaction: Int,
        val playGap: Int, val consoleTop: Int, val railTop: Int, val title: Float, val artist: Float, val time: Float
    )

    private fun progressRail(color: Int): Drawable {
        val base = GradientDrawable().apply {
            cornerRadius = 4f
            setColor(0x52EAE6E0)
        }
        val fill = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(
            ColorUtils.blendARGB(color, Color.BLACK, 0.18f),
            ColorUtils.blendARGB(color, Color.WHITE, 0.47f)
        )).apply { cornerRadius = 4f }
        return LayerDrawable(arrayOf(base, ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL))).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
            for (index in 0..1) {
                setLayerHeight(index, 5)
                setLayerGravity(index, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
            }
        }
    }

    private fun progressThumb(color: Int): Drawable = StateListDrawable().apply {
        val thumb = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            ColorUtils.blendARGB(color, Color.WHITE, 0.55f), color,
            ColorUtils.blendARGB(color, Color.BLACK, 0.30f)
        )).apply {
            shape = GradientDrawable.OVAL
            setSize(20, 20)
            setStroke(1, ColorUtils.blendARGB(color, Color.WHITE, 0.35f))
        }
        addState(intArrayOf(android.R.attr.state_enabled), thumb)
        addState(intArrayOf(), GradientDrawable().apply { setColor(Color.TRANSPARENT); setSize(20, 20) })
    }
}
