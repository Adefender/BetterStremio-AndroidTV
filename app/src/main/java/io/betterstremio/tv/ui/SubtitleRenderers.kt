package io.betterstremio.tv.ui

import android.content.Context
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.kt.withAssMkvSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.render.AssRenderer

/**
 * ExoPlayer with styled (ASS) subtitles drawn by libass while [keepAssStyle] says so. It is asked again on
 * every prepare, so switching only needs a new prepare.
 */
fun subtitlePlayer(context: Context, ass: AssHandler, delay: SubtitleDelay, keepAssStyle: () -> Boolean): ExoPlayer.Builder {
    val assParsers = AssSubtitleParserFactory(ass)
    val plainParsers = DefaultSubtitleParserFactory()
    val parsers = object : SubtitleParser.Factory {
        private val current get() = if (keepAssStyle()) assParsers else plainParsers
        override fun supportsFormat(format: Format) = current.supportsFormat(format)
        override fun getCueReplacementBehavior(format: Format) = current.getCueReplacementBehavior(format)
        override fun create(format: Format) = current.create(format).let { if (format.sampleMimeType == MimeTypes.TEXT_VTT) BottomCuesParser(it) else it }
    }
    val plainExtractors = DefaultExtractorsFactory()
    val assExtractors = DefaultExtractorsFactory().withAssMkvSupport(assParsers, ass)
    val extractors = ExtractorsFactory { (if (keepAssStyle()) assExtractors else plainExtractors).createExtractors() }
    return ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context), extractors).setSubtitleParserFactory(parsers))
        .setRenderersFactory(DelayedSubtitleRenderers(context, ass, delay))
}

/** How much later subtitles show than their file says, in microseconds. Negative is earlier. */
class SubtitleDelay {
    @Volatile
    var us: Long = 0
}

/** The usual renderers plus libass's, with the subtitle ones running [delay] behind. */
class DelayedSubtitleRenderers(context: Context, private val ass: AssHandler, private val delay: SubtitleDelay) : RenderersFactory {
    private val default = DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput,
    ): Array<Renderer> {
        val renderers = default.createRenderers(eventHandler, videoRendererEventListener, audioRendererEventListener, textRendererOutput, metadataRendererOutput)
        return (renderers.map { if (it.trackType == C.TRACK_TYPE_TEXT) Delayed(it) else it } + Delayed(AssRenderer(ass))).toTypedArray()
    }

    private inner class Delayed(renderer: Renderer) : ForwardingRenderer(renderer) {
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) = super.render(positionUs - delay.us, elapsedRealtimeUs)
    }
}
