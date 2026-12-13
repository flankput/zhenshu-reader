import type { Book } from '../types';

export type CoverProps = {
  book: Pick<Book, 'id' | 'title' | 'author' | 'cover' | 'format'>;
  size?: 'card' | 'mini' | 'spine';
  decorative?: boolean;
};

export function Cover({ book, size = 'card', decorative = false }: CoverProps) {
  const failed = book.cover && book.cover.startsWith('missing:');
  if (book.cover && !failed) {
    return (
      <div className={`book-cover ${size}`} data-testid="book-cover">
        <img src={book.cover} alt={decorative ? '' : `《${book.title}》封面`} loading="lazy" />
      </div>
    );
  }
  const tones = ['tone-ink', 'tone-paper', 'tone-stone', 'tone-charcoal'] as const;
  const tone = tones[Math.abs([...book.id].reduce((n, c) => n + c.charCodeAt(0), 0)) % tones.length];
  const formatLabel = (book.format ?? 'TXT').toUpperCase();

  if (size === 'spine') {
    return (
      <div
        className={`mini-spine ${tone}`}
        data-testid="book-cover"
        aria-hidden={decorative ? 'true' : undefined}
      >
        <span>{formatLabel}</span>
      </div>
    );
  }

  return (
    <div
      className={`book-cover title-cover ${tone} ${size}`}
      data-testid="book-cover"
      role={decorative ? undefined : 'img'}
      aria-label={decorative ? undefined : `《${book.title}》标题封面`}
    >
      <span className="cover-series">{formatLabel}</span>
      <strong>{book.title}</strong>
      <span className="cover-author">{book.author ?? '离线可读'}</span>
      <span className="cover-spine" aria-hidden="true" />
    </div>
  );
}
