package com.yueye.reader.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.ImportRepository
import kotlinx.coroutines.launch

@Composable
fun YueyeApp() {
    val context = LocalContext.current
    val repo = remember { BookRepository(context) }
    val importer = remember { ImportRepository(context, repo) }
    val settings = remember { ReaderSettings(context) }
    var libraryVersion by remember { mutableStateOf(0) }
    var readerBookId by remember { mutableStateOf<String?>(null) }
    var books by remember { mutableStateOf<List<Book>>(emptyList()) }
    LaunchedEffect(libraryVersion) { books = repo.books() }
    val scope = rememberCoroutineScope()
    val colors = colorsFor(settings.theme)
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = colors.accent,
            background = colors.background,
            surface = colors.surface,
            onSurface = colors.text
        )
    ) {
        Surface(color = colors.background) {
            val readerId = readerBookId
            if (readerId != null) {
                ReaderScreen(
                    bookId = readerId,
                    repo = repo,
                    settings = settings,
                    readerMode = settings.scrollMode,
                    onModeChange = settings::updateScrollMode,
                    onBack = { scope.launch { libraryVersion++; readerBookId = null } },
                    onDeleted = { scope.launch { libraryVersion++; readerBookId = null } }
                )
            } else {
                LibraryScreen(
                    books = books,
                    repo = repo,
                    settings = settings,
                    onOpen = { readerBookId = it },
                    onChanged = { libraryVersion++ },
                    importer = importer
                )
            }
        }
    }
}
