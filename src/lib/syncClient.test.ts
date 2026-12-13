import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  clearSyncSession,
  fromRemoteSettings,
  listRemoteBooks,
  loadSyncSession,
  normalizeServerUrl,
  resolveWebChapterFromRemote,
  saveSyncSession,
  toRemoteSettings,
  type SyncSession,
} from './syncClient';

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('syncClient', () => {
  it('normalizes server URLs and persists sync session', () => {
    expect(normalizeServerUrl(' 192.168.1.8:8080/ ')).toBe('http://192.168.1.8:8080');
    expect(normalizeServerUrl('http://100.64.0.9:8080///')).toBe('http://100.64.0.9:8080');

    const session: SyncSession = {
      serverUrl: 'http://192.168.1.8:8080',
      username: 'admin',
      userId: 'u1',
      role: 'admin',
      accessToken: 'acc1',
      refreshToken: 'ref1',
      lastSyncAt: 1000,
    };
    saveSyncSession(session);
    expect(loadSyncSession()).toEqual(session);
    clearSyncSession();
    expect(loadSyncSession()).toBeNull();
  });

  it('maps Web settings to wire format and back', () => {
    const wire = toRemoteSettings(
      {
        theme: 'sepia',
        fontSize: 20,
        lineHeight: 1.9,
        keepAwake: true,
        readerMode: 'scroll',
        firstLineIndent: false,
        paragraphSpacing: 20,
        horizontalMargin: 30,
        fontFamily: 'serif',
      },
      5000
    );
    expect(wire.theme).toBe('eyecare');
    expect(wire.readerMode).toBe('scroll');
    expect(wire.firstLineIndent).toBe(false);
    expect(wire.paragraphSpacing).toBe(20);
    expect(wire.horizontalMargin).toBe(30);
    expect(wire.fontFamily).toBe('serif');

    const restored = fromRemoteSettings({
      fontSize: 21,
      lineSpacing: 1.85,
      theme: 'dark',
      readerMode: 'scroll',
      keepAwake: true,
      firstLineIndent: false,
      paragraphSpacing: 16,
      horizontalMargin: 16,
      fontFamily: 'serif',
      updatedAt: 6000,
    });
    expect(restored).toEqual({
      theme: 'night',
      fontSize: 21,
      lineHeight: 1.9,
      keepAwake: true,
      readerMode: 'scroll',
      firstLineIndent: false,
      paragraphSpacing: 16,
      horizontalMargin: 16,
      fontFamily: 'serif',
    });
  });

  it('resolves chapter using anchor even when Android chapter index includes a cover offset', () => {
    const content = [
      '## 第01章 晨光\n\n第一段内容。',
      '## 第02章 旅途\n\n第二段内容。',
      '## 第03章 崩溃回归\n\n3-1 这是目标锚点段落。',
    ].join('\n\n');
    const resolved = resolveWebChapterFromRemote(
      { content, format: 'pdf' },
      {
        bookKey: 'sha',
        chapterIndex: 3, // e.g. Android had an extra cover chapter at index 0
        scrollBlock: 0,
        scrollOffset: 0,
        percent: 84.2,
        anchor: '3-1 这是目标锚点段落。',
        deviceName: 'xaga',
        updatedAt: 9000,
      }
    );
    expect(resolved.chapterNumber).toBe(3);
    expect(resolved.percent).toBe(84);
  });

  it('auto-refreshes access token on 401 when listing books', async () => {
    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(JSON.stringify({ error: 'expired' }), { status: 401 }))
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            accessToken: 'fresh-acc',
            refreshToken: 'ref2',
            user: { id: 'u1', username: 'admin', role: 'admin' },
          }),
          { status: 200 }
        )
      )
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ books: [], total: 0, lastScanAt: 123 }), { status: 200 })
      );

    const updated: SyncSession[] = [];
    const res = await listRemoteBooks(
      {
        serverUrl: 'http://127.0.0.1:8080',
        username: 'admin',
        userId: 'u1',
        role: 'admin',
        accessToken: 'old-acc',
        refreshToken: 'ref1',
        lastSyncAt: 0,
      },
      { onSessionUpdated: s => updated.push(s) }
    );
    expect(res.total).toBe(0);
    expect(updated).toHaveLength(1);
    expect(updated[0].accessToken).toBe('fresh-acc');
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it('resolves chapter by chapterTitle first when segments are reordered', () => {
    const content = [
      '## 第1章 启程\n\n第一章。',
      '## 第2章 暗流\n\n第二章。',
      '## 第3章 初遇\n\n第三章。',
    ].join('\n\n');
    const resolved = resolveWebChapterFromRemote(
      { content, format: 'md' },
      {
        bookKey: 'series:d49f3746bbcc98eb',
        chapterIndex: 0,
        chapterTitle: '第2章 暗流',
        scrollBlock: 0,
        scrollOffset: 0,
        percent: 50,
        anchor: '',
        deviceName: 'xaga',
        updatedAt: 10000,
      }
    );
    expect(resolved.chapterNumber).toBe(2);
    expect(resolved.percent).toBe(50);
  });

  it('roundtrips 1.1.0 appearance settings to wire format and back', () => {
    const wire = toRemoteSettings(
      {
        theme: 'custom',
        fontSize: 19,
        lineHeight: 1.9,
        keepAwake: false,
        readerMode: 'paginated',
        firstLineIndent: true,
        paragraphSpacing: 12,
        horizontalMargin: 22,
        fontFamily: 'serif',
        accentColor: '#3B5F8A',
        customBgColor: '#142236',
        customTextColor: '#E2E8F0',
        bgTexture: 'parchment',
        bgApplyGlobal: false,
        iconStyle: 'twotone',
        buttonStyle: 'minimal',
        iconTintMode: 'accent',
        customThemes: [{ id: 'ct_1', name: '夜海', bgHex: '#142236', textHex: '', accentHex: '#3B5F8A', texture: 'parchment' }],
      },
      9999,
    );
    expect(wire.theme).toBe('custom');
    expect(wire.accentColor).toBe('#3B5F8A');
    expect(wire.bgApplyGlobal).toBe(false);
    expect(wire.iconStyle).toBe('twotone');

    const restored = fromRemoteSettings(wire);
    expect(restored.theme).toBe('custom');
    expect(restored.customBgColor).toBe('#142236');
    expect(restored.bgTexture).toBe('parchment');
    expect(restored.bgApplyGlobal).toBe(false);
    expect(restored.iconStyle).toBe('twotone');
    expect(restored.buttonStyle).toBe('minimal');
    expect(restored.iconTintMode).toBe('accent');
    expect(restored.customThemes).toHaveLength(1);
    expect(restored.customThemes?.[0].name).toBe('夜海');
  });
});
