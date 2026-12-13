package com.yueye.reader.ui

import android.content.Intent
import com.yueye.reader.ExternalImportMode
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.extractExternalImportRequest
import org.junit.Assert.*
import org.junit.Test

class ReaderFooterAndIntentTest {

    @Test fun `estimateChapterRemainingMinutes uses reading rate vs TTS rate accurately`() {
        assertEquals(0, estimateChapterRemainingMinutes(0, isTtsActive = false, speechRate = 1.0f))
        // Reading mode: 350 chars/min -> 700 chars = 2 min, 701 chars = 3 min
        assertEquals(2, estimateChapterRemainingMinutes(700, isTtsActive = false, speechRate = 1.0f))
        assertEquals(3, estimateChapterRemainingMinutes(701, isTtsActive = false, speechRate = 1.0f))
        // TTS mode at 1.0x: 230 chars/min -> 460 chars = 2 min
        assertEquals(2, estimateChapterRemainingMinutes(460, isTtsActive = true, speechRate = 1.0f))
        // TTS mode at 2.0x: 460 chars/min -> 460 chars = 1 min
        assertEquals(1, estimateChapterRemainingMinutes(460, isTtsActive = true, speechRate = 2.0f))
        assertEquals("约 4 分钟", formatChapterRemainingEstimate(4))

        // Prefix sum O(1) remaining chars helper skips IMAGE & RULE
        val blocks = listOf(
            Block(0, 0, 0L, 100L, BlockKind.PARAGRAPH),
            Block(1, 0, 100L, 120L, BlockKind.IMAGE, imagePath = "images/1.png"),
            Block(2, 0, 120L, 420L, BlockKind.PARAGRAPH),
            Block(3, 0, 420L, 425L, BlockKind.RULE),
            Block(4, 0, 425L, 625L, BlockKind.PARAGRAPH)
        )
        val prefix = buildChapterCharPrefixSums(blocks)
        assertEquals(600, computeChapterRemainingChars(prefix, localBlockIndex = 0, charOffsetInBlock = 0))
        assertEquals(550, computeChapterRemainingChars(prefix, localBlockIndex = 0, charOffsetInBlock = 50))
        assertEquals(500, computeChapterRemainingChars(prefix, localBlockIndex = 2, charOffsetInBlock = 0))
        assertEquals(200, computeChapterRemainingChars(prefix, localBlockIndex = 4, charOffsetInBlock = 0))
    }

    @Test fun `extractExternalImportRequest handles VIEW SEND SEND_MULTIPLE and deduplicates URIs`() {
        val viewReq = extractExternalImportRequest(
            action = Intent.ACTION_VIEW,
            dataUri = "content://com.android.providers.downloads.documents/document/42",
            requestId = 10L
        )
        assertNotNull(viewReq)
        assertEquals(10L, viewReq!!.id)
        assertEquals(ExternalImportMode.VIEW_AND_OPEN, viewReq.mode)
        assertEquals(listOf("content://com.android.providers.downloads.documents/document/42"), viewReq.uriStrings)

        val sendReq = extractExternalImportRequest(
            action = Intent.ACTION_SEND,
            dataUri = null,
            streamUri = "content://media/external/file/99",
            clipDataUris = listOf("content://media/external/file/99"),
            requestId = 11L
        )
        assertNotNull(sendReq)
        assertEquals(ExternalImportMode.SEND_IMPORT, sendReq!!.mode)
        assertEquals(listOf("content://media/external/file/99"), sendReq.uriStrings)

        val multiReq = extractExternalImportRequest(
            action = Intent.ACTION_SEND_MULTIPLE,
            dataUri = null,
            multipleStreamUris = listOf(
                "content://docs/a.epub",
                "file:///sdcard/Download/b.txt",
                "https://ignored.example.com/c.txt",
                "content://docs/a.epub"
            ),
            requestId = 12L
        )
        assertNotNull(multiReq)
        assertEquals(ExternalImportMode.SEND_IMPORT, multiReq!!.mode)
        assertEquals(listOf("content://docs/a.epub", "file:///sdcard/Download/b.txt"), multiReq.uriStrings)

        // Unsupported action or non-file/content URI returns null
        assertNull(extractExternalImportRequest(action = Intent.ACTION_MAIN, dataUri = "content://docs/a.epub"))
        assertNull(extractExternalImportRequest(action = Intent.ACTION_VIEW, dataUri = "https://example.com/book.epub"))
        assertNull(extractExternalImportRequest(action = Intent.ACTION_SEND, dataUri = null, streamUri = " "))
    }

    @Test fun `canReaderHandleVolumeKey yields volume keys to system media volume while TTS is playing`() {
        // Normal reading with volumeKeyPaging enabled -> reader intercepts volume keys
        assertTrue(
            canReaderHandleVolumeKey(
                volumeKeyPaging = true,
                drawerOpen = false,
                showSettings = false,
                showAppearanceSheet = false,
                showSearchSheet = false,
                hasSelectedBlock = false,
                showTtsOptionsSheet = false,
                hasFullImage = false,
                isTtsPlaying = false
            )
        )
        // TTS playing -> MUST yield to system media volume
        assertFalse(
            canReaderHandleVolumeKey(
                volumeKeyPaging = true,
                drawerOpen = false,
                showSettings = false,
                showAppearanceSheet = false,
                showSearchSheet = false,
                hasSelectedBlock = false,
                showTtsOptionsSheet = false,
                hasFullImage = false,
                isTtsPlaying = true
            )
        )
        // TTS paused (isTtsPlaying = false) -> restores volume key paging
        assertTrue(
            canReaderHandleVolumeKey(
                volumeKeyPaging = true,
                drawerOpen = false,
                showSettings = false,
                showAppearanceSheet = false,
                showSearchSheet = false,
                hasSelectedBlock = false,
                showTtsOptionsSheet = false,
                hasFullImage = false,
                isTtsPlaying = false
            )
        )
        // Feature disabled in settings -> never intercepts
        assertFalse(
            canReaderHandleVolumeKey(
                volumeKeyPaging = false,
                drawerOpen = false,
                showSettings = false,
                showAppearanceSheet = false,
                showSearchSheet = false,
                hasSelectedBlock = false,
                showTtsOptionsSheet = false,
                hasFullImage = false,
                isTtsPlaying = false
            )
        )
    }
}
