package io.betterstremio.tv.ui

import android.text.SpannableStringBuilder
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser

/** Codes that styled subtitles leave behind when they are turned into WebVTT, such as `{\an8}`. */
private val STYLE_CODES = Regex("""\{\\[^}\n]*\}""")
private val TOP_CODE = Regex("""\\an[789]""")

/** Whether [codes] put the line at the top of the picture. */
internal fun placesOnTop(codes: String) = TOP_CODE.containsMatchIn(codes)

/** The style codes in [text], from the last to the first. */
internal fun styleCodes(text: CharSequence): List<MatchResult> = if ('{' in text) STYLE_CODES.findAll(text).toList().asReversed() else emptyList()

/**
 * WebVTT cues without a place of their own get a fixed line from the bottom, which ignores the bottom
 * padding: the chosen position, and moving up for the controls. This takes the line away again, and
 * joins cues shown together into one so they don't cover each other. It also takes out style codes,
 * and puts lines at the top that a code places there.
 */
@OptIn(UnstableApi::class)
class BottomCuesParser(private val parser: SubtitleParser) : SubtitleParser by parser {
    override fun parse(data: ByteArray, offset: Int, length: Int, outputOptions: SubtitleParser.OutputOptions, output: Consumer<CuesWithTiming>) =
        parser.parse(data, offset, length, outputOptions) { group ->
            output.accept(CuesWithTiming(placeCues(group.cues), group.startTimeUs, group.durationUs))
        }
}

@OptIn(UnstableApi::class)
private fun placeCues(cues: List<Cue>): List<Cue> {
    val top = mutableListOf<CharSequence>()
    val rest = cues.mapNotNull { cue ->
        val text = cue.text ?: return@mapNotNull cue
        val codes = styleCodes(text)
        if (codes.isEmpty()) return@mapNotNull cue
        val plain = SpannableStringBuilder(text)
        codes.forEach { plain.delete(it.range.first, it.range.last + 1) }
        when {
            plain.isBlank() -> null
            placesOnTop(codes.joinToString("") { it.value }) -> { top += plain; null }
            else -> cue.buildUpon().setText(plain).build()
        }
    }
    val placed = freeBottomCues(rest)
    if (top.isEmpty()) return placed
    return placed + Cue.Builder().setText(joined(top)).setLine(0.04f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START).build()
}

private fun joined(texts: List<CharSequence>) = SpannableStringBuilder().apply {
    texts.forEach { text ->
        if (isNotEmpty()) append('\n')
        append(text)
    }
}

@OptIn(UnstableApi::class)
private fun freeBottomCues(cues: List<Cue>): List<Cue> {
    val (bottom, placed) = cues.partition {
        it.text != null && it.lineType == Cue.LINE_TYPE_NUMBER && it.line < 0 && it.line != Cue.DIMEN_UNSET &&
            (it.position == Cue.DIMEN_UNSET || it.position == 0.5f)
    }
    if (bottom.isEmpty()) return cues
    // -1 is the lowest line.
    val sorted = bottom.sortedBy { it.line }
    return placed + sorted.last().buildUpon().setText(joined(sorted.mapNotNull { it.text })).setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET).build()
}
