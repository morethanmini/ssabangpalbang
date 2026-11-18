#!/usr/bin/env python3
"""F104 CD gate: is a release's db/migration safe to apply on top of production history?

Inputs
  --history  TSV exported from production, one row per applied migration:
             version<TAB>script<TAB>checksum<TAB>success
             (psql -At -F $'\t' -c "SELECT version, script, checksum, success
              FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank")
  --migrations  the release's backend/src/main/resources/db/migration directory

Exit 0 only when
  1. every applied version still exists in the release with the same script name
     and the same Flyway checksum (CRC32 per line, BOM and line breaks stripped);
  2. no applied row is failed (success=f);
  3. every pending version is newer than the highest applied version (no out-of-order);
  4. every pending script contains only additive DDL (see ADDITIVE / BLOCKED).

Output is KEY=VALUE lines so a shell controller can grep them. No database access.
"""
import argparse
import re
import sys
import zlib
from pathlib import Path

NAME = re.compile(r"^V(\d+(?:[._]\d+)*)__(.+)\.sql$")

# Statements allowed in a pending migration. Anything else is reported for manual review.
ADDITIVE = [
    r"CREATE\s+TABLE\s+(IF\s+NOT\s+EXISTS\s+)?[\w.\"]+\s*\(",
    r"CREATE\s+(UNIQUE\s+)?INDEX\s+(CONCURRENTLY\s+)?(IF\s+NOT\s+EXISTS\s+)?[\w\"]+\s+ON\s+",
    r"CREATE\s+SEQUENCE\s+",
    r"CREATE\s+EXTENSION\s+IF\s+NOT\s+EXISTS\s+",
    r"COMMENT\s+ON\s+",
]
ALTER_TABLE = re.compile(r"ALTER\s+TABLE\s+(IF\s+EXISTS\s+)?(ONLY\s+)?[\w.\"]+\s+(?P<actions>.+)$", re.I | re.S)
# Each comma-separated action of an ALTER TABLE must be one of these.
ADDITIVE_ACTIONS = [
    r"ADD\s+CONSTRAINT\s+",
    r"ADD\s+(COLUMN\s+)?(IF\s+NOT\s+EXISTS\s+)?[\w\"]+\s+",
    r"ALTER\s+(COLUMN\s+)?[\w\"]+\s+DROP\s+NOT\s+NULL$",
]
# A new NOT NULL column without a default breaks INSERTs of the previous app after a rollback.
NOT_NULL_WITHOUT_DEFAULT = re.compile(r"\bNOT\s+NULL\b", re.I)
HAS_DEFAULT = re.compile(r"\bDEFAULT\b", re.I)
# Clauses that make an otherwise additive-looking statement destructive or data-changing.
BLOCKED = re.compile(
    r"\b(DROP|TRUNCATE|DELETE|UPDATE|INSERT|MERGE|RENAME|GRANT|REVOKE|EXECUTE|COPY|DO|CALL)\b"
    r"|\bALTER\s+COLUMN\s+[\w\"]+\s+(SET\s+DATA\s+)?TYPE\b|\bSET\s+NOT\s+NULL\b",
    re.I)
# Phrases inside additive DDL that contain BLOCKED words but change no data:
# FK actions (ON DELETE CASCADE ...) and relaxing a NOT NULL constraint.
ALLOWED_PHRASES = re.compile(
    r"\bON\s+(DELETE|UPDATE)\s+(CASCADE|SET\s+NULL|SET\s+DEFAULT|RESTRICT|NO\s+ACTION)\b"
    r"|\bDROP\s+NOT\s+NULL\b", re.I)


def flyway_checksum(data: bytes) -> int:
    """Flyway ChecksumCalculator: CRC32 over each line's UTF-8 bytes, BOM and EOLs removed."""
    text = data.decode("utf-8")
    if text.startswith(chr(0xFEFF)):
        text = text[1:]
    crc = 0
    # A trailing empty piece from the final EOL is harmless: CRC32 of b"" leaves crc unchanged.
    for line in re.split(r"\r\n|\r|\n", text):
        crc = zlib.crc32(line.encode("utf-8"), crc)
    crc &= 0xFFFFFFFF
    return crc - (1 << 32) if crc >= (1 << 31) else crc


def version_key(version: str):
    return tuple(int(part) for part in re.split(r"[._]", version))


def strip_sql(sql: str) -> str:
    """Remove comments and quoted literals so keyword checks only see SQL structure."""
    out, i, n = [], 0, len(sql)
    while i < n:
        if sql.startswith("--", i):
            j = sql.find("\n", i)
            i = n if j < 0 else j
        elif sql.startswith("/*", i):
            j = sql.find("*/", i + 2)
            i = n if j < 0 else j + 2
            out.append(" ")
        elif sql[i] in "eE" and sql.startswith("'", i + 1) and (i == 0 or not (sql[i - 1].isalnum() or sql[i - 1] == "_")):
            # E'...' string: backslash escapes as well as doubled quotes
            j = i + 2
            while j < n and sql[j] != "'" or sql.startswith("''", j):
                j += 2 if sql[j] == "\\" or sql.startswith("''", j) else 1
            out.append("''")
            i = j + 1
        elif sql[i] == "'":
            j = i + 1
            while j < n and not (sql[j] == "'" and not sql.startswith("''", j)):
                j += 2 if sql.startswith("''", j) else 1
            out.append("''")
            i = j + 1
        elif sql[i] == '"':
            # quoted identifier: its content (even a quote or a keyword) is not SQL structure
            j = i + 1
            while j < n and not (sql[j] == '"' and not sql.startswith('""', j)):
                j += 2 if sql.startswith('""', j) else 1
            out.append('"q"')
            i = j + 1
        elif sql[i] == "$":
            match = re.match(r"\$(\w*)\$", sql[i:])
            if not match:
                out.append(sql[i])
                i += 1
                continue
            tag = match.group(0)
            j = sql.find(tag, i + len(tag))
            out.append(" $BODY$ ")  # dollar-quoted bodies (functions, DO blocks) are never additive
            i = n if j < 0 else j + len(tag)
        else:
            out.append(sql[i])
            i += 1
    return "".join(out)


def split_top_level(text: str, separator: str = ","):
    parts, depth, start = [], 0, 0
    for i, ch in enumerate(text):
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        elif ch == separator and depth == 0:
            parts.append(text[start:i].strip())
            start = i + 1
    parts.append(text[start:].strip())
    return parts


def is_additive(statement: str) -> bool:
    if any(re.match(p, statement, re.I) for p in ADDITIVE):
        return True
    match = ALTER_TABLE.match(statement)
    return bool(match) and all(is_additive_action(action) for action in split_top_level(match.group("actions")))


def is_additive_action(action: str) -> bool:
    if not any(re.match(p, action, re.I) for p in ADDITIVE_ACTIONS):
        return False
    adds_column = re.match(r"ADD\s+(?!CONSTRAINT\b)", action, re.I)
    return not (adds_column and NOT_NULL_WITHOUT_DEFAULT.search(action) and not HAS_DEFAULT.search(action))


def classify(sql: str):
    """Return the list of statements that are not plain additive DDL."""
    rejected = []
    for statement in strip_sql(sql).split(";"):
        statement = " ".join(statement.split())
        if not statement:
            continue
        structure = ALLOWED_PHRASES.sub("", statement)
        if "$BODY$" in statement or not is_additive(statement) or BLOCKED.search(structure):
            rejected.append(statement[:160])
    return rejected


def read_history(path: Path):
    rows = []
    for raw in path.read_text(encoding="utf-8").splitlines():
        if not raw.strip():
            continue
        parts = raw.split("\t")
        if len(parts) != 4:
            raise ValueError(f"history row must have 4 tab-separated fields: {raw!r}")
        version, script, checksum, success = (p.strip() for p in parts)
        rows.append({"version": version, "script": script,
                     "checksum": int(checksum) if checksum else None,
                     "success": success.lower() in ("t", "true", "1")})
    return rows


def read_sources(directory: Path):
    """Top-level V<version>__<name>.sql files. Flyway scans locations recursively and also runs
    repeatable (R__), undo, baseline and callback scripts, so every other .sql is returned as
    unsupported instead of being silently skipped."""
    sources, unsupported = {}, []
    for path in sorted(directory.rglob("*.sql")):
        match = NAME.match(path.name)
        if not match or path.parent != directory:
            unsupported.append(path.relative_to(directory).as_posix())
            continue
        version = match.group(1).replace("_", ".")
        if version in sources:
            raise ValueError(f"duplicate version {version}: {sources[version]['script']} and {path.name}")
        data = path.read_bytes()
        sources[version] = {"script": path.name, "checksum": flyway_checksum(data),
                            "sql": data.decode("utf-8")}
    return sources, unsupported


def evaluate(history, sources, unsupported=()):
    problems, lines = [f"UNSUPPORTED_MIGRATION_FILE={name}" for name in unsupported], []
    applied = {}
    for row in history:
        applied[row["version"]] = row
        if not row["success"]:
            problems.append(f"FAILED_APPLIED_MIGRATION={row['version']}")
        source = sources.get(row["version"])
        if source is None:
            problems.append(f"APPLIED_MIGRATION_MISSING_IN_RELEASE={row['version']}:{row['script']}")
        elif source["script"] != row["script"]:
            problems.append(f"APPLIED_MIGRATION_RENAMED={row['version']}:{row['script']}->{source['script']}")
        elif row["checksum"] is not None and source["checksum"] != row["checksum"]:
            problems.append(f"APPLIED_MIGRATION_CHECKSUM_CHANGED={row['version']}:"
                            f"{row['checksum']}->{source['checksum']}")
    top = max((version_key(v) for v in applied), default=())
    pending = sorted((v for v in sources if v not in applied), key=version_key)
    for version in pending:
        source = sources[version]
        if version_key(version) < top:
            problems.append(f"OUT_OF_ORDER_PENDING_MIGRATION={version}:{source['script']}")
        rejected = classify(source["sql"])
        lines.append(f"PENDING_MIGRATION={version}:{source['script']}:"
                     f"{'ADDITIVE' if not rejected else 'REVIEW_REQUIRED'}")
        for statement in rejected:
            problems.append(f"NON_ADDITIVE_STATEMENT={version}:{statement}")
    applied_top = max(applied, key=version_key) if applied else "none"
    release_top = max(sources, key=version_key) if sources else "none"
    lines.insert(0, f"APPLIED_TOP_VERSION={applied_top}")
    lines.insert(1, f"RELEASE_TOP_VERSION={release_top}")
    lines.insert(2, f"PENDING_COUNT={len(pending)}")
    return problems, lines


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--history", required=True, type=Path)
    parser.add_argument("--migrations", required=True, type=Path)
    args = parser.parse_args(argv)
    try:
        problems, lines = evaluate(read_history(args.history), *read_sources(args.migrations))
    except (OSError, ValueError, UnicodeDecodeError) as exc:
        print(f"FLYWAY_GATE=ERROR\nFLYWAY_GATE_ERROR={type(exc).__name__}: {exc}")
        return 2
    print("\n".join(lines + problems))
    print(f"FLYWAY_GATE={'PASS' if not problems else 'BLOCKED'}")
    return 0 if not problems else 1


if __name__ == "__main__":
    sys.exit(main())
