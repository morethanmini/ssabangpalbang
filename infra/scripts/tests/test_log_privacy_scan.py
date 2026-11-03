#!/usr/bin/env python3
"""Static privacy scan of log calls (S15P31F104-98 T6).

Reads backend `log.` / `LOG.(trace|debug|info|warn|error)(` calls and ai `logger.` / `LOGGER.` /
`logging.` calls (one call = up to the matching closing parenthesis, across lines) and fails when an
argument mentions a personal-data name that is not in `log_privacy_allowlist.txt`.

String literal contents and comments are ignored (constants cannot carry runtime values);
f-string `{...}` expressions are still read. Output is `path:line token` only, never the
source line itself.

Allowlist format: `relative/path|token|reason`. Entries that no longer match any finding fail
as `STALE_ALLOWLIST path:token`.
"""

from __future__ import annotations

import re
import tempfile
import unittest
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
ALLOWLIST = Path(__file__).resolve().parent / "log_privacy_allowlist.txt"

BACKEND_GLOB = ("backend/src/main/java", "*.java")
AI_GLOB = ("ai/app", "*.py")

COMMON_TOKENS = (
    "email",
    "phone",
    "contact",
    "password",
    "token",
    "transcript",
    "latitude",
    "longitude",
    "signedurl",
    "presigned",
    "nickname",
)
AI_ONLY_TOKENS = ("query",)

JAVA_CALL = re.compile(r"(?<![\w.$])(?:log|LOG)\s*\.\s*(?:trace|debug|info|warn|error)\s*\(")
PY_CALL = re.compile(
    r"(?<![\w.])(?:logger|LOGGER|logging)\s*\.\s*"
    r"(?:debug|info|warning|warn|error|exception|critical|log)\s*\("
)
# `token` exclusions from the spec: tokenId fields and the masking helper call.
TOKEN_ID = re.compile(r"tokenid", re.IGNORECASE)
MASK_TOKEN_CALL = re.compile(r"maskTokenForLog\s*\(", re.IGNORECASE)


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    token: str

    def render(self) -> str:
        return f"{self.path}:{self.line} {self.token}"


def _blank(ch: str) -> str:
    return "\n" if ch == "\n" else " "


def mask_java(text: str) -> str:
    """Replace comments and string/char literal contents with spaces (newlines kept)."""
    out: list[str] = []
    i, n = 0, len(text)
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if ch == "/" and nxt == "/":
            while i < n and text[i] != "\n":
                out.append(" ")
                i += 1
        elif ch == "/" and nxt == "*":
            end = text.find("*/", i + 2)
            end = n if end < 0 else end + 2
            out.extend(_blank(c) for c in text[i:end])
            i = end
        elif text.startswith('"""', i):
            end = i + 3
            while end < n and not text.startswith('"""', end):
                end += 2 if text[end] == "\\" else 1
            end = min(n, end + 3)
            out.extend(_blank(c) for c in text[i:end])
            i = end
        elif ch in "\"'":
            end = i + 1
            while end < n and text[end] != ch and text[end] != "\n":
                end += 2 if text[end] == "\\" else 1
            end = min(n, end + 1)
            out.extend(_blank(c) for c in text[i:end])
            i = end
        else:
            out.append(ch)
            i += 1
    return "".join(out)


_PY_PREFIX = re.compile(r"(?i)(?<![\w])(rb|br|fr|rf|b|r|u|f)?('''|\"\"\"|'|\")")


def mask_python(text: str) -> str:
    """Like mask_java for Python; f-string `{expr}` parts stay visible."""
    out: list[str] = []
    i, n = 0, len(text)
    while i < n:
        ch = text[i]
        if ch == "#":
            while i < n and text[i] != "\n":
                out.append(" ")
                i += 1
            continue
        m = _PY_PREFIX.match(text, i)
        if m and (m.group(1) is None or i == 0 or not (text[i - 1].isalnum() or text[i - 1] == "_")):
            prefix = (m.group(1) or "").lower()
            quote = m.group(2)
            is_f = "f" in prefix
            start_body = m.end()
            out.extend(" " for _ in text[i:start_body])
            j = start_body
            depth = 0
            while j < n:
                if depth == 0 and text.startswith(quote, j):
                    break
                c = text[j]
                if depth == 0 and len(quote) == 1 and c == "\n":
                    break
                if c == "\\" and depth == 0:
                    out.extend(_blank(x) for x in text[j : j + 2])
                    j += 2
                    continue
                if is_f and c == "{":
                    if depth == 0 and text.startswith("{{", j):
                        out.append("  ")
                        j += 2
                        continue
                    depth += 1
                    out.append(" ")
                    j += 1
                    continue
                if is_f and c == "}" and depth > 0:
                    depth -= 1
                    out.append(" ")
                    j += 1
                    continue
                out.append(c if depth > 0 else _blank(c))
                j += 1
            if text.startswith(quote, j):
                out.extend(" " for _ in quote)
                j += len(quote)
            i = j
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def _matching_paren(masked: str, open_idx: int) -> int:
    depth = 0
    for k in range(open_idx, len(masked)):
        c = masked[k]
        if c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return k
    return len(masked) - 1


def _blank_mask_token_calls(args: str) -> str:
    chars = list(args)
    for m in MASK_TOKEN_CALL.finditer(args):
        open_idx = m.end() - 1
        close = _matching_paren(args, open_idx)
        for k in range(m.start(), close + 1):
            if chars[k] != "\n":
                chars[k] = " "
    return "".join(chars)


def scan_text(rel_path: str, text: str, language: str) -> list[Finding]:
    if language == "java":
        masked, call_re, tokens = mask_java(text), JAVA_CALL, COMMON_TOKENS
    else:
        masked, call_re, tokens = mask_python(text), PY_CALL, COMMON_TOKENS + AI_ONLY_TOKENS
    findings: set[Finding] = set()
    for m in call_re.finditer(masked):
        open_idx = m.end() - 1
        close = _matching_paren(masked, open_idx)
        args_start = open_idx + 1
        args = masked[args_start:close]
        lowered = args.lower()
        token_view = TOKEN_ID.sub(lambda t: " " * len(t.group(0)), _blank_mask_token_calls(args)).lower()
        for token in tokens:
            haystack = token_view if token == "token" else lowered
            idx = haystack.find(token)
            if idx < 0:
                continue
            line = masked.count("\n", 0, args_start + idx) + 1
            findings.add(Finding(rel_path, line, "signedUrl" if token == "signedurl" else token))
    return sorted(findings, key=lambda f: (f.path, f.line, f.token))


def scan_tree(root: Path) -> list[Finding]:
    findings: list[Finding] = []
    for (base, pattern), language in ((BACKEND_GLOB, "java"), (AI_GLOB, "python")):
        base_dir = root / base
        if not base_dir.is_dir():
            continue
        for path in sorted(base_dir.rglob(pattern)):
            if "__pycache__" in path.parts:
                continue
            rel = path.relative_to(root).as_posix()
            text = path.read_text(encoding="utf-8", errors="replace")
            findings.extend(scan_text(rel, text, language))
    return findings


@dataclass(frozen=True)
class AllowEntry:
    path: str
    token: str
    reason: str


def load_allowlist(path: Path) -> list[AllowEntry]:
    entries: list[AllowEntry] = []
    if not path.exists():
        return entries
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = [p.strip() for p in line.split("|", 2)]
        while len(parts) < 3:
            parts.append("")
        entries.append(AllowEntry(parts[0], parts[1], parts[2]))
    return entries


def evaluate(findings: list[Finding], allowlist: list[AllowEntry]) -> list[str]:
    """Return failure lines: violations (`path:line token`), stale and reasonless entries."""
    allowed = {(e.path, e.token.lower()) for e in allowlist}
    failures = [f.render() for f in findings if (f.path, f.token.lower()) not in allowed]
    used = {(f.path, f.token.lower()) for f in findings}
    for e in allowlist:
        if (e.path, e.token.lower()) not in used:
            failures.append(f"STALE_ALLOWLIST {e.path}:{e.token}")
        if not e.reason:
            failures.append(f"ALLOWLIST_REASON_MISSING {e.path}:{e.token}")
    return failures


class LogPrivacyScanTest(unittest.TestCase):
    def test_head_sources_pass_with_allowlist(self) -> None:
        findings = scan_tree(ROOT)
        failures = evaluate(findings, load_allowlist(ALLOWLIST))
        print(f"LOG_PRIVACY_SCAN findings={len(findings)} failures={len(failures)}")
        self.assertEqual([], failures, "\n" + "\n".join(failures))

    def _scan_fake(self, rel: str, content: str) -> list[Finding]:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            target = root / rel
            target.parent.mkdir(parents=True)
            target.write_text(content, encoding="utf-8", newline="\n")
            return scan_tree(root)

    def test_detects_member_email_in_fake_backend_source(self) -> None:
        rel = "backend/src/main/java/fake/Fake.java"
        findings = self._scan_fake(
            rel,
            'class Fake {\n  void f() {\n    log.info("x {}", member.getEmail());\n  }\n}\n',
        )
        failures = evaluate(findings, [])
        self.assertEqual([f"{rel}:3 email"], failures)

    def test_multiline_call_reports_token_line(self) -> None:
        rel = "backend/src/main/java/fake/Multi.java"
        findings = self._scan_fake(
            rel,
            'class M {\n  void f() {\n    log.warn(\n        "a={} b={}",\n'
            "        id,\n        member.getNickname()\n    );\n  }\n}\n",
        )
        self.assertEqual([Finding(rel, 6, "nickname")], findings)

    def test_literals_comments_and_token_exclusions_are_ignored(self) -> None:
        rel = "backend/src/main/java/fake/Safe.java"
        findings = self._scan_fake(
            rel,
            "class S {\n  void f() {\n"
            '    log.info("email phone token sent (id={})", id); // email\n'
            '    log.info("x {} {}", tokenId, maskTokenForLog(rawToken));\n'
            '    log.info("q {}", query);\n'
            "    /* log.info(\"{}\", email); */\n"
            '    catalog.info("{}", email);\n'
            "  }\n}\n",
        )
        self.assertEqual([], findings)

    def test_ai_fstring_and_query(self) -> None:
        rel = "ai/app/fake.py"
        findings = self._scan_fake(
            rel,
            "import logging\nlogger = logging.getLogger(__name__)\n"
            'logger.info("query received %s", job_id)\n'
            'logger.info(f"q={query} {{literal}}")\n'
            "logger.warning('done %s', user_phone)\n"
            'LOGGER.error("failed %s", member_email)\n',
        )
        self.assertEqual(
            [Finding(rel, 4, "query"), Finding(rel, 5, "phone"), Finding(rel, 6, "email")],
            findings,
        )

    def test_stale_and_reasonless_allowlist_entries_fail(self) -> None:
        findings = [Finding("a/B.java", 3, "email")]
        failures = evaluate(
            findings,
            [AllowEntry("a/B.java", "email", ""), AllowEntry("a/C.java", "phone", "old")],
        )
        self.assertEqual(
            ["ALLOWLIST_REASON_MISSING a/B.java:email", "STALE_ALLOWLIST a/C.java:phone"],
            failures,
        )


if __name__ == "__main__":
    unittest.main()
