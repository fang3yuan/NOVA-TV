package com.novatv.app

import com.novatv.app.data.model.SubtitleFormat
import com.novatv.app.player.subtitles.SubtitleCueParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubtitleCueParserTest {
    @Test
    fun decodesWindows1256ArabicSubtitle() {
        val original = "1\n00:00:01,000 --> 00:00:02,000\nمرحبا\n"
        val bytes = original.toByteArray(Charset.forName("windows-1256"))
        val decoded = SubtitleCueParser.decode(bytes)
        val cues = SubtitleCueParser.parse(decoded, SubtitleFormat.SRT)
        assertEquals("مرحبا", cues.single().text)
    }

    @Test
    fun decodesHtmlEntitiesAndRemovesEscapedFormattingTags() {
        val content = "1\n00:00:01,000 --> 00:00:02,000\n&lt;i&gt;مرحبا &amp; أهلاً&lt;/i&gt;\n"
        val cues = SubtitleCueParser.parse(content, SubtitleFormat.SRT)
        assertEquals("مرحبا & أهلاً", cues.single().text)
    }

    @Test
    fun preservesMeaningfulMusicSymbols() {
        val content = "1\n00:00:01,000 --> 00:00:02,000\n♪ مرحباً ♪\n"
        val cues = SubtitleCueParser.parse(content, SubtitleFormat.SRT)
        assertTrue(cues.single().text.contains("♪"))
    }
}
