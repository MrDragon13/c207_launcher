package com.c207.drive.ui.panels

import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.c207.drive.R

/** Changes layout without replacing any interactive view or its focus identity. */
internal class SecondaryPanels(root: View) {
    private val studio = root.findViewById<LinearLayout>(R.id.workspaceStudioPanel)
    private val studioChildren = studio?.let { (0 until it.childCount).map(it::getChildAt) }.orEmpty()
    private val studioApps = root.findViewById<View>(R.id.studioAppChoices)
    private val preview = root.findViewById<View>(R.id.studioPreviewBar)
    private val statusDot = root.findViewById<View>(R.id.viewContextDot)
    private val statusTitle = root.findViewById<TextView>(R.id.tvContextTitle)
    private val statusSubtitle = root.findViewById<TextView>(R.id.tvContextSubtitle)
    private val statusCopy = root.findViewById<LinearLayout>(R.id.dockStatusCopy)
    private val statusChevron = root.findViewById<View>(R.id.dockStatusChevron)
    private val mediaDivider = root.findViewById<View>(R.id.dockMediaDivider)
    private val mediaPlay = root.findViewById<View>(R.id.btnDockPlayPause)
    private val statusCapsule = root.findViewById<View>(R.id.dockStatusCapsule)

    private val icons = mapOf(
        R.id.btnChooseHomeApp to R.drawable.ic_start_grid,
        R.id.btnOpenSceneEditorFromSettings to R.drawable.ic_profiles,
        R.id.btnStudioNavApp to R.drawable.ic_map,
        R.id.btnStudioMediaApp to R.drawable.ic_music_note,
        R.id.btnTargetLeftZone to R.drawable.ic_profiles,
        R.id.btnTargetRightZone to R.drawable.ic_profiles,
        R.id.btnTargetFullscreen to R.drawable.ic_catalog_chevron,
        R.id.btnZonePresentation to R.drawable.ic_profiles,
        R.id.btnZoneChooseApp to R.drawable.ic_start_grid,
        R.id.btnZoneSwapFirst to R.drawable.ic_catalog_chevron,
        R.id.btnZoneSwapSecond to R.drawable.ic_catalog_chevron
    ).mapNotNull { (id, icon) ->
        root.findViewById<TextView>(id)?.let { Icon(it, icon, it.compoundDrawablePadding, it.gravity) }
    }

    fun apply(modern: Boolean, accent: Int) {
        if (studio != null && studioApps != null && preview != null) {
            if (modern) {
                val children = studioChildren.filter { it !== studioApps }.toMutableList()
                children.add(children.indexOf(preview).coerceAtLeast(0), studioApps)
                reorder(studio, children)
            } else reorder(studio, studioChildren)
        }
        for (icon in icons) {
            icon.view.compoundDrawablePadding = if (modern) 14 else icon.padding
            icon.view.gravity = if (modern) Gravity.CENTER_VERTICAL or Gravity.START else icon.gravity
            icon.view.setCompoundDrawablesRelative(
                if (modern) drawable(icon.view, icon.resource, accent) else null, null, null, null
            )
        }
        mediaDivider?.visibility = if (modern && mediaPlay?.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        statusChevron?.visibility = if (modern && statusCapsule?.isClickable == true) View.VISIBLE else View.GONE
        val title = statusTitle
        val subtitle = statusSubtitle
        val copy = statusCopy
        if (title != null && subtitle != null && copy != null) {
            copy.orientation = if (modern) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            val titleParams = title.layoutParams as LinearLayout.LayoutParams
            titleParams.width = if (modern) ViewGroup.LayoutParams.MATCH_PARENT else 0
            titleParams.weight = if (modern) 0f else 1f
            title.layoutParams = titleParams
            val subtitleParams = subtitle.layoutParams as LinearLayout.LayoutParams
            subtitleParams.width = if (modern) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            subtitle.layoutParams = subtitleParams
            if (statusDot != null) {
                statusDot.layoutParams = statusDot.layoutParams.apply {
                    width = if (modern) 16 else 12
                    height = width
                }
            }
        }
    }

    private fun reorder(parent: ViewGroup, children: List<View>) {
        if (children.indices.all { parent.getChildAt(it) === children[it] }) return
        children.forEach(parent::bringChildToFront)
        parent.requestLayout()
    }

    private fun drawable(view: View, resource: Int, color: Int): Drawable? =
        view.context.getDrawable(resource)?.mutate()?.apply {
            setTint(color)
            setBounds(0, 0, 26, 26)
        }

    private data class Icon(val view: TextView, val resource: Int, val padding: Int, val gravity: Int)
}
