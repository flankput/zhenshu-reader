import { useEffect, useRef, useState } from 'react';
import type { WebIllustration } from '../lib/readerGallery';
import { useResolvedImage } from '../lib/useResolvedImage';

type Props = {
  illustrations: WebIllustration[];
  initialIndex: number;
  onClose: () => void;
  onJumpToChapter?: (chapterIndex: number) => void;
};

export function ImageLightbox({ illustrations, initialIndex, onClose, onJumpToChapter }: Props) {
  const closeRef = useRef<HTMLButtonElement>(null);
  const [currentIndex, setCurrentIndex] = useState(() =>
    Math.max(0, Math.min(illustrations.length - 1, initialIndex)),
  );
  const [chromeVisible, setChromeVisible] = useState(true);

  useEffect(() => {
    setCurrentIndex(Math.max(0, Math.min(illustrations.length - 1, initialIndex)));
  }, [initialIndex, illustrations.length]);

  const active = illustrations[currentIndex];
  const { src: resolved } = useResolvedImage(active?.src ?? '');

  useEffect(() => {
    closeRef.current?.focus();
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    const keydown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        onClose();
      } else if (event.key === 'ArrowLeft') {
        setCurrentIndex((prev) => (prev > 0 ? prev - 1 : prev));
      } else if (event.key === 'ArrowRight') {
        setCurrentIndex((prev) => (prev < illustrations.length - 1 ? prev + 1 : prev));
      }
    };
    window.addEventListener('keydown', keydown);
    return () => {
      document.body.style.overflow = previousOverflow;
      window.removeEventListener('keydown', keydown);
    };
  }, [illustrations.length, onClose]);

  if (!active) return null;

  const captionText = active.src.startsWith('pdf-image://') ? active.alt : `${active.alt} · 合成示例插图`;

  return (
    <div
      className="reader-lightbox"
      role="dialog"
      aria-modal="true"
      aria-labelledby="image-viewer-caption"
      data-testid="image-viewer"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      {chromeVisible && (
        <header className="reader-lightbox-topbar">
          <span data-testid="image-viewer-counter">
            第 {currentIndex + 1}/{illustrations.length} 张 · {active.chapterTitle}
          </span>
          <button
            ref={closeRef}
            type="button"
            className="reader-lightbox-close"
            onClick={onClose}
            aria-label="关闭插图"
            data-testid="image-viewer-close"
          >
            ×
          </button>
        </header>
      )}
      {!chromeVisible && (
        <button
          ref={closeRef}
          type="button"
          className="reader-lightbox-close"
          onClick={onClose}
          aria-label="关闭插图"
          data-testid="image-viewer-close"
          style={{ position: 'absolute', top: 8, right: 12, opacity: 0, pointerEvents: 'auto' }}
        >
          ×
        </button>
      )}

      {illustrations.length > 1 && (
        <button
          type="button"
          className="reader-lightbox-nav prev"
          aria-label="上一张插图"
          data-testid="image-viewer-prev"
          disabled={currentIndex <= 0}
          onClick={() => setCurrentIndex((prev) => Math.max(0, prev - 1))}
        >
          ‹
        </button>
      )}

      <figure onClick={() => setChromeVisible((v) => !v)}>
        <img src={resolved} alt={active.alt} data-testid="image-viewer-image" />
        <figcaption id="image-viewer-caption" data-testid="image-viewer-caption" hidden={!chromeVisible}>
          {captionText}
        </figcaption>
      </figure>

      {illustrations.length > 1 && (
        <button
          type="button"
          className="reader-lightbox-nav next"
          aria-label="下一张插图"
          data-testid="image-viewer-next"
          disabled={currentIndex >= illustrations.length - 1}
          onClick={() => setCurrentIndex((prev) => Math.min(illustrations.length - 1, prev + 1))}
        >
          ›
        </button>
      )}

      {chromeVisible && (
        <footer className="reader-lightbox-bottombar">
          {onJumpToChapter && (
            <button
              type="button"
              className="reader-lightbox-action"
              data-testid="image-viewer-jump"
              onClick={() => {
                onClose();
                onJumpToChapter(active.chapterIndex);
              }}
            >
              跳至此章
            </button>
          )}
          <a
            className="reader-lightbox-action primary"
            href={resolved}
            download={`zhenshu-${currentIndex + 1}.png`}
            data-testid="image-viewer-download"
          >
            下载图片
          </a>
        </footer>
      )}
    </div>
  );
}
