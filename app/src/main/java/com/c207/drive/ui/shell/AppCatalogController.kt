package com.c207.drive.ui.shell

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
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
import com.c207.drive.R
import com.c207.drive.catalog.AppCategory
import com.c207.drive.catalog.AppDrawerCatalog
import com.c207.drive.catalog.AppSort
import com.c207.drive.catalog.CuratedAppEntry

/**
 * Owns `overlay_start_menu.xml` and `overlay_app_target_picker.xml`:
 * frequent/recent tabs, full catalog (`Избранные`/`Частые`/`Последние`/`А–Я`),
 * search, favorites pin toggle, launch inside VD zone, and explicit placement picker.
 */
class AppCatalogController(
    private val context: Context,
    root: View,
    private val pinnedProvider: () -> Set<String>,
    private val recentProvider: () -> List<String>,
    private val callbacks: Callbacks,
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
    private val catalogFilters: LinearLayout = root.findViewById(R.id.catalogFilters)
    private val catalogQuickGrid: LinearLayout = root.findViewById(R.id.catalogQuickGrid)
    private val catalogGrid: GridView = root.findViewById(R.id.catalogGrid)
    private val tvAppsEmpty: TextView = root.findViewById(R.id.tvAppsEmpty)
    private val btnAllApps: View = root.findViewById(R.id.btnAllApps)

    val appTargetPickerPanel: View = root.findViewById(R.id.appTargetPickerPanel)
    private val btnCloseAppTarget: View = root.findViewById(R.id.btnCloseAppTarget)
    private val tvTargetPickerPackage: TextView = root.findViewById(R.id.tvTargetPickerPackage)
    private val btnTargetLeftZone: Button = root.findViewById(R.id.btnTargetLeftZone)
    private val btnTargetRightZone: Button = root.findViewById(R.id.btnTargetRightZone)
    private val btnTargetFullscreen: Button = root.findViewById(R.id.btnTargetFullscreen)

    private var allItems: List<Item> = emptyList()
    private var useCounts: Map<String, Long> = emptyMap()
    private var activeFilter: CatalogFilter = CatalogFilter.FREQUENT
    private var expanded: Boolean = false
    private var pendingTargetPackage: String? = null
    private var searchQuery: String = ""

    private val listAdapter = CatalogRowAdapter(
        context,
        onLaunch = { callbacks.onLaunchInZone(it.entry.packageName) },
        onPlace = { callbacks.onOpenTargetPicker(it.entry.packageName, it.shortLabel) },
        onPin = { callbacks.onTogglePinned(it.entry.packageName) }
    )

    init {
        catalogGrid.adapter = listAdapter
        btnAllApps.setOnClickListener {
            expanded = true
            callbacks.onCatalogModeChanged(true)
            render()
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

    private fun setupFilterTabs() {
        catalogTabsRow.removeAllViews()
        listOf("Часто" to CatalogFilter.FREQUENT, "Недавние" to CatalogFilter.RECENT).forEach { (title, filter) ->
            catalogTabsRow.addView(makeTabButton(title) {
                activeFilter = filter
                render()
            })
        }
        catalogFilters.removeAllViews()
        listOf(
            "Избранные" to CatalogFilter.FAVORITES,
            "Частые" to CatalogFilter.FREQUENT,
            "Последние" to CatalogFilter.RECENT,
            "А–Я" to CatalogFilter.ALL
        ).forEach { (title, filter) ->
            catalogFilters.addView(makeTabButton(title) {
                activeFilter = filter
                render()
            })
        }
    }

    private fun makeTabButton(title: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = title
            isAllCaps = false
            textSize = 14f
            setTextColor(android.graphics.Color.parseColor("#F1EFEB"))
            setPadding(16, 0, 16, 0)
            minHeight = 0
            minimumHeight = 0
            gravity = android.view.Gravity.CENTER
            includeFontPadding = false
            setBackgroundResource(R.drawable.bg_tile_oem)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = 8
            }
            setOnClickListener { onClick() }
        }

    fun setExpanded(isExpanded: Boolean) {
        expanded = isExpanded
        etStartSearch.visibility = View.GONE
        render()
    }

    fun toggleSearchVisibility() {
        val next = if (etStartSearch.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        etStartSearch.visibility = next
        if (next == View.VISIBLE) {
            etStartSearch.requestFocus()
        } else {
            etStartSearch.setText("")
        }
    }

    fun bindTargetPicker(packageName: String, label: String) {
        pendingTargetPackage = packageName
        tvTargetPickerPackage.text = label.ifBlank { packageName }
    }

    fun reloadInstalledApps(counts: Map<String, Long> = emptyMap()) {
        useCounts = counts
        val pm = context.packageManager
        val pinned = pinnedProvider()
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = runCatching { pm.queryIntentActivities(intent, PackageManager.MATCH_ALL) }.getOrDefault(emptyList())
        allItems = activities
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                val act = ri.activityInfo?.name.orEmpty()
                if (pkg == context.packageName) return@mapNotNull null
                val rawLabel = runCatching { ri.loadLabel(pm)?.toString() }.getOrNull().orEmpty().ifBlank { pkg }
                val label = AppDrawerCatalog.displayLabel(pkg, rawLabel)
                val icon = runCatching { ri.loadIcon(pm) }.getOrNull()
                Item(
                    entry = CuratedAppEntry(pkg, act, label, AppCategory.ALL),
                    shortLabel = label,
                    icon = icon,
                    pinned = pkg in pinned
                )
            }
            .distinctBy { it.entry.packageName }
        render()
    }

    fun filterItems(source: List<Item> = allItems): List<Item> {
        val pinned = pinnedProvider()
        val recent = recentProvider()
        val query = searchQuery.trim().lowercase()
        val matching = source.filter { item ->
            val inQuery = query.isEmpty() ||
                item.shortLabel.lowercase().contains(query) ||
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
            counts = useCounts,
            defaults = listOf("ru.yandex.yandexnavi", "ru.yandex.music", "ru.dublgis.dgismobile")
        )
        return sorted.mapNotNull { byPkg[it.packageName] }
    }

    fun render() {
        val items = filterItems()
        val isEmpty = items.isEmpty()
        tvAppsEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
        catalogTabsRow.visibility = if (expanded) View.GONE else View.VISIBLE
        catalogFilters.visibility = if (expanded) View.VISIBLE else View.GONE
        btnAllApps.visibility = if (expanded) View.GONE else View.VISIBLE
        catalogQuickGrid.visibility = if (!expanded && !isEmpty) View.VISIBLE else View.GONE
        catalogGrid.visibility = if (expanded && !isEmpty) View.VISIBLE else View.GONE
        if (expanded) {
            listAdapter.submit(items)
        } else {
            renderQuickCards(items.take(9))
        }
    }

    private fun renderQuickCards(items: List<Item>) {
        catalogQuickGrid.removeAllViews()
        val inflater = LayoutInflater.from(context)
        items.chunked(3).forEach { rowItems ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply { bottomMargin = 10 }
            }
            for (i in 0 until 3) {
                val item = rowItems.getOrNull(i)
                if (item != null) {
                    val card = inflater.inflate(R.layout.item_catalog_card, row, false)
                    card.findViewById<ImageView?>(R.id.cardIcon)?.setImageDrawable(item.icon)
                    card.findViewById<TextView?>(R.id.cardName)?.text = item.shortLabel
                    card.setOnClickListener { callbacks.onLaunchInZone(item.entry.packageName) }
                    card.setOnLongClickListener {
                        callbacks.onOpenTargetPicker(item.entry.packageName, item.shortLabel)
                        true
                    }
                    card.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (i < 2) marginEnd = 10
                    }
                    row.addView(card)
                } else {
                    row.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    })
                }
            }
            catalogQuickGrid.addView(row)
        }
    }

    private class CatalogCardAdapter(
        private val context: Context,
        private val onLaunch: (Item) -> Unit,
        private val onPlace: (Item) -> Unit,
    ) : BaseAdapter() {
        private var items: List<Item> = emptyList()
        fun submit(next: List<Item>) { items = next; notifyDataSetChanged() }
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Item = items[position]
        override fun getItemId(position: Int): Long = items[position].entry.packageName.hashCode().toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: LayoutInflater.from(context).inflate(R.layout.item_catalog_card, parent, false)
            val item = items[position]
            v.findViewById<ImageView?>(R.id.cardIcon)?.setImageDrawable(item.icon)
            v.findViewById<TextView?>(R.id.cardName)?.text = item.shortLabel
            v.setOnClickListener { onLaunch(item) }
            v.setOnLongClickListener { onPlace(item); true }
            return v
        }
    }

    private class CatalogRowAdapter(
        private val context: Context,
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
            val v = convertView ?: LayoutInflater.from(context).inflate(R.layout.row_app_catalog, parent, false)
            val item = items[position]
            v.findViewById<ImageView?>(R.id.appIcon)?.setImageDrawable(item.icon)
            v.findViewById<TextView?>(R.id.appName)?.text = item.shortLabel
            v.findViewById<TextView?>(R.id.appDestination)?.text = if (item.pinned) "★" else "☆"
            v.findViewById<View?>(R.id.appDestination)?.setOnClickListener { onPin(item) }
            v.findViewById<View?>(R.id.appLaunch)?.setOnClickListener { onLaunch(item) }
            v.findViewById<View?>(R.id.appPlace)?.setOnClickListener { onPlace(item) }
            v.setOnClickListener { onLaunch(item) }
            return v
        }
    }
}
