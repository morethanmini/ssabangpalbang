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
            end = sql.find("\n", i)
            i = len(sql) if end < 0 else end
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
            i = _quoted_end(sql, i + 1, quote)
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
    for statement in statements:
        if reviewed and FUNCTION.fullmatch(statement):
            continue
        if reviewed and has_trigger_body and TRIGGER.fullmatch(statement):
            continue
        if BODY in statement or classify(statement):
            return ["UNSUPPORTED_SQL"]
    return []
