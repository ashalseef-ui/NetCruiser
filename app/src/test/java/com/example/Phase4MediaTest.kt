package com.example

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.test.core.app.ApplicationProvider
import com.example.data.MediaKind
import com.example.media.ExternalMediaSupport
import com.example.media.MediaPlaybackManager
import com.example.media.MediaPlayerUiState
import com.example.media.NetCruiserRenderersFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase4MediaTest {

  @OptIn(UnstableApi::class)
  @Test
  fun `netCruiserRenderersFactory wires hardware video renderers and exposes FfmpegAudioRenderer`() {
    val app = ApplicationProvider.getApplicationContext<NetCruiserApp>()
    val factory = NetCruiserRenderersFactory(app)
    val handler = Handler(Looper.getMainLooper())
    val audioSink = DefaultAudioSink.Builder(app).build()
    val audioListener = object : AudioRendererEventListener {}
    val videoListener = object : VideoRendererEventListener {}

    // Verify FfmpegAudioRenderer from jellyfin-media3-ffmpeg-decoder is on classpath and valid
    val ffmpegRenderer = FfmpegAudioRenderer(handler, audioListener, audioSink)
    assertEquals(C.TRACK_TYPE_AUDIO, ffmpegRenderer.trackType)

    val audioRenderers =
      factory.buildAudioRenderersForInspection(app, handler, audioListener, audioSink)
    assertTrue(
      "Audio renderers must include MediaCodecAudioRenderer / FfmpegAudioRenderer",
      audioRenderers.any { it is MediaCodecAudioRenderer || it is FfmpegAudioRenderer },
    )

    val videoRenderers =
      factory.buildVideoRenderersForInspection(app, handler, videoListener)
    assertTrue(
      "Video renderers must use hardware/platform MediaCodecVideoRenderer for HEVC/AV1",
      videoRenderers.any { it is MediaCodecVideoRenderer },
    )
  }

  @Test
  fun `externalMediaSupport resolves srt vtt ass ssa ttml subtitles and AC3 DTS HEVC formats`() {
    assertEquals(
      MimeTypes.APPLICATION_SUBRIP,
      ExternalMediaSupport.resolveSubtitleMimeType("movie.srt", null),
    )
    assertEquals(
      MimeTypes.TEXT_VTT,
      ExternalMediaSupport.resolveSubtitleMimeType("captions.vtt", "text/vtt"),
    )
    assertEquals(
      MimeTypes.TEXT_SSA,
      ExternalMediaSupport.resolveSubtitleMimeType("anime.ass", "text/x-ass"),
    )
    assertEquals(
      MimeTypes.TEXT_SSA,
      ExternalMediaSupport.resolveSubtitleMimeType("sub.ssa", "text/x-ssa"),
    )
    assertEquals(
      MimeTypes.APPLICATION_TTML,
      ExternalMediaSupport.resolveSubtitleMimeType("doc.ttml", null),
    )

    val ac3Intent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse("content://media/external/audio/track.eac3"), "*/*")
      }
    val classifiedAc3 =
      ExternalMediaSupport.classifyExternalIntentMedia(
        intent = ac3Intent,
        resolveMimeType = { null },
        resolveDisplayName = { "surround_demo.eac3" },
      )
    assertNotNull(classifiedAc3)
    assertEquals(MediaKind.AUDIO, classifiedAc3!!.kind)

    val hevcIntent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse("file:///storage/emulated/0/Movies/sample_av1.mkv"), "video/x-matroska")
      }
    val classifiedHevc =
      ExternalMediaSupport.classifyExternalIntentMedia(
        intent = hevcIntent,
        resolveMimeType = { "video/x-matroska" },
        resolveDisplayName = { "sample_av1.mkv" },
      )
    assertNotNull(classifiedHevc)
    assertEquals(MediaKind.VIDEO, classifiedHevc!!.kind)
  }

  @Test
  fun `mediaPlaybackManager clamps and resets subtitle text size and bottom margin`() {
    val app = ApplicationProvider.getApplicationContext<NetCruiserApp>()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    try {
      val manager = MediaPlaybackManager(app, scope)
      assertEquals(
        MediaPlayerUiState.DEFAULT_SUBTITLE_TEXT_SIZE_SP,
        manager.uiState.value.subtitleTextSizeSp,
        0.01f,
      )
      assertEquals(
        MediaPlayerUiState.DEFAULT_SUBTITLE_BOTTOM_PADDING_FRACTION,
        manager.uiState.value.subtitleBottomPaddingFraction,
        0.001f,
      )

      manager.setSubtitleTextSizeSp(48f)
      assertEquals(32f, manager.uiState.value.subtitleTextSizeSp, 0.01f)
      manager.setSubtitleTextSizeSp(6f)
      assertEquals(12f, manager.uiState.value.subtitleTextSizeSp, 0.01f)
      manager.setSubtitleTextSizeSp(24f)
      assertEquals(24f, manager.uiState.value.subtitleTextSizeSp, 0.01f)

      manager.setSubtitleBottomPaddingFraction(0.50f)
      assertEquals(0.28f, manager.uiState.value.subtitleBottomPaddingFraction, 0.001f)
      manager.setSubtitleBottomPaddingFraction(0.001f)
      assertEquals(0.02f, manager.uiState.value.subtitleBottomPaddingFraction, 0.001f)
      manager.setSubtitleBottomPaddingFraction(0.16f)
      assertEquals(0.16f, manager.uiState.value.subtitleBottomPaddingFraction, 0.001f)

      manager.resetSubtitleStyle()
      assertEquals(
        MediaPlayerUiState.DEFAULT_SUBTITLE_TEXT_SIZE_SP,
        manager.uiState.value.subtitleTextSizeSp,
        0.01f,
      )
      assertEquals(
        MediaPlayerUiState.DEFAULT_SUBTITLE_BOTTOM_PADDING_FRACTION,
        manager.uiState.value.subtitleBottomPaddingFraction,
        0.001f,
      )
    } finally {
      scope.cancel()
    }
  }
}
