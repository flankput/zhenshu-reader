package com.yueye.reader.ui

import com.yueye.reader.core.Chapter
import org.junit.Assert.*
import org.junit.Test

class CatalogRailTest {
    @Test fun emptyAndSingle() {
        assertNull(catalogTarget(.5f, 0))
        assertNull(catalogTarget(Float.NaN, 5))
        assertEquals(0, catalogTarget(1f, 1))
    }

    @Test fun clampAndReachEveryPosition() {
        assertEquals(0, catalogTarget(-1f, 5000))
        assertEquals(4999, catalogTarget(2f, 5000))
        for (i in 0..4999) assertEquals(i, catalogTarget(i / 4999f, 5000))
    }

    @Test fun reversedFilteredPositionsRetainBookIndices() {
        val chapters = List(268) { Chapter(it, "章节" + it, 0, 0, 0, 1) }
        val visible = filterAndOrderCatalog(chapters, mapOf(2 to 1, 21 to 2, 267 to 3), "章节", true, true)
        assertEquals(listOf(267, 21, 2), listOf(0f, .5f, 1f).map { visible[catalogTarget(it, visible.size)!!].index })
    }
}
