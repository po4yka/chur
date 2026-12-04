#!/usr/bin/env python3
"""Ban source comments with a ratchet, and strip or list them.

docs/adr/0074-code-carries-no-comments.md states the rule. Each tracked
first-party source file may hold at most the number of comment lines that
scripts/comment-baseline.json records for it, and a file absent from the
baseline may hold none. A file below its baseline also fails, so the baseline
only moves down: run --write-baseline after deleting comments.

Exempt, and never counted: `SAFETY:`, `shortcut:`, and `ponytail:` comments with
their continuation lines, the `# Safety` section of a Rust doc comment, a Rust
doc comment that holds a `compile_fail` doctest, tool directives, the version
tag after a pinned YAML action, and a shebang on line 1.

    scripts/check-comments.py                  # ratchet check, offline
    scripts/check-comments.py --write-baseline # record current counts
    scripts/check-comments.py --list [PATH..]  # JSON Lines, one comment group per line
    scripts/check-comments.py --strip [PATH..] # delete every non-exempt comment
"""

from __future__ import annotations

import argparse
import io
import json
import re
import subprocess
import sys
import tokenize
from dataclasses import dataclass
from pathlib import Path

REPOSITORY_ROOT = Path(__file__).resolve().parent.parent
BASELINE = REPOSITORY_ROOT / "scripts" / "comment-baseline.json"

LANGUAGES = {
    ".rs": "rust", ".kt": "kotlin", ".kts": "kotlin", ".swift": "swift",
    ".h": "c", ".c": "c", ".m": "c", ".mm": "c", ".cpp": "c", ".hpp": "c",
    ".py": "python", ".sh": "shell", ".toml": "toml", ".yml": "yaml", ".yaml": "yaml",
    ".xml": "xml", ".properties": "properties", ".pro": "properties", ".gradle": "kotlin",
}
EXCLUDED = re.compile(r"(^|/)vendor/|^\.agents/|^\.claude/skills/")
NESTING = {"rust", "kotlin", "swift"}
SAFETY = re.compile(r"^\W*(SAFETY|shortcut|ponytail):")
DIRECTIVE = re.compile(
    r"^\W*(shortcut:|swift-tools-version|noqa|nosec|type:\s*ignore|shellcheck\s|swiftlint:|"
    r"ktlint-|noinspection|@formatter:|-\*-|language=|pragma\b|yaml-language-server:)"
)
VERSION_TAG = re.compile(r"^\s*v\d+(\.\d+)+\s*$")
RUST_CHAR = re.compile(r"b?'(?:\\(?:u\{[0-9a-fA-F]+\}|x[0-9a-fA-F]{2}|.)|[^\\'\n])'")
KOTLIN_CHAR = re.compile(r"'(?:\\(?:u[0-9a-fA-F]{4}|.)|[^\\'\n])'")
C_CHAR = re.compile(r"'(?:\\.|[^\\'\n])+'")
RUST_RAW = re.compile(r'(?:b|c)?r(#*)"')
RUST_PLAIN = re.compile(r'(?:b|c)?"')
SWIFT_RAW = re.compile(r'(#+)("""|")')


@dataclass
class Comment:
    start: int
    end: int
    text: str
    first_line: int
    last_line: int
    whole_line: bool
    doc: bool
    exempt: bool = False


class CLexer:
    def __init__(self, text: str, language: str) -> None:
        self.text = text
        self.language = language
        self.spans: list[tuple[int, int]] = []

    def run(self) -> list[tuple[int, int]]:
        self.code(0, None)
        return self.spans

    def code(self, i: int, closer: str | None) -> int:
        text, n, depth = self.text, len(self.text), 0
        while i < n:
            if text.startswith("//", i):
                j = text.find("\n", i)
                j = n if j < 0 else j
                self.spans.append((i, j))
                i = j
                continue
            if text.startswith("/*", i):
                j = self.block(i)
                self.spans.append((i, j))
                i = j
                continue
            c = text[i]
            if closer is not None:
                if c in "({[":
                    depth += 1
                elif c in ")}]":
                    if depth == 0 and c == closer:
                        return i + 1
                    depth -= 1
            j = self.string(i)
            i = j if j is not None else i + 1
        return i

    def block(self, i: int) -> int:
        text, n, depth, j = self.text, len(self.text), 1, i + 2
        while j < n:
            if self.language in NESTING and text.startswith("/*", j):
                depth, j = depth + 1, j + 2
            elif text.startswith("*/", j):
                depth, j = depth - 1, j + 2
                if depth == 0:
                    return j
            else:
                j += 1
        return n

    def identifier_before(self, i: int) -> bool:
        return i > 0 and (self.text[i - 1].isalnum() or self.text[i - 1] == "_")

    def string(self, i: int) -> int | None:
        text, language = self.text, self.language
        if language == "rust":
            if self.identifier_before(i) and text[i] in "bcr":
                return None
            m = RUST_RAW.match(text, i)
            if m:
                end = text.find('"' + m.group(1), m.end())
                return len(text) if end < 0 else end + 1 + len(m.group(1))
            m = RUST_PLAIN.match(text, i)
            if m:
                return self.quoted(m.end(), '"', None)
            m = RUST_CHAR.match(text, i)
            return m.end() if m else None
        if language == "kotlin":
            if text.startswith('"""', i):
                return self.triple(i + 3, "${", "}", escapes=False)
            if text[i] == '"':
                return self.quoted(i + 1, '"', ("${", "}"))
            m = KOTLIN_CHAR.match(text, i)
            return m.end() if m else None
        if language == "swift":
            m = SWIFT_RAW.match(text, i)
            if m:
                end = text.find(m.group(2) + m.group(1), m.end())
                return len(text) if end < 0 else end + len(m.group(2)) + len(m.group(1))
            if text.startswith('"""', i):
                return self.triple(i + 3, "\\(", ")", escapes=True)
            if text[i] == '"':
                return self.quoted(i + 1, '"', ("\\(", ")"))
            return None
        if text[i] == '"':
            return self.quoted(i + 1, '"', None)
        m = C_CHAR.match(text, i)
        return m.end() if m else None

    def quoted(self, j: int, quote: str, interpolation: tuple[str, str] | None) -> int:
        text, n = self.text, len(self.text)
        while j < n:
            if interpolation and text.startswith(interpolation[0], j):
                j = self.code(j + len(interpolation[0]), interpolation[1])
                continue
            c = text[j]
            if c == "\\":
                j += 2
                continue
            if c == quote:
                return j + 1
            if c == "\n" and self.language != "rust":
                return j
            j += 1
        return n

    def triple(self, j: int, opener: str, closer: str, escapes: bool) -> int:
        text, n = self.text, len(self.text)
        while j < n:
            if text.startswith(opener, j):
                j = self.code(j + len(opener), closer)
                continue
            if escapes and text[j] == "\\":
                j += 2
                continue
            if text.startswith('"""', j):
                j += 3
                while j < n and text[j] == '"':
                    j += 1
                return j
            j += 1
        return n


def python_spans(text: str) -> list[tuple[int, int]]:
    starts = [0]
    for line in text.splitlines(keepends=True):
        starts.append(starts[-1] + len(line))
    spans = []
    for token in tokenize.generate_tokens(io.StringIO(text).readline):
        if token.type == tokenize.COMMENT:
            spans.append((starts[token.start[0] - 1] + token.start[1], starts[token.end[0] - 1] + token.end[1]))
    return spans


def hash_spans(text: str, language: str) -> list[tuple[int, int]]:
    spans, offset, quote, heredoc = [], 0, None, None
    for line in text.splitlines(keepends=True):
        body = line.rstrip("\n")
        if heredoc is not None:
            if body.strip() == heredoc:
                heredoc = None
            offset += len(line)
            continue
        i = 0
        while i < len(body):
            if quote is not None:
                if body.startswith(quote[-1], i) if quote == "$'" else body.startswith(quote, i):
                    i += 1 if quote == "$'" else len(quote)
                    quote = None
                    continue
                if body[i] == "\\" and quote in ('"', '"""', "$'"):
                    i += 1
                i += 1
                continue
            c = body[i]
            if language == "shell" and c == "\\":
                i += 2
                continue
            if language == "shell" and body.startswith("$'", i):
                quote = "$'"
                i += 2
                continue
            if language == "toml" and body.startswith(('"""', "'''"), i):
                quote = body[i:i + 3]
                i += 3
                continue
            if c in "\"'":
                quote = c
                i += 1
                continue
            if c == "#" and (language == "toml" or i == 0 or body[i - 1] in " \t"):
                if not (language == "shell" and offset == 0 and body.startswith("#!")):
                    spans.append((offset + i, offset + len(body)))
                break
            if language == "shell" and body.startswith("<<<", i):
                i += 3
                continue
            if language == "shell" and body.startswith("<<", i):
                m = re.match(r"<<-?\s*['\"]?(\w+)", body[i:])
                if m:
                    heredoc = m.group(1)
            i += 1
        if language not in ("shell",) and quote in ('"', "'"):
            quote = None
        offset += len(line)
    return spans


def spans_for(text: str, language: str) -> list[tuple[int, int]]:
    if language == "python":
        return python_spans(text)
    if language in ("shell", "toml", "yaml"):
        return hash_spans(text, language)
    if language == "properties":
        return [m.span(1) for m in re.finditer(r"(?m)^[ \t]*([#!].*)$", text)]
    if language == "xml":
        return [m.span() for m in re.finditer(r"<!--.*?-->", text, re.DOTALL)]
    return CLexer(text, language).run()


def comments_in(text: str, language: str) -> list[Comment]:
    line_starts = [0] + [m.end() for m in re.finditer("\n", text)]

    def line_of(offset: int) -> int:
        lo, hi = 0, len(line_starts) - 1
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if line_starts[mid] <= offset:
                lo = mid
            else:
                hi = mid - 1
        return lo + 1

    result = []
    for start, end in spans_for(text, language):
        first, last = line_of(start), line_of(max(start, end - 1))
        line_end = text.find("\n", end)
        line_end = len(text) if line_end < 0 else line_end
        whole = not text[line_starts[first - 1]:start].strip() and not text[end:line_end].strip()
        raw = text[start:end]
        doc = raw.startswith(("///", "//!", "/*!")) or (raw.startswith("/**") and raw != "/**/")
        result.append(Comment(start, end, raw, first, last, whole, doc))
    exempt_run = False
    for index, comment in enumerate(result):
        body = re.sub(r"^(//[/!]?|/\*+!?|#|<!--)", "", comment.text)
        adjacent = (index > 0 and comment.whole_line and result[index - 1].whole_line
                    and result[index - 1].last_line + 1 == comment.first_line)
        exempt_run = bool(SAFETY.match(body)) or (exempt_run and adjacent)
        comment.exempt = exempt_run or bool(DIRECTIVE.match(body)) or (
            language == "yaml" and not comment.whole_line and bool(VERSION_TAG.match(body)))
        if language == "python" and comment.first_line == 1 and comment.text.startswith("#!"):
            comment.exempt = True
    run: list[Comment] = []
    for comment in [*result, None]:
        if comment is not None and comment.doc and comment.whole_line and run \
                and run[-1].last_line + 1 == comment.first_line:
            run.append(comment)
            continue
        if any("```compile_fail" in c.text for c in run):
            for c in run:
                c.exempt = True
        in_safety = False
        for c in run:
            heading = re.match(r"^//[/!]\s*#+\s*(\w+)", c.text)
            if heading:
                in_safety = heading.group(1) == "Safety"
            c.exempt = c.exempt or in_safety
        run = [comment] if comment is not None and comment.doc and comment.whole_line else []
    return result


def counted_lines(comments: list[Comment]) -> int:
    return sum(c.last_line - c.first_line + 1 for c in comments if not c.exempt)


def strip(text: str, comments: list[Comment]) -> str:
    for c in sorted((c for c in comments if not c.exempt), key=lambda c: c.start, reverse=True):
        if c.whole_line:
            start = text.rfind("\n", 0, c.start) + 1
            end = text.find("\n", c.end)
            end = len(text) if end < 0 else end + 1
            text = text[:start] + text[end:]
            text = tidy(text, start)
        else:
            start, end = c.start, c.end
            after = text[end] if end < len(text) else "\n"
            if after in "\n)]}" or (start > 0 and text[start - 1] in " \t" and after in " \t"):
                while start > 0 and text[start - 1] in " \t":
                    start -= 1
                if start == 0 or text[start - 1] == "\n":
                    start = c.start
                    while end < len(text) and text[end] in " \t":
                        end += 1
            else:
                while end < len(text) and text[end] in " \t":
                    end += 1
            joined = start > 0 and end < len(text) and (text[start - 1].isalnum() or text[start - 1] == "_") \
                and (text[end].isalnum() or text[end] == "_")
            text = text[:start] + (" " if joined else "") + text[end:]
    return text


def tidy(text: str, at: int) -> str:
    previous_start = text.rfind("\n", 0, max(at - 1, 0)) + 1 if at > 0 else None
    previous = text[previous_start:at].strip() if previous_start is not None else None
    next_end = text.find("\n", at)
    following = text[at:len(text) if next_end < 0 else next_end].strip()
    has_next = at < len(text)
    if has_next and not following and next_end >= 0 and (
            previous is None or previous == "" or previous.endswith(("{", "(", "["))):
        return text[:at] + text[next_end + 1:]
    if previous == "" and previous_start is not None and (not has_next or following.startswith(("}", ")", "]"))):
        return text[:previous_start] + text[at:]
    return text


def tracked(paths: list[str]) -> list[Path]:
    listed = subprocess.run(["git", "ls-files", "--", *paths], cwd=REPOSITORY_ROOT,
                            capture_output=True, text=True, check=True).stdout.split("\n")
    return [REPOSITORY_ROOT / p for p in listed
            if p and Path(p).suffix in LANGUAGES and not EXCLUDED.search(p) and (REPOSITORY_ROOT / p).is_file()]


def scan(path: Path) -> tuple[str, list[Comment]]:
    text = path.read_text(encoding="utf-8")
    return text, comments_in(text, LANGUAGES[path.suffix])


def relative(path: Path) -> str:
    return path.relative_to(REPOSITORY_ROOT).as_posix()


def current_counts() -> dict[str, int]:
    counts = {}
    for path in tracked([]):
        n = counted_lines(scan(path)[1])
        if n:
            counts[relative(path)] = n
    return counts


def check() -> int:
    baseline = json.loads(BASELINE.read_text()) if BASELINE.exists() else {}
    counts = current_counts()
    failures = 0
    for name in sorted(set(baseline) | set(counts)):
        have, allowed = counts.get(name, 0), baseline.get(name, 0)
        if have > allowed:
            print(f"{name}: {have} comment lines, baseline allows {allowed}; delete the new comments")
            failures += 1
        elif have < allowed:
            print(f"{name}: {have} comment lines, below baseline {allowed}; run scripts/check-comments.py --write-baseline")
            failures += 1
    print(f"{sum(counts.values())} comment lines in {len(counts)} files, {failures} problems")
    return 1 if failures else 0


def list_groups(paths: list[str]) -> None:
    for path in tracked(paths):
        text, comments = scan(path)
        lines = text.split("\n")
        group: list[Comment] = []
        groups = []
        for c in (c for c in comments if not c.exempt):
            if group and c.whole_line and group[-1].whole_line and group[-1].last_line + 1 == c.first_line \
                    and group[-1].doc == c.doc:
                group.append(c)
            else:
                if group:
                    groups.append(group)
                group = [c]
        if group:
            groups.append(group)
        for g in groups:
            first, last = g[0].first_line, g[-1].last_line
            print(json.dumps({
                "id": f"{relative(path)}:{first}", "path": relative(path), "first": first, "last": last,
                "doc": g[0].doc, "trailing": not g[0].whole_line,
                "comment": "\n".join(lines[first - 1:last]),
                "code_after": "\n".join(lines[last:last + 4]),
            }, ensure_ascii=False))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--write-baseline", action="store_true")
    mode.add_argument("--list", action="store_true")
    mode.add_argument("--strip", action="store_true")
    parser.add_argument("paths", nargs="*")
    args = parser.parse_args()
    if args.write_baseline:
        BASELINE.write_text(json.dumps(current_counts(), indent=2, sort_keys=True) + "\n")
        return 0
    if args.list:
        list_groups(args.paths)
        return 0
    if args.strip:
        for path in tracked(args.paths):
            text, comments = scan(path)
            stripped = strip(text, comments)
            if stripped != text:
                path.write_text(stripped, encoding="utf-8")
        return 0
    return check()


if __name__ == "__main__":
    sys.exit(main())
