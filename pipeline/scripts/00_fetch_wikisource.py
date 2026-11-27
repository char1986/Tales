"""00_fetch_wikisource.py - Fetch Simplified Chinese public-domain chapters from Chinese Wikisource."""

from __future__ import annotations

import argparse
from html.parser import HTMLParser
from pathlib import Path
import re
import urllib.parse
import urllib.request


class _ParaExtractor(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.in_p = False
        self.skip_depth = 0
        self.cur: list[str] = []
        self.paras: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        attr_d = dict(attrs)
        cls = attr_d.get("class") or ""
        if self.skip_depth > 0:
            self.skip_depth += 1
            return
        if tag in ("table", "style", "script") or any(
            k in cls for k in ("ws-noexport", "noprint", "mw-editsection", "reference", "licenseContainer")
        ):
            self.skip_depth = 1
            return
        if tag in ("p", "dd"):
            self.in_p = True
            self.cur = []

    def handle_endtag(self, tag: str) -> None:
        if self.skip_depth > 0:
            self.skip_depth -= 1
            return
        if self.in_p and tag in ("p", "dd"):
            txt = re.sub(r"\s+", "", "".join(self.cur)).strip()
            if txt:
                self.paras.append(txt)
            self.in_p = False

    def handle_data(self, data: str) -> None:
        if self.in_p and self.skip_depth == 0:
            self.cur.append(data)


def fetch_zh_hans_page(page_title: str) -> str:
    url = "https://zh.wikisource.org/zh-hans/" + urllib.parse.quote(page_title)
    req = urllib.request.Request(
        url,
        headers={"User-Agent": "TalesAudiobookPipeline/0.1 (personal family use)"},
    )
    with urllib.request.urlopen(req, timeout=25) as resp:
        html = resp.read().decode("utf-8")

    marker = '<div class="mw-content-ltr mw-parser-output"'
    start = html.find(marker)
    if start == -1:
        start = html.find('class="mw-parser-output"')
    end = html.find('<div class="printfooter"', start if start != -1 else 0)
    chunk = html[start:end] if start != -1 and end != -1 else html

    parser = _ParaExtractor()
    parser.feed(chunk)
    paras = [
        x
        for x in parser.paras
        if "公有领域" not in x and "维基文库" not in x and not x.startswith("←")
    ]
    return "\n\n".join(paras)


def main() -> None:
    parser = argparse.ArgumentParser(description="Fetch zh-hans public-domain chapters from zh.wikisource.org")
    parser.add_argument("--page", required=True, help="Wikisource page title, e.g. 西遊記/第001回")
    parser.add_argument("--chapter-title", required=True, help="Chapter heading to prepend")
    parser.add_argument("--out", required=True, type=Path, help="Output UTF-8 .txt path")
    args = parser.parse_args()

    body = fetch_zh_hans_page(args.page)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    full = f"{args.chapter_title}\n\n{body}\n"
    args.out.write_text(full, encoding="utf-8")
    print(f"[00_fetch_wikisource] saved {args.out} ({len(body)} chars)")
    print(full[:320])


if __name__ == "__main__":
    main()
