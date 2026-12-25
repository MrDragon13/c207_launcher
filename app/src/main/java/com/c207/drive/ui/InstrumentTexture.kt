package com.c207.drive.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.c207.drive.R

/** Share one downsampled copy of the existing authored Champagne/graphite material. */
internal object InstrumentTexture {
    private var cached: Bitmap? = null

    @Synchronized fun get(resources: Resources): Bitmap = cached ?: requireNotNull(
        BitmapFactory.decodeResource(resources, R.drawable.modern_material_atlas,
            BitmapFactory.Options().apply { inSampleSize = 2 })
    ).also { cached = it }
}
