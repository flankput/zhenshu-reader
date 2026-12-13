package com.yueye.reader.tts

import org.junit.Assert.*
import org.junit.Test

class ReaderTtsFollowPolicyTest {

    @Test fun `manual navigation away from TTS position unlocks follow and returning re-engages silently`() {
        // Paginated: user on ch0 p0 while TTS on ch0 p0 -> stays following
        val atTts = isUserViewingTtsPosition(
            readerMode = false,
            currentChapterIndex = 0,
            ttsChapterIndex = 0,
            currentPaginatedPage = 0,
            ttsPaginatedPage = 0,
            isTtsItemVisibleInScroll = false
        )
        assertTrue(atTts)
        assertTrue(resolveFollowAfterUserNavigation(ttsActiveForBook = true, isUserAtTtsPosition = atTts))

        // User turns to ch0 p2 while TTS is still on ch0 p0 -> unlocks immediately
        val awayPage = isUserViewingTtsPosition(
            readerMode = false,
            currentChapterIndex = 0,
            ttsChapterIndex = 0,
            currentPaginatedPage = 2,
            ttsPaginatedPage = 0,
            isTtsItemVisibleInScroll = false
        )
        assertFalse(awayPage)
        assertFalse(resolveFollowAfterUserNavigation(ttsActiveForBook = true, isUserAtTtsPosition = awayPage))
        assertTrue(shouldShowTtsFollowDetachedBar(ttsActiveForBook = true, autoFollowEnabled = false, showTools = false))
        // Toolbar open hides detached capsule to avoid clutter
        assertFalse(shouldShowTtsFollowDetachedBar(ttsActiveForBook = true, autoFollowEnabled = false, showTools = true))

        // User navigates to chapter 2 while TTS is in chapter 0 -> unlocked
        val awayChapter = isUserViewingTtsPosition(
            readerMode = false,
            currentChapterIndex = 2,
            ttsChapterIndex = 0,
            currentPaginatedPage = 0,
            ttsPaginatedPage = 0,
            isTtsItemVisibleInScroll = false
        )
        assertFalse(awayChapter)
        assertFalse(resolveFollowAfterUserNavigation(ttsActiveForBook = true, isUserAtTtsPosition = awayChapter))

        // Continuous scroll: item scrolled offscreen -> unlocks; scrolled back into view -> re-engages
        assertFalse(
            isUserViewingTtsPosition(
                readerMode = true,
                currentChapterIndex = 0,
                ttsChapterIndex = 0,
                currentPaginatedPage = 0,
                ttsPaginatedPage = 0,
                isTtsItemVisibleInScroll = false
            )
        )
        assertTrue(
            isUserViewingTtsPosition(
                readerMode = true,
                currentChapterIndex = 0,
                ttsChapterIndex = 0,
                currentPaginatedPage = 0,
                ttsPaginatedPage = 0,
                isTtsItemVisibleInScroll = true
            )
        )

        // When TTS is inactive for book, follow defaults back to true
        assertTrue(resolveFollowAfterUserNavigation(ttsActiveForBook = false, isUserAtTtsPosition = false))
        assertFalse(shouldShowTtsFollowDetachedBar(ttsActiveForBook = false, autoFollowEnabled = false, showTools = false))
    }

    @Test fun `paginated follow avoids redundant jumps on same-page sentence changes`() {
        // Same page -> null (zero pagerJumpNonce++, zero flicker)
        assertNull(resolvePaginatedFollowTargetPage(currentPage = 1, targetPage = 1, pageCount = 5))
        // Cross page -> returns exact target page
        assertEquals(2, resolvePaginatedFollowTargetPage(currentPage = 1, targetPage = 2, pageCount = 5))
        // Out of bounds target clamps safely; empty page list returns null
        assertEquals(4, resolvePaginatedFollowTargetPage(currentPage = 1, targetPage = 99, pageCount = 5))
        assertNull(resolvePaginatedFollowTargetPage(currentPage = 0, targetPage = 0, pageCount = 0))
    }

    @Test fun `continuous scroll safe zone avoids bottom floating bar and computes upper-center offset`() {
        val viewportH = 2000 // safeBottom = 2000 * 0.68 = 1360
        val items = listOf(
            TtsScrollVisibleItem(itemIndex = 5, topPx = -120, bottomPx = 180),   // partially clipped above top
            TtsScrollVisibleItem(itemIndex = 6, topPx = 220, bottomPx = 560),   // cleanly inside safe zone
            TtsScrollVisibleItem(itemIndex = 7, topPx = 1420, bottomPx = 1850)  // covered by bottom floating bar
        )

        assertTrue(isScrollItemInSafeTtsZone(items, targetItemIndex = 6, viewportHeightPx = viewportH))
        assertFalse(isScrollItemInSafeTtsZone(items, targetItemIndex = 5, viewportHeightPx = viewportH))
        assertFalse(isScrollItemInSafeTtsZone(items, targetItemIndex = 7, viewportHeightPx = viewportH))
        assertFalse(isScrollItemInSafeTtsZone(items, targetItemIndex = 99, viewportHeightPx = viewportH))
        assertFalse(isScrollItemInSafeTtsZone(items, targetItemIndex = 6, viewportHeightPx = 0))

        // Upper-center offset positions item ~28% below viewport top (negative scrollOffset in LazyListState)
        assertEquals(-560, computeTtsScrollCenterOffsetPx(viewportHeightPx = 2000))
        assertEquals(0, computeTtsScrollCenterOffsetPx(viewportHeightPx = 0))
    }

    @Test fun `paused TTS restarts at current view when user moved away before tapping Listen`() {
        // Paused & user moved to another chapter/page -> restart at current view
        assertTrue(
            shouldRestartTtsAtCurrentView(
                ttsActiveForBook = true,
                isTtsPlaying = false,
                isUserAtTtsPosition = false
            )
        )
        // Paused & still at paused position -> resume in-place (false)
        assertFalse(
            shouldRestartTtsAtCurrentView(
                ttsActiveForBook = true,
                isTtsPlaying = false,
                isUserAtTtsPosition = true
            )
        )
        // Currently playing -> toggle pause instead of restarting (false)
        assertFalse(
            shouldRestartTtsAtCurrentView(
                ttsActiveForBook = true,
                isTtsPlaying = true,
                isUserAtTtsPosition = false
            )
        )
        // Not active for book -> false
        assertFalse(
            shouldRestartTtsAtCurrentView(
                ttsActiveForBook = false,
                isTtsPlaying = false,
                isUserAtTtsPosition = false
            )
        )
    }

    @Test fun `formatTtsSentenceProgress renders expanded compact and edge counts cleanly`() {
        assertEquals("", formatTtsSentenceProgress(0, 0, compact = false))
        assertEquals("", formatTtsSentenceProgress(0, -1, compact = true))
        assertEquals("第 1/8 句", formatTtsSentenceProgress(0, 8, compact = false))
        assertEquals("第 3/8 句", formatTtsSentenceProgress(2, 8, compact = false))
        assertEquals("3/8", formatTtsSentenceProgress(2, 8, compact = true))
        // Clamps out-of-range sentence index safely
        assertEquals("第 8/8 句", formatTtsSentenceProgress(99, 8, compact = false))
        assertEquals("1/8", formatTtsSentenceProgress(-5, 8, compact = true))
    }

    @Test fun `continuous scroll cross-chapter boundary keeps isUserViewingTtsPosition true when item is visible`() {
        // Top of viewport shows chapter 0 tail while TTS is paused on chapter 1 block 0 at 28% down
        val viewing = isUserViewingTtsPosition(
            readerMode = true,
            currentChapterIndex = 0,
            ttsChapterIndex = 1,
            currentPaginatedPage = 0,
            ttsPaginatedPage = -1,
            isTtsItemVisibleInScroll = true
        )
        assertTrue(viewing)
        assertFalse(
            shouldRestartTtsAtCurrentView(
                ttsActiveForBook = true,
                isTtsPlaying = false,
                isUserAtTtsPosition = viewing
            )
        )
    }

    @Test fun `tall single paragraph in continuous scroll tracks intra-block sentence offset without snapping to top`() {
        val viewportH = 2000 // safeBottom = 1360, topAnchor = 560
        // Single tall paragraph: height 3000px, scrolled up by 1200px (topPx = -1200, bottomPx = 1800)
        // 10 sentences -> sentence 5 spans [1500, 1800) inside item -> screen Y [300, 600), cleanly inside [0, 1360)
        val tallItem = listOf(TtsScrollVisibleItem(itemIndex = 4, topPx = -1200, bottomPx = 1800))
        assertTrue(
            isScrollItemInSafeTtsZone(
                visibleItems = tallItem,
                targetItemIndex = 4,
                viewportHeightPx = viewportH,
                sentenceIndex = 5,
                sentenceCount = 10
            )
        )
        // Sentence 9 spans [2700, 3000) inside item -> screen Y [1500, 1800), below safeBottom 1360 -> needs scroll
        assertFalse(
            isScrollItemInSafeTtsZone(
                visibleItems = tallItem,
                targetItemIndex = 4,
                viewportHeightPx = viewportH,
                sentenceIndex = 9,
                sentenceCount = 10
            )
        )
        // Scroll offset for sentence 5 (estSentenceOffset = 1500) puts it at anchor 560 -> positive scrollOffset = 940
        assertEquals(
            940,
            computeTtsScrollCenterOffsetPx(
                viewportHeightPx = viewportH,
                itemHeightPx = 3000,
                sentenceIndex = 5,
                sentenceCount = 10
            )
        )
        // Sentence 0 of tall paragraph still anchors at -560
        assertEquals(
            -560,
            computeTtsScrollCenterOffsetPx(
                viewportHeightPx = viewportH,
                itemHeightPx = 3000,
                sentenceIndex = 0,
                sentenceCount = 10
            )
        )
    }

    @Test fun `re-entering book while TTS is active anchors directly to live TTS chapter block and char`() {
        // Same chapter: saved metadata stuck at chapter start (block 0 / first page), TTS playing at block 48 char 120
        val playingSameChapter = TtsPlaybackState(
            active = true,
            isPlaying = true,
            bookId = "book-a",
            chapterIndex = 4,
            localBlockIndex = 48,
            activeRawCharStart = 120,
            activeRawCharEnd = 160
        )
        val anchorPlaying = resolveReaderInitialAnchor(
            bookId = "book-a",
            chapterCount = 20,
            savedChapterIndex = 4,
            savedBlockIndex = 0,
            savedOffset = 0,
            ttsState = playingSameChapter
        )
        assertTrue(anchorPlaying.fromActiveTts)
        assertEquals(4, anchorPlaying.chapterIndex)
        assertEquals(48, anchorPlaying.localBlockIndex)
        assertEquals(0, anchorPlaying.pixelOffset)
        assertEquals(120, anchorPlaying.rawCharOffset)

        // Paused TTS in later chapter & long-paragraph mid-block char offset -> still anchors directly to TTS
        val pausedCrossChapter = TtsPlaybackState(
            active = true,
            isPlaying = false,
            bookId = "book-a",
            chapterIndex = 7,
            localBlockIndex = 0,
            activeRawCharStart = 980,
            activeRawCharEnd = 1040
        )
        val anchorPaused = resolveReaderInitialAnchor(
            bookId = "book-a",
            chapterCount = 20,
            savedChapterIndex = 2,
            savedBlockIndex = 0,
            savedOffset = 180,
            ttsState = pausedCrossChapter
        )
        assertTrue(anchorPaused.fromActiveTts)
        assertEquals(7, anchorPaused.chapterIndex)
        assertEquals(0, anchorPaused.localBlockIndex)
        assertEquals(0, anchorPaused.pixelOffset)
        assertEquals(980, anchorPaused.rawCharOffset)
    }

    @Test fun `opening another book or opening with inactive TTS preserves persisted book progress`() {
        val otherBookTts = TtsPlaybackState(
            active = true,
            isPlaying = true,
            bookId = "book-a",
            chapterIndex = 9,
            localBlockIndex = 30,
            activeRawCharStart = 200
        )
        val anchorOtherBook = resolveReaderInitialAnchor(
            bookId = "book-b",
            chapterCount = 15,
            savedChapterIndex = 3,
            savedBlockIndex = 12,
            savedOffset = 240,
            ttsState = otherBookTts
        )
        assertFalse(anchorOtherBook.fromActiveTts)
        assertEquals(3, anchorOtherBook.chapterIndex)
        assertEquals(12, anchorOtherBook.localBlockIndex)
        assertEquals(240, anchorOtherBook.pixelOffset)
        assertEquals(-1, anchorOtherBook.rawCharOffset)

        val inactiveTts = otherBookTts.copy(active = false, isPlaying = false)
        val anchorInactive = resolveReaderInitialAnchor(
            bookId = "book-a",
            chapterCount = 15,
            savedChapterIndex = 2,
            savedBlockIndex = 5,
            savedOffset = 64,
            ttsState = inactiveTts
        )
        assertFalse(anchorInactive.fromActiveTts)
        assertEquals(2, anchorInactive.chapterIndex)
        assertEquals(5, anchorInactive.localBlockIndex)
        assertEquals(64, anchorInactive.pixelOffset)
        assertEquals(-1, anchorInactive.rawCharOffset)

        // Clamping safety on out-of-range TTS chapter index or empty book
        val outOfBoundsTts = otherBookTts.copy(chapterIndex = 999, localBlockIndex = -3, activeRawCharStart = -10)
        val anchorClamped = resolveReaderInitialAnchor(
            bookId = "book-a",
            chapterCount = 5,
            savedChapterIndex = 1,
            savedBlockIndex = 2,
            savedOffset = 0,
            ttsState = outOfBoundsTts
        )
        assertTrue(anchorClamped.fromActiveTts)
        assertEquals(4, anchorClamped.chapterIndex)
        assertEquals(0, anchorClamped.localBlockIndex)
        assertEquals(0, anchorClamped.rawCharOffset)
    }

    @Test fun `initial anchor prefers spoken cursor, fresher bookmark after stop or kill, and saved long-block charOffset`() {
        // 1. Active TTS mid-sentence across pages: spokenRawCharCursor > activeRawCharStart
        val activeLongSentence = TtsPlaybackState(
            active = true,
            isPlaying = true,
            bookId = "book-a",
            chapterIndex = 3,
            localBlockIndex = 0,
            activeRawCharStart = 420,
            activeRawCharEnd = 900,
            spokenRawCharCursor = 680
        )
        val anchorSpoken = resolveReaderInitialAnchor(
            bookId = "book-a",
            chapterCount = 10,
            savedChapterIndex = 3,
            savedBlockIndex = 0,
            savedOffset = 0,
            ttsState = activeLongSentence
        )
        assertTrue(anchorSpoken.fromActiveTts)
        assertEquals(680, anchorSpoken.rawCharOffset)

        // 2. Inactive TTS (process killed or instant re-entry after stop) with fresher TtsResumePoint
        val fresherBookmark = TtsResumePoint(
            bookId = "book-a",
            chapterIndex = 3,
            localBlockIndex = 24,
            rawCharOffset = 310,
            sentenceIndex = 2,
            updatedAt = 20_000L
        )
        val anchorBookmark = resolveReaderInitialAnchor(
            bookId = "book-a",
            chapterCount = 10,
            savedChapterIndex = 3,
            savedBlockIndex = 0,
            savedOffset = 0,
            ttsState = TtsPlaybackState(active = false),
            savedCharOffset = 0,
            savedProgressUpdatedAt = 10_000L,
            savedTtsBookmark = fresherBookmark
        )
        assertFalse(anchorBookmark.fromActiveTts)
        assertEquals(3, anchorBookmark.chapterIndex)
        assertEquals(24, anchorBookmark.localBlockIndex)
        assertEquals(310, anchorBookmark.rawCharOffset)

        // 3. Inactive TTS with stale bookmark -> uses savedCharOffset from meta.json for long paragraph
        val staleBookmark = fresherBookmark.copy(updatedAt = 5_000L)
        val anchorSavedChar = resolveReaderInitialAnchor(
            bookId = "book-a",
            chapterCount = 10,
            savedChapterIndex = 3,
            savedBlockIndex = 0,
            savedOffset = 0,
            ttsState = TtsPlaybackState(active = false),
            savedCharOffset = 1420,
            savedProgressUpdatedAt = 10_000L,
            savedTtsBookmark = staleBookmark
        )
        assertFalse(anchorSavedChar.fromActiveTts)
        assertEquals(0, anchorSavedChar.localBlockIndex)
        assertEquals(1420, anchorSavedChar.rawCharOffset)
    }

    @Test fun `paginated restore target always uses live TTS over consumed pending offset and keeps long-block page on reflow`() {
        // Long single-block chapter: block 0 split across 5 pages [0..400), [400..800), [800..1200), [1200..1600), [1600..2000)
        val findByBlockAndChar: (Int, Int) -> Int = { blk, ch ->
            if (blk != 0) 0 else (ch / 400).coerceIn(0, 4)
        }
        val findByBlock: (Int) -> Int = { 0 }

        // Even when pendingCharOffset was already consumed (-1) and currentBlock is 0, active auto-follow lands on live TTS page 3 (char 1300)
        val livePage = resolvePaginatedRestoreTargetPage(
            pageCount = 5,
            pagerJumpToEnd = false,
            ttsActiveForBook = true,
            ttsAutoFollowEnabled = true,
            currentChapterIndex = 2,
            ttsChapterIndex = 2,
            ttsLocalBlockIndex = 0,
            ttsCharOffset = 1300,
            currentBlock = 0,
            pendingCharOffset = -1,
            currentPageCharStart = 0,
            findPageByBlockAndChar = findByBlockAndChar,
            findPageByBlock = findByBlock
        )
        assertEquals(3, livePage)

        // When user detached from TTS (autoFollow = false), reflow preserves user's currentPageCharStart (page 4) instead of snapping to page 0 or TTS
        val detachedReflowPage = resolvePaginatedRestoreTargetPage(
            pageCount = 5,
            pagerJumpToEnd = false,
            ttsActiveForBook = true,
            ttsAutoFollowEnabled = false,
            currentChapterIndex = 2,
            ttsChapterIndex = 2,
            ttsLocalBlockIndex = 0,
            ttsCharOffset = 450,
            currentBlock = 0,
            pendingCharOffset = -1,
            currentPageCharStart = 1650,
            findPageByBlockAndChar = findByBlockAndChar,
            findPageByBlock = findByBlock
        )
        assertEquals(4, detachedReflowPage)

        // Jump to end takes precedence (e.g. previous chapter tail)
        val tailPage = resolvePaginatedRestoreTargetPage(
            pageCount = 5,
            pagerJumpToEnd = true,
            ttsActiveForBook = true,
            ttsAutoFollowEnabled = true,
            currentChapterIndex = 2,
            ttsChapterIndex = 2,
            ttsLocalBlockIndex = 0,
            ttsCharOffset = 100,
            currentBlock = 0,
            pendingCharOffset = 100,
            currentPageCharStart = 0,
            findPageByBlockAndChar = findByBlockAndChar,
            findPageByBlock = findByBlock
        )
        assertEquals(4, tailPage)
    }

    @Test fun `immediate pager jump and continuous scroll block anchoring protect background resume and long first block`() {
        // Backgrounded -> always immediate scrollToPage (never suspend animateScrollToPage without frame clock)
        assertTrue(shouldUseImmediatePagerJump(isReaderForeground = false, currentPage = 0, targetPage = 1))
        // Foreground adjacent page -> smooth animation
        assertFalse(shouldUseImmediatePagerJump(isReaderForeground = true, currentPage = 2, targetPage = 3))
        // Foreground multi-page catch-up (e.g. after ON_RESUME) -> immediate jump
        assertTrue(shouldUseImmediatePagerJump(isReaderForeground = true, currentPage = 0, targetPage = 8))

        // Continuous scroll: block 0 sentence 0 at char 0 can show chapter header; block 0 mid-paragraph anchors directly to block item
        assertFalse(shouldAnchorContinuousScrollToBlockItem(anchorToActiveTts = true, localBlockIndex = 0, sentenceIndex = 0, rawCharOffset = 0))
        assertTrue(shouldAnchorContinuousScrollToBlockItem(anchorToActiveTts = true, localBlockIndex = 0, sentenceIndex = 3, rawCharOffset = 0))
        assertTrue(shouldAnchorContinuousScrollToBlockItem(anchorToActiveTts = true, localBlockIndex = 0, sentenceIndex = 0, rawCharOffset = 420))
        assertTrue(shouldAnchorContinuousScrollToBlockItem(anchorToActiveTts = true, localBlockIndex = 5, sentenceIndex = 0, rawCharOffset = 0))
        assertFalse(shouldAnchorContinuousScrollToBlockItem(anchorToActiveTts = false, localBlockIndex = 5, sentenceIndex = 3, rawCharOffset = 420))
    }
}
