import { Fragment, type ReactNode } from 'react';
import type { ReaderImage } from '../types';
import { getSampleImage } from '../data/sampleBooks';

export type ImageResolver = (src: string, alt: string) => string;

/** Resolve book-relative assets without allowing path traversal or unsafe URL schemes. */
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

function inline(text: string, onImage: (image: ReaderImage) => void, onImageError: (src: string) => void): ReactNode[] {
  const token = /(!\[[^\]]*\]\([^\s)]+\)|<img\b[^>]*>|`[^`]+`|\*\*[^*]+\*\*|\*[^*]+\*|\[[^\]]+\]\([^)]+\))/gi;
  const nodes: ReactNode[] = [];
  let cursor = 0;
  for (const match of text.matchAll(token)) {
    const index = match.index ?? 0;
    if (index > cursor) nodes.push(text.slice(cursor, index));
    const value = match[0];
    if (value.startsWith('![') || value.startsWith('<img')) {
      const image = extractImages(value)[0];
      if (image) {
        nodes.push(<button key={index} type="button" className="reader-md-image" aria-label={`查看插图：${image.alt}`} onClick={() => onImage(image)}>
          <MarkdownImage image={image} onError={onImageError} />
        </button>);
      }
    } else if (value.startsWith('`')) nodes.push(<code key={index}>{value.slice(1, -1)}</code>);
    else if (value.startsWith('**')) nodes.push(<strong key={index}>{value.slice(2, -2)}</strong>);
    else if (value.startsWith('*')) nodes.push(<em key={index}>{value.slice(1, -1)}</em>);
    else {
      const link = /\[([^\]]+)\]\(([^)]+)\)/.exec(value);
      if (link && /^https?:\/\//i.test(link[2])) nodes.push(<a key={index} href={link[2]} target="_blank" rel="noreferrer">{link[1]}</a>);
      else nodes.push(value);
    }
    cursor = index + value.length;
  }
  if (cursor < text.length) nodes.push(text.slice(cursor));
  return nodes;
}

function MarkdownImage({ image, onError }: { image: ReaderImage; onError: (src: string) => void }) {
  return <img data-testid="reader-image" loading="lazy" decoding="async" src={getSampleImage(image.src) ?? resolveImagePath(image.src)} alt={image.alt} onError={() => onError(image.src)} />;
}

export function Markdown({ content, onImage, onImageError }: {
  content: string;
  onImage: (image: ReaderImage) => void;
  onImageError: (src: string) => void;
}) {
  const lines = content.replace(/\r\n?/g, '\n').split('\n');
  const blocks: ReactNode[] = [];
  let paragraph: string[] = [];
  const flush = () => {
    if (!paragraph.length) return;
    blocks.push(<p key={`p-${blocks.length}`}>{inline(paragraph.join(''), onImage, onImageError)}</p>);
    paragraph = [];
  };
  for (const line of lines) {
    if (!line.trim()) { flush(); continue; }
    const heading = /^(#{1,6})\s+(.+)$/.exec(line);
    if (heading) { flush(); blocks.push(<h3 key={`h-${blocks.length}`}>{inline(heading[2], onImage, onImageError)}</h3>); continue; }
    if (/^\s*([-*_])\1{2,}\s*$/.test(line)) { flush(); blocks.push(<hr key={`hr-${blocks.length}`} />); continue; }
    if (/^\s*>\s?/.test(line)) { flush(); blocks.push(<blockquote key={`q-${blocks.length}`}>{inline(line.replace(/^\s*>\s?/, ''), onImage, onImageError)}</blockquote>); continue; }
    // Standalone HTML image tags are supported; attributes must stay on one line.
    if (/^\s*<img\b/i.test(line)) {
      flush();
      const tag = /<img\b[^>]*>/i.exec(line)?.[0] ?? line;
      const image = extractImages(tag)[0];
      if (image) blocks.push(<div className="reader-md-image-block" key={`i-${blocks.length}`}><button type="button" className="reader-md-image" aria-label={`查看插图：${image.alt}`} onClick={() => onImage(image)}><MarkdownImage image={{ ...image, src: image.src }} onError={onImageError} /></button></div>);
      continue;
    }
    paragraph.push(line);
  }
  flush();
  return <Fragment>{blocks}</Fragment>;
}
