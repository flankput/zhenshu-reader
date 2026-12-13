package com.yueye.reader.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SyncModelsTest {
    @Test
    fun `RemoteSeries and RemoteProgress chapterTitle parse accurately`() {
        val raw = """
            {
              "seriesKey": "series:d49f3746bbcc98eb",
              "title": "星海纪元",
              "segmentCount": 2,
              "totalBytes": 89500,
              "formats": ["DOCX", "MARKDOWN"],
              "updatedAt": 1796790050000,
              "segments": [
                {
                  "id": "e1",
                  "title": "星海纪元 第1-3章",
                  "format": "DOCX",
                  "entryKind": "FILE",
                  "sizeBytes": 42100,
                  "sha256": "abc123",
                  "relPath": "星海纪元/星海纪元 第1-3章.docx",
                  "fileName": "星海纪元 第1-3章.docx",
                  "updatedAt": 1796790000000,
                  "seriesKey": "series:d49f3746bbcc98eb",
                  "seriesTitle": "星海纪元",
                  "segmentLabel": "第1-3章",
                  "segmentOrder": 1
                }
              ],
              "progress": {
                "bookKey": "series:d49f3746bbcc98eb",
                "chapterIndex": 2,
                "chapterTitle": "第3章 远航",
                "scrollBlock": 4,
                "scrollOffset": 0,
                "percent": 31.5,
                "anchor": "锚点文本",
                "deviceName": "Pixel",
                "updatedAt": 1796790055000
              }
            }
        """.trimIndent()

        val series = RemoteSeries.fromJson(JSONObject(raw))
        assertEquals("series:d49f3746bbcc98eb", series.seriesKey)
        assertEquals("星海纪元", series.title)
        assertEquals(2, series.segmentCount)
        assertEquals(listOf("DOCX", "MARKDOWN"), series.formats)
        assertEquals(1, series.segments.size)
        assertEquals("第1-3章", series.segments[0].segmentLabel)
        assertEquals(1, series.segments[0].segmentOrder)
        assertNotNull(series.progress)
        assertEquals("第3章 远航", series.progress?.chapterTitle)
        assertEquals("第3章 远航", series.progress?.toJson()?.optString("chapterTitle"))
    }

    @Test
    fun `RemoteSettings 1_1_0 appearance fields roundtrip and 1_0_1 legacy payload leaves them null`() {
        val themesJson = """[{"id":"ct_1","name":"深海蓝","bgHex":"#142236","textHex":"","accentHex":"#B3643E","texture":"paper"}]"""
        val v110 = RemoteSettings(
            fontSize = 19,
            lineSpacing = 1.9,
            theme = "custom",
            readerMode = "scroll",
            keepAwake = true,
            firstLineIndent = true,
            paragraphSpacing = 16,
            horizontalMargin = 30,
            fontFamily = "serif",
            accentColor = "#B3643E",
            customBgColor = "#142236",
            customTextColor = "#DDE4DF",
            bgTexture = "paper",
            bgApplyGlobal = false,
            iconStyle = "twotone",
            buttonStyle = "minimal",
            iconTintMode = "accent",
            customThemesJson = themesJson,
            updatedAt = 123456L
        )
        val parsed = RemoteSettings.fromJson(v110.toJson())
        assertEquals(v110, parsed)

        val legacyJson = JSONObject(
            """
            {
              "fontSize": 20,
              "lineSpacing": 1.8,
              "theme": "eyecare",
              "readerMode": "paginated",
              "keepAwake": true,
              "firstLineIndent": false,
              "paragraphSpacing": 12,
              "horizontalMargin": 22,
              "fontFamily": "sans",
              "updatedAt": 9999
            }
            """.trimIndent()
        )
        val legacyParsed = RemoteSettings.fromJson(legacyJson)
        assertEquals("eyecare", legacyParsed.theme)
        assertEquals(null, legacyParsed.accentColor)
        assertEquals(null, legacyParsed.bgApplyGlobal)
        assertEquals(null, legacyParsed.iconStyle)
        assertEquals(null, legacyParsed.customThemesJson)
    }
}
