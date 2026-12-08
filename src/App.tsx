import { useCallback, useEffect, useState } from 'react';
import { AppShell, type View } from './components/AppShell';
import { ImportView } from './components/ImportView';
import { LibraryView } from './components/LibraryView';
import { ReaderView } from './components/ReaderView';
import { SettingsView } from './components/SettingsView';
import { useLibrary } from './store';
import type { Book } from './types';

export default function App() {
  const store = useLibrary();
  const [view, setView] = useState<View>('library');
  const [activeBookId, setActiveBookId] = useState<string | null>(null);
  const activeBook = store.books.find(book => book.id === activeBookId) ?? null;

  useEffect(() => {
    if (activeBookId && !activeBook && !store.loading) setActiveBookId(null);
  }, [activeBook, activeBookId, store.loading]);

  const openBook = (bookId: string) => {
    setActiveBookId(bookId);
    window.scrollTo(0, 0);
  };

  const handleImported = useCallback((books: Book[]) => {
    store.mergeBooks(books);
  }, [store.mergeBooks]);

  const handleProgress = useCallback((progress: number, currentChapter: number | string) => {
    if (activeBookId) store.updateProgress(activeBookId, progress, currentChapter);
  }, [activeBookId, store.updateProgress]);

  if (activeBook) {
    return (
      <div className="app-canvas reader-canvas" data-theme={store.settings.theme}>
        <ReaderView
          book={activeBook}
          settings={store.settings}
          onSettingsChange={store.setSettings}
          onBack={() => { setActiveBookId(null); setView('library'); }}
          onProgressChange={handleProgress}
        />
      </div>
    );
  }

  return (
    <AppShell view={view} onViewChange={setView} theme={store.settings.theme} offline={store.offline} onDismissOffline={() => store.setOffline(false)}>
      {store.storageError && <div className="storage-alert" role="alert" data-testid="storage-error">{store.storageError}</div>}
      {view === 'library' && (
        <LibraryView
          books={store.books}
          loading={store.loading}
          cleared={store.cleared}
          onOpenBook={openBook}
          onImport={() => setView('import')}
          onLoadSamples={store.addSamples}
          onDeleteBook={store.deleteBook}
        />
      )}
      {view === 'import' && (
        <ImportView
          onImported={handleImported}
          onOpenBook={openBook}
          onBackToLibrary={() => setView('library')}
          offline={store.offline}
        />
      )}
      {view === 'settings' && (
        <SettingsView
          settings={store.settings}
          onSettingsChange={store.setSettings}
          books={store.books}
          onClearData={store.clearData}
          offline={store.offline}
          onOfflineChange={store.setOffline}
        />
      )}
    </AppShell>
  );
}
