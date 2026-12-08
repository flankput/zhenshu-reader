package com.yueye.reader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.ImportRepository
import kotlinx.coroutines.launch

class ReaderModeSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reader", Context.MODE_PRIVATE)
    var scrollMode by mutableStateOf(prefs.getBoolean("scrollMode", false))
        private set
    fun updateScrollMode(value: Boolean) {
        scrollMode = value
        prefs.edit().putBoolean("scrollMode", value).apply()
    }
}

@Composable
fun YueyeApp() {
    val context = LocalContext.current
    val repo = remember { BookRepository(context) }
    val importer = remember { ImportRepository(context, repo) }
    val settings = remember { ReaderSettings(context) }
    val modeSettings = remember { ReaderModeSettings(context) }
    var libraryVersion by remember { mutableStateOf(0) }
    var readerBookId by remember { mutableStateOf<String?>(null) }
    var books by remember { mutableStateOf<List<Book>>(emptyList()) }
    LaunchedEffect(libraryVersion) { books = repo.books() }
    val scope = rememberCoroutineScope()
    val colors = colorsFor(settings.theme)
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = colors.accent, background = colors.background, surface = colors.surface, onSurface = colors.text)) {
        Surface(color = colors.background) {
            val readerId = readerBookId
            if (readerId != null) {
                ReaderScreen(readerId, repo, settings, modeSettings.scrollMode, modeSettings::updateScrollMode, onBack = {
                    scope.launch { libraryVersion++; readerBookId = null }
                }, onDeleted = { scope.launch { libraryVersion++; readerBookId = null } })
            } else {
                LibraryScreen(books, repo, settings, onOpen = { readerBookId = it }, onChanged = { libraryVersion++ }, importer = importer, modeSettings = modeSettings)
            }
        }
    }
}
