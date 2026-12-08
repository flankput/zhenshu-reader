import type { Book } from '../types';

export type CoverProps = { book: Pick<Book, 'id' | 'title' | 'author' | 'cover' | 'format'>; size?: 'card' | 'mini'; decorative?: boolean };

export function Cover({ book, size = 'card', decorative = false }: CoverProps) {
  const failed = book.cover && book.cover.startsWith('missing:');
  if (book.cover && !failed) {
    return <div className={`book-cover ${size}`} data-testid="book-cover"><img src={book.cover} alt={decorative ? '' : `《${book.title}》封面`} loading="lazy" /></div>;
  }
  const palette = ['sage', 'ochre', 'blue', 'gold'][Math.abs([...book.id].reduce((n, c) => n + c.charCodeAt(0), 0)) % 4];
  return (
    <div className={`book-cover title-cover ${palette} ${size}`} data-testid="book-cover" role={decorative ? undefined : 'img'} aria-label={decorative ? undefined : `《${book.title}》标题封面`}>
      <span className="cover-series">{book.format ?? '本地书籍'}</span>
      <strong>{book.title}</strong>
      <span className="cover-author">{book.author ?? '本地书籍'}</span>
      <span className="cover-spine" aria-hidden="true" />
    </div>
  );
}
