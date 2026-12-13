import { afterEach, describe, expect, it, vi } from 'vitest';
import { extractDocxBook, safeZipPath } from './docx';

vi.mock('./imageStore', () => ({
  savePdfImages: vi.fn(async () => {}),
  deletePdfImages: vi.fn(async () => {}),
}));

function buildStoredZip(entries: Record<string, Uint8Array>): ArrayBuffer {
  const encoder = new TextEncoder();
  const localParts: Uint8Array[] = [];
  const cdParts: Uint8Array[] = [];
  let offset = 0;

  for (const [name, data] of Object.entries(entries)) {
    const nameBytes = encoder.encode(name);
    const localHeader = new Uint8Array(30 + nameBytes.length);
    const lView = new DataView(localHeader.buffer);
    lView.setUint32(0, 0x04034b50, true);
    lView.setUint16(4, 20, true);
    lView.setUint16(8, 0, true); // stored
    lView.setUint32(18, data.length, true);
    lView.setUint32(22, data.length, true);
    lView.setUint16(26, nameBytes.length, true);
    localHeader.set(nameBytes, 30);

    const cd = new Uint8Array(46 + nameBytes.length);
    const cView = new DataView(cd.buffer);
    cView.setUint32(0, 0x02014b50, true);
    cView.setUint16(4, 20, true);
    cView.setUint16(6, 20, true);
    cView.setUint16(10, 0, true);
    cView.setUint32(20, data.length, true);
    cView.setUint32(24, data.length, true);
    cView.setUint16(28, nameBytes.length, true);
    cView.setUint32(42, offset, true);
    cd.set(nameBytes, 46);

    localParts.push(localHeader, data);
    cdParts.push(cd);
    offset += localHeader.length + data.length;
  }

  const cdSize = cdParts.reduce((s, b) => s + b.length, 0);
  const eocd = new Uint8Array(22);
  const eView = new DataView(eocd.buffer);
  eView.setUint32(0, 0x06054b50, true);
  eView.setUint16(8, Object.keys(entries).length, true);
  eView.setUint16(10, Object.keys(entries).length, true);
  eView.setUint32(12, cdSize, true);
  eView.setUint32(16, offset, true);

  const total = offset + cdSize + eocd.length;
  const out = new Uint8Array(total);
  let pos = 0;
  for (const part of [...localParts, ...cdParts, eocd]) {
    out.set(part, pos);
    pos += part.length;
  }
  return out.buffer;
}

afterEach(() => {
  vi.clearAllMocks();
});

describe('docx importer', () => {
  it('rejects path traversal and unsafe zip paths', () => {
    expect(safeZipPath('../evil.xml')).toBeNull();
    expect(safeZipPath('/etc/passwd')).toBeNull();
    expect(safeZipPath('C:\\foo\\bar')).toBeNull();
    expect(safeZipPath('./word/document.xml')).toBe('word/document.xml');
  });

  it('extracts headings, inline formatting, quotes, lists, images and strips leading TOC', async () => {
    const enc = new TextEncoder();
    const rels = `<?xml version="1.0" encoding="UTF-8"?>
      <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/pic.png"/>
      </Relationships>`;
    const doc = `<?xml version="1.0" encoding="UTF-8"?>
      <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                  xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                  xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                  xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing">
        <w:body>
          <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>章节目录</w:t></w:r></w:p>
          <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>第一章 初遇（500 字）</w:t></w:r></w:p>
          <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>第一章 初遇</w:t></w:r></w:p>
          <w:p><w:pPr><w:pStyle w:val="Heading3"/></w:pPr><w:r><w:t>第一节 雨夜</w:t></w:r></w:p>
          <w:p>
            <w:r><w:t>包含</w:t></w:r>
            <w:r><w:rPr><w:b/></w:rPr><w:t>加粗</w:t></w:r>
            <w:r><w:rPr><w:i/></w:rPr><w:t>斜体</w:t></w:r>
            <w:r><w:rPr><w:strike/></w:rPr><w:t>删除</w:t></w:r>
          </w:p>
          <w:p><w:pPr><w:pStyle w:val="Quote"/></w:pPr><w:r><w:t>引用语录</w:t></w:r></w:p>
          <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>列表条目</w:t></w:r></w:p>
          <w:p><w:r><w:drawing><wp:docPr descr="风景"/><a:blip r:embed="rId1"/></w:drawing></w:r></w:p>
        </w:body>
      </w:document>`;

    const zip = buildStoredZip({
      'word/_rels/document.xml.rels': enc.encode(rels),
      'word/document.xml': enc.encode(doc),
      'word/media/pic.png': new Uint8Array([0x89, 0x50, 0x4e, 0x47]),
    });

    const book = await extractDocxBook(zip, 'sample.docx', 'docx-1');
    expect(book.format).toBe('docx');
    expect(book.title).toBe('sample');
    expect(book.chapterCount).toBe(1);
    expect(book.content).not.toContain('章节目录');
    expect(book.content).toContain('## 第一章 初遇');
    expect(book.content).toContain('### 第一节 雨夜');
    expect(book.content).toContain('包含**加粗***斜体*~~删除~~');
    expect(book.content).toContain('> 引用语录');
    expect(book.content).toContain('- 列表条目');
    expect(book.content).toContain('![风景](pdf-image://docx-1/0/docx-img-1.png)');
  });

  it('rejects zip containing path traversal entries', async () => {
    const zip = buildStoredZip({
      '../evil.txt': new Uint8Array([1, 2, 3]),
      'word/document.xml': new TextEncoder().encode('<w:document/>'),
    });
    await expect(extractDocxBook(zip, 'bad.docx', 'docx-bad')).rejects.toThrow('非法路径');
  });
});
