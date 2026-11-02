"""Conservative pre-merge SQL checks. This never executes SQL or grants a review.

Only the reviewed trigger exception already supported by F104 CD is accepted.
The lexer prevents quoted/commented words from being treated as statements;
ambiguous/unclosed input is rejected, not silently stripped.
"""
import re

from flyway_history_gate import classify

BODY = "\x01BODY\x01"
FUNCTION = re.compile(
    r'CREATE\s+FUNCTION\s+[\w".]+\s*\(\s*\)\s+RETURNS\s+TRIGGER\s+'
    r'LANGUAGE\s+plpgsql\s+AS\s+' + re.escape(BODY), re.I)
TRIGGER = re.compile(
    r'CREATE\s+TRIGGER\s+[\w"]+\s+(?:BEFORE|AFTER)\s+(?:INSERT|UPDATE|DELETE)'
    r'(?:\s+OR\s+(?:INSERT|UPDATE|DELETE))*\s+ON\s+[\w".]+\s+FOR\s+EACH\s+(?:ROW|STATEMENT)'
    r'\s+EXECUTE\s+FUNCTION\s+[\w".]+\s*\(\s*\)', re.I)
REVIEW_SYNTAX = re.compile(r'^(?:CREATE\s+(?:OR\s+REPLACE\s+)?(?:FUNCTION|PROCEDURE|TRIGGER)\b|DO\b)', re.I)


def _quoted_end(sql: str, start: int, quote: str, escapes: bool = False) -> int:
    i = start
    while i < len(sql):
        if escapes and sql[i] == "\\":
            i += 2
        elif sql[i] == quote:
            if i + 1 < len(sql) and sql[i + 1] == quote:
                i += 2
            else:
                return i + 1
        else:
            i += 1
    raise ValueError("unclosed quoted token")


def _statements(sql: str) -> list[str]:
    if any(ord(c) < 32 and c not in "\n\r\t" for c in sql):
        raise ValueError("control character")
    result, current, i, depth = [], [], 0, 0
    while i < len(sql):
        if sql.startswith("--", i):
            end = re.search(r"[\r\n]", sql[i:])
            i = len(sql) if end is None else i + end.start()
            current.append(" ")
        elif sql.startswith("/*", i):
            nested, i = 1, i + 2
            while i < len(sql) and nested:
                if sql.startswith("/*", i):
                    nested, i = nested + 1, i + 2
                elif sql.startswith("*/", i):
                    nested, i = nested - 1, i + 2
                else:
                    i += 1
            if nested:
                raise ValueError("unclosed comment")
            current.append(" ")
        elif sql[i] in "eE" and sql[i:i + 2].lower() == "e'" and (i == 0 or not (sql[i - 1].isalnum() or sql[i - 1] in "_$")):
            i = _quoted_end(sql, i + 2, "'", escapes=True)
            current.append("''")
        elif sql[i] in "'\"":
            quote = sql[i]
            start = i
            i = _quoted_end(sql, i + 1, quote)
            if quote == '"' and (not re.fullmatch(r'"\w+"', sql[start:i]) or re.search(
                    r'\b(?:UPDATE|TRUNCATE|GRANT|REVOKE|COPY|EXECUTE|DO|CALL|CASCADE)\b', sql[start:i], re.I)):
                # The current CD does not mask quoted identifiers. Keep its narrower boundary.
                raise ValueError("quoted identifier unsupported by current CD")
            current.append("''" if quote == "'" else '"q"')
        elif sql[i] == "$":
            tag = re.match(r'\$(?:[A-Za-z_][A-Za-z0-9_]*)?\$', sql[i:])
            if not tag:
                raise ValueError("unsupported dollar token")
            end = sql.find(tag.group(), i + len(tag.group()))
            if end < 0:
                raise ValueError("unclosed dollar body")
            i = end + len(tag.group())
            current.append(" " + BODY + " ")
        elif sql[i] == ";":
            if depth:
                raise ValueError("semicolon inside expression")
            normalized = " ".join("".join(current).split())
            if normalized:
                result.append(normalized)
            current, i = [], i + 1
        else:
            if sql[i] == "(":
                depth += 1
            elif sql[i] == ")":
                depth -= 1
                if depth < 0:
                    raise ValueError("unbalanced expression")
            current.append(sql[i])
            i += 1
    if depth:
        raise ValueError("unbalanced expression")
    normalized = " ".join("".join(current).split())
    if normalized:
        result.append(normalized)
    return result


def inspect_sql(sql: str, reviewed: bool) -> list[str]:
    """Return reason codes only; literals and SQL contents never enter diagnostics."""
    try:
        statements = _statements(sql)
    except ValueError:
        return ["MALFORMED_SQL"]
    needs_review = any(BODY in s or REVIEW_SYNTAX.match(s) for s in statements)
    if needs_review and not reviewed:
        return ["REVIEW_REQUIRED"]
    # CD invokes its trigger reducer only if a dollar body is present in the file.
    has_trigger_body = any(FUNCTION.fullmatch(s) for s in statements)
    ordinary = 0
    for statement in statements:
        if reviewed and FUNCTION.fullmatch(statement):
            continue
        if reviewed and has_trigger_body and TRIGGER.fullmatch(statement):
            continue
        if BODY in statement or classify(statement) or not _cd_additive_shape(statement):
            return ["UNSUPPORTED_SQL"]
        ordinary += 1
    if not ordinary:
        # Reviewed CD also rejects an empty body after removing reviewed function/
        # trigger statements (EMPTY_MIGRATION). Approval is not a broader SQL bypass.
        return ["UNSUPPORTED_SQL"]
    return []


def _cd_additive_shape(statement: str) -> bool:
    """Intersection with the reviewed release-4 controller, never a broader allowlist."""
    if re.match(r'^CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?[\w".]+\s*\(', statement, re.I):
        return not re.search(r'\bAS\s+SELECT\b', statement, re.I)
    if re.match(r'^CREATE\s+(?:UNIQUE\s+)?INDEX\s+(?:IF\s+NOT\s+EXISTS\s+)?[\w"]+\s+ON\s+', statement, re.I):
        return not re.search(r'\bCONCURRENTLY\b', statement, re.I)
    if re.match(r'^COMMENT\s+ON\s+(?:COLUMN|TABLE|INDEX)\s+', statement, re.I):
        return True
    match = re.match(r'^ALTER\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:ONLY\s+)?[\w".]+\s+(.+)$', statement, re.I)
    if not match:
        return False
    from flyway_history_gate import split_top_level
    return all(re.match(r'^ADD\s+COLUMN\s+(?:IF\s+NOT\s+EXISTS\s+)?[\w"]+\s+\S', action, re.I)
               or re.match(r'^ADD\s+CONSTRAINT\s+[\w"]+\s+', action, re.I)
               or re.fullmatch(r'ALTER\s+COLUMN\s+[\w"]+\s+DROP\s+NOT\s+NULL', action, re.I)
               for action in split_top_level(match.group(1)))
