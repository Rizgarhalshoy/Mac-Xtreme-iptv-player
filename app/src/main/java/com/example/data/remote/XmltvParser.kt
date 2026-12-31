package com.example.data.remote

import android.util.Xml
import com.example.data.local.EpgProgramEntity
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object XmltvParser {

    fun parse(
        portalId: Long,
        inputStream: InputStream,
        maxPrograms: Int = 6000,
    ): List<EpgProgramEntity> {
        val programs = mutableListOf<EpgProgramEntity>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, "UTF-8")

        val now = System.currentTimeMillis()
        val windowStart = now - 24L * 60 * 60 * 1000
        val windowEnd = now + 48L * 60 * 60 * 1000

        var eventType = parser.eventType
        var currentChannelId: String? = null
        var currentStartMs = 0L
        var currentEndMs = 0L
        var currentTitle = ""
        var currentDesc = ""
        var inProgramme = false
        var currentTag = ""

        while (eventType != XmlPullParser.END_DOCUMENT && programs.size < maxPrograms) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.lowercase()
                    if (currentTag == "programme") {
                        inProgramme = true
                        currentChannelId = parser.getAttributeValue(null, "channel").orEmpty()
                        currentStartMs = parseXmltvDate(parser.getAttributeValue(null, "start"))
                        currentEndMs = parseXmltvDate(parser.getAttributeValue(null, "stop"))
                        currentTitle = ""
                        currentDesc = ""
                    }
                }

                XmlPullParser.TEXT -> {
                    if (inProgramme) {
                        val text = parser.text?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "title" -> if (currentTitle.isEmpty()) currentTitle = text
                                "desc" -> if (currentDesc.isEmpty()) currentDesc = text
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase()
                    if (tag == "programme" && inProgramme) {
                        if (!currentChannelId.isNullOrBlank() &&
                            currentTitle.isNotBlank() &&
                            currentStartMs > 0L &&
                            currentEndMs >= currentStartMs &&
                            currentEndMs >= windowStart &&
                            currentStartMs <= windowEnd
                        ) {
                            programs += EpgProgramEntity(
                                portalId = portalId,
                                channelEpgId = currentChannelId,
                                title = currentTitle,
                                description = currentDesc,
                                startTimeMs = currentStartMs,
                                endTimeMs = currentEndMs,
                            )
                        }
                        inProgramme = false
                        currentChannelId = null
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }

        return programs
    }

    private fun parseXmltvDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val cleaned = raw.trim()
        return try {
            if (cleaned.contains(' ')) {
                val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
                fmt.parse(cleaned)?.time ?: 0L
            } else {
                val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                fmt.parse(cleaned.take(14))?.time ?: 0L
            }
        } catch (_: Exception) {
            0L
        }
    }
}
