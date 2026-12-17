package com.novatv.app.player.iptv

import com.novatv.app.data.model.EpgProgram
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.Reader
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Lightweight streaming XMLTV EPG parser that maps currently airing programs by channel tvg-id.
 * Never fabricates EPG entries when guide data is absent or out of window.
 */
object XmltvEpgParser {

    private const val MAX_PARSED_PROGRAMS = 10_000

    fun parseCurrentPrograms(
        rawXml: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Map<String, EpgProgram> {
        return StringReader(rawXml).use { reader ->
            parseCurrentPrograms(reader, nowEpochMs)
        }
    }

    fun parseCurrentPrograms(
        reader: Reader,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Map<String, EpgProgram> {
        val currentByChannel = LinkedHashMap<String, EpgProgram>()
        var parsedCount = 0

        val handler = object : DefaultHandler() {
            private var channelId: String? = null
            private var startMs: Long? = null
            private var endMs: Long? = null
            private var title = StringBuilder()
            private var description = StringBuilder()
            private var activeText: StringBuilder? = null

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                when ((localName?.takeIf { it.isNotBlank() } ?: qName.orEmpty()).lowercase(Locale.US)) {
                    "programme" -> {
                        channelId = attributes?.getValue("channel")?.trim()
                        startMs = parseXmltvTimestamp(attributes?.getValue("start"))
                        endMs = parseXmltvTimestamp(attributes?.getValue("stop"))
                        title = StringBuilder()
                        description = StringBuilder()
                        activeText = null
                    }
                    "title" -> if (channelId != null) activeText = title
                    "desc" -> if (channelId != null) activeText = description
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                activeText?.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (localName?.takeIf { it.isNotBlank() } ?: qName.orEmpty()).lowercase(Locale.US)
                if (tag == "title" || tag == "desc") activeText = null
                if (tag == "programme") {
                    val id = channelId
                    val start = startMs
                    val end = endMs
                    val cleanTitle = title.toString().trim()
                    if (!id.isNullOrBlank() && start != null && end != null && end >= start && cleanTitle.isNotBlank()) {
                        if (nowEpochMs in start..end) {
                            currentByChannel[id] = EpgProgram(
                                channelTvgId = id,
                                title = cleanTitle,
                                description = description.toString().trim(),
                                startEpochMs = start,
                                endEpochMs = end
                            )
                        }
                        parsedCount++
                    }
                    channelId = null
                    startMs = null
                    endMs = null
                    activeText = null
                }
            }
        }

        val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = false }.newSAXParser()
        parser.parse(InputSource(reader), handler)
        return currentByChannel
    }

    internal fun parseXmltvTimestamp(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
        val formats = listOf(
            "yyyyMMddHHmmss Z",
            "yyyyMMddHHmmss",
            "yyyyMMddHHmm Z",
            "yyyyMMddHHmm"
        )
        for (pattern in formats) {
            val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val parsed = runCatching { sdf.parse(cleaned)?.time }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}
