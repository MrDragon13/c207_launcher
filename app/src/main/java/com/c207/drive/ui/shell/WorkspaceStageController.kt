package com.c207.drive.ui.shell

import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import com.c207.drive.R
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.media.MediaUiState
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.MiniCockpitWidgetView
import com.c207.drive.ui.art.CarRenderView
import com.c207.drive.ui.art.blurAlbumBackdrop
import com.c207.drive.vehicle.VehicleStatus
import com.c207.drive.vehicle.domain.VehicleSignalSemantics

/**
 * Owns the native workspace panels inside `workspaceLayer`:
 * - Navigation Standby (`view_navigation_standby.xml`)
 * - Media Companion (`view_media_companion.xml`)
 * - Zone 3 Mini Cockpit Card (`vehicleZoneCard` + `MiniCockpitWidgetView` + climate + C207 stage)
 */
class WorkspaceStageController(
    root: View,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onLaunchNavigatorInZone()
        fun onOpenNavigationZoneActions()
        fun onOpenMediaPlayer()
        fun onMediaPrev()
        fun onMediaPlayPause()
        fun onMediaNext()
        fun onMediaLike()
        fun onMediaDislike()
        fun onMediaSeekTo(progressFraction: Float)
        fun onOpenVehicleCenter()
        fun onOpenBoardJournalCurrent()
    }

    val leftZonePlaceholder: View = root.findViewById(R.id.leftZonePlaceholder)
    private val btnLaunchNavigator: Button = root.findViewById(R.id.btnLaunchNavigator)
    private val btnNavigationZoneActions: Button = root.findViewById(R.id.btnNavigationZoneActions)

    val musicCompanionPanel: View = root.findViewById(R.id.musicCompanionPanel)
    private val coverFrame: View = root.findViewById(R.id.coverFrame)
    private val ivCover: ImageView = root.findViewById(R.id.ivCover)
    private val ivModernAlbum: ImageView = root.findViewById(R.id.ivModernAlbum)
    private val ivMediaPlaceholder: ImageView = root.findViewById(R.id.ivMediaPlaceholder)
    private val ivMediaBackgroundTexture: ImageView = root.findViewById(R.id.ivMediaBackgroundTexture)
    private val tvTitle: TextView = root.findViewById(R.id.tvTitle)
    private val tvArtist: TextView = root.findViewById(R.id.tvArtist)
    private val seekTrack: SeekBar = root.findViewById(R.id.seekTrack)
    private val tvElapsed: TextView = root.findViewById(R.id.tvElapsed)
    private val tvDuration: TextView = root.findViewById(R.id.tvDuration)
    private val btnPrev: ImageButton = root.findViewById(R.id.btnPrev)
    private val btnPlayPause: ImageButton = root.findViewById(R.id.btnPlayPause)
    private val btnNext: ImageButton = root.findViewById(R.id.btnNext)
    private val btnLike: ImageButton = root.findViewById(R.id.btnLike)
    private val btnDislike: ImageButton = root.findViewById(R.id.btnDislike)

    val vehicleZoneCard: View = root.findViewById(R.id.vehicleZoneCard)
    val miniCockpitWidget: MiniCockpitWidgetView = root.findViewById(R.id.miniCockpitWidget)
    private val tvZone3EmptyStatus: TextView = root.findViewById(R.id.tvZone3EmptyStatus)
    private val zone3ClimateContainer: View = root.findViewById(R.id.zone3ClimateContainer)
    private val tvZone3ClimL: TextView = root.findViewById(R.id.tvZone3ClimL)
    private val tvZone3ClimR: TextView = root.findViewById(R.id.tvZone3ClimR)
    private val tvZone3ClimStatus: TextView = root.findViewById(R.id.tvZone3ClimStatus)
    private val pbZone3ClimFan: ProgressBar = root.findViewById(R.id.pbZone3ClimFan)
    private val ivZone3Car: CarRenderView = root.findViewById(R.id.ivZone3Car)
    private val tvZone3TripFooter: TextView = root.findViewById(R.id.tvZone3TripFooter)

    private var userSeeking = false

    init {
        btnLaunchNavigator.setOnClickListener { callbacks.onLaunchNavigatorInZone() }
        val amber = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#E0BD87"))
        seekTrack.progressTintList = amber
        seekTrack.thumbTintList = amber
        seekTrack.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#44FFFFFF"))
        btnNavigationZoneActions.setOnClickListener { callbacks.onOpenNavigationZoneActions() }
        coverFrame.setOnClickListener { callbacks.onOpenMediaPlayer() }
        btnPrev.setOnClickListener { callbacks.onMediaPrev() }
        btnPlayPause.setOnClickListener { callbacks.onMediaPlayPause() }
        btnNext.setOnClickListener { callbacks.onMediaNext() }
        btnLike.setOnClickListener { callbacks.onMediaLike() }
        btnDislike.setOnClickListener { callbacks.onMediaDislike() }
        vehicleZoneCard.setOnClickListener { callbacks.onOpenVehicleCenter() }
        tvZone3TripFooter.setOnClickListener { callbacks.onOpenBoardJournalCurrent() }
        seekTrack.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = Unit
            override fun onStartTrackingTouch(seekBar: SeekBar?) { userSeeking = true }
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                userSeeking = false
                val bar = seekBar ?: return
                callbacks.onMediaSeekTo(bar.progress.toFloat() / bar.max.coerceAtLeast(1))
            }
        })
    }

    fun layoutForProfile(
        profile: WorkspaceProfile,
        layout: DisplayLayoutSnapshot,
        showNavStandby: Boolean,
        navAppLabel: String = "Yandex Navi",
    ) {
        val rects = layout.zoneRects(profile)
        val zonesById = profile.zones.associateBy { it.id }
        val topOffset = layout.effectiveInsetTop

        leftZonePlaceholder.visibility = View.GONE
        musicCompanionPanel.visibility = View.GONE
        vehicleZoneCard.visibility = View.GONE

        for (r in rects) {
            val spec = zonesById[r.zoneId] ?: continue
            val localTop = (r.top - topOffset).coerceAtLeast(0)
            when (spec.content) {
                is ContentSpec.AndroidApp -> {
                    if (showNavStandby && spec.id == "nav") {
                        placeView(leftZonePlaceholder, r.left, localTop, r.widthPx, r.heightPx)
                        leftZonePlaceholder.visibility = View.VISIBLE
                        btnLaunchNavigator.text = btnLaunchNavigator.context.getString(
                            R.string.navigation_standby_open_app,
                            navAppLabel
                        )
                    }
                }
                is ContentSpec.MiniMedia -> {
                    placeView(musicCompanionPanel, r.left, localTop, r.widthPx, r.heightPx)
                    musicCompanionPanel.visibility = View.VISIBLE
                }
                is ContentSpec.VehicleWidget -> {
                    placeView(vehicleZoneCard, r.left, localTop, r.widthPx, r.heightPx)
                    vehicleZoneCard.visibility = View.VISIBLE
                }
                else -> Unit
            }
        }
    }

    private fun placeView(view: View, left: Int, top: Int, width: Int, height: Int) {
        val lp = (view.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(width, height)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = left
        lp.topMargin = top
        lp.width = width.coerceAtLeast(1)
        lp.height = height.coerceAtLeast(1)
        view.layoutParams = lp
    }

    fun renderMedia(state: MediaUiState, settings: DriveSettings, artwork: Bitmap? = state.cover) {
        tvTitle.text = state.title.ifBlank { "Нет активного трека" }
        tvArtist.text = state.subtitle.ifBlank { "Откройте Яндекс Музыку" }
        btnPlayPause.setImageResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        tvElapsed.text = state.elapsedLabel
        tvDuration.text = state.durationLabel
        if (!userSeeking) {
            seekTrack.progress = state.progressPermille.coerceIn(0, 1000)
        }
        ivMediaBackgroundTexture.visibility = if (settings.musicBackgroundTexture) View.VISIBLE else View.GONE
        if (artwork != null && settings.musicArtworkBackground) {
            val bg = if (settings.blurMusicArtwork) blurAlbumBackdrop(artwork) else artwork
            ivCover.setImageBitmap(bg)
            ivCover.visibility = View.VISIBLE
            ivMediaPlaceholder.visibility = View.GONE
        } else {
            ivCover.visibility = View.INVISIBLE
            ivMediaPlaceholder.visibility = if (artwork == null) View.VISIBLE else View.GONE
        }
        if (artwork != null && settings.showCenteredMusicArtwork) {
            ivModernAlbum.setImageBitmap(artwork)
            ivModernAlbum.visibility = View.VISIBLE
        } else {
            ivModernAlbum.visibility = View.GONE
        }
        btnLike.visibility = if (state.hasLike) View.VISIBLE else View.GONE
        btnDislike.visibility = if (state.hasDislike) View.VISIBLE else View.GONE
        btnLike.isSelected = state.likeSelected
        btnDislike.isSelected = state.dislikeSelected
    }

    fun renderVehicle(status: VehicleStatus, settings: DriveSettings) {
        val hasAny = status.speed != null || status.rpm != null || status.coolantTempC != null ||
            status.batteryVoltage != null || status.fuelPercent != null
        tvZone3EmptyStatus.visibility = if (hasAny) View.GONE else View.VISIBLE
        val fuelLiters = status.fuelLiters
        val fuelPct = status.fuelPercent ?: fuelLiters?.let { VehicleSignalSemantics.fuelPercentFromLiters(it) }
        miniCockpitWidget.updateState(
            MiniCockpitWidgetView.State(
                speedKmh = status.speed,
                rpm = status.rpm,
                gear = status.gearLabel ?: "—",
                coolantC = status.coolantTempC,
                outsideTempC = status.outsideTempC,
                batteryV = status.batteryVoltage,
                fuelPct = fuelPct,
                fuelLiters = fuelLiters,
                showFuelLiters = settings.showFuelLiters,
                rangeKm = status.rangeKm,
                isParked = status.gearLabel == "P" || status.parkGear == true,
                isFrost = (status.outsideTempC ?: 10f) <= 3f
            )
        )
        val hasClimate = status.climateTempDriverC != null || status.climateTempPassengerC != null || status.climateFanLevelCan1 != null
        zone3ClimateContainer.visibility = if (hasClimate) View.VISIBLE else View.GONE
        if (hasClimate) {
            tvZone3ClimL.text = status.climateTempDriverC?.let { "${it.toInt()}°" } ?: "--°"
            tvZone3ClimR.text = status.climateTempPassengerC?.let { "${it.toInt()}°" } ?: "--°"
            pbZone3ClimFan.progress = (status.climateFanLevelCan1 ?: 0).coerceIn(0, 5)
            tvZone3ClimStatus.text = when {
                status.climateAutoCan1 == true -> "КЛИМАТ · AUTO"
                status.climateFanAutoCan1 == true -> "КЛИМАТ · AUTO FAN"
                else -> "КЛИМАТ · CAN1"
            }
        }
    }

    fun getZone3CarView(): CarRenderView = ivZone3Car
}
