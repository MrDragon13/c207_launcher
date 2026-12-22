package com.c207.drive.catalog

import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.c207.drive.R

/** Keeps Classic's metrics and the same focusable views when restyling Modern. */
internal class CatalogPresentation(private val panel: View) {
    private val search = panel.findViewById<TextView>(R.id.etStartSearch)
    private val footer = panel.findViewById<TextView>(R.id.btnAllApps)
    private val metrics = listOf(
        panel to (1650 to 730)
    ).map { (view, size) -> Metrics(view, size.first, size.second) }
    private val originalPadding = panel.paddingLeft
    private val originalElevation = panel.elevation
    private val originalLabelSizes = listOf(search, footer).associateWith { it.textSize }
    private val originalFooterPadding = footer.compoundDrawablePadding
    private val originalSearchPadding = search.compoundDrawablePadding

    fun apply(modern: Boolean, accent: Int, secondary: Int) {
        metrics.forEach { it.apply(modern) }
        val padding = if (modern) 34 else originalPadding
        panel.setPadding(padding, padding, padding, padding)
        panel.elevation = if (modern) 18f else originalElevation
        val modernSizes = listOf(14f, 15f)
        listOf(search, footer).forEachIndexed { index, view ->
            if (modern) view.setTextSize(TypedValue.COMPLEX_UNIT_SP, modernSizes[index])
            else view.setTextSize(TypedValue.COMPLEX_UNIT_PX, originalLabelSizes.getValue(view))
        }
        search.compoundDrawablePadding = if (modern) 15 else originalSearchPadding
        footer.compoundDrawablePadding = if (modern) 17 else originalFooterPadding
        search.setCompoundDrawablesRelative(if (modern) icon(R.drawable.ic_catalog_search, secondary) else null,
            null, null, null)
        footer.setCompoundDrawablesRelative(
            if (modern) icon(R.drawable.ic_start_grid, accent) else null, null,
            if (modern) icon(R.drawable.ic_catalog_chevron, accent) else null, null
        )
    }

    private fun icon(resource: Int, tint: Int): Drawable? = panel.context.getDrawable(resource)?.mutate()?.apply {
        setTint(tint)
        setBounds(0, 0, 28, 28)
    }

    private class Metrics(private val view: View, private val width: Int?, private val height: Int?) {
        private val classic = view.layoutParams

        fun apply(modern: Boolean) {
            if (classic == null) return
            val current: ViewGroup.LayoutParams = view.layoutParams
            // The overlay host owns the current positioning and may have updated its margins.
            current.width = if (modern) width ?: classicWidth else classicWidth
            current.height = if (modern) height ?: classicHeight else classicHeight
            view.layoutParams = current
        }

        private val classicWidth = classic?.width ?: ViewGroup.LayoutParams.MATCH_PARENT
        private val classicHeight = classic?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
