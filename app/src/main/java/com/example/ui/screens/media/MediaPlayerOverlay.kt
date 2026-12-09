package com.example.ui.screens.media

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.util.TypedValue
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.ui.PlayerView
import com.example.media.ExternalMediaSupport
import com.example.media.MediaPlayerUiState
import com.example.media.SelectableTrackOption
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LocalNetCruiserColors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class DragGestureAxis {
  NONE,
  BRIGHTNESS,
  VOLUME,
  SEEK,
}

@OptIn(UnstableApi::class)
@Composable
fun MediaPlayerOverlay(
  state: MediaPlayerUiState,
  controller: MediaController?,
  isInPipMode: Boolean,
  onTogglePlayPause: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onSeekBy: (Long) -> Unit,
  onNextTrack: () -> Unit,
  onPreviousTrack: () -> Unit,
  onSelectQueueIndex: (Int) -> Unit,
  onSelectSpeed: (Float) -> Unit,
  onSelectPitch: (Float) -> Unit,
  onToggleMute: () -> Unit,
  onToggleLoop: () -> Unit,
  onCycleAbLoop: () -> Unit,
  onClearAbLoop: () -> Unit,
  onSetSleepTimer: (Int?) -> Unit,
  onSelectTrack: (SelectableTrackOption) -> Unit,
  onResetAutoVideoQuality: () -> Unit,
  onDisableSubtitles: () -> Unit,
  onAttachExternalSubtitle: (Uri, String, String?) -> Unit,
  onSubtitleTextSizeChange: (Float) -> Unit = {},
  onSubtitleBottomPaddingChange: (Float) -> Unit = {},
  onResetSubtitleStyle: () -> Unit = {},
  onCycleResizeMode: () -> Unit,
  onToggleLandscapeLock: () -> Unit,
  onEnterPip: () -> Unit,
  onMinimize: () -> Unit,
  onDownload: () -> Unit,
  onOpenExternal: () -> Unit,
  onClose: () -> Unit,
  hasSeenGestureHint: Boolean = true,
  onDismissGestureHint: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val ncColors = LocalNetCruiserColors.current
  val context = LocalContext.current
  val activity = context as? Activity
  val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

  var showControls by remember { mutableStateOf(true) }
  var isControlsLocked by remember { mutableStateOf(false) }
  var showStudioSheet by remember { mutableStateOf(false) }
  var showGestureHint by rememberSaveable { mutableStateOf(!hasSeenGestureHint) }
  var lockHintSeq by remember { mutableIntStateOf(0) }
  var showLockHintBadge by remember { mutableStateOf(false) }
  var canvasSize by remember { mutableStateOf(IntSize.Zero) }

  // Gesture HUD indicators
  var seekBurstText by remember { mutableStateOf<String?>(null) }
  var seekBurstSeq by remember { mutableIntStateOf(0) }
  var activeDragAxis by remember { mutableStateOf(DragGestureAxis.NONE) }
  var gestureBrightnessPercent by remember { mutableIntStateOf(50) }
  var gestureVolumePercent by remember { mutableIntStateOf(50) }
  var gestureSeekTargetMs by remember { mutableLongStateOf(0L) }
  var gestureSeekDeltaMs by remember { mutableLongStateOf(0L) }
  var isLongPressBoostActive by remember { mutableStateOf(false) }
  var speedBeforeBoost by remember { mutableFloatStateOf(1.0f) }

  val subtitlePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        val name =
          ExternalMediaSupport.queryDisplayNameFromResolver(context.contentResolver, uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "Subtitles.srt"
        val mime = context.contentResolver.getType(uri)
        onAttachExternalSubtitle(uri, name, mime)
      }
    }

  // Restore original screen brightness & orientation when closing player overlay
  val initialBrightness = remember(activity) {
    activity?.window?.attributes?.screenBrightness ?: -1f
  }
  DisposableEffect(activity) {
    onDispose {
      activity?.window?.let { win ->
        val lp = win.attributes
        lp.screenBrightness = initialBrightness
        win.attributes = lp
      }
      activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
  }

  LaunchedEffect(state.isLandscapeLocked, isInPipMode) {
    activity?.requestedOrientation =
      if (state.isLandscapeLocked && !isInPipMode) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
      else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
  }

  LaunchedEffect(seekBurstSeq) {
    if (seekBurstSeq > 0) {
      delay(650L)
      seekBurstText = null
    }
  }

  LaunchedEffect(lockHintSeq) {
    if (lockHintSeq > 0) {
      showLockHintBadge = true
      delay(1800L)
      showLockHintBadge = false
    }
  }

  BackHandler(enabled = state.isVisible && !state.isMinimized && !isInPipMode) {
    when {
      showStudioSheet -> showStudioSheet = false
      showGestureHint -> {
        showGestureHint = false
        onDismissGestureHint()
      }
      isControlsLocked -> {
        showControls = true
        lockHintSeq++
      }
      else -> onMinimize()
    }
  }

  val latestState by rememberUpdatedState(state)
  val latestIsLocked by rememberUpdatedState(isControlsLocked)
  val latestIsPip by rememberUpdatedState(isInPipMode)

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .testTag("media_player_overlay")
        .background(Color.Black)
        .onSizeChanged { canvasSize = it }
        .pointerInput(Unit) {
          detectTapGestures(
            onTap = {
              if (!latestIsPip) {
                showControls = !showControls
              }
            },
            onDoubleTap = { offset ->
              if (latestIsPip || latestIsLocked) return@detectTapGestures
              val w = canvasSize.width.coerceAtLeast(1)
              val xFraction = offset.x / w.toFloat()
              when {
                xFraction < 0.36f -> {
                  onSeekBy(-10_000L)
                  seekBurstText = "-10s"
                  seekBurstSeq++
                }
                xFraction > 0.64f -> {
                  onSeekBy(10_000L)
                  seekBurstText = "+10s"
                  seekBurstSeq++
                }
                else -> onTogglePlayPause()
              }
            },
            onPress = {
              tryAwaitRelease()
              if (isLongPressBoostActive) {
                isLongPressBoostActive = false
                onSelectSpeed(speedBeforeBoost)
              }
            },
            onLongPress = {
              if (!latestIsPip && !latestIsLocked && latestState.isPlaying) {
                speedBeforeBoost = latestState.playbackSpeed
                isLongPressBoostActive = true
                onSelectSpeed(2.0f)
              }
            },
          )
        }
        .pointerInput(Unit) {
          var dragStartX = 0f
          var dragStartY = 0f
          var startPosMs = 0L
          var startBrightness = 0.5f
          var startVolume = 0
          var maxVolume = 15

          detectDragGestures(
            onDragStart = { startOffset ->
              if (latestIsPip || latestIsLocked) return@detectDragGestures
              activeDragAxis = DragGestureAxis.NONE
              dragStartX = startOffset.x
              dragStartY = startOffset.y
              startPosMs = latestState.positionMs
              val currentBright = activity?.window?.attributes?.screenBrightness ?: -1f
              startBrightness = if (currentBright >= 0f) currentBright else 0.5f
              maxVolume = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
              startVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVolume / 2)
            },
            onDragEnd = {
              if (activeDragAxis == DragGestureAxis.SEEK) {
                onSeekTo(gestureSeekTargetMs)
              }
              activeDragAxis = DragGestureAxis.NONE
            },
            onDragCancel = {
              activeDragAxis = DragGestureAxis.NONE
            },
            onDrag = { change, dragAmount ->
              if (latestIsPip || latestIsLocked) return@detectDragGestures
              change.consume()
              val w = canvasSize.width.coerceAtLeast(1).toFloat()
              val h = canvasSize.height.coerceAtLeast(1).toFloat()
              val totalDx = change.position.x - dragStartX
              val totalDy = dragStartY - change.position.y

              if (activeDragAxis == DragGestureAxis.NONE) {
                if (abs(totalDx) > 22f && abs(totalDx) > abs(totalDy)) {
                  activeDragAxis = DragGestureAxis.SEEK
                } else if (abs(totalDy) > 22f) {
                  activeDragAxis =
                    if (dragStartX < w * 0.5f) DragGestureAxis.BRIGHTNESS
                    else DragGestureAxis.VOLUME
                }
              }

              when (activeDragAxis) {
                DragGestureAxis.BRIGHTNESS -> {
                  val next = (startBrightness + (totalDy / (h * 0.65f))).coerceIn(0.05f, 1.0f)
                  activity?.window?.let { win ->
                    val lp = win.attributes
                    lp.screenBrightness = next
                    win.attributes = lp
                  }
                  gestureBrightnessPercent = (next * 100f).roundToInt()
                }
                DragGestureAxis.VOLUME -> {
                  val stepDelta = ((totalDy / (h * 0.6f)) * maxVolume).roundToInt()
                  val nextVol = (startVolume + stepDelta).coerceIn(0, maxVolume)
                  audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                  gestureVolumePercent = ((nextVol.toFloat() / maxVolume.toFloat()) * 100f).roundToInt()
                }
                DragGestureAxis.SEEK -> {
                  val duration = latestState.durationMs.coerceAtLeast(1L)
                  val spanMs = minOf(duration, 180_000L).toFloat()
                  val deltaMs = ((totalDx / w) * spanMs).toLong()
                  val target = (startPosMs + deltaMs).coerceIn(0L, duration)
                  gestureSeekDeltaMs = target - startPosMs
                  gestureSeekTargetMs = target
                }
                DragGestureAxis.NONE -> Unit
              }
            },
          )
        }
  ) {
    if (controller != null && state.hasVideoTrack) {
      var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
      DisposableEffect(controller) {
        onDispose { playerViewRef?.player = null }
      }
      AndroidView(
        factory = { ctx ->
          PlayerView(ctx).apply {
            layoutParams =
              ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              )
            useController = false
            resizeMode = state.resizeMode
            subtitleView?.apply {
              setApplyEmbeddedStyles(true)
              setApplyEmbeddedFontSizes(false)
              setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, state.subtitleTextSizeSp)
              setBottomPaddingFraction(state.subtitleBottomPaddingFraction)
            }
            player = controller
            keepScreenOn = true
            playerViewRef = this
          }
        },
        update = { view ->
          if (view.player !== controller) view.player = controller
          view.resizeMode = state.resizeMode
          view.subtitleView?.apply {
            setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, state.subtitleTextSizeSp)
            setBottomPaddingFraction(state.subtitleBottomPaddingFraction)
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    } else {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .background(
              Brush.radialGradient(
                colors =
                  listOf(
                    ncColors.brandAccent.copy(alpha = 0.24f),
                    Color(0xFF0D0D10),
                  )
              )
            ),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(32.dp),
            color = ncColors.brandAccent.copy(alpha = 0.16f),
            border = BorderStroke(1.dp, ncColors.brandAccent.copy(alpha = 0.35f)),
            modifier = Modifier.size(116.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = null,
                tint = ncColors.brandAccent,
                modifier = Modifier.size(56.dp),
              )
            }
          }
          Text(
            text = state.activeMedia?.title ?: "Audio Stream",
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 32.dp),
          )
        }
      }
    }

    if (state.isBuffering && !isInPipMode) {
      CircularProgressIndicator(
        color = ncColors.brandAccent,
        modifier = Modifier.align(Alignment.Center),
      )
    }

    // Visual Gesture Indicators
    if (isLongPressBoostActive && !isInPipMode) {
      Surface(
        shape = CircleShape,
        color = Color(0xCC121216),
        border = BorderStroke(1.dp, ncColors.brandAccent),
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(Icons.Default.Speed, contentDescription = null, tint = ncColors.brandAccent, modifier = Modifier.size(16.dp))
          Text("2.0x Speed Boost", style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
      }
    }

    seekBurstText?.let { burst ->
      val isForward = burst.startsWith("+")
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xCC121216),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
        modifier =
          Modifier.align(if (isForward) Alignment.CenterEnd else Alignment.CenterStart)
            .padding(horizontal = 36.dp),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = if (isForward) Icons.Default.FastForward else Icons.Default.FastRewind,
            contentDescription = null,
            tint = ncColors.brandAccent,
            modifier = Modifier.size(20.dp),
          )
          Text(burst, style = MaterialTheme.typography.titleSmall, color = Color.White)
        }
      }
    }

    if (activeDragAxis != DragGestureAxis.NONE && !isInPipMode) {
      when (activeDragAxis) {
        DragGestureAxis.BRIGHTNESS -> {
          GestureLevelPill(
            icon = Icons.Default.BrightnessHigh,
            label = "Brightness $gestureBrightnessPercent%",
            fraction = gestureBrightnessPercent / 100f,
            accent = ncColors.amberAccent,
            modifier = Modifier.align(Alignment.Center),
          )
        }
        DragGestureAxis.VOLUME -> {
          GestureLevelPill(
            icon = Icons.AutoMirrored.Filled.VolumeUp,
            label = "Volume $gestureVolumePercent%",
            fraction = gestureVolumePercent / 100f,
            accent = ncColors.brandAccent,
            modifier = Modifier.align(Alignment.Center),
          )
        }
        DragGestureAxis.SEEK -> {
          val sign = if (gestureSeekDeltaMs >= 0) "+" else "-"
          val absDelta = formatDurationMs(abs(gestureSeekDeltaMs))
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xD9121216),
            border = BorderStroke(1.dp, ncColors.brandAccent.copy(alpha = 0.55f)),
            modifier = Modifier.align(Alignment.Center),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Text(
                text = formatDurationMs(gestureSeekTargetMs),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
              )
              Text(
                text = "$sign$absDelta",
                style = MaterialTheme.typography.labelMedium,
                color = ncColors.brandAccent,
              )
            }
          }
        }
        DragGestureAxis.NONE -> Unit
      }
    }

    if (isControlsLocked && (showControls || showLockHintBadge) && !isInPipMode) {
      if (showLockHintBadge) {
        Surface(
          shape = CircleShape,
          color = Color(0xD9121216),
          border = BorderStroke(1.dp, ncColors.amberAccent.copy(alpha = 0.7f)),
          modifier =
            Modifier.align(Alignment.TopCenter)
              .padding(top = 56.dp)
              .testTag("player_lock_hint_badge"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              Icons.Default.Lock,
              contentDescription = null,
              tint = ncColors.amberAccent,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "Screen locked — Tap to Unlock",
              style = MaterialTheme.typography.labelMedium,
              color = Color.White,
            )
          }
        }
      }
      Surface(
        shape = CircleShape,
        color = Color(0xCC121216),
        border =
          BorderStroke(
            1.dp,
            if (showLockHintBadge) ncColors.amberAccent else Color.White.copy(alpha = 0.2f),
          ),
        modifier =
          Modifier.align(Alignment.BottomStart)
            .padding(20.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable {
              isControlsLocked = false
              showLockHintBadge = false
            }
            .testTag("player_unlock_button"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            Icons.Default.Lock,
            contentDescription = "Unlock player",
            tint = ncColors.amberAccent,
            modifier = Modifier.size(18.dp),
          )
          Text("Tap to Unlock", style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
      }
    }

    AnimatedVisibility(
      visible = showControls && !isControlsLocked && !isInPipMode,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .background(Color(0x88000000))
            .padding(horizontal = 18.dp, vertical = 18.dp)
      ) {
        PlayerTopHudBar(
          state = state,
          onMinimize = onMinimize,
          onToggleMute = onToggleMute,
          onToggleLoop = onToggleLoop,
          onOpenExternal = onOpenExternal,
          onDownload = onDownload,
          onEnterPip = onEnterPip,
          onClose = onClose,
          modifier = Modifier.align(Alignment.TopCenter),
        )

        PlayerCenterTransport(
          isPlaying = state.isPlaying,
          showQueueControls = state.queue.size > 1,
          hasPrevious = state.hasPreviousInQueue,
          hasNext = state.hasNextInQueue,
          onPreviousTrack = onPreviousTrack,
          onNextTrack = onNextTrack,
          onSeekBy = onSeekBy,
          onTogglePlayPause = onTogglePlayPause,
          modifier = Modifier.align(Alignment.Center),
        )

        PlayerBottomScrubber(
          state = state,
          onSeekTo = onSeekTo,
          onLockControls = { isControlsLocked = true },
          onOpenAdvancedSheet = { showStudioSheet = true },
          onCycleResizeMode = onCycleResizeMode,
          onToggleLandscapeLock = onToggleLandscapeLock,
          onOpenExternal = onOpenExternal,
          onShowGestureHint = { showGestureHint = true },
          modifier = Modifier.align(Alignment.BottomCenter),
        )
      }
    }

    if (showGestureHint && !isInPipMode) {
      PlayerGestureHintOverlay(
        onDismiss = {
          showGestureHint = false
          onDismissGestureHint()
        },
        modifier = Modifier.fillMaxSize(),
      )
    }

    if (showStudioSheet && !isInPipMode) {
      PlayerAdvancedControlSheet(
        state = state,
        onSelectSpeed = onSelectSpeed,
        onSelectPitch = onSelectPitch,
        onCycleAbLoop = onCycleAbLoop,
        onClearAbLoop = onClearAbLoop,
        onSetSleepTimer = onSetSleepTimer,
        onSelectTrack = onSelectTrack,
        onResetAutoVideoQuality = onResetAutoVideoQuality,
        onDisableSubtitles = onDisableSubtitles,
        onPickExternalSubtitle = { subtitlePicker.launch(arrayOf("*/*")) },
        onSubtitleTextSizeChange = onSubtitleTextSizeChange,
        onSubtitleBottomPaddingChange = onSubtitleBottomPaddingChange,
        onResetSubtitleStyle = onResetSubtitleStyle,
        onSelectQueueIndex = { idx ->
          onSelectQueueIndex(idx)
          showStudioSheet = false
        },
        onDismiss = { showStudioSheet = false },
      )
    }
  }
}

@Composable
private fun PlayerGestureHintOverlay(
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = LocalNetCruiserColors.current
  Box(
    modifier =
      modifier
        .background(Color(0xCC0D0D10))
        .clickable(onClick = onDismiss)
        .padding(24.dp)
        .testTag("player_gesture_hint_overlay"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = Color(0xFF17181E),
      border = BorderStroke(1.dp, colors.brandAccent.copy(alpha = 0.45f)),
      modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().clickable(enabled = false) {},
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "Cinema Gestures",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
          )
          Text(
            text = "Quick touch controls during playback. Reopen anytime via ? below.",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFBFC2CC),
          )
        }

        GestureHintRow(
          icon = Icons.Default.BrightnessHigh,
          tint = colors.amberAccent,
          title = "Left side swipe",
          subtitle = "Drag up or down to adjust screen brightness",
        )
        GestureHintRow(
          icon = Icons.AutoMirrored.Filled.VolumeUp,
          tint = colors.brandAccent,
          title = "Right side swipe",
          subtitle = "Drag up or down to adjust media volume",
        )
        GestureHintRow(
          icon = Icons.Default.FastForward,
          tint = colors.brandAccent,
          title = "Horizontal swipe or double-tap",
          subtitle = "Scrub smoothly or double-tap left/right to jump ±10s",
        )
        GestureHintRow(
          icon = Icons.Default.Speed,
          tint = colors.emeraldShield,
          title = "Long-press & hold",
          subtitle = "Boost playback to 2.0x while holding down",
        )
        GestureHintRow(
          icon = Icons.Default.Lock,
          tint = colors.amberAccent,
          title = "Lock controls",
          subtitle = "Prevent accidental touches; tap the unlock pill to restore",
        )

        Button(
          onClick = onDismiss,
          shape = RoundedCornerShape(14.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.brandAccent,
              contentColor = colors.onBrandAccent,
            ),
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("dismiss_player_gesture_hint_button"),
        ) {
          Text("Got it", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
        }
      }
    }
  }
}

@Composable
private fun GestureHintRow(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  tint: Color,
  title: String,
  subtitle: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = tint.copy(alpha = 0.16f),
      modifier = Modifier.size(40.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
      }
    }
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = Color.White,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = Color(0xFFBFC2CC),
      )
    }
  }
}

@Composable
private fun GestureLevelPill(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  fraction: Float,
  accent: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = Color(0xD9121216),
    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
    modifier = modifier.width(176.dp),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
      }
      LinearProgressIndicator(
        progress = { fraction.coerceIn(0f, 1f) },
        color = accent,
        trackColor = Color.White.copy(alpha = 0.2f),
      )
    }
  }
}
