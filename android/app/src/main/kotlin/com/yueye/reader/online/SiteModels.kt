package com.yueye.reader.online

import java.io.IOException

data class SiteBook(
    val title: String, val author: String, val url: String,
    val latest: String = "", val cover: String = "", val intro: String = ""
)

data class SiteChapter(val title: String, val url: String)

data class SiteVolume(
    val title: String, val url: String, val number: Int = 1,
    val first: Int = 0, val last: Int = 0, val headings: List<String> = emptyList()
)

data class SiteDetail(
    val book: SiteBook, val chapters: List<SiteChapter>, val volumes: List<SiteVolume>,
    val downloadIssue: String = ""
)

class SiteVerificationException(message: String) : IOException(message)
