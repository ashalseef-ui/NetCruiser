package com.example.ui.screens.media

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.media.MediaPlayerUiState
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LocalNetCruiserColors

@Composable
internal fun PlayerTopHudBar(
  state: MediaPlayerUiState,
  onMinimize: () -> Unit,
  onToggleMute: () -> Unit,
  onToggleLoop: () -> Unit,
  onOpenExternal: () -> Unit,
  onDownload: () -> Unit,
  onEnterPip: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalNetCruiserColors.current
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      modifier = Modifier.weight(1f),
    ) {
      IconButton(
        onClick = onMinimize,
        modifier = Modifier.testTag("player_minimize_button"),
      ) {
        Icon(
          imageVector = Icons.Default.KeyboardArrowDown,
          contentDescription = stringResource(R.string.cd_background_audio),
          tint = Color.White,
        )
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = state.activeMedia?.title ?: "NetCruiser Cinema",
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val subtitleLine =
          if (state.queue.size > 1) {
            "Queue ${state.currentQueueIndex + 1}/${state.queue.size} • ${state.activeMedia?.sourcePageUrl.orEmpty()}"
          } else {
            state.activeMedia?.sourcePageUrl.orEmpty()
          }
        Text(
          text = subtitleLine,
          style = MaterialTheme.typography.labelSmall,
          color = Color(0xFFD1D1DA),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
      IconButton(
        onClick = onToggleMute,
        modifier = Modifier.testTag("player_mute_button"),
      ) {
        Icon(
          imageVector =
            if (state.isMuted) Icons.AutoMirrored.Filled.VolumeOff
            else Icons.AutoMirrored.Filled.VolumeUp,
          contentDescription = if (state.isMuted) "Unmute" else "Mute",
          tint = if (state.isMuted) voltColors.amberAccent else Color.White,
        )
      }
      IconButton(
        onClick = onToggleLoop,
        modifier = Modifier.testTag("player_loop_button"),
      ) {
        Icon(
          imageVector = if (state.isLooping) Icons.Default.RepeatOne else Icons.Default.Repeat,
          contentDescription = "Toggle loop",
          tint = if (state.isLooping) voltColors.brandAccent else Color.White,
        )
      }
      IconButton(
        onClick = onOpenExternal,
        modifier = Modifier.testTag("player_external_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Filled.OpenInNew,
          contentDescription = "Open in external player",
          tint = Color.White,
        )
      }
      if (state.activeMedia?.url?.startsWith("http") == true) {
        IconButton(
          onClick = onDownload,
          modifier = Modifier.testTag("player_download_button"),
        ) {
          Icon(
            imageVector = Icons.Default.Download,
            contentDescription = stringResource(R.string.cd_download_media),
            tint = Color.White,
          )
        }
      }
      if (state.hasVideoTrack) {
        IconButton(
          onClick = onEnterPip,
          modifier = Modifier.testTag("player_pip_button"),
        ) {
          Icon(
            imageVector = Icons.Default.PictureInPictureAlt,
            contentDescription = stringResource(R.string.cd_pip),
            tint = voltColors.brandAccent,
          )
        }
      }
      IconButton(
        onClick = onClose,
        modifier = Modifier.testTag("player_close_button"),
      ) {
        Icon(
          imageVector = Icons.Default.Close,
          contentDescription = stringResource(R.string.cd_close_player),
          tint = Color.White,
        )
      }
    }
  }
}

@Composable
internal fun PlayerCenterTransport(
  isPlaying: Boolean,
  showQueueControls: Boolean,
  hasPrevious: Boolean,
  hasNext: Boolean,
  onPreviousTrack: () -> Unit,
  onNextTrack: () -> Unit,
  onSeekBy: (Long) -> Unit,
  onTogglePlayPause: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalNetCruiserColors.current
  Row(
    modifier = modifier,
    horizontalArrangement = Arrangement.spacedBy(18.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (showQueueControls) {
      IconButton(
        onClick = onPreviousTrack,
        enabled = hasPrevious,
        modifier = Modifier.size(48.dp).testTag("player_previous_track_button"),
      ) {
        Icon(
          imageVector = Icons.Default.SkipPrevious,
          contentDescription = "Previous track",
          tint = if (hasPrevious) Color.White else Color.White.copy(alpha = 0.35f),
          modifier = Modifier.size(30.dp),
        )
      }
    }

    IconButton(
      onClick = { onSeekBy(-10_000L) },
      modifier = Modifier.size(52.dp).testTag("player_rewind_button"),
    ) {
      Icon(
        imageVector = Icons.Default.Replay10,
        contentDescription = stringResource(R.string.cd_seek_back),
        tint = Color.White,
        modifier = Modifier.size(34.dp),
      )
    }

    Surface(
      shape = CircleShape,
      color = voltColors.brandAccent,
      modifier =
        Modifier.size(70.dp)
          .clip(CircleShape)
          .clickable(onClick = onTogglePlayPause)
          .testTag("player_play_pause_button"),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
          contentDescription = stringResource(R.string.cd_play_pause),
          tint = voltColors.onBrandAccent,
          modifier = Modifier.size(38.dp),
        )
      }
    }

    IconButton(
      onClick = { onSeekBy(10_000L) },
      modifier = Modifier.size(52.dp).testTag("player_forward_button"),
    ) {
      Icon(
        imageVector = Icons.Default.Forward10,
        contentDescription = stringResource(R.string.cd_seek_forward),
        tint = Color.White,
        modifier = Modifier.size(34.dp),
      )
    }

    if (showQueueControls) {
      IconButton(
        onClick = onNextTrack,
        enabled = hasNext,
        modifier = Modifier.size(48.dp).testTag("player_next_track_button"),
      ) {
        Icon(
          imageVector = Icons.Default.SkipNext,
          contentDescription = "Next track",
          tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.35f),
          modifier = Modifier.size(30.dp),
        )
      }
    }
  }
}

@Composable
internal fun PlayerBottomScrubber(
  state: MediaPlayerUiState,
  onSeekTo: (Long) -> Unit,
  onLockControls: () -> Unit,
  onOpenAdvancedSheet: () -> Unit,
  onCycleResizeMode: () -> Unit,
  onToggleLandscapeLock: () -> Unit,
  onOpenExternal: () -> Unit,
  onShowGestureHint: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalNetCruiserColors.current
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    state.errorMessage?.let { error ->
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.9f),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = error,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White,
            modifier = Modifier.weight(1f),
          )
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color.White.copy(alpha = 0.2f),
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpenExternal),
          ) {
            Text(
              text = "External Player",
              style = MaterialTheme.typography.labelSmall,
              color = Color.White,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            )
          }
        }
      }
    }

    val duration = state.durationMs.coerceAtLeast(1L)
    val current = state.positionMs.coerceIn(0L, duration)
    val bufferedFraction = (state.bufferedPositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = 8.dp)
            .height(3.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.18f))
      ) {
        Box(
          modifier =
            Modifier.fillMaxWidth(bufferedFraction)
              .height(3.dp)
              .background(Color.White.copy(alpha = 0.42f))
        )
      }
      Slider(
        value = current.toFloat(),
        onValueChange = { onSeekTo(it.toLong()) },
        valueRange = 0f..duration.toFloat(),
        colors =
          SliderDefaults.colors(
            thumbColor = voltColors.brandAccent,
            activeTrackColor = voltColors.brandAccent,
            inactiveTrackColor = Color.Transparent,
          ),
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = formatDurationMs(state.positionMs),
        style = MaterialTheme.typography.labelMedium,
        color = Color.White,
      )

      if (state.abLoopStartMs != null || state.sleepTimerRemainingMs != null) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          state.abLoopStartMs?.let { start ->
            val endLabel = state.abLoopEndMs?.let { formatDurationMs(it) } ?: "..."
            Text(
              text = "A-B ${formatDurationMs(start)}-$endLabel",
              style = MaterialTheme.typography.labelSmall,
              color = voltColors.brandAccent,
            )
          }
          state.sleepTimerRemainingMs?.let { rem ->
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
              Icon(
                imageVector = Icons.Default.Bedtime,
                contentDescription = null,
                tint = voltColors.amberAccent,
                modifier = Modifier.size(12.dp),
              )
              Text(
                text = formatDurationMs(rem),
                style = MaterialTheme.typography.labelSmall,
                color = voltColors.amberAccent,
              )
            }
          }
        }
      }

      Text(
        text = formatDurationMs(state.durationMs),
        style = MaterialTheme.typography.labelMedium,
        color = Color.White.copy(alpha = 0.78f),
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(
        onClick = onLockControls,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("player_lock_button"),
      ) {
        Icon(
          imageVector = Icons.Default.LockOpen,
          contentDescription = "Lock controls",
          tint = Color.White,
          modifier = Modifier.size(18.dp),
        )
      }

      Row(
        modifier =
          Modifier.weight(1f)
            .padding(horizontal = 4.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        HudPillButton(
          label = "?",
          highlighted = false,
          onClick = onShowGestureHint,
          modifier = Modifier.testTag("player_gesture_help_chip"),
        )

        HudPillButton(
          label = "${state.playbackSpeed}x",
          highlighted = kotlin.math.abs(state.playbackSpeed - 1.0f) > 0.01f,
          onClick = onOpenAdvancedSheet,
          modifier = Modifier.testTag("player_speed_pill"),
        )

        HudPillButton(
          icon = Icons.Default.Tune,
          label = "Studio",
          highlighted =
            state.abLoopStartMs != null ||
              state.sleepTimerRemainingMs != null ||
              state.externalSubtitleName != null,
          onClick = onOpenAdvancedSheet,
          modifier = Modifier.testTag("player_studio_controls_button"),
        )

        if (state.hasVideoTrack) {
          HudPillButton(
            icon = Icons.Default.AspectRatio,
            label = state.resizeModeLabel,
            highlighted = state.resizeMode != 0,
            onClick = onCycleResizeMode,
            modifier = Modifier.testTag("player_resize_mode_button"),
          )
        }
      }

      if (state.hasVideoTrack) {
        IconButton(
          onClick = onToggleLandscapeLock,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("player_rotate_lock_button"),
        ) {
          Icon(
            imageVector = Icons.Default.ScreenRotation,
            contentDescription = "Toggle landscape rotation",
            tint = if (state.isLandscapeLocked) voltColors.brandAccent else Color.White,
            modifier = Modifier.size(19.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun HudPillButton(
  label: String,
  highlighted: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
  val voltColors = LocalNetCruiserColors.current
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = if (highlighted) voltColors.brandAccent else Color.White.copy(alpha = 0.14f),
    modifier =
      modifier
        .widthIn(min = 48.dp)
        .heightIn(min = 48.dp)
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(10.dp))
        .clickable(onClick = onClick),
  ) {
    val contentColor = if (highlighted) voltColors.onBrandAccent else Color.White
    Row(
      modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = contentColor,
          modifier = Modifier.size(15.dp),
        )
      }
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = contentColor,
        maxLines = 1,
      )
    }
  }
}

@Composable
fun MiniMediaPlayerBar(
  state: MediaPlayerUiState,
  onExpand: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onNextTrack: () -> Unit = {},
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalNetCruiserColors.current

  Surface(
    modifier =
      modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 4.dp)
        .clip(RoundedCornerShape(18.dp))
        .clickable(onClick = onExpand)
        .testTag("mini_media_player_bar"),
    shape = RoundedCornerShape(18.dp),
    color = voltColors.cardSurface,
    border = BorderStroke(1.dp, voltColors.brandAccent.copy(alpha = 0.45f)),
    tonalElevation = 8.dp,
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Box(
          modifier =
            Modifier.size(38.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(voltColors.brandAccent.copy(alpha = 0.16f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Default.GraphicEq,
            contentDescription = null,
            tint = voltColors.brandAccent,
            modifier = Modifier.size(20.dp),
          )
        }

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = state.activeMedia?.title ?: "Playing Media",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          val statusSuffix =
            if (state.queue.size > 1) "${state.currentQueueIndex + 1}/${state.queue.size} • Tap to expand"
            else "Tap to expand"
          Text(
            text = "${formatDurationMs(state.positionMs)} • $statusSuffix",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }

        IconButton(
          onClick = onTogglePlayPause,
          modifier = Modifier.testTag("mini_player_play_pause"),
        ) {
          Icon(
            imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = stringResource(R.string.cd_play_pause),
            tint = voltColors.brandAccent,
          )
        }

        if (state.hasNextInQueue) {
          IconButton(
            onClick = onNextTrack,
            modifier = Modifier.testTag("mini_player_next"),
          ) {
            Icon(
              imageVector = Icons.Default.SkipNext,
              contentDescription = "Next track",
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
        }

        IconButton(
          onClick = onClose,
          modifier = Modifier.testTag("mini_player_close"),
        ) {
          Icon(
            imageVector = Icons.Default.Close,
            contentDescription = stringResource(R.string.cd_close_player),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      val duration = state.durationMs.coerceAtLeast(1L)
      val progress = (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
      Box(
        modifier =
          Modifier.fillMaxWidth().height(2.5.dp).background(Color.White.copy(alpha = 0.08f))
      ) {
        Box(
          modifier =
            Modifier.fillMaxWidth(progress).height(2.5.dp).background(voltColors.brandAccent)
        )
      }
    }
  }
}
