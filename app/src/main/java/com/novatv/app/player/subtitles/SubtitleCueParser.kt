package com.novatv.app.player.subtitles

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import com.novatv.app.data.model.SubtitleFormat

data class TimedSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

/**
 * Parses UTF-8 SubRip (.srt) and WebVTT (.vtt) subtitle payloads into timed cues
 * and resolves active cue text with real-time synchronization offset support.
 */
object SubtitleCueParser {

    private val tagRegex = Regex("<[^>]+>")
    private val entityRegex = Regex("&(#x[0-9a-fA-F]+|#\\d+|amp|lt|gt|quot|apos|nbsp);", RegexOption.IGNORE_CASE)

    /** Decode common subtitle encodings without silently turning Arabic text into mojibake. */
    fun decode(bytes: ByteArray, declaredCharset: String? = null): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        }

        val declared = declaredCharset?.let { name ->
            runCatching { Charset.forName(name) }.getOrNull()
        }
        if (declared != null) {
            val decoded = String(bytes, declared)
            if (!decoded.contains('\uFFFD')) return decoded
        }

        val utf8 = String(bytes, StandardCharsets.UTF_8)
        val replacementRatio = utf8.count { it == '\uFFFD' }.toDouble() / utf8.length.coerceAtLeast(1)
        if (replacementRatio <= 0.01) return utf8

        // Legacy Arabic SRT files are commonly distributed in Windows-1256.
        return runCatching { String(bytes, Charset.forName("windows-1256")) }.getOrDefault(utf8)
    }

    private fun decodeHtmlEntities(value: String): String = entityRegex.replace(value) { match ->
        val token = match.groupValues[1]
        when {
            token.equals("amp", true) -> "&"
            token.equals("lt", true) -> "<"
            token.equals("gt", true) -> ">"
            token.equals("quot", true) -> "\""
            token.equals("apos", true) -> "'"
            token.equals("nbsp", true) -> " "
            token.startsWith("#x", true) -> token.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: match.value
            token.startsWith("#") -> token.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: match.value
            else -> match.value
        }
    }

    fun parse(rawContent: String, formatHint: SubtitleFormat? = null): List<TimedSubtitleCue> {
        val cleaned = rawContent.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n")
        val isVtt = formatHint == SubtitleFormat.VTT ||
            cleaned.trimStart().startsWith("WEBVTT", ignoreCase = true)

        val blocks = cleaned.split(Regex("\n\\s*\n"))
        val cues = mutableListOf<TimedSubtitleCue>()

        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            if (isVtt && (lines[0].startsWith("WEBVTT", ignoreCase = true) ||
                    lines[0].startsWith("NOTE", ignoreCase = true) ||
                    lines[0].startsWith("STYLE", ignoreCase = true))
            ) {
                continue
            }

            val timingLineIndex = lines.indexOfFirst { it.contains("-->") }
            if (timingLineIndex < 0) continue

            val timingParts = lines[timingLineIndex].split("-->")
            if (timingParts.size != 2) continue

            val startMs = parseTimestampMs(timingParts[0].trim()) ?: continue
            val endToken = timingParts[1].trim().split(Regex("\\s+")).firstOrNull() ?: continue
            val endMs = parseTimestampMs(endToken) ?: continue
            if (endMs <= startMs) continue

            val textLines = lines.drop(timingLineIndex + 1)
                .joinToString("\n")
                .let(::decodeHtmlEntities)
                .replace(tagRegex, "")
                .trim()

            if (textLines.isNotEmpty()) {
                cues.add(TimedSubtitleCue(startMs = startMs, endMs = endMs, text = textLines))
            }
        }

        return cues.sortedBy { it.startMs }
    }

    /**
     * Resolves active subtitle cue(s) at [positionMs] shifted by [syncOffsetMs].
     * Positive syncOffsetMs delays subtitles; negative advances them.
     */
    fun findActiveText(
        cues: List<TimedSubtitleCue>,
        positionMs: Long,
        syncOffsetMs: Long = 0L
    ): String {
        if (cues.isEmpty()) return ""
        val effectiveTimeMs = positionMs - syncOffsetMs
        if (effectiveTimeMs < 0L) return ""

        return cues
            .filter { effectiveTimeMs in it.startMs..it.endMs }
            .joinToString("\n") { it.text }
    }

    fun parseTimestampMs(rawToken: String): Long? {
        val normalized = rawToken.trim().replace(',', '.')
        val parts = normalized.split(':')
        return when (parts.size) {
            3 -> {
                val hours = parts[0].toLongOrNull() ?: return null
                val minutes = parts[1].toLongOrNull() ?: return null
                val secParts = parts[2].split('.')
                val seconds = secParts[0].toLongOrNull() ?: return null
                val millis = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
                hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + millis
            }
            2 -> {
                val minutes = parts[0].toLongOrNull() ?: return null
                val secParts = parts[1].split('.')
                val seconds = secParts[0].toLongOrNull() ?: return null
                val millis = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
                minutes * 60_000L + seconds * 1_000L + millis
            }
            else -> null
        }
    }
}
