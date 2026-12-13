import { Fragment, useEffect, type ReactNode } from 'react';
import type { ReaderImage } from '../types';
import { useResolvedImage } from './useResolvedImage';

export type ImageResolver = (src: string, alt: string) => string;

export function resolveImagePath(src: string, basePath = ''): string {
  const value = src.trim().replace(/\\/g, '/');
  if (!value) return '';
  if (/^(https?:\/\/|data:image\/|blob:)/i.test(value)) return value;
  if (/^[a-z][a-z0-9+.-]*:/i.test(value) || value.startsWith('//')) return '';
  const parts = `${basePath.replace(/\\/g, '/')}/${value.replace(/^\.\//, '')}`.split('/');
  const safe: string[] = [];
  for (const part of parts) {
    if (!part || part === '.') continue;
    if (part === '..') { if (!safe.length) return ''; safe.pop(); }
    else safe.push(part);
  }
  return safe.join('/');
}

export function extractImages(markdown: string): ReaderImage[] {
  const images: ReaderImage[] = [];
  const patterns = [/!\[([^\]]*)\]\(([^\s)]+)(?:\s+"[^"]*")?\)/g, /<img\b[^>]*?\bsrc=["']([^"']+)["'][^>]*>/gi];
  for (const pattern of patterns) {
    for (const match of markdown.matchAll(pattern)) {
      const src = pattern === patterns[0] ? match[2] : match[1];
      const tag = pattern === patterns[0] ? '' : match[0];
      const alt = pattern === patterns[0] ? (match[1] || '插图') : (/\balt=["']([^"']*)["']/i.exec(tag)?.[1] || '插图');
      images.push({ src, alt });
    }
  }
  return images;
}

export function unescapeMarkdown(text: string): string {
  return text.replace(/\\([\\`*_\[\]<>!#])/g, '$1');
}

function inline(text: string, onImage: (image: ReaderImage) => void, onImageError: (src: string) => void, retryKey: number): ReactNode[] {
  const token = /(\\[\\`*_\[\]<>!#~]|!\[[^\]]*\]\([^\s)]+\)|<img\b[^>]*>|`[^`]+`|~~[^~]+~~|\*\*[^*]+\*\*|\*[^*]+\*|\[[^\]]+\]\([^)]+\))/gi;
  const nodes: ReactNode[] = [];
  let cursor = 0;
  for (const match of text.matchAll(token)) {
    const index = match.index ?? 0;
    if (index > cursor) nodes.push(unescapeMarkdown(text.slice(cursor, index)));
    const value = match[0];
    if (value.length === 2 && value[0] === '\\') {
      nodes.push(value[1]);
    } else if (value.startsWith('![') || value.startsWith('<img')) {
      const image = extractImages(value)[0];
      if (image) {
        nodes.push(<button key={index} type="button" className="reader-md-image" aria-label={`查看插图：${image.alt}`} onClick={() => onImage(image)}>
          <MarkdownImage image={image} onError={onImageError} retryKey={retryKey} />
        </button>);
      }
    } else if (value.startsWith('`')) nodes.push(<code key={index}>{value.slice(1, -1)}</code>);
    else if (value.startsWith('~~')) nodes.push(<del key={index}>{unescapeMarkdown(value.slice(2, -2))}</del>);
    else if (value.startsWith('**')) nodes.push(<strong key={index}>{unescapeMarkdown(value.slice(2, -2))}</strong>);
    else if (value.startsWith('*')) nodes.push(<em key={index}>{unescapeMarkdown(value.slice(1, -1))}</em>);
    else {
      const link = /\[([^\]]+)\]\(([^)]+)\)/.exec(value);
      if (link && /^https?:\/\//i.test(link[2])) nodes.push(<a key={index} href={link[2]} target="_blank" rel="noreferrer">{unescapeMarkdown(link[1])}</a>);
      else nodes.push(unescapeMarkdown(value));
    }
    cursor = index + value.length;
  }
  if (cursor < text.length) nodes.push(unescapeMarkdown(text.slice(cursor)));
  return nodes;
}

function MarkdownImage({ image, onError, retryKey }: { image: ReaderImage; onError: (src: string) => void; retryKey: number }) {
  const { src, failed } = useResolvedImage(image.src, retryKey);
  const dimensions = /PDF 图片 (\d+)x(\d+)/.exec(image.alt);
  const width = dimensions ? Number(dimensions[1]) : undefined;
  const height = dimensions ? Number(dimensions[2]) : undefined;
  useEffect(() => { if (failed) onError(image.src); }, [failed, image.src, onError]);
  return <img key={retryKey} data-testid="reader-image" loading="lazy" decoding="async" src={src} width={width} height={height} style={width && height ? { aspectRatio: `${width} / ${height}` } : undefined} alt={image.alt} onError={() => onError(image.src)} />;
}

export function Markdown({ content, onImage, onImageError, retryKey = 0 }: {
  content: string;
  onImage: (image: ReaderImage) => void;
  onImageError: (src: string) => void;
  retryKey?: number;
}) {
  const lines = content.replace(/\r\n?/g, '\n').split('\n');
  const blocks: ReactNode[] = [];
  let paragraph: string[] = [];
  let listItems: { ordered: boolean; items: string[] } | null = null;
  const flushList = () => {
    if (!listItems) return;
    const Tag = listItems.ordered ? 'ol' : 'ul';
    blocks.push(
      <Tag key={`l-${blocks.length}`} className="reader-md-list">
        {listItems.items.map((item, idx) => <li key={idx}>{inline(item, onImage, onImageError, retryKey)}</li>)}
      </Tag>
    );
    listItems = null;
  };
  const flush = () => {
    flushList();
    if (!paragraph.length) return;
    const joined = paragraph.join('');
    const trimmed = joined.trimStart();
    const isImageOnly = /^(!\[[^\]]*\]\([^)]+\)|<img\b[^>]*>)$/i.test(trimmed);
    const hasPreIndent = joined.startsWith('\u3000') || joined.startsWith('  ') || /^[「“]/.test(trimmed);
    blocks.push(
      <p key={`p-${blocks.length}`} className={isImageOnly || hasPreIndent ? 'no-indent' : undefined}>
        {inline(joined, onImage, onImageError, retryKey)}
      </p>
    );
    paragraph = [];
  };
  for (const line of lines) {
    if (!line.trim()) { flush(); continue; }
    const heading = /^(#{1,6})\s+(.+)$/.exec(line);
    if (heading) { flush(); blocks.push(<h3 key={`h-${blocks.length}`}>{inline(heading[2], onImage, onImageError, retryKey)}</h3>); continue; }
    if (/^\s*([-*_])\1{2,}\s*$/.test(line)) { flush(); blocks.push(<hr key={`hr-${blocks.length}`} />); continue; }
    if (/^\s*>\s?/.test(line)) { flush(); blocks.push(<blockquote key={`q-${blocks.length}`}>{inline(line.replace(/^\s*>\s?/, ''), onImage, onImageError, retryKey)}</blockquote>); continue; }
    const ulMatch = /^\s*[-*+]\s+(.+)$/.exec(line);
    if (ulMatch) {
      if (paragraph.length) flush();
      if (!listItems || listItems.ordered) { flushList(); listItems = { ordered: false, items: [] }; }
      listItems.items.push(ulMatch[1]);
      continue;
    }
    const olMatch = /^\s*\d+[.、]\s+(.+)$/.exec(line);
    if (olMatch) {
      if (paragraph.length) flush();
      if (!listItems || !listItems.ordered) { flushList(); listItems = { ordered: true, items: [] }; }
      listItems.items.push(olMatch[1]);
      continue;
    }
    flushList();
    // Standalone HTML image tags are supported; attributes must stay on one line.
    if (/^\s*<img\b/i.test(line)) {
      flush();
      const tag = /<img\b[^>]*>/i.exec(line)?.[0] ?? line;
      const image = extractImages(tag)[0];
      if (image) blocks.push(<div className="reader-md-image-block" key={`i-${blocks.length}`}><button type="button" className="reader-md-image" aria-label={`查看插图：${image.alt}`} onClick={() => onImage(image)}><MarkdownImage image={image} onError={onImageError} retryKey={retryKey} /></button></div>);
      continue;
    }
    paragraph.push(line);
  }
  flush();
  return <Fragment>{blocks}</Fragment>;
}
