#!/usr/bin/env python3
"""Validate relative file targets in Markdown links; no third-party packages required."""

from __future__ import annotations

import re
import sys
from pathlib import Path
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
LINK_RE = re.compile(r"(?<!!)\[[^\]]*\]\(([^)]+)\)")


def markdown_files() -> list[Path]:
    excluded = {".git", ".gradle", "build", "out", "app"}
    files = []
    for path in ROOT.rglob("*.md"):
        rel_parts = set(path.relative_to(ROOT).parts)
        if rel_parts & excluded:
            continue
        files.append(path)
    return sorted(files)


def check_link(source: Path, raw_target: str) -> str | None:
    target = raw_target.strip()
    if not target or target.startswith("<") and target.endswith(">"):
        target = target[1:-1] if target.startswith("<") and target.endswith(">") else target
    if target.startswith(("http://", "https://", "mailto:", "tel:", "data:")):
        return None

    parsed = urlsplit(target)
    if parsed.scheme or parsed.netloc or not parsed.path:
        return None

    decoded = unquote(parsed.path)
    candidate = (ROOT / decoded.lstrip("/")) if decoded.startswith("/") else (source.parent / decoded)
    try:
        candidate.resolve().relative_to(ROOT)
    except ValueError:
        return f"link escapes repository: {raw_target}"

    if not candidate.exists():
        return f"missing target: {raw_target}"
    return None


def main() -> int:
    failures: list[str] = []
    for source in markdown_files():
        text = source.read_text(encoding="utf-8")
        for match in LINK_RE.finditer(text):
            target = match.group(1).split(maxsplit=1)[0].strip()
            error = check_link(source, target)
            if error:
                line = text.count("\n", 0, match.start()) + 1
                failures.append(f"{source.relative_to(ROOT)}:{line}: {error}")

    if failures:
        print("Markdown link check failed:", file=sys.stderr)
        print("\n".join(failures), file=sys.stderr)
        return 1

    print(f"Markdown link check passed ({len(markdown_files())} files).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
