package com.c207.drive.media

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

data class MediaUiState(
    val activePackage: String? = null,
    val title: String = "Нет активного трека",
    val subtitle: String = "Яндекс Музыка не активна",
    val cover: Bitmap? = null,
    val isPlaying: Boolean = false,
    val progressPermille: Int = 0,
    val elapsedLabel: String = "00:00",
    val durationLabel: String = "00:00",
    val durationMs: Long = 0L,
    val hasLike: Boolean = false,
    val hasDislike: Boolean = false,
    val likeSelected: Boolean = false,
    val dislikeSelected: Boolean = false,
    val missingListenerPermission: Boolean = false
)

class MediaSessionController(
    private val context: Context,
    private val onStateChanged: (MediaUiState) -> Unit,
    private val onUserPaused: () -> Unit = {},
    private val onPlaybackStarted: () -> Unit = {},
    isPauseExempt: () -> Boolean = { false }
) {
    private val sessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val listenerComponent = ComponentName(context, MusicNotificationListener::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val wakePlanner = MediaWakePlanner()
    private val wakeTimeout = Runnable { executeWakeActions(wakePlanner.onTimeout()) }
    private val playbackTracker = PlaybackTransitionTracker(isPauseExempt)

    private var activeController: MediaController? = null
    private var cachedMetadata: MediaMetadata? = null
    private var cachedPlaybackState: PlaybackState? = null
    private var likeAction: PlaybackState.CustomAction? = null
    private var dislikeAction: PlaybackState.CustomAction? = null
    private var listenerGranted = false

    private val progressRunnable = Runnable(::emitState)

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        executeWakeActions(wakePlanner.onSessionsChanged(list.orEmpty().map { it.packageName }))
        bindBestController(list)
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            cachedMetadata = metadata
            emitState()
        }
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            handlePlaybackState(state)
            emitState()
        }
        override fun onSessionDestroyed() {
            detachController()
            onStateChanged(MediaUiState(subtitle = "Сессия завершена"))
        }
    }

    fun start() {
        try {
            sessionManager.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent)
            listenerGranted = true
            bindBestController(sessionManager.getActiveSessions(listenerComponent))
        } catch (_: SecurityException) {
            listenerGranted = false
            onStateChanged(MediaUiState(subtitle = "Включите доступ к уведомлениям", missingListenerPermission = true))
        }
    }

    fun stop() {
        mainHandler.removeCallbacks(progressRunnable)
        wakePlanner.cancel()
        mainHandler.removeCallbacks(wakeTimeout)
        runCatching { sessionManager.removeOnActiveSessionsChangedListener(sessionsListener) }
        detachController()
    }

    fun isListenerGranted(): Boolean = listenerGranted
    fun activePackage(): String? = activeController?.packageName
    fun isPlaying(): Boolean = cachedPlaybackState?.state == PlaybackState.STATE_PLAYING
    fun isPlayingPackage(packageName: String): Boolean = activePackage() == packageName && isPlaying()

    fun play() {
        val c = activeController
        if (c != null) c.transportControls.play()
        else startWake()
    }

    fun pause() {
        activeController?.transportControls?.pause()
    }

    fun pauseForSuspend() {
        if (activeController != null) {
            playbackTracker.noteInternalPause()
            activeController?.transportControls?.pause()
        }
    }

    fun requestBackgroundPlay() {
        startWake()
    }

    fun togglePlayPause() {
        val c = activeController
        if (c == null) {
            startWake()
            return
        }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    private fun startWake() {
        val installed = runCatching {
            context.packageManager.getPackageInfo(DEFAULT_WAKE_PACKAGE, PackageManager.PackageInfoFlags.of(0))
        }.isSuccess
        executeWakeActions(wakePlanner.start(installed))
    }

    private fun executeWakeActions(actions: List<MediaWakePlanner.Action>) {
        actions.forEach { action ->
            when (action) {
                MediaWakePlanner.Action.SEND_TARGETED_PLAY -> sendTargetedPlay(DEFAULT_WAKE_PACKAGE)
                MediaWakePlanner.Action.SEND_GLOBAL_PLAY -> sendGlobalPlay()
            }
        }
        mainHandler.removeCallbacks(wakeTimeout)
        if (wakePlanner.isPending) mainHandler.postDelayed(wakeTimeout, WAKE_TIMEOUT_MS)
    }

    private fun sendTargetedPlay(pkg: String) {
        val down = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
        val up = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
        runCatching {
            val intentDown = android.content.Intent(android.content.Intent.ACTION_MEDIA_BUTTON).apply {
                setPackage(pkg)
                putExtra(android.content.Intent.EXTRA_KEY_EVENT, down)
            }
            val intentUp = android.content.Intent(android.content.Intent.ACTION_MEDIA_BUTTON).apply {
                setPackage(pkg)
                putExtra(android.content.Intent.EXTRA_KEY_EVENT, up)
            }
            context.sendBroadcast(intentDown)
            context.sendBroadcast(intentUp)
        }
    }

    private fun sendGlobalPlay() {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        val down = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
        val up = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
        runCatching {
            am?.dispatchMediaKeyEvent(down)
            am?.dispatchMediaKeyEvent(up)
        }
    }

    fun next() { skip(true) }
    fun prev() { skip(false) }

    private fun skip(forward: Boolean) {
        val controller = activeController ?: return
        val action = if (forward) PlaybackState.ACTION_SKIP_TO_NEXT else PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if ((controller.playbackState?.actions ?: 0L) and action != 0L) {
            if (forward) controller.transportControls.skipToNext() else controller.transportControls.skipToPrevious()
        } else {
            val key = if (forward) android.view.KeyEvent.KEYCODE_MEDIA_NEXT else android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
            controller.dispatchMediaButtonEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, key))
            controller.dispatchMediaButtonEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, key))
        }
    }
    fun sendLike() { likeAction?.let { activeController?.transportControls?.sendCustomAction(it, null) } }
    fun sendDislike() { dislikeAction?.let { activeController?.transportControls?.sendCustomAction(it, null) } }

    fun seekToPermille(permille: Int) {
        val c = activeController ?: return
        val dur = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        if (dur > 0L) {
            val pos = (dur * permille.coerceIn(0, 1000)) / 1000L
            c.transportControls.seekTo(pos)
        }
    }

    private fun bindBestController(controllers: List<MediaController>?) {
        val list = controllers.orEmpty()
        val chosenPkg = MediaSessionMapper.selectPreferredPackage(list.map { it.packageName })
        val target = chosenPkg?.let { pkg -> list.firstOrNull { it.packageName == pkg } }
        if (target == null) {
            detachController()
            onStateChanged(MediaUiState())
            return
        }
        if (activeController?.sessionToken == target.sessionToken) {
            emitState()
            return
        }
        detachController()
        activeController = target
        target.registerCallback(callback, mainHandler)
        cachedMetadata = target.metadata
        playbackTracker.reset()
        handlePlaybackState(target.playbackState)
        emitState()
    }

    private fun detachController() {
        mainHandler.removeCallbacks(progressRunnable)
        activeController?.unregisterCallback(callback)
        activeController = null
        cachedMetadata = null
        cachedPlaybackState = null
        likeAction = null
        dislikeAction = null
        playbackTracker.reset()
    }

    private fun handlePlaybackState(state: PlaybackState?) {
        cachedPlaybackState = state
        val event = playbackTracker.onState(
            isPlaying = state?.state == PlaybackState.STATE_PLAYING,
            isPaused = state?.state == PlaybackState.STATE_PAUSED
        )
        when (event) {
            PlaybackEvent.PLAYBACK_STARTED -> onPlaybackStarted()
            PlaybackEvent.USER_PAUSED -> onUserPaused()
            null -> Unit
        }
    }

    private fun emitState() {
        val ctrl = activeController ?: return
        val meta = cachedMetadata
        val st = cachedPlaybackState
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?.takeIf { it.isNotBlank() } ?: if (ctrl.packageName == "ru.yandex.music") "Яндекс Музыка" else "Музыка"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: ""
        val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val dur = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        var pos = st?.position ?: 0L
        val playing = st?.state == PlaybackState.STATE_PLAYING
        if (playing && st != null && st.lastPositionUpdateTime > 0L) {
            pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        }

        val customs = st?.customActions.orEmpty()
        likeAction = customs.firstOrNull { it.action.contains("like", true) && !it.action.contains("dislike", true) }
        dislikeAction = customs.firstOrNull { it.action.contains("dislike", true) }
        // Yandex exposes the current reaction as the action's display name
        // ("Нравится Не выбрано" when not set); a selected reaction drops the
        // "not selected" wording.
        fun selected(action: PlaybackState.CustomAction?): Boolean {
            val name = action?.name ?: return false
            return !name.contains("не выбрано", ignoreCase = true) &&
                !name.contains("not selected", ignoreCase = true)
        }

        onStateChanged(
            MediaUiState(
                activePackage = ctrl.packageName,
                title = title,
                subtitle = artist,
                cover = art,
                isPlaying = playing,
                progressPermille = MediaSessionMapper.calculatePermille(pos, dur),
                elapsedLabel = MediaSessionMapper.formatTime(pos),
                durationLabel = MediaSessionMapper.formatTime(dur),
                durationMs = dur,
                hasLike = likeAction != null,
                hasDislike = dislikeAction != null,
                likeSelected = selected(likeAction),
                dislikeSelected = selected(dislikeAction),
                missingListenerPermission = false
            )
        )
        mainHandler.removeCallbacks(progressRunnable)
        if (playing) mainHandler.postDelayed(progressRunnable, 1000L)
    }

    companion object {
        private const val WAKE_TIMEOUT_MS = 1500L
        private const val DEFAULT_WAKE_PACKAGE = "ru.yandex.music"
    }
}
