#!/usr/bin/env python3
"""Dependency-free checks for the standalone public HTML pages."""

from __future__ import annotations

import argparse
from html.parser import HTMLParser
from pathlib import Path
import re
import sys
from urllib.parse import unquote, urlsplit


LOCAL_ATTRS = {"a": ("href",), "link": ("href",), "script": ("src",), "img": ("src",)}
CSS_URL = re.compile(r"url\(\s*(['\"]?)(.*?)\1\s*\)", re.IGNORECASE)


class PageParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.ids: list[str] = []
        self.refs: list[tuple[str, str]] = []
        self.images: list[dict[str, str | None]] = []
        self.meta: list[dict[str, str | None]] = []
        self.title_text = ""
        self.in_title = False
        self.h1_count = 0
        self.html_attrs: dict[str, str | None] = {}

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        values = dict(attrs)
        if tag == "html":
            self.html_attrs = values
        if tag == "h1":
            self.h1_count += 1
        if values.get("id"):
            self.ids.append(str(values["id"]))
        if tag == "img":
            self.images.append(values)
        if tag == "meta":
            self.meta.append(values)
        if tag == "title":
            self.in_title = True
        for attr in LOCAL_ATTRS.get(tag, ()):
            if values.get(attr):
                self.refs.append((tag, str(values[attr])))

    def handle_startendtag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        self.handle_starttag(tag, attrs)

    def handle_endtag(self, tag: str) -> None:
        if tag == "title":
            self.in_title = False

    def handle_data(self, data: str) -> None:
        if self.in_title:
            self.title_text += data.strip()

    def handle_entityref(self, name: str) -> None:
        if self.in_title:
            self.title_text += f"&{name};"


def _local_target(value: str, page: Path, root: Path) -> tuple[Path | None, str | None]:
    parsed = urlsplit(value)
    if parsed.scheme or parsed.netloc or value.startswith("//"):
        return None, None
    path_text = unquote(parsed.path)
    if not path_text:
        target = page
    elif path_text.startswith("/"):
        target = root / path_text.lstrip("/")
        if path_text.endswith("/"):
            target /= "index.html"
        elif target.is_dir():
            target /= "index.html"
    else:
        target = page.parent / path_text
    try:
        target.resolve().relative_to(root.resolve())
    except ValueError:
        return None, "path escapes repository"
    return target, unquote(parsed.fragment) or None


def check_page(page: Path, root: Path) -> list[str]:
    issues: list[str] = []
    try:
        source = page.read_text(encoding="utf-8")
    except (OSError, UnicodeError) as exc:
        return [f"{page.relative_to(root)}: cannot read UTF-8 HTML ({exc})"]
    parser = PageParser()
    try:
        parser.feed(source)
        parser.close()
    except Exception as exc:  # HTMLParser reports malformed input through exceptions.
        issues.append(f"{page.relative_to(root)}: HTML parse error: {exc}")
    rel = page.relative_to(root)
    lowered = source.lstrip().lower()
    if not lowered.startswith("<!doctype html>"):
        issues.append(f"{rel}: missing HTML5 doctype")
    if parser.html_attrs.get("lang") is None:
        issues.append(f"{rel}: <html> is missing lang")
    if not parser.title_text.strip():
        issues.append(f"{rel}: missing non-empty <title>")
    descriptions = [m for m in parser.meta if (m.get("name") or "").lower() == "description" and (m.get("content") or "").strip()]
    if not descriptions:
        issues.append(f"{rel}: missing non-empty meta description")
    if not any((m.get("name") or "").lower() == "viewport" for m in parser.meta):
        issues.append(f"{rel}: missing viewport meta")
    if parser.h1_count == 0:
        issues.append(f"{rel}: missing <h1>")
    for image in parser.images:
        if image.get("alt") is None:
            issues.append(f"{rel}: <img> is missing alt (use alt=\"\" for decorative images)")
    seen: set[str] = set()
    for element_id in parser.ids:
        if element_id in seen:
            issues.append(f"{rel}: duplicate id {element_id!r}")
        seen.add(element_id)
    for tag, ref in parser.refs:
        target, fragment = _local_target(ref, page, root)
        if target is None:
            if fragment == "path escapes repository":
                issues.append(f"{rel}: local {tag} reference escapes repository: {ref}")
            continue
        if not target.is_file():
            issues.append(f"{rel}: broken local {tag} reference: {ref}")
        elif fragment and target.suffix.lower() in {".html", ".htm"}:
            try:
                target_parser = PageParser()
                target_parser.feed(target.read_text(encoding="utf-8"))
                if fragment not in target_parser.ids:
                    issues.append(f"{rel}: missing fragment #{fragment} in {target.relative_to(root)}")
            except (OSError, UnicodeError):
                issues.append(f"{rel}: cannot read fragment target {target.relative_to(root)}")
        if target.is_file() and target.suffix.lower() == ".css":
            css = target.read_text(encoding="utf-8")
            for match in CSS_URL.finditer(css):
                css_ref = match.group(2).strip()
                if not css_ref or css_ref.startswith("data:") or css_ref.startswith("#"):
                    continue
                css_target, _ = _local_target(css_ref, target, root)
                if css_target is not None and not css_target.is_file():
                    issues.append(f"{target.relative_to(root)}: broken local CSS url: {css_ref}")
    return issues


def check_site(root: Path) -> list[str]:
    pages = sorted(root.glob("*.html"))
    if not pages:
        return ["no root-level HTML pages found"]
    return [issue for page in pages for issue in check_page(page, root)]


def main() -> int:
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("root", nargs="?", type=Path, default=Path(__file__).resolve().parents[1], help="repository root (default: parent of tools/)")
    args = cli.parse_args()
    root = args.root.resolve()
    issues = check_site(root)
    if issues:
        print("FAIL: public-site checks found issues:")
        for issue in issues:
            print(f"- {issue}")
        return 1
    print(f"PASS: {len(list(root.glob('*.html')))} root-level HTML pages; metadata, structure, alt text and local references checked")
    return 0


if __name__ == "__main__":
    sys.exit(main())
