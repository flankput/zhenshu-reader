import { useCallback, useEffect, useState } from 'react';
import { AppShell, type View } from './components/AppShell';
import { ImportView } from './components/ImportView';
import { LibraryView } from './components/LibraryView';
import { ReaderView } from './components/ReaderView';
import { SettingsView } from './components/SettingsView';
import { buildAppearanceStyleVars, resolveAppearanceSettings, resolvePalette } from './lib/themeEngine';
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
    const app = resolveAppearanceSettings(store.settings);
    const readerPalette = resolvePalette(store.settings, true);
    return (
      <div
        className="app-canvas reader-canvas"
        data-theme={store.settings.theme}
        data-is-dark={readerPalette.isDark ? 'true' : 'false'}
        data-icon-style={app.iconStyle}
        data-button-style={app.buttonStyle}
        data-icon-tint={app.iconTintMode}
        data-bg-texture={readerPalette.effectiveTexture}
        style={buildAppearanceStyleVars(store.settings, 'reader')}
      >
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
    <AppShell
      view={view}
      onViewChange={setView}
      theme={store.settings.theme}
      settings={store.settings}
      offline={store.offline}
      onDismissOffline={() => store.setOffline(false)}
    >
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
          onStageLocalFile={store.stageLocalFile}
          onAppendSegmentToBook={store.appendSegmentToBook}
          onLoadSegments={store.loadBookSegmentList}
          onRemoveSegment={store.removeSegmentFromBook}
          onDetachSegment={store.detachSegmentToNewBook}
          onMergeTwoBooks={store.mergeTwoBooks}
          onRenameBook={store.renameBook}
          onReorganizeBook={store.reorganizeBook}
        />
      )}
      {view === 'import' && (
        <ImportView
          onImported={handleImported}
          onOpenBook={openBook}
          onBackToLibrary={() => setView('library')}
          offline={store.offline}
          books={store.books}
          syncSession={store.syncSession}
          onGoToSettings={() => setView('settings')}
          onFetchRemoteBooks={store.fetchRemoteBooks}
          onRescanRemote={store.triggerRemoteRescan}
          onImportRemoteBook={store.importRemoteBook}
          onImportRemoteSeries={store.importRemoteSeries}
          onStageLocalFile={store.stageLocalFile}
          onCreateBookFromStaged={store.createBookFromStaged}
          onAppendSegmentToBook={store.appendSegmentToBook}
          onRemoveSegment={store.removeSegmentFromBook}
          onDetachSegment={store.detachSegmentToNewBook}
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
          syncSession={store.syncSession}
          syncing={store.syncing}
          syncStatus={store.syncStatus}
          syncError={store.syncError}
          onConnectSync={store.connectSync}
          onLogoutSync={store.logoutSync}
          onSyncNow={store.syncNow}
        />
      )}
    </AppShell>
  );
}
