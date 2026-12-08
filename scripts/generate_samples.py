#!/usr/bin/env python3
"""Generate synthetic, non-sensitive reader fixtures. Run: python scripts/generate_samples.py"""

from __future__ import annotations

import hashlib
import json
import re
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "samples" / "generated"
CJK = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff]")
SENTENCES = (
    "山镇的灯火在暮色里一盏盏亮起，远处的河面映着细碎的金光。",
    "旅人收起沾满尘土的地图，推开木门，听见炉火发出轻微的响声。",
    "旧书页被风翻动，模糊的字迹渐渐拼成一条通往北境的道路。",
    "她记得老人说过，遇到迷雾时不要回头，只需沿着钟声向前。",
    "街角的商贩收起摊位，孩子把最后一颗糖放进掌心，跑进长巷。",
    "雨落在青石板上，屋檐下的水滴连成了一条透明的小巷。",
    "远方的钟声穿过山谷，所有交谈声都短暂地停了下来。",
    "他把信念成一封信，交给明天清晨第一班出发的马车。",
    "树林深处有足迹通向一座废弃的驿站，门槛旁长满了野草。",
    "桌上的茶仍然温热，窗外的星光却已经被云层遮住。",
    "他们约定在桥边见面，不管途中遇到什么，都不改变方向。",
    "黎明前最安静的时刻，连自己的呼吸都显得格外清楚。",
    "少年背上行囊，告别故乡，走进地图上没有名字的地方。",
    "风从海上吹来，带着盐的气味，也带来陌生港口的故事。",
    "石阶被岁月磨得光滑，每一级都记录着来往之人的脚步。",
)


def chinese_count(text: str) -> int:
    return len(CJK.findall(text))


def body(target_chars: int) -> str:
    """Repeat prose by whole sentences; only complete paragraphs are emitted."""
    parts = []
    count = 0
    index = 0
    while count < target_chars:
        sentences = []
        paragraph_count = 0
        for _ in range(5):
            sentence = SENTENCES[index % len(SENTENCES)]
            index += 1
            sentences.append(sentence)
            paragraph_count += chinese_count(sentence)
        count += paragraph_count
        parts.append("".join(sentences))
    return "\n\n".join(parts) + "\n\n"


def svg(title: str, subtitle: str, color: str) -> str:
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" width="960" height="640" viewBox="0 0 960 640">\n'
        '  <rect width="960" height="640" fill="#f4f0e6"/>\n'
        '  <circle cx="760" cy="140" r="62" fill="#e8c988"/>\n'
        '  <path d="M0 470L210 290L390 440L590 240L960 470V640H0Z" fill="#8ba99a"/>\n'
        '  <path d="M0 530L250 380L520 530L760 390L960 510V640H0Z" fill="#436b5b"/>\n'
        f'  <rect x="60" y="60" width="6" height="160" fill="{color}"/>\n'
        f'  <text x="94" y="120" font-family="sans-serif" font-size="42" fill="#24352e">{title}</text>\n'
        f'  <text x="94" y="172" font-family="sans-serif" font-size="22" fill="#52665d">{subtitle}</text>\n'
        '</svg>\n'
    )


def write_bytes(path: Path, data: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)


def write_utf8(path: Path, text: str, *, bom: bool = False, newline: str = "\n") -> None:
    data = ("\ufeff" if bom else "") + text
    write_bytes(path, data.replace("\n", newline).encode("utf-8"))


def write_long_novel() -> tuple[int, int]:
    path = OUT / "long-novel.txt"
    chapter_char_count = 3334
    total_chars = 0
    with path.open("w", encoding="utf-8-sig", newline="") as stream:
        stream.write("雾海长歌\r\n\r\n这是一部完全合成的中文长篇小说测试素材。\r\n\r\n")
        for chapter in range(1, 601):
            # Deliberately mix CRLF and LF to exercise newline normalization.
            newline = "\r\n" if chapter % 2 else "\n"
            stream.write(f"第{chapter}章 雾中的来信{newline}{newline}".replace("\n", newline))
            prose = body(chapter_char_count)
            total_chars += chinese_count(prose)
            stream.write(prose.replace("\n", newline))
            stream.write(f"—— 第{chapter}章完 ——{newline}{newline}".replace("\n", newline))
    write_bytes(OUT / "long-novel-gb18030.txt", path.read_text(encoding="utf-8-sig").encode("gb18030"))
    return 600, total_chars


def write_no_heading_long() -> int:
    text = "无垠之海\n\n这是一部没有任何章节标记的合成小说。\n\n" + body(200_000)
    write_utf8(OUT / "no-heading-long.txt", text, bom=True)
    return chinese_count(text)


def write_illustrated() -> None:
    folder = OUT / "illustrated"
    write_utf8(
        folder / "story.md",
        "# 雾海长歌\n\n"
        "这是合成图文测试文本，图片全部由生成脚本创建。\n\n"
        "## 第一章 启程\n\n"
        "天亮以后，旅人沿着河岸向北出发。\n\n"
        "![雾中的山峦与旅人](images/landscape.svg)\n\n"
        "午后，他来到一处安静的驿站。\n\n"
        "![驿站窗外的星光](images/night.svg)\n\n"
        "## 第二章 来信\n\n"
        "信纸上只有一句话：沿着钟声向前。\n",
    )
    write_utf8(
        folder / "images" / "landscape.svg",
        svg("雾中的山峦", "合成插图 · 第一章", "#356859"),
    )
    write_utf8(
        folder / "images" / "night.svg",
        svg("星光下的驿站", "合成插图 · 第二章", "#9b6b43"),
    )
    write_utf8(folder / "cover.svg", svg("雾海长歌", "阅页 · 合成测试封面", "#356859"))


def write_fixtures() -> None:
    folder = OUT / "illustrated"
    write_utf8(
        folder / "missing-image.md",
        "# 缺失图片\n\n![这里没有对应文件](images/does-not-exist.svg)\n",
    )
    write_bytes(folder / "empty.txt", b"")
    write_utf8(
        folder / "path-traversal.md",
        "# 路径穿越防护\n\n![不应逃逸书籍目录](../outside.svg)\n",
    )
    write_utf8(
        folder / "crlf.txt",
        "编码样本\n\n第一章 旧信\n\n正文使用 UTF-8 BOM 与 CRLF。\n\n第二章 回信\n\n第二章正文。\n",
        bom=True,
        newline="\r\n",
    )
    write_bytes(
        folder / "gb18030.txt",
        "编码样本\n\n第一章 旧信\n\n正文使用 GB18030 与 CRLF。\n\n第二章 回信\n\n第二章正文。\n".replace("\n", "\r\n").encode("gb18030"),
    )
    write_utf8(
        folder / "prefix.txt",
        "前言\n\n这是章前有序言的合成样本，不属于正文章节。\n\n第一章 雨夜\n\n正文开始。\n\n第二章 清晨\n\n第二天天亮。\n",
    )
    write_utf8(
        folder / "numbered.txt",
        "无章节数字样本\n\n1\n2\n3\n4\n5\n\n这段正文不能因为上一行是纯数字而拆章。\n\n100\n200\n300\n\n仍然只有一整章。\n",
    )


def make_zip() -> None:
    folder = OUT / "illustrated"
    archive = OUT / "illustrated.zip"
    with zipfile.ZipFile(archive, "w", compression=zipfile.ZIP_DEFLATED) as bundle:
        for path in sorted(folder.rglob("*")):
            if path.is_file():
                # Fixed timestamp and permission bits make regeneration byte-stable.
                info = zipfile.ZipInfo(path.relative_to(OUT).as_posix(), (2020, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = 0o100644 << 16
                bundle.writestr(info, path.read_bytes())

    # The first archive is an archive-layer fixture. Android requires a single body
    # at the ZIP root, so provide a separate ready-to-import story package too.
    importable = OUT / "illustrated-book.zip"
    with zipfile.ZipFile(importable, "w", compression=zipfile.ZIP_DEFLATED) as bundle:
        paths = [folder / "story.md", folder / "cover.svg", *sorted((folder / "images").rglob("*"))]
        for path in paths:
            if not path.is_file():
                continue
            info = zipfile.ZipInfo(path.relative_to(folder).as_posix(), (2020, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            bundle.writestr(info, path.read_bytes())


def write_drive_readme() -> None:
    write_utf8(
        ROOT / "samples" / "drive" / "README.md",
        "# 真实 Drive 样本放置区\n\n"
        "用户授权的真实书籍、封面与图片放在这里，仅用于本机导入测试。\n\n"
        "**不要把个人真实内容、账号信息、令牌或书籍提交到 Git。** 合成素材统一放在 `samples/generated/`。\n\n"
        "## 测试步骤\n\n"
        "1. 先在浏览器原型或安卓应用中选择 `samples/generated/` 的样本完成基础导入验证。\n"
        "2. 在真实 Google Drive 中建立独立测试文件夹，上传自己有权测试的 TXT/Markdown 与同目录 `images/`。\n"
        "3. 把需要验收的正文与图片按原相对路径复制到本目录，不要移动或重命名图片目录。\n"
        "4. 在安卓应用导入页选择“从 Drive/系统选择文件夹”，只选择该测试文件夹；不要选择无关私人资料。\n"
        "5. 验证系统提供方授权、相对路径、缺图提示、导入完成后断网阅读，以及退出重启后的进度恢复。\n"
        "6. 测试结束删除本目录中的个人文件，并撤销不再需要的测试授权；不要把下载缓存提交到 Git。\n",
    )


def expected_chapters(relative: str) -> int:
    return {
        "long-novel.txt": 600,
        "long-novel-gb18030.txt": 600,
        "no-heading-long.txt": 1,
        "illustrated/story.md": 2,
        "illustrated/missing-image.md": 1,
        "illustrated/path-traversal.md": 1,
        "illustrated/prefix.txt": 2,
        "illustrated/numbered.txt": 1,
    }.get(relative, 0)


def build_manifest() -> dict:
    files = []
    for path in sorted(OUT.rglob("*")):
        if not path.is_file() or path.name == "manifest.json":
            continue
        data = path.read_bytes()
        relative = path.relative_to(OUT).as_posix()
        files.append(
            {
                "path": f"samples/generated/{relative}",
                "bytes": len(data),
                "estimated_chapters": expected_chapters(relative),
                "encoding": "gb18030" if path.name in {"gb18030.txt", "long-novel-gb18030.txt"} else "utf-8",
                "sha256": hashlib.sha256(data).hexdigest(),
            }
        )
    return {
        "generator": "scripts/generate_samples.py",
        "description": "完全合成的阅读器测试素材，不含用户真实内容；estimated_chapters 为预期值，不代表已运行产品解析器。",
        "files": files,
    }


def self_check(manifest: dict) -> None:
    long_data = (OUT / "long-novel.txt").read_bytes()
    assert long_data.startswith(b"\xef\xbb\xbf"), "long novel must start with UTF-8 BOM"
    long_text = long_data.decode("utf-8-sig")
    assert len(re.findall(r"(?m)^第\d+章 ", long_text)) == 600, "expected 600 chapter headings"
    assert chinese_count(long_text) >= 2_000_000, "long novel needs at least 2 million Chinese characters"
    assert b"\r\n" in long_data and b"\n" in long_data.replace(b"\r\n", b""), "long novel must mix CRLF and LF"
    assert not re.search(r"(?m)^第.+章", (OUT / "no-heading-long.txt").read_text(encoding="utf-8-sig")), "no-heading sample must contain no chapter headings"
    assert (OUT / "illustrated" / "empty.txt").stat().st_size == 0
    for name in ("landscape.svg", "night.svg"):
        data = (OUT / "illustrated" / "images" / name).read_bytes()
        assert b"<svg" in data and b"</svg>" in data
    story = (OUT / "illustrated" / "story.md").read_text(encoding="utf-8")
    assert story.count("](") == 2
    assert "../outside.svg" in (OUT / "illustrated" / "path-traversal.md").read_text(encoding="utf-8")
    with zipfile.ZipFile(OUT / "illustrated.zip") as bundle:
        assert bundle.testzip() is None, "ZIP integrity check failed"
        names = set(bundle.namelist())
        assert "illustrated/story.md" in names and "illustrated/cover.svg" in names
        assert "illustrated/path-traversal.md" in names
    with zipfile.ZipFile(OUT / "illustrated-book.zip") as bundle:
        assert bundle.testzip() is None, "Importable ZIP integrity check failed"
        names = set(bundle.namelist())
        assert "story.md" in names and "images/landscape.svg" in names and "cover.svg" in names
        assert all(not name.startswith("illustrated/") for name in names)
    for item in manifest["files"]:
        path = ROOT / item["path"]
        data = path.read_bytes()
        assert len(data) == item["bytes"]
        assert hashlib.sha256(data).hexdigest() == item["sha256"]
        if item["encoding"] == "gb18030":
            data.decode("gb18030")
    print("Self-check: PASS (BOM/newlines/600 headings/2M+ CJK/no-heading/SVG/ZIP/hashes)")


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    chapter_count, chinese_chars = write_long_novel()
    no_heading_chars = write_no_heading_long()
    write_illustrated()
    write_fixtures()
    make_zip()
    write_drive_readme()
    manifest = build_manifest()
    write_utf8(OUT / "manifest.json", json.dumps(manifest, ensure_ascii=False, indent=2) + "\n")
    self_check(manifest)
    print(f"long-novel.txt: {chapter_count} chapters, {chinese_chars:,} Chinese characters in chapter bodies")
    print(f"no-heading-long.txt: {no_heading_chars:,} Chinese characters, 1 expected chapter")
    print(f"{'path':62} {'bytes':>10} {'chapters':>8}  sha256")
    for item in manifest["files"]:
        print(f"{item['path']:62} {item['bytes']:>10,} {item['estimated_chapters']:>8}  {item['sha256']}")


if __name__ == "__main__":
    main()
