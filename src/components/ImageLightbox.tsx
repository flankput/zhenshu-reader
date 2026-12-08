import { useEffect, useRef } from 'react';
import { resolveImagePath } from '../lib/markdown';
import { getSampleImage } from '../data/sampleBooks';

export function ImageLightbox({ src, alt, onClose }: { src: string; alt: string; onClose: () => void }) {
  const closeRef = useRef<HTMLButtonElement>(null);
  const resolved = getSampleImage(src) ?? resolveImagePath(src);
  useEffect(() => {
    closeRef.current?.focus();
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    const keydown = (event: KeyboardEvent) => { if (event.key === 'Escape') onClose(); };
    window.addEventListener('keydown', keydown);
    return () => { document.body.style.overflow = previousOverflow; window.removeEventListener('keydown', keydown); };
  }, [onClose]);
  return (
    <div className="reader-lightbox" role="dialog" aria-modal="true" aria-labelledby="image-viewer-caption" data-testid="image-viewer" onMouseDown={(event) => { if (event.target === event.currentTarget) onClose(); }}>
      <button ref={closeRef} type="button" className="reader-lightbox-close" onClick={onClose} aria-label="关闭插图" data-testid="image-viewer-close">×</button>
      <figure>
        <img src={resolved} alt={alt} data-testid="image-viewer-image" />
        <figcaption id="image-viewer-caption" data-testid="image-viewer-caption">{alt} · 合成示例插图</figcaption>
      </figure>
    </div>
  );
}
