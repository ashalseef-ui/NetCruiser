package com.example.media

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.browser.MediaSniffer
import com.example.data.DetectedMediaItem
import com.example.data.MediaKind
import com.google.common.util.concurrent.ListenableFuture
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class MediaTrackType {
  VIDEO,
  AUDIO,
  SUBTITLE,
}

@Immutable
data class SelectableTrackOption(
  val groupIndex: Int,
  val trackIndex: Int,
  val type: MediaTrackType,
  val label: String,
  val sublabel: String? = null,
  val isSelected: Boolean = false,
)

@Immutable
data class MediaPlayerUiState(
  val isVisible: Boolean = false,
  val isMinimized: Boolean = false,
  val activeMedia: DetectedMediaItem? = null,
  val queue: List<DetectedMediaItem> = emptyList(),
  val currentQueueIndex: Int = 0,
  val isPlaying: Boolean = false,
  val isBuffering: Boolean = false,
  val positionMs: Long = 0L,
  val durationMs: Long = 0L,
  val bufferedPositionMs: Long = 0L,
  val playbackSpeed: Float = 1.0f,
  val playbackPitch: Float = 1.0f,
  val isMuted: Boolean = false,
  val isLooping: Boolean = false,
  val abLoopStartMs: Long? = null,
  val abLoopEndMs: Long? = null,
  val resizeMode: Int = 0, // AspectRatioFrameLayout.RESIZE_MODE_FIT
  val isLandscapeLocked: Boolean = false,
  val hasVideoTrack: Boolean = true,
  val videoTracks: List<SelectableTrackOption> = emptyList(),
  val audioTracks: List<SelectableTrackOption> = emptyList(),
  val subtitleTracks: List<SelectableTrackOption> = emptyList(),
  val subtitlesDisabled: Boolean = false,
  val externalSubtitleName: String? = null,
  val subtitleTextSizeSp: Float = DEFAULT_SUBTITLE_TEXT_SIZE_SP,
  val subtitleBottomPaddingFraction: Float = DEFAULT_SUBTITLE_BOTTOM_PADDING_FRACTION,
  val sleepTimerRemainingMs: Long? = null,
  val sleepTimerSelectedMinutes: Int? = null,
  val errorMessage: String? = null,
) {
  companion object {
    const val DEFAULT_SUBTITLE_TEXT_SIZE_SP = 18f
    const val DEFAULT_SUBTITLE_BOTTOM_PADDING_FRACTION = 0.08f
  }
  val hasNextInQueue: Boolean
    get() = queue.size > 1 && currentQueueIndex < queue.lastIndex

  val hasPreviousInQueue: Boolean
    get() = queue.size > 1 && currentQueueIndex > 0

  val resizeModeLabel: String
    get() = ExternalMediaSupport.resizeModeLabel(resizeMode)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MediaPlaybackManager(
  private val context: Context,
  private val scope: CoroutineScope,
) {
  private val _uiState = MutableStateFlow(MediaPlayerUiState())
  val uiState: StateFlow<MediaPlayerUiState> = _uiState.asStateFlow()

  private var controllerFuture: ListenableFuture<MediaController>? = null
  private val _controllerFlow = MutableStateFlow<MediaController?>(null)
  val controllerFlow: StateFlow<MediaController?> = _controllerFlow.asStateFlow()

  private var tickerJob: Job? = null
  private var sleepTimerJob: Job? = null
  private var pendingQueue: Pair<List<DetectedMediaItem>, Int>? = null
  private var currentExternalSubtitle: MediaItem.SubtitleConfiguration? = null

  private val playerListener =
    object : Player.Listener {
      override fun onIsPlayingChanged(isPlaying: Boolean) {
        _uiState.update { it.copy(isPlaying = isPlaying) }
      }

      override fun onPlaybackStateChanged(playbackState: Int) {
        val controller = _controllerFlow.value
        _uiState.update {
          it.copy(
            isBuffering = playbackState == Player.STATE_BUFFERING,
            durationMs = controller?.duration?.coerceAtLeast(0L) ?: it.durationMs,
          )
        }
      }

      override fun onVideoSizeChanged(videoSize: VideoSize) {
        val hasVideo = videoSize.width > 0 && videoSize.height > 0
        _uiState.update { it.copy(hasVideoTrack = hasVideo) }
      }

      override fun onTracksChanged(tracks: Tracks) {
        syncTracksFromController(_controllerFlow.value, tracks)
      }

      override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val controller = _controllerFlow.value ?: return
        val idx = controller.currentMediaItemIndex
        _uiState.update { state ->
          val nextMedia = state.queue.getOrNull(idx) ?: state.activeMedia
          state.copy(
            activeMedia = nextMedia,
            currentQueueIndex = idx.coerceAtLeast(0),
            hasVideoTrack = nextMedia?.kind != MediaKind.AUDIO,
            abLoopStartMs = null,
            abLoopEndMs = null,
            externalSubtitleName = null,
            errorMessage = null,
          )
        }
        currentExternalSubtitle = null
      }

      override fun onPlayerError(error: PlaybackException) {
        _uiState.update {
          it.copy(
            isBuffering = false,
            isPlaying = false,
            errorMessage = error.localizedMessage ?: "Unable to play this media stream",
          )
        }
      }
    }

  fun connect() {
    if (controllerFuture != null) return
    val token = SessionToken(context, ComponentName(context, NetCruiserMediaService::class.java))
    val future = MediaController.Builder(context, token).buildAsync()
    controllerFuture = future
    future.addListener(
      {
        runCatching {
          val controller = future.get()
          controller.addListener(playerListener)
          val snapshot = _uiState.value
          controller.volume = if (snapshot.isMuted) 0f else 1f
          controller.repeatMode =
            if (snapshot.isLooping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
          _controllerFlow.value = controller
          startPositionTicker()
          pendingQueue?.let { (items, startIndex) ->
            pendingQueue = null
            playQueueInternal(controller, items, startIndex)
          }
        }
      },
      ContextCompat.getMainExecutor(context),
    )
  }

  fun playMedia(item: DetectedMediaItem) {
    playQueue(listOf(item), 0)
  }

  fun playQueue(items: List<DetectedMediaItem>, startIndex: Int = 0) {
    if (items.isEmpty()) return
    val clampedIndex = startIndex.coerceIn(0, items.lastIndex)
    items.forEach { MediaSniffer.registerPlaybackContext(it.url, it.sourcePageUrl) }
    val active = items[clampedIndex]
    currentExternalSubtitle = null
    _uiState.update {
      it.copy(
        isVisible = true,
        isMinimized = false,
        activeMedia = active,
        queue = items,
        currentQueueIndex = clampedIndex,
        hasVideoTrack = active.kind != MediaKind.AUDIO,
        errorMessage = null,
        positionMs = 0L,
        durationMs = (active.durationSeconds ?: 0L) * 1000L,
        abLoopStartMs = null,
        abLoopEndMs = null,
        externalSubtitleName = null,
      )
    }
    val controller = _controllerFlow.value
    if (controller == null) {
      pendingQueue = items to clampedIndex
      connect()
    } else {
      playQueueInternal(controller, items, clampedIndex)
    }
  }

  private fun buildMediaItem(
    item: DetectedMediaItem,
    subtitleConfig: MediaItem.SubtitleConfiguration? = null,
  ): MediaItem {
    val metadata =
      MediaMetadata.Builder()
        .setTitle(item.title)
        .setSubtitle(item.sourcePageUrl)
        .apply { item.posterUrl?.let { setArtworkUri(it.toUri()) } }
        .build()

    return MediaItem.Builder()
      .setUri(item.url)
      .setMediaMetadata(metadata)
      .apply {
        when (item.kind) {
          MediaKind.STREAM_HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
          MediaKind.STREAM_DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
          else -> Unit
        }
        if (subtitleConfig != null) {
          setSubtitleConfigurations(listOf(subtitleConfig))
        }
      }
      .build()
  }

  private fun playQueueInternal(
    controller: MediaController,
    items: List<DetectedMediaItem>,
    startIndex: Int,
  ) {
    val mediaItems = items.map { buildMediaItem(it) }
    val snapshot = _uiState.value
    controller.setMediaItems(mediaItems, startIndex, 0L)
    controller.playbackParameters = PlaybackParameters(snapshot.playbackSpeed, snapshot.playbackPitch)
    controller.volume = if (snapshot.isMuted) 0f else 1f
    controller.repeatMode =
      if (snapshot.isLooping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    controller.prepare()
    controller.play()
  }

  fun nextTrack() {
    val controller = _controllerFlow.value ?: return
    if (controller.hasNextMediaItem()) {
      controller.seekToNextMediaItem()
    }
  }

  fun previousTrack() {
    val controller = _controllerFlow.value ?: return
    if (controller.hasPreviousMediaItem()) {
      controller.seekToPreviousMediaItem()
    } else {
      controller.seekTo(0L)
    }
  }

  fun playQueueIndex(index: Int) {
    val controller = _controllerFlow.value ?: return
    if (index in 0 until controller.mediaItemCount) {
      controller.seekToDefaultPosition(index)
      controller.play()
    }
  }

  fun togglePlayPause() {
    val controller = _controllerFlow.value ?: return
    if (controller.isPlaying) {
      controller.pause()
    } else {
      if (controller.playbackState == Player.STATE_ENDED) {
        controller.seekTo(0L)
      }
      controller.play()
    }
  }

  fun seekTo(positionMs: Long) {
    val controller = _controllerFlow.value ?: return
    val clamped = positionMs.coerceAtLeast(0L)
    controller.seekTo(clamped)
    _uiState.update { it.copy(positionMs = clamped) }
  }

  fun seekBy(deltaMs: Long) {
    val controller = _controllerFlow.value ?: return
    val duration = controller.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
    val target = (controller.currentPosition + deltaMs).coerceIn(0L, duration)
    controller.seekTo(target)
    _uiState.update { it.copy(positionMs = target) }
  }

  fun setPlaybackSpeed(speed: Float) {
    val clamped = speed.coerceIn(0.25f, 3.0f)
    val pitch = _uiState.value.playbackPitch
    _controllerFlow.value?.playbackParameters = PlaybackParameters(clamped, pitch)
    _uiState.update { it.copy(playbackSpeed = clamped) }
  }

  fun setPlaybackPitch(pitch: Float) {
    val clampedPitch = pitch.coerceIn(0.5f, 1.5f)
    val speed = _uiState.value.playbackSpeed
    _controllerFlow.value?.playbackParameters = PlaybackParameters(speed, clampedPitch)
    _uiState.update { it.copy(playbackPitch = clampedPitch) }
  }

  fun toggleMute() {
    val nextMuted = !_uiState.value.isMuted
    _controllerFlow.value?.volume = if (nextMuted) 0f else 1f
    _uiState.update { it.copy(isMuted = nextMuted) }
  }

  fun toggleLoop() {
    val nextLooping = !_uiState.value.isLooping
    _controllerFlow.value?.repeatMode =
      if (nextLooping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    _uiState.update { it.copy(isLooping = nextLooping) }
  }

  fun cycleAbLoop() {
    val currentPos = _controllerFlow.value?.currentPosition ?: _uiState.value.positionMs
    _uiState.update { state ->
      when {
        state.abLoopStartMs == null -> state.copy(abLoopStartMs = currentPos, abLoopEndMs = null)
        state.abLoopEndMs == null -> {
          val start = state.abLoopStartMs
          if (currentPos > start + 500L) {
            state.copy(abLoopEndMs = currentPos)
          } else {
            state.copy(abLoopStartMs = currentPos, abLoopEndMs = null)
          }
        }
        else -> state.copy(abLoopStartMs = null, abLoopEndMs = null)
      }
    }
  }

  fun clearAbLoop() {
    _uiState.update { it.copy(abLoopStartMs = null, abLoopEndMs = null) }
  }

  fun cycleResizeMode() {
    _uiState.update {
      val next =
        when (it.resizeMode) {
          0 -> 4 // RESIZE_MODE_ZOOM
          4 -> 3 // RESIZE_MODE_FILL
          else -> 0 // RESIZE_MODE_FIT
        }
      it.copy(resizeMode = next)
    }
  }

  fun toggleLandscapeLock() {
    _uiState.update { it.copy(isLandscapeLocked = !it.isLandscapeLocked) }
  }

  fun selectTrack(option: SelectableTrackOption) {
    val controller = _controllerFlow.value ?: return
    val group = controller.currentTracks.groups.getOrNull(option.groupIndex) ?: return
    val builder = controller.trackSelectionParameters.buildUpon()
    if (option.type == MediaTrackType.SUBTITLE) {
      builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
    }
    builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
    controller.trackSelectionParameters = builder.build()
    syncTracksFromController(controller, controller.currentTracks)
  }

  fun resetAutoVideoQuality() {
    val controller = _controllerFlow.value ?: return
    controller.trackSelectionParameters =
      controller.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
    syncTracksFromController(controller, controller.currentTracks)
  }

  fun disableSubtitles() {
    val controller = _controllerFlow.value ?: return
    controller.trackSelectionParameters =
      controller.trackSelectionParameters
        .buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        .build()
    syncTracksFromController(controller, controller.currentTracks)
  }

  fun setSubtitleTextSizeSp(sizeSp: Float) {
    val clamped = sizeSp.coerceIn(12f, 32f)
    _uiState.update { it.copy(subtitleTextSizeSp = clamped) }
  }

  fun setSubtitleBottomPaddingFraction(fraction: Float) {
    val clamped = fraction.coerceIn(0.02f, 0.28f)
    _uiState.update { it.copy(subtitleBottomPaddingFraction = clamped) }
  }

  fun resetSubtitleStyle() {
    _uiState.update {
      it.copy(
        subtitleTextSizeSp = MediaPlayerUiState.DEFAULT_SUBTITLE_TEXT_SIZE_SP,
        subtitleBottomPaddingFraction = MediaPlayerUiState.DEFAULT_SUBTITLE_BOTTOM_PADDING_FRACTION,
      )
    }
  }

  fun attachExternalSubtitle(uri: Uri, displayName: String, contentResolverMime: String?) {
    val controller = _controllerFlow.value ?: return
    val currentState = _uiState.value
    val active = currentState.activeMedia ?: return
    val resumePos = controller.currentPosition.coerceAtLeast(0L)
    val subMime = ExternalMediaSupport.resolveSubtitleMimeType(displayName, contentResolverMime)
    val subConfig =
      MediaItem.SubtitleConfiguration.Builder(uri)
        .setMimeType(subMime)
        .setLanguage("und")
        .setLabel(displayName)
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()
    currentExternalSubtitle = subConfig

    val queue = currentState.queue.ifEmpty { listOf(active) }
    val idx = currentState.currentQueueIndex.coerceIn(0, queue.lastIndex)
    val rebuiltItems =
      queue.mapIndexed { i, media ->
        buildMediaItem(media, subtitleConfig = if (i == idx) subConfig else null)
      }
    controller.trackSelectionParameters =
      controller.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
    controller.playbackParameters =
      PlaybackParameters(currentState.playbackSpeed, currentState.playbackPitch)
    controller.setMediaItems(rebuiltItems, idx, resumePos)
    controller.prepare()
    controller.play()
    _uiState.update { it.copy(externalSubtitleName = displayName, subtitlesDisabled = false) }
  }

  fun setSleepTimer(minutes: Int?) {
    sleepTimerJob?.cancel()
    if (minutes == null || minutes <= 0) {
      _uiState.update {
        it.copy(sleepTimerRemainingMs = null, sleepTimerSelectedMinutes = null)
      }
      return
    }
    var remaining = minutes * 60_000L
    _uiState.update {
      it.copy(sleepTimerRemainingMs = remaining, sleepTimerSelectedMinutes = minutes)
    }
    sleepTimerJob =
      scope.launch(Dispatchers.Main) {
        while (remaining > 0L && isActive) {
          delay(1000L)
          remaining = (remaining - 1000L).coerceAtLeast(0L)
          _uiState.update { it.copy(sleepTimerRemainingMs = remaining) }
        }
        if (isActive) {
          _controllerFlow.value?.pause()
          _uiState.update {
            it.copy(
              sleepTimerRemainingMs = null,
              sleepTimerSelectedMinutes = null,
              isPlaying = false,
            )
          }
        }
      }
  }

  fun minimizeToMiniPlayer() {
    _uiState.update { it.copy(isVisible = true, isMinimized = true, isLandscapeLocked = false) }
  }

  fun expandFromMiniPlayer() {
    _uiState.update { it.copy(isVisible = true, isMinimized = false) }
  }

  fun closePlayer() {
    sleepTimerJob?.cancel()
    currentExternalSubtitle = null
    _controllerFlow.value?.apply {
      pause()
      stop()
      clearMediaItems()
    }
    _uiState.value = MediaPlayerUiState()
  }

  private fun syncTracksFromController(controller: MediaController?, tracks: Tracks) {
    val videoOpts = mutableListOf<SelectableTrackOption>()
    val audioOpts = mutableListOf<SelectableTrackOption>()
    val subOpts = mutableListOf<SelectableTrackOption>()

    tracks.groups.forEachIndexed { groupIdx, group ->
      val type = group.type
      for (trackIdx in 0 until group.length) {
        if (!group.isTrackSupported(trackIdx)) continue
        val format = group.getTrackFormat(trackIdx)
        val selected = group.isTrackSelected(trackIdx)
        when (type) {
          C.TRACK_TYPE_VIDEO -> {
            val res =
              if (format.height > 0) "${format.height}p"
              else format.label ?: "Video ${videoOpts.size + 1}"
            val rate =
              format.bitrate.takeIf { it > 0 }?.let { bps ->
                if (bps >= 1_000_000) String.format(Locale.US, "%.1f Mbps", bps / 1_000_000f)
                else "${bps / 1000} kbps"
              }
            videoOpts +=
              SelectableTrackOption(
                groupIndex = groupIdx,
                trackIndex = trackIdx,
                type = MediaTrackType.VIDEO,
                label = res,
                sublabel = rate,
                isSelected = selected,
              )
          }
          C.TRACK_TYPE_AUDIO -> {
            val langName =
              format.language?.takeIf { it != "und" }?.let { code ->
                Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code.uppercase(Locale.US) }
              }
            val title = format.label ?: langName ?: "Audio ${audioOpts.size + 1}"
            val ch = format.channelCount.takeIf { it > 0 }?.let { "${it}ch" }
            val rate = format.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" }
            audioOpts +=
              SelectableTrackOption(
                groupIndex = groupIdx,
                trackIndex = trackIdx,
                type = MediaTrackType.AUDIO,
                label = title,
                sublabel = listOfNotNull(ch, rate).joinToString(" • ").ifBlank { null },
                isSelected = selected,
              )
          }
          C.TRACK_TYPE_TEXT -> {
            val langName =
              format.language?.takeIf { it != "und" }?.let { code ->
                Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code.uppercase(Locale.US) }
              }
            val title = format.label ?: langName ?: "Subtitles ${subOpts.size + 1}"
            subOpts +=
              SelectableTrackOption(
                groupIndex = groupIdx,
                trackIndex = trackIdx,
                type = MediaTrackType.SUBTITLE,
                label = title,
                sublabel = format.language?.takeIf { it != "und" }?.uppercase(Locale.US),
                isSelected = selected,
              )
          }
        }
      }
    }

    val textDisabled =
      controller?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true

    _uiState.update {
      it.copy(
        videoTracks = videoOpts.distinctBy { opt -> "${opt.label}_${opt.sublabel}" },
        audioTracks = audioOpts,
        subtitleTracks = subOpts,
        subtitlesDisabled = textDisabled,
      )
    }
  }

  @Suppress("OPT_IN_USAGE")
  private fun startPositionTicker() {
    tickerJob?.cancel()
    tickerJob =
      scope.launch(Dispatchers.Main) {
        _uiState
          .map { it.isVisible && (it.isPlaying || it.isBuffering || (it.abLoopStartMs != null && it.abLoopEndMs != null)) }
          .distinctUntilChanged()
          .collectLatest { active ->
            val controller = _controllerFlow.value
            if (controller != null && _uiState.value.isVisible) {
              _uiState.update {
                it.copy(
                  positionMs = controller.currentPosition.coerceAtLeast(0L),
                  durationMs = controller.duration.coerceAtLeast(0L),
                  bufferedPositionMs = controller.bufferedPosition.coerceAtLeast(0L),
                  isPlaying = controller.isPlaying,
                )
              }
            }
            while (active && isActive) {
              delay(250L)
              val ctrl = _controllerFlow.value
              if (ctrl != null && _uiState.value.isVisible) {
                val pos = ctrl.currentPosition.coerceAtLeast(0L)
                val stateSnap = _uiState.value
                val loopStart = stateSnap.abLoopStartMs
                val loopEnd = stateSnap.abLoopEndMs
                if (loopStart != null && loopEnd != null && pos >= loopEnd) {
                  ctrl.seekTo(loopStart)
                  if (ctrl.playbackState == Player.STATE_ENDED) {
                    ctrl.play()
                  }
                }
                _uiState.update {
                  it.copy(
                    positionMs = ctrl.currentPosition.coerceAtLeast(0L),
                    durationMs = ctrl.duration.coerceAtLeast(0L),
                    bufferedPositionMs = ctrl.bufferedPosition.coerceAtLeast(0L),
                    isPlaying = ctrl.isPlaying,
                  )
                }
              }
            }
          }
      }
  }

  fun release() {
    tickerJob?.cancel()
    sleepTimerJob?.cancel()
    _controllerFlow.value?.removeListener(playerListener)
    controllerFuture?.let { MediaController.releaseFuture(it) }
    controllerFuture = null
    _controllerFlow.value = null
  }
}
