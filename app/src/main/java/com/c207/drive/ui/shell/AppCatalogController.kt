package com.c207.drive.ui.shell

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.*
import com.c207.drive.R
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.FullCatalogTab
import com.c207.drive.catalog.AppCategory
import com.c207.drive.catalog.AppDrawerCatalog
import com.c207.drive.catalog.AppSort
import com.c207.drive.catalog.CuratedAppEntry
import com.c207.drive.catalog.RawAppInfo
import com.c207.drive.ui.theme.CockpitThemeEngine

/**
 * 1:1 port of `main` (`8b17617`) app catalog inside `overlay_start_menu.xml` & `overlay_app_target_picker.xml`:
 * - Compact mode: `catalogSort` (`Часто`/`Недавние`) + 3×3 `Button` glass tiles (`104×104` icon above label, no stars) + `catalogFooter`.
 * - Expanded mode: `catalogFilterBar`/`catalogFilters` (`Избранные`/`Частые`/`Последние`/`А–Я`) + 4-column `item_catalog_card.xml` grid with clickable `★`/`☆`.
 * - Panel dimensions (`1650×730`) are owned by `CatalogPresentation` inside `CockpitThemeEngine` — never overwritten here.
 */
class AppCatalogController(
    private val context: Context,
    root: View,
    private val pinnedProvider: () -> Set<String>,
    private val recentProvider: () -> List<String>,
    private val callbacks: Callbacks,
    private val useCountsProvider: () -> Map<String, Long> = { emptyMap() },
    private val themeEngine: CockpitThemeEngine? = null,
    private val settings: () -> DriveSettings = { DriveSettings() },
    private val scope: CoroutineScope? = null,
    private val saveTab: ((DriveSettings) -> DriveSettings) -> Unit = {},
) {
    interface Callbacks {
        fun onLaunchInZone(packageName: String, zoneId: String? = null)
        fun onLaunchFullscreen(packageName: String)
        fun onTogglePinned(packageName: String)
        fun onOpenTargetPicker(packageName: String, label: String)
        fun onCloseTargetPicker()
        fun onCatalogModeChanged(expanded: Boolean)
    }

    private enum class CatalogFilter { FAVORITES, FREQUENT, RECENT, ALL }

    data class Item(
        val entry: CuratedAppEntry,
        val shortLabel: String,
        val icon: Drawable?,
        val pinned: Boolean,
    )

    val startMenuPanel: View = root.findViewById(R.id.startMenuPanel)
    val etStartSearch: EditText = root.findViewById(R.id.etStartSearch)
    private val catalogTabsRow: LinearLayout = root.findViewById(R.id.catalogTabsRow)
    private val catalogFilterBar: View = root.findViewById(R.id.catalogFilterBar)
    private val catalogFilters: LinearLayout = root.findViewById(R.id.catalogFilters)
    private val catalogSort: LinearLayout = root.findViewById(R.id.catalogSort)
    private val catalogQuickGrid: LinearLayout = root.findViewById(R.id.catalogQuickGrid)
    private val catalogGrid: GridView = root.findViewById(R.id.catalogGrid)
    private val tvAppsEmpty: TextView = root.findViewById(R.id.tvAppsEmpty)
    private val catalogFooter: View = root.findViewById(R.id.catalogFooter)
    private val btnAllApps: Button = root.findViewById(R.id.btnAllApps)

    val appTargetPickerPanel: View = root.findViewById(R.id.appTargetPickerPanel)
    private val btnCloseAppTarget: View = root.findViewById(R.id.btnCloseAppTarget)
    private val tvTargetPickerPackage: TextView = root.findViewById(R.id.tvTargetPickerPackage)
    private val btnTargetLeftZone: Button = root.findViewById(R.id.btnTargetLeftZone)
    private val btnTargetRightZone: Button = root.findViewById(R.id.btnTargetRightZone)
    private val btnTargetFullscreen: Button = root.findViewById(R.id.btnTargetFullscreen)

    private var allItems: List<Item> = emptyList()
    private var activeFilter: CatalogFilter = CatalogFilter.FREQUENT
    private var expanded: Boolean = false
    private var assignMode: Boolean = false
    private var pendingTargetPackage: String? = null
    private var searchQuery: String = ""
    private val compactTabButtons = mutableListOf<Pair<CatalogFilter, Button>>()
    private val fullTabButtons = mutableListOf<Pair<CatalogFilter, Button>>()

    private val cardAdapter = CatalogCardAdapter(
        context,
        themeEngine = themeEngine,
        onLaunch = { onAppTap(it.entry.packageName) },
        onPlace = { callbacks.onOpenTargetPicker(it.entry.packageName, it.shortLabel) },
        onPin = { callbacks.onTogglePinned(it.entry.packageName) }
    )

    init {
        catalogGrid.adapter = cardAdapter
        btnAllApps.setOnClickListener {
            setExpanded(true)
            callbacks.onCatalogModeChanged(true)
        }
        etStartSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString().orEmpty()
                render()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        btnCloseAppTarget.setOnClickListener { callbacks.onCloseTargetPicker() }
        btnTargetLeftZone.setOnClickListener {
            pendingTargetPackage?.let { callbacks.onLaunchInZone(it, "nav") }
            callbacks.onCloseTargetPicker()
        }
        btnTargetRightZone.setOnClickListener {
            pendingTargetPackage?.let { callbacks.onLaunchInZone(it, "media") }
            callbacks.onCloseTargetPicker()
        }
        btnTargetFullscreen.setOnClickListener {
            pendingTargetPackage?.let { callbacks.onLaunchFullscreen(it) }
            callbacks.onCloseTargetPicker()
        }
        setupFilterTabs()
    }

    private fun selectFilter(filter: CatalogFilter) {
        activeFilter = filter
        val full = expanded
        saveTab { s ->
            if (full) s.copy(fullCatalogTab = when (filter) {
                CatalogFilter.ALL -> FullCatalogTab.ALPHA
                CatalogFilter.FAVORITES -> FullCatalogTab.FAV
                CatalogFilter.RECENT -> FullCatalogTab.RECENT
                CatalogFilter.FREQUENT -> FullCatalogTab.FREQ
            })
            else s.copy(catalogSort = if (filter == CatalogFilter.RECENT) AppSort.RECENT else AppSort.FREQUENT)
        }
        render()
    }

    private fun setupFilterTabs() {
        catalogSort.removeAllViews()
        compactTabButtons.clear()
        listOf("Часто" to CatalogFilter.FREQUENT, "Недавние" to CatalogFilter.RECENT).forEach { (title, filter) ->
            val btn = Button(context).apply {
                text = title
                isAllCaps = false
                textSize = 16f
                minimumHeight = 0
                includeFontPadding = false
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 0)
                setOnClickListener {
                    selectFilter(filter)
                }
            }
            compactTabButtons += filter to btn
            catalogSort.addView(btn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                setMargins(5, 4, 5, 4)
            })
        }

        catalogFilters.removeAllViews()
        fullTabButtons.clear()
        val tabs = listOf(
            "Избранные" to CatalogFilter.FAVORITES,
            "Частые" to CatalogFilter.FREQUENT,
            "Последние" to CatalogFilter.RECENT,
            "А–Я" to CatalogFilter.ALL
        )
        tabs.forEachIndexed { idx, (title, filter) ->
            val btn = Button(context).apply {
                text = title
                isAllCaps = false
                textSize = 14f
                minimumHeight = 0
                includeFontPadding = false
                gravity = Gravity.CENTER
                setPadding(28, 0, 28, 0)
                setOnClickListener {
                    selectFilter(filter)
                }
            }
            fullTabButtons += filter to btn
            catalogFilters.addView(btn, LinearLayout.LayoutParams(0, 48, 1f).apply {
                if (idx < tabs.lastIndex) marginEnd = 14
            })
        }
        updateTabHighlights()
    }

    fun refreshThemeStyles() {
        updateTabHighlights()
        render()
    }

    private fun updateTabHighlights() {
        compactTabButtons.forEach { (filter, btn) ->
            val selected = filter == activeFilter
            btn.isSelected = selected
            btn.setTextColor(context.getColor(if (selected) R.color.text_primary else R.color.text_secondary))
            if (themeEngine != null) {
                themeEngine.styleControl(btn, "catalogTab", R.drawable.bg_tile_oem)
            } else {
                btn.setBackgroundResource(if (selected) R.drawable.bg_pill_amber else R.drawable.bg_tile_oem)
            }
        }
        fullTabButtons.forEach { (filter, btn) ->
            val selected = filter == activeFilter
            btn.isSelected = selected
            val fallbackColor = context.getColor(if (selected) R.color.accent_amber else R.color.text_secondary)
            btn.setTextColor(themeEngine?.styledColor(if (selected) "accent" else "secondary", fallbackColor) ?: fallbackColor)
            if (themeEngine != null) {
                themeEngine.styleControl(btn, "catalogTab", R.drawable.bg_dock_item_v3)
            } else {
                btn.setBackgroundResource(if (selected) R.drawable.bg_pill_amber else R.drawable.bg_dock_item_v3)
            }
        }
    }

    fun setExpanded(isExpanded: Boolean) {
        expanded = isExpanded
        val s = settings()
        activeFilter = if (expanded) when (s.fullCatalogTab) {
            FullCatalogTab.ALPHA -> CatalogFilter.ALL
            FullCatalogTab.RECENT -> CatalogFilter.RECENT
            FullCatalogTab.FAV -> CatalogFilter.FAVORITES
            FullCatalogTab.FREQ -> CatalogFilter.FREQUENT
        } else if (s.catalogSort == AppSort.RECENT) CatalogFilter.RECENT else CatalogFilter.FREQUENT
        searchQuery = ""
        etStartSearch.setText("")
        etStartSearch.visibility = View.GONE
        render()
    }

    /**
     * Exact port of `8b17617` `handleCockpitBack` inside the catalog:
     * 1st Back closes search -> 2nd Back returns from expanded 4-col grid to compact 3x3 -> 3rd closes panel.
     */
    fun handleBackStep(zoneCatalog: Boolean = false): Boolean {
        if (etStartSearch.visibility == View.VISIBLE || searchQuery.isNotEmpty()) {
            searchQuery = ""
            etStartSearch.setText("")
            etStartSearch.visibility = View.GONE
            etStartSearch.clearFocus()
            render()
            return true
        }
        if (expanded && !zoneCatalog) {
            setExpanded(false)
            callbacks.onCatalogModeChanged(false)
            return true
        }
        return false
    }

    fun installedAppEntries(): List<CuratedAppEntry> = allItems.map { it.entry }

    fun setAssignMode(enabled: Boolean) {
        assignMode = enabled
    }

    internal fun onAppTap(packageName: String) {
        if (assignMode) callbacks.onLaunchInZone(packageName, null)
        else callbacks.onLaunchFullscreen(packageName)
    }

    fun toggleSearchVisibility() {
        val next = if (etStartSearch.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        etStartSearch.visibility = next
        if (next == View.VISIBLE) etStartSearch.requestFocus() else etStartSearch.setText("")
    }

    fun bindTargetPicker(packageName: String, label: String) {
        pendingTargetPackage = packageName
        tvTargetPickerPackage.text = label.ifBlank { packageName }
    }

    private var reload: Job? = null
    fun reloadInstalledApps() {
        val pinned = pinnedProvider()
        val showSystemApps = settings().showSystemApps
        reload?.cancel()
        if (scope == null) {
            allItems = queryApps(pinned, showSystemApps)
            render()
            return
        }
        reload = scope.launch {
            val result = withContext(Dispatchers.IO) { queryApps(pinned, showSystemApps) }
            allItems = result
            render()
        }
    }

    private fun queryApps(pinned: Set<String>, showSystemApps: Boolean): List<Item> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = runCatching { pm.queryIntentActivities(intent, PackageManager.MATCH_ALL) }.getOrDefault(emptyList())
        val raw = activities.mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            val act = ri.activityInfo?.name.orEmpty()
            val rawLabel = runCatching { ri.loadLabel(pm)?.toString() }.getOrNull().orEmpty().ifBlank { pkg }
            RawAppInfo(pkg, act, rawLabel)
        }
        return AppDrawerCatalog.curate(raw, showSystemApps = showSystemApps).map { entry ->
            val icon = runCatching { pm.getApplicationIcon(entry.packageName) }.getOrNull()
            Item(
                entry = entry,
                shortLabel = AppDrawerCatalog.shortLabel(entry.packageName, entry.displayLabel),
                icon = icon,
                pinned = entry.packageName in pinned
            )
        }
    }

    fun filterItems(source: List<Item> = allItems): List<Item> {
        val pinned = pinnedProvider()
        val recent = recentProvider()
        val query = searchQuery.trim().lowercase()
        val matching = source.filter { item ->
            val inQuery = query.isEmpty() ||
                item.shortLabel.lowercase().contains(query) ||
                item.entry.displayLabel.lowercase().contains(query) ||
                item.entry.packageName.lowercase().contains(query)
            val inTab = if (activeFilter == CatalogFilter.FAVORITES) item.entry.packageName in pinned else true
            inQuery && inTab
        }
        val sort = when (activeFilter) {
            CatalogFilter.RECENT -> AppSort.RECENT
            CatalogFilter.ALL -> AppSort.ALPHABET
            else -> AppSort.FREQUENT
        }
        val byPkg = matching.associateBy { it.entry.packageName }
        val sorted = AppDrawerCatalog.sortApps(
            apps = matching.map { it.entry },
            sort = sort,
            recent = recent,
            counts = useCountsProvider(),
            defaults = listOf("ru.yandex.yandexnavi", "ru.yandex.music", "ru.dublgis.dgismobile")
        )
        return sorted.mapNotNull { e ->
            byPkg[e.packageName]?.copy(pinned = e.packageName in pinned)
        }
    }

    fun render() {
        updateTabHighlights()
        val items = filterItems()
        val isEmpty = items.isEmpty()
        tvAppsEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
        catalogTabsRow.visibility = if (expanded) View.VISIBLE else View.GONE
        catalogFilterBar.visibility = if (expanded) View.VISIBLE else View.GONE
        catalogSort.visibility = if (expanded) View.GONE else View.VISIBLE
        catalogFooter.visibility = if (expanded) View.GONE else View.VISIBLE
        btnAllApps.visibility = if (expanded) View.GONE else View.VISIBLE
        catalogQuickGrid.visibility = if (!expanded && !isEmpty) View.VISIBLE else View.GONE
        catalogGrid.visibility = if (expanded && !isEmpty) View.VISIBLE else View.GONE
        if (expanded) {
            cardAdapter.submit(items)
        } else {
            renderQuickCatalog(items.take(9))
        }
    }

    private fun renderQuickCatalog(items: List<Item>) {
        catalogQuickGrid.removeAllViews()
        catalogQuickGrid.clipChildren = false
        val columns = 3
        val rowCount = ((items.size + columns - 1) / columns).coerceIn(1, 3)
        repeat(rowCount) { rowIndex ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
            }
            catalogQuickGrid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            repeat(columns) { column ->
                val item = items.getOrNull(rowIndex * columns + column)
                val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(5, 6, 5, 6)
                }
                if (item == null) {
                    row.addView(View(context), params)
                } else {
                    val icon = item.icon?.constantState?.newDrawable(context.resources)?.mutate() ?: item.icon?.mutate()
                    icon?.setBounds(0, 0, 104, 104)
                    val tile = Button(context).apply {
                        isAllCaps = false
                        text = item.shortLabel
                        tag = item.entry.packageName
                        contentDescription = "${item.entry.displayLabel} · открыть; удержание — выбрать зону"
                        textSize = 17f
                        gravity = Gravity.CENTER
                        minimumHeight = 0
                        includeFontPadding = false
                        setPadding(10, 8, 10, 6)
                        compoundDrawablePadding = 8
                        setCompoundDrawables(null, icon, null, null)
                        val fallbackText = context.getColor(R.color.text_primary)
                        setTextColor(themeEngine?.styledColor("primary", fallbackText) ?: fallbackText)
                        if (themeEngine != null) {
                            themeEngine.styleControl(this, "quickAction", R.drawable.bg_tile_oem)
                        } else {
                            setBackgroundResource(R.drawable.bg_tile_oem)
                        }
                        setOnClickListener { onAppTap(item.entry.packageName) }
                        setOnLongClickListener {
                            callbacks.onOpenTargetPicker(item.entry.packageName, item.shortLabel)
                            true
                        }
                    }
                    row.addView(tile, params)
                }
            }
        }
    }

    private class CatalogCardAdapter(
        private val context: Context,
        private val themeEngine: CockpitThemeEngine?,
        private val onLaunch: (Item) -> Unit,
        private val onPlace: (Item) -> Unit,
        private val onPin: (Item) -> Unit,
    ) : BaseAdapter() {
        private var items: List<Item> = emptyList()
        fun submit(next: List<Item>) { items = next; notifyDataSetChanged() }
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Item = items[position]
        override fun getItemId(position: Int): Long = items[position].entry.packageName.hashCode().toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val card = convertView ?: LayoutInflater.from(context).inflate(R.layout.item_catalog_card, parent, false)
            val item = items[position]
            card.tag = item.entry.packageName
            card.findViewById<ImageView>(R.id.cardIcon).setImageDrawable(item.icon)
            card.findViewById<TextView>(R.id.cardName).apply {
                text = item.shortLabel
                val fallbackText = context.getColor(R.color.text_primary)
                setTextColor(themeEngine?.styledColor("primary", fallbackText) ?: fallbackText)
            }
            card.findViewById<TextView>(R.id.cardPin).apply {
                text = if (item.pinned) "★" else "☆"
                setTextColor(context.getColor(if (item.pinned) R.color.accent_amber else R.color.text_secondary))
                contentDescription = if (item.pinned) "Убрать из избранного" else "В избранное"
                setOnClickListener { onPin(item) }
            }
            card.background = themeEngine?.styledSurface("catalogCard", null)
                ?: context.getDrawable(R.drawable.bg_tile_oem)
            card.setOnClickListener { onLaunch(item) }
            card.setOnLongClickListener { onPlace(item); true }
            return card
        }
    }
}
