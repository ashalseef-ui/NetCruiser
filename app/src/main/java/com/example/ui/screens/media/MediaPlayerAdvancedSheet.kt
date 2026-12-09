package com.example.ui.screens.media

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.MediaPlayerUiState
import com.example.media.SelectableTrackOption
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LocalNetCruiserColors
import java.util.Locale

private val allSpeedOptions = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)
private val sleepTimerMinutes = listOf(null, 15, 30, 45, 60)

@Composable
internal fun PlayerAdvancedControlSheet(
  state: MediaPlayerUiState,
  onSelectSpeed: (Float) -> Unit,
  onSelectPitch: (Float) -> Unit,
  onCycleAbLoop: () -> Unit,
  onClearAbLoop: () -> Unit,
  onSetSleepTimer: (Int?) -> Unit,
  onSelectTrack: (SelectableTrackOption) -> Unit,
  onResetAutoVideoQuality: () -> Unit,
  onDisableSubtitles: () -> Unit,
  onPickExternalSubtitle: () -> Unit,
  onSubtitleTextSizeChange: (Float) -> Unit,
  onSubtitleBottomPaddingChange: (Float) -> Unit,
  onResetSubtitleStyle: () -> Unit,
  onSelectQueueIndex: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val ncColors = LocalNetCruiserColors.current

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(Color(0x99000000))
        .clickable(onClick = onDismiss),
    contentAlignment = Alignment.BottomCenter,
  ) {
    Surface(
      shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
      color = Color(0xFF14151B),
      border = BorderStroke(1.dp, ncColors.cardBorder),
      modifier =
        Modifier.widthIn(max = 640.dp)
          .fillMaxWidth()
          .heightIn(max = 520.dp)
          .clickable(enabled = true, onClick = {}),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Playback Studio Controls",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag("player_advanced_close"),
          ) {
            Icon(Icons.Default.Close, contentDescription = "Close studio controls", tint = Color.White)
          }
        }

        // Speed & Pitch
        SectionHeader(icon = Icons.Default.Speed, title = "Playback Speed & Pitch")
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          allSpeedOptions.forEach { spd ->
            val selected = kotlin.math.abs(state.playbackSpeed - spd) < 0.01f
            StudioChoiceChip(
              label = "${spd}x",
              selected = selected,
              onClick = { onSelectSpeed(spd) },
            )
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = String.format(Locale.US, "Pitch %.2fx", state.playbackPitch),
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFFD1D1DA),
          )
          Slider(
            value = state.playbackPitch,
            onValueChange = onSelectPitch,
            valueRange = 0.75f..1.25f,
            modifier = Modifier.weight(1f),
            colors =
              SliderDefaults.colors(
                thumbColor = ncColors.brandAccent,
                activeTrackColor = ncColors.brandAccent,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f),
              ),
          )
          StudioChoiceChip(
            label = "Reset",
            selected = kotlin.math.abs(state.playbackPitch - 1.0f) < 0.02f,
            onClick = { onSelectPitch(1.0f) },
          )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

        // A-B Loop & Sleep Timer
        SectionHeader(icon = Icons.Default.Repeat, title = "A-B Segment Loop")
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          val abLabel =
            when {
              state.abLoopStartMs == null -> "Mark Point A"
              state.abLoopEndMs == null -> "Mark Point B (A: ${formatDurationMs(state.abLoopStartMs)})"
              else ->
                "Looping ${formatDurationMs(state.abLoopStartMs)} -> ${formatDurationMs(state.abLoopEndMs)}"
            }
          StudioChoiceChip(
            label = abLabel,
            selected = state.abLoopStartMs != null,
            onClick = onCycleAbLoop,
            modifier = Modifier.testTag("player_ab_loop_button"),
          )
          if (state.abLoopStartMs != null) {
            StudioChoiceChip(
              label = "Clear",
              selected = false,
              onClick = onClearAbLoop,
            )
          }
        }

        SectionHeader(icon = Icons.Default.Bedtime, title = "Sleep Timer")
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          sleepTimerMinutes.forEach { mins ->
            val label = if (mins == null) "Off" else "${mins}m"
            val selected =
              if (mins == null) state.sleepTimerRemainingMs == null
              else state.sleepTimerRemainingMs != null && state.sleepTimerSelectedMinutes == mins
            StudioChoiceChip(
              label = label,
              selected = selected,
              onClick = { onSetSleepTimer(mins) },
            )
          }
          state.sleepTimerRemainingMs?.let { rem ->
            Text(
              text = "Stops in ${formatDurationMs(rem)}",
              style = MaterialTheme.typography.labelMedium,
              color = ncColors.amberAccent,
              modifier = Modifier.align(Alignment.CenterVertically).padding(start = 6.dp),
            )
          }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

        // Video Quality Tracks
        if (state.videoTracks.isNotEmpty()) {
          SectionHeader(icon = Icons.Default.HighQuality, title = "Video Quality")
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            StudioChoiceChip(
              label = "Auto",
              selected = state.videoTracks.none { it.isSelected },
              onClick = onResetAutoVideoQuality,
            )
            state.videoTracks.forEach { track ->
              key("${track.groupIndex}_${track.trackIndex}") {
                val label = listOfNotNull(track.label, track.sublabel).joinToString(" • ")
                StudioChoiceChip(
                  label = label,
                  selected = track.isSelected,
                  onClick = { onSelectTrack(track) },
                )
              }
            }
          }
        }

        // Audio Tracks
        if (state.audioTracks.isNotEmpty()) {
          SectionHeader(icon = Icons.Default.MusicNote, title = "Audio Track")
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            state.audioTracks.forEach { track ->
              key("${track.groupIndex}_${track.trackIndex}") {
                val label = listOfNotNull(track.label, track.sublabel).joinToString(" • ")
                StudioChoiceChip(
                  label = label,
                  selected = track.isSelected,
                  onClick = { onSelectTrack(track) },
                )
              }
            }
          }
        }

        // Subtitles / Captions
        SectionHeader(icon = Icons.Default.ClosedCaption, title = "Subtitles & Captions")
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          StudioChoiceChip(
            label = "Off",
            selected = state.subtitlesDisabled || state.subtitleTracks.none { it.isSelected },
            onClick = onDisableSubtitles,
          )
          state.subtitleTracks.forEach { track ->
            key("${track.groupIndex}_${track.trackIndex}") {
              StudioChoiceChip(
                label = track.label,
                selected = !state.subtitlesDisabled && track.isSelected,
                onClick = { onSelectTrack(track) },
              )
            }
          }
        }
        OutlinedButton(
          onClick = onPickExternalSubtitle,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, ncColors.brandAccent.copy(alpha = 0.5f)),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
          modifier = Modifier.fillMaxWidth().testTag("player_load_subtitle_button"),
        ) {
          Icon(
            imageVector = Icons.Default.Subtitles,
            contentDescription = null,
            tint = ncColors.brandAccent,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text =
              state.externalSubtitleName?.let { "Subtitle Loaded: $it" }
                ?: "Load External Subtitle (.srt, .vtt, .ass)",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Subtitle Size: ${state.subtitleTextSizeSp.toInt()} sp",
              style = MaterialTheme.typography.labelMedium,
              color = Color(0xFFD1D1DA),
            )
            StudioChoiceChip(
              label = "Reset Style",
              selected =
                kotlin.math.abs(state.subtitleTextSizeSp - MediaPlayerUiState.DEFAULT_SUBTITLE_TEXT_SIZE_SP) < 0.5f &&
                  kotlin.math.abs(
                    state.subtitleBottomPaddingFraction - MediaPlayerUiState.DEFAULT_SUBTITLE_BOTTOM_PADDING_FRACTION
                  ) < 0.005f,
              onClick = onResetSubtitleStyle,
              modifier = Modifier.testTag("player_subtitle_style_reset"),
            )
          }
          Slider(
            value = state.subtitleTextSizeSp,
            onValueChange = onSubtitleTextSizeChange,
            valueRange = 12f..32f,
            modifier = Modifier.fillMaxWidth().testTag("player_subtitle_size_slider"),
            colors =
              SliderDefaults.colors(
                thumbColor = ncColors.brandAccent,
                activeTrackColor = ncColors.brandAccent,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f),
              ),
          )
          Text(
            text = "Subtitle Bottom Margin: ${(state.subtitleBottomPaddingFraction * 100f).toInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFFD1D1DA),
          )
          Slider(
            value = state.subtitleBottomPaddingFraction,
            onValueChange = onSubtitleBottomPaddingChange,
            valueRange = 0.02f..0.28f,
            modifier = Modifier.fillMaxWidth().testTag("player_subtitle_padding_slider"),
            colors =
              SliderDefaults.colors(
                thumbColor = ncColors.brandAccent,
                activeTrackColor = ncColors.brandAccent,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f),
              ),
          )
        }

        // Playlist / Queue
        if (state.queue.size > 1) {
          HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
          SectionHeader(
            icon = Icons.AutoMirrored.Filled.QueueMusic,
            title = "Up Next Queue (${state.currentQueueIndex + 1}/${state.queue.size})",
          )
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            state.queue.forEachIndexed { index, item ->
              key("${index}_${item.url}") {
                val isCurrent = index == state.currentQueueIndex
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color =
                    if (isCurrent) ncColors.brandAccent.copy(alpha = 0.22f)
                    else Color.White.copy(alpha = 0.06f),
                  border =
                    if (isCurrent) BorderStroke(1.dp, ncColors.brandAccent)
                    else null,
                  modifier =
                    Modifier.fillMaxWidth()
                      .minimumInteractiveComponentSize()
                      .clip(RoundedCornerShape(12.dp))
                      .clickable { onSelectQueueIndex(index) },
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Text(
                      text = "${index + 1}.",
                      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                      color = if (isCurrent) ncColors.brandAccent else Color(0xFFA0A4B0),
                    )
                    Text(
                      text = item.title,
                      style = MaterialTheme.typography.bodySmall,
                      color = Color.White,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f),
                    )
                  }
                }
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(6.dp))
      }
    }
  }
}

@Composable
private fun SectionHeader(icon: ImageVector, title: String) {
  val ncColors = LocalNetCruiserColors.current
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = ncColors.brandAccent,
      modifier = Modifier.size(17.dp),
    )
    Text(
      text = title,
      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
      color = Color.White,
    )
  }
}

@Composable
private fun StudioChoiceChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val ncColors = LocalNetCruiserColors.current
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = if (selected) ncColors.brandAccent else Color.White.copy(alpha = 0.12f),
    modifier = modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
      color = if (selected) ncColors.onBrandAccent else Color.White,
      maxLines = 1,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    )
  }
}
