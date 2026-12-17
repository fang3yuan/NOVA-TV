package com.novatv.app.player.iptv

import com.novatv.app.data.model.EpgProgram
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.Reader
import java.io.StringReader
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
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newPullParser()
        parser.setInput(reader)

        val currentByChannel = HashMap<String, EpgProgram>()
        var parsedCount = 0

        var eventType = parser.eventType
        var activeChannelId: String? = null
        var activeStartMs: Long? = null
        var activeEndMs: Long? = null
        var activeTitle = ""
        var activeDesc = ""
        var currentTag: String? = null

        while (eventType != XmlPullParser.END_DOCUMENT && parsedCount < MAX_PARSED_PROGRAMS) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name?.lowercase(Locale.US)
                    if (currentTag == "programme") {
                        activeChannelId = parser.getAttributeValue(null, "channel")?.trim()
                        activeStartMs = parseXmltvTimestamp(parser.getAttributeValue(null, "start"))
                        activeEndMs = parseXmltvTimestamp(parser.getAttributeValue(null, "stop"))
                        activeTitle = ""
                        activeDesc = ""
                    }
                }

                XmlPullParser.TEXT -> {
                    if (activeChannelId != null) {
                        val txt = parser.text.orEmpty().trim()
                        if (txt.isNotEmpty()) {
                            when (currentTag) {
                                "title" -> if (activeTitle.isEmpty()) activeTitle = txt
                                "desc" -> if (activeDesc.isEmpty()) activeDesc = txt
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("programme", ignoreCase = true)) {
                        val channelId = activeChannelId
                        val start = activeStartMs
                        val end = activeEndMs
                        if (!channelId.isNullOrBlank() && start != null && end != null && activeTitle.isNotBlank()) {
                            if (nowEpochMs in start..end) {
                                currentByChannel[channelId] = EpgProgram(
                                    channelTvgId = channelId,
                                    title = activeTitle,
                                    description = activeDesc,
                                    startEpochMs = start,
                                    endEpochMs = end
                                )
                            }
                            parsedCount++
                        }
                        activeChannelId = null
                        activeStartMs = null
                        activeEndMs = null
                        activeTitle = ""
                        activeDesc = ""
                    }
                    currentTag = null
                }
            }
            eventType = parser.next()
        }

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
