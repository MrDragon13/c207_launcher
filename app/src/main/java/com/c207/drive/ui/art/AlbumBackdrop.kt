package com.c207.drive.ui.art

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.roundToInt

/** Prepares a small background bitmap once per source change. */
internal fun blurAlbumBackdrop(cover: Bitmap): Bitmap {
    val scale = 48f / maxOf(cover.width, cover.height)
    val width = (cover.width * scale).roundToInt().coerceAtLeast(1)
    val height = (cover.height * scale).roundToInt().coerceAtLeast(1)
    val thumbnail = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val source = if (cover.config == Bitmap.Config.HARDWARE) {
        cover.copy(Bitmap.Config.ARGB_8888, false) ?: return thumbnail
    } else cover
    Canvas(thumbnail).drawBitmap(source, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
    val pixels = IntArray(width * height)
    thumbnail.getPixels(pixels, 0, width, 0, 0, width, height)

    val horizontal = boxBlur(pixels, lineLength = width, lineCount = height, step = 1, lineStep = width)
    val blurred = boxBlur(horizontal, lineLength = height, lineCount = width, step = width, lineStep = 1)
    thumbnail.setPixels(blurred, 0, width, 0, 0, width, height)
    return thumbnail
}

private fun boxBlur(input: IntArray, lineLength: Int, lineCount: Int, step: Int, lineStep: Int): IntArray {
    val radius = 4
    val kernelSize = 2 * radius + 1
    val output = IntArray(input.size)
    for (line in 0 until lineCount) {
        val start = line * lineStep
        for (index in 0 until lineLength) {
            var alpha = 0
            var red = 0
            var green = 0
            var blue = 0
            for (offset in -radius..radius) {
                val pixel = input[start + (index + offset).coerceIn(0, lineLength - 1) * step]
                alpha += Color.alpha(pixel)
                red += Color.red(pixel)
                green += Color.green(pixel)
                blue += Color.blue(pixel)
            }
            output[start + index * step] = Color.argb(
                alpha / kernelSize, red / kernelSize, green / kernelSize, blue / kernelSize
            )
        }
    }
    return output
}
