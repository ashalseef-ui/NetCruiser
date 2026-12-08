package com.example.ui.screens.media

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.ui.PlayerView
import com.example.media.MediaPlayerUiState
import com.example.ui.theme.LocalVoltColors

@OptIn(UnstableApi::class)
@Composable
fun MediaPlayerOverlay(
  state: MediaPlayerUiState,
  controller: MediaController?,
  isInPipMode: Boolean,
  onTogglePlayPause: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onSeekBy: (Long) -> Unit,
  onSelectSpeed: (Float) -> Unit,
  onToggleMute: () -> Unit,
  onToggleLoop: () -> Unit,
  onCycleResizeMode: () -> Unit,
  onEnterPip: () -> Unit,
  onMinimize: () -> Unit,
  onDownload: () -> Unit,
  onOpenExternal: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalVoltColors.current
  var showControls by remember { mutableStateOf(true) }
  var isControlsLocked by remember { mutableStateOf(false) }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(Color.Black)
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          enabled = !isInPipMode,
        ) {
          showControls = !showControls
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
            player = controller
            keepScreenOn = true
            playerViewRef = this
          }
        },
        update = { view ->
          if (view.player !== controller) view.player = controller
          view.resizeMode = state.resizeMode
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
                    voltColors.brandAccent.copy(alpha = 0.24f),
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
            color = voltColors.brandAccent.copy(alpha = 0.16f),
            border = BorderStroke(1.dp, voltColors.brandAccent.copy(alpha = 0.35f)),
            modifier = Modifier.size(116.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = null,
                tint = voltColors.brandAccent,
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
        color = voltColors.brandAccent,
        modifier = Modifier.align(Alignment.Center),
      )
    }

    if (isControlsLocked && showControls && !isInPipMode) {
      Surface(
        shape = CircleShape,
        color = Color(0xCC121216),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
        modifier =
          Modifier.align(Alignment.BottomStart)
            .padding(20.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable { isControlsLocked = false },
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            Icons.Default.Lock,
            contentDescription = "Unlock player",
            tint = voltColors.amberAccent,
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
          onSeekBy = onSeekBy,
          onTogglePlayPause = onTogglePlayPause,
          modifier = Modifier.align(Alignment.Center),
        )

        PlayerBottomScrubber(
          state = state,
          onSeekTo = onSeekTo,
          onLockControls = { isControlsLocked = true },
          onSelectSpeed = onSelectSpeed,
          onCycleResizeMode = onCycleResizeMode,
          onOpenExternal = onOpenExternal,
          modifier = Modifier.align(Alignment.BottomCenter),
        )
      }
    }
  }
}
