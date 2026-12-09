package com.example.media

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.util.ArrayList

/**
 * Configures ExoPlayer to prefer FFmpeg audio extension decoders (AC3, E-AC3, DTS, TrueHD,
 * FLAC, ALAC, Vorbis, Opus) while keeping video decoding on platform hardware MediaCodec
 * decoders (HEVC, AV1, VP9, H.264) with automatic codec fallback enabled.
 */
@OptIn(UnstableApi::class)
class NetCruiserRenderersFactory(
  context: Context,
) : DefaultRenderersFactory(context.applicationContext) {

  init {
    setExtensionRendererMode(EXTENSION_RENDERER_MODE_PREFER)
    setEnableDecoderFallback(true)
  }

  override fun buildVideoRenderers(
    context: Context,
    extensionRendererMode: Int,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: VideoRendererEventListener,
    allowedVideoJoiningTimeMs: Long,
    out: ArrayList<Renderer>,
  ) {
    // Keep video decoding on platform hardware/system MediaCodec (HEVC / AV1 / H.264).
    super.buildVideoRenderers(
      context,
      EXTENSION_RENDERER_MODE_OFF,
      mediaCodecSelector,
      enableDecoderFallback,
      eventHandler,
      eventListener,
      allowedVideoJoiningTimeMs,
      out,
    )
  }

  override fun buildAudioRenderers(
    context: Context,
    extensionRendererMode: Int,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    audioSink: AudioSink,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    out: ArrayList<Renderer>,
  ) {
    super.buildAudioRenderers(
      context,
      extensionRendererMode,
      mediaCodecSelector,
      enableDecoderFallback,
      audioSink,
      eventHandler,
      eventListener,
      out,
    )
    if (extensionRendererMode != EXTENSION_RENDERER_MODE_OFF && out.none { it is FfmpegAudioRenderer }) {
      val ffmpegAvailable = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)
      if (ffmpegAvailable) {
        val insertIdx = if (extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER) 0 else out.size
        out.add(insertIdx, FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
      }
    }
  }

  internal fun buildAudioRenderersForInspection(
    context: Context,
    handler: Handler,
    audioListener: AudioRendererEventListener,
    audioSink: AudioSink,
  ): List<Renderer> {
    val renderers = ArrayList<Renderer>()
    buildAudioRenderers(
      context = context,
      extensionRendererMode = EXTENSION_RENDERER_MODE_PREFER,
      mediaCodecSelector = MediaCodecSelector.DEFAULT,
      enableDecoderFallback = true,
      audioSink = audioSink,
      eventHandler = handler,
      eventListener = audioListener,
      out = renderers,
    )
    return renderers
  }

  internal fun buildVideoRenderersForInspection(
    context: Context,
    handler: Handler,
    videoListener: VideoRendererEventListener,
  ): List<Renderer> {
    val renderers = ArrayList<Renderer>()
    buildVideoRenderers(
      context = context,
      extensionRendererMode = EXTENSION_RENDERER_MODE_PREFER,
      mediaCodecSelector = MediaCodecSelector.DEFAULT,
      enableDecoderFallback = true,
      eventHandler = handler,
      eventListener = videoListener,
      allowedVideoJoiningTimeMs = DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS,
      out = renderers,
    )
    return renderers
  }
}
