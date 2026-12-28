package io.betterstremio.tv.ui

import android.text.SpannableStringBuilder
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser

/**
 * WebVTT cues without a place of their own get a fixed line from the bottom, which ignores the bottom
 * padding: the chosen position, and moving up for the controls. This takes the line away again, and
 * joins cues shown together into one so they don't cover each other.
 */
@OptIn(UnstableApi::class)
class BottomCuesParser(private val parser: SubtitleParser) : SubtitleParser by parser {
    override fun parse(data: ByteArray, offset: Int, length: Int, outputOptions: SubtitleParser.OutputOptions, output: Consumer<CuesWithTiming>) =
        parser.parse(data, offset, length, outputOptions) { group ->
            output.accept(CuesWithTiming(freeBottomCues(group.cues), group.startTimeUs, group.durationUs))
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
    val text = SpannableStringBuilder()
    sorted.forEach { cue ->
        if (text.isNotEmpty()) text.append('\n')
        text.append(cue.text)
    }
    return placed + sorted.last().buildUpon().setText(text).setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET).build()
}
