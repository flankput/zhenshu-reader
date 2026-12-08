# 合成测试样本

所有样本均由 `scripts/generate_samples.py` 使用 Python 标准库生成，不含个人真实书籍或账号内容。

## 内容与规模

| 路径 | 用途 |
|---|---|
| `samples/generated/long-novel.txt` | UTF-8 BOM、600 章、混合 CRLF/LF；章正文共 2,032,800 个中文字 |
| `samples/generated/long-novel-gb18030.txt` | 同一长篇的 GB18030 版本 |
| `samples/generated/no-heading-long.txt` | UTF-8 BOM、200,109 个中文字，无章节标记，预期整本单章 |
| `samples/generated/illustrated/` | Markdown 图文故事、2 张 SVG、封面与编码/边界用例 |
| `samples/generated/illustrated.zip` | 归档层用例；条目带 `illustrated/` 前缀，正文不在根目录，安卓应拒绝 |
| `samples/generated/illustrated-book.zip` | 安卓可直接导入的图文包；`story.md`、`cover.svg` 与 `images/` 均在正确相对层级 |
| `samples/drive/README.md` | 用户真实 Drive 样本的放置规范与测试步骤 |

ZIP 还包含空文件、CRLF、GB18030、章前有序言、纯数字行、缺图和恶意 `../` 图片路径等用例。路径穿越仅作为文本与压缩包条目存在，没有实际写出 `samples/` 外的文件。

## 清单与复现

完整字节数、预计章节数、编码和 SHA256 见 `samples/generated/manifest.json`。重新生成：

```bash
python scripts/generate_samples.py
```

## 已执行的自检

- 脚本自检通过：UTF-8 BOM、混合换行、600 个章节标题、200 万以上中文字、无章节标记、SVG、ZIP 完整性和逐文件哈希。
- 独立复验通过：生成文件大小/SHA256、GB18030 解码、SVG XML 解析、ZIP CRC 与必要条目、压缩包无路径穿越条目。
- 两个 ZIP 用途不同：`illustrated.zip` 用于归档边界测试，`illustrated-book.zip` 用于安卓根目录正文正例。

## 边界

这些是文件与归档层的合成测试素材，不代表安卓解析器、Drive 授权或真机性能已经验收。manifest 中 `estimated_chapters` 是预期值，不是产品实际解析结果。`samples/drive/` 的个人真实内容不得提交到 Git。
