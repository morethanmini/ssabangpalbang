"""Bounded, non-executing allowlist for pure validation triggers.

This source is also embedded verbatim in the protected CD controller. It must
remain standard-library-only, with no filesystem/network/import side effects.
Unknown PL/pgSQL is rejected, not hidden behind a human-review hash.
"""
import re

_AT_LIMIT = 2 * 1024 * 1024
_AT_TOKENS = 50000
_AT_DEPTH = 32


def _at_lex(sql):
    if len(sql.encode('utf-8')) > _AT_LIMIT or any(ord(c) < 32 and c not in '\r\n\t' for c in sql):
        raise ValueError('input limit')
    tokens, i = [], 0
    while i < len(sql):
        start = i
        if sql[i].isspace():
            i += 1
            continue
        if sql.startswith('--', i):
            end = re.search(r'[\r\n]', sql[i:])
            i = len(sql) if end is None else i + end.start()
            continue
        if sql.startswith('/*', i):
            level, i = 1, i + 2
            while i < len(sql) and level:
                if sql.startswith('/*', i):
                    level, i = level + 1, i + 2
                elif sql.startswith('*/', i):
                    level, i = level - 1, i + 2
                else:
                    i += 1
                if level > _AT_DEPTH:
                    raise ValueError('comment depth')
            if level:
                raise ValueError('unclosed comment')
            continue
        escaped = sql[i:i + 2].lower() == "e'"
        if sql[i] in "'\"" or escaped:
            quote = "'" if escaped else sql[i]
            i += 2 if escaped else 1
            value = []
            while i < len(sql):
                if escaped and sql[i] == '\\':
                    if i + 1 >= len(sql):
                        raise ValueError('unclosed escape')
                    value.extend(sql[i:i + 2])
                    i += 2
                elif sql[i] == quote:
                    if sql[i:i + 2] == quote * 2:
                        value.append(quote)
                        i += 2
                    else:
                        i += 1
                        break
                else:
                    value.append(sql[i])
                    i += 1
            else:
                raise ValueError('unclosed quote')
            kind = 'ESTRING' if escaped else ('STRING' if quote == "'" else 'QID')
            tokens.append((kind, ''.join(value), start, i))
        elif sql[i] == '$':
            tag = re.match(r'\$(?:[A-Za-z_][A-Za-z0-9_]*)?\$', sql[i:])
            if not tag:
                raise ValueError('unsupported dollar token')
            body_start = i + len(tag.group())
            end = sql.find(tag.group(), body_start)
            if end < 0:
                raise ValueError('unclosed dollar body')
            i = end + len(tag.group())
            tokens.append(('BODY', sql[body_start:end], start, i))
        else:
            name = re.match(r'[A-Za-z_][A-Za-z0-9_$]*', sql[i:])
            number = re.match(r'[0-9]+(?:\.[0-9]+)?', sql[i:])
            if name or number:
                value = (name or number).group()
                i += len(value)
                tokens.append(('NAME' if name else 'NUMBER', value, start, i))
            else:
                value = sql[i:i + 2] if sql[i:i + 2] in {'<>', '!=', '<=', '>='} else sql[i]
                i += len(value)
                tokens.append(('SYMBOL', value, start, i))
        if len(tokens) > _AT_TOKENS:
            raise ValueError('token limit')
    return tokens


class _AT_Parser:
    def __init__(self, tokens):
        self.tokens, self.i = tokens, 0

    def peek(self, value):
        return (self.i < len(self.tokens) and self.tokens[self.i][0] in {'NAME', 'SYMBOL'}
                and self.tokens[self.i][1].upper() == value)

    def take(self, value=None, kind=None):
        if self.i >= len(self.tokens):
            raise ValueError('unexpected end')
        token = self.tokens[self.i]
        if (value is not None and not self.peek(value)) or (kind is not None and token[0] != kind):
            raise ValueError('unsupported grammar')
        self.i += 1
        return token[1]

    def done(self):
        if self.i != len(self.tokens):
            raise ValueError('trailing tokens')

    def name(self):
        name = self.take(kind='NAME').lower()
        if not re.fullmatch(r'[a-z_][a-z0-9_]*', name) or len(name) > 63:
            raise ValueError('identifier')
        return name

    def object_name(self):
        first = self.name()
        if self.peek('.'):
            self.take('.')
            if first != 'public':
                raise ValueError('schema')
            first = 'public.' + self.name()
        return first

    def expression(self, depth=0):
        if depth > _AT_DEPTH:
            raise ValueError('expression depth')
        kind = self.conjunction(depth)
        while self.peek('OR'):
            self.take('OR')
            other = self.conjunction(depth)
            if kind != 'bool' or other != 'bool':
                raise ValueError('boolean expected')
            kind = 'bool'
        return kind

    def conjunction(self, depth):
        kind = self.condition(depth)
        while self.peek('AND'):
            self.take('AND')
            other = self.condition(depth)
            if kind != 'bool' or other != 'bool':
                raise ValueError('boolean expected')
            kind = 'bool'
        return kind

    def condition(self, depth):
        if self.peek('NOT'):
            self.take('NOT')
            if depth >= _AT_DEPTH or self.condition(depth + 1) != 'bool':
                raise ValueError('boolean expected')
            return 'bool'
        kind = self.atom(depth)
        if any(self.peek(op) for op in ('=', '<>', '!=', '<', '>', '<=', '>=')):
            self.take()
            self.atom(depth)
            return 'bool'
        if self.peek('IS'):
            self.take('IS')
            if self.peek('NOT'):
                self.take('NOT')
            if self.peek('NULL'):
                self.take('NULL')
            else:
                self.take('DISTINCT')
                self.take('FROM')
                self.atom(depth)
            return 'bool'
        return kind

    def atom(self, depth):
        if self.peek('('):
            self.take('(')
            kind = self.expression(depth + 1)
            self.take(')')
        elif self.peek('TO_JSONB'):
            self.take('TO_JSONB')
            self.take('(')
            if not (self.peek('OLD') or self.peek('NEW')):
                raise ValueError('row expected')
            self.take()
            self.take(')')
            kind = 'json'
        elif self.peek('OLD') or self.peek('NEW'):
            self.take()
            self.take('.')
            self.name()
            kind = 'scalar'
        elif self.peek('TG_OP'):
            self.take('TG_OP')
            kind = 'scalar'
        elif self.peek('TRUE') or self.peek('FALSE'):
            self.take()
            kind = 'bool'
        elif self.peek('NULL'):
            self.take('NULL')
            kind = 'scalar'
        elif self.i < len(self.tokens) and self.tokens[self.i][0] in {'STRING', 'NUMBER'}:
            self.take()
            kind = 'scalar'
        else:
            raise ValueError('unsupported expression')
        while self.peek('-') and kind == 'json':
            self.take('-')
            self.take(kind='STRING')
        return kind

    def body(self):
        self.take('BEGIN')
        self.block({'END'}, 0)
        self.take('END')
        self.take(';')
        self.done()

    def block(self, stops, depth):
        if depth > _AT_DEPTH:
            raise ValueError('block depth')
        count = 0
        while self.i < len(self.tokens) and not any(self.peek(s) for s in stops):
            if self.peek('IF'):
                self.take('IF')
                if self.expression() != 'bool':
                    raise ValueError('boolean expected')
                self.take('THEN')
                self.block({'ELSIF', 'ELSE', 'END'}, depth + 1)
                while self.peek('ELSIF'):
                    self.take('ELSIF')
                    if self.expression() != 'bool':
                        raise ValueError('boolean expected')
                    self.take('THEN')
                    self.block({'ELSIF', 'ELSE', 'END'}, depth + 1)
                if self.peek('ELSE'):
                    self.take('ELSE')
                    self.block({'END'}, depth + 1)
                self.take('END')
                self.take('IF')
                self.take(';')
            elif self.peek('RAISE'):
                self.take('RAISE')
                self.take('EXCEPTION')
                self.take(kind='STRING')
                if self.peek('USING'):
                    self.take('USING')
                    self.take('ERRCODE')
                    self.take('=')
                    if not re.fullmatch(r'[0-9A-Z]{5}', self.take(kind='STRING')):
                        raise ValueError('SQLSTATE')
                self.take(';')
            elif self.peek('RETURN'):
                self.take('RETURN')
                if not any(self.peek(s) for s in ('NEW', 'OLD', 'NULL')):
                    raise ValueError('return row expected')
                self.take()
                self.take(';')
            else:
                raise ValueError('unsupported statement')
            count += 1
        if not count:
            raise ValueError('empty block')


def _at_reduce(sql):
    """Return ordinary SQL unchanged in byte spelling, or None on unverified code.

    Only same-file pure trigger-function pairs are removed. An empty result may
    therefore be valid trigger DDL; callers distinguish it from empty input by
    comparing it with the original input. Never executes or approves SQL.
    """
    try:
        tokens = _at_lex(sql)
        parts, start, group = [], 0, []
        for token in tokens:
            if token[0] == 'SYMBOL' and token[1] == ';':
                parts.append((sql[start:token[3]], group))
                start, group = token[3], []
            else:
                group.append(token)
        parts.append((sql[start:], group))
        functions, triggers, kept, trigger_ids, links = {}, [], [], set(), []
        for raw, statement in parts:
            if not statement:
                kept.append(raw)
                continue
            p = _AT_Parser(statement)
            words = [t[1].upper() if t[0] == 'NAME' else '' for t in statement[:4]]
            function = words[0] == 'CREATE' and ('FUNCTION' in words[1:] or 'PROCEDURE' in words[1:])
            trigger = words[:2] == ['CREATE', 'TRIGGER']
            if function:
                p.take('CREATE'); p.take('FUNCTION')
                name = p.object_name()
                p.take('('); p.take(')'); p.take('RETURNS'); p.take('TRIGGER')
                p.take('LANGUAGE'); p.take('PLPGSQL'); p.take('AS')
                body = p.take(kind='BODY')
                p.done()
                _AT_Parser(_at_lex(body)).body()
                if name in functions:
                    raise ValueError('duplicate function')
                functions[name] = True
            elif trigger:
                p.take('CREATE'); p.take('TRIGGER')
                name = p.name()
                p.take('BEFORE')
                events = set()
                while True:
                    if not (p.peek('UPDATE') or p.peek('DELETE')):
                        raise ValueError('unsupported trigger event')
                    event = p.take().upper()
                    if event in events:
                        raise ValueError('duplicate event')
                    events.add(event)
                    if not p.peek('OR'):
                        break
                    p.take('OR')
                p.take('ON')
                table = p.object_name()
                p.take('FOR'); p.take('EACH'); p.take('ROW'); p.take('EXECUTE'); p.take('FUNCTION')
                target = p.object_name()
                p.take('('); p.take(')'); p.done()
                if (table, name) in trigger_ids:
                    raise ValueError('duplicate trigger')
                trigger_ids.add((table, name))
                triggers.append(target)
                links.append((table, name, target))
            else:
                if any(t[0] == 'BODY' for t in statement):
                    raise ValueError('unverified dollar body')
                kept.append(raw)
        if set(functions) != set(triggers):
            raise ValueError('unverified function reference')
        return ''.join(kept), links
    except (ValueError, RecursionError):
        return None


def reduce_automatic_triggers(sql):
    """Static shape check only; CD must also verify actual catalog/bindings."""
    result = _at_reduce(sql)
    return result[0] if result is not None else None


def automatic_trigger_catalog_sql(sources, after=False):
    """Build a fixed read-only catalog check, never interpolate SQL body text.

    Unknown/custom type I/O, callable/operator/cast dispatch is fail-closed.
    All identifiers come from the same bounded name grammar, not raw SQL.
    Current-schema verification is a separate, qualified builtin-only query.
    """
    links = []
    for source in sources:
        result = _at_reduce(source)
        if result is None:
            raise ValueError('unsupported trigger SQL')
        links.extend(result[1])
    if not links:
        return None
    def public(name):
        return name if '.' in name else 'public.' + name
    values = ','.join("('%s','%s','%s')" % (public(table), trigger, public(function))
                      for table, trigger, function in links)
    bindings = """AND NOT EXISTS (
      SELECT 1 FROM expected e
      LEFT JOIN pg_trigger g ON g.tgrelid=to_regclass(e.table_name) AND g.tgname=e.trigger_name
      LEFT JOIN pg_proc f ON f.oid=g.tgfoid
      LEFT JOIN pg_namespace n ON n.oid=f.pronamespace
      LEFT JOIN pg_language l ON l.oid=f.prolang
      WHERE g.oid IS NULL OR coalesce(g.tgfoid<>to_regprocedure(e.function_name||'()'),true)
        OR n.nspname<>'public' OR f.prosecdef OR f.proconfig IS NOT NULL
        OR f.pronargs<>0 OR f.prorettype<>'pg_catalog.trigger'::regtype OR l.lanname<>'plpgsql'
    )""" if after else ''
    # Pin verification's own lookup path BEFORE parsing catalog comparisons.
    # Read-only prevents an audit query from acquiring data-changing behavior.
    return """BEGIN READ ONLY;
SET LOCAL search_path=pg_catalog;
WITH expected(table_name,trigger_name,function_name) AS (VALUES """ + values + """),
relations AS (SELECT DISTINCT to_regclass(table_name) oid FROM expected),
rowtypes AS (SELECT c.reltype FROM relations r JOIN pg_class c ON c.oid=r.oid)
SELECT CASE WHEN
 NOT EXISTS (SELECT 1 FROM pg_proc f JOIN pg_namespace n ON n.oid=f.pronamespace
             WHERE f.proname='to_jsonb' AND n.nspname<>'pg_catalog')
 AND NOT EXISTS (
   SELECT 1 FROM pg_operator o JOIN pg_namespace n ON n.oid=o.oprnamespace
   LEFT JOIN pg_type a ON a.oid=o.oprleft LEFT JOIN pg_namespace an ON an.oid=a.typnamespace
   LEFT JOIN pg_type b ON b.oid=o.oprright LEFT JOIN pg_namespace bn ON bn.oid=b.typnamespace
   WHERE n.nspname<>'pg_catalog' AND o.oprname IN ('=','<>','!=','<','>','<=','>=','-')
     AND (an.nspname='pg_catalog' OR bn.nspname='pg_catalog'))
 AND NOT EXISTS (
   SELECT 1 FROM pg_cast c JOIN pg_type s ON s.oid=c.castsource JOIN pg_type t ON t.oid=c.casttarget
   JOIN pg_namespace sn ON sn.oid=s.typnamespace JOIN pg_namespace tn ON tn.oid=t.typnamespace
   LEFT JOIN pg_proc f ON f.oid=c.castfunc LEFT JOIN pg_namespace fn ON fn.oid=f.pronamespace
   WHERE c.castsource IN (SELECT reltype FROM rowtypes)
     OR (c.castcontext='i' AND sn.nspname='pg_catalog'
         AND (tn.nspname<>'pg_catalog' OR coalesce(fn.nspname,'pg_catalog')<>'pg_catalog')))
 AND NOT EXISTS (
   SELECT 1 FROM relations r JOIN pg_attribute a ON a.attrelid=r.oid
   JOIN pg_type t ON t.oid=a.atttypid JOIN pg_namespace n ON n.oid=t.typnamespace
   JOIN pg_proc output ON output.oid=t.typoutput JOIN pg_namespace opn ON opn.oid=output.pronamespace
   LEFT JOIN pg_type elem ON elem.oid=t.typelem LEFT JOIN pg_namespace en ON en.oid=elem.typnamespace
   WHERE a.attnum>0 AND NOT a.attisdropped
     AND (n.nspname<>'pg_catalog' OR t.typtype<>'b' OR opn.nspname<>'pg_catalog'
          OR (t.typelem<>0 AND (en.nspname<>'pg_catalog' OR elem.typtype<>'b'))))
 """ + bindings + """
 THEN 'AUTO_TRIGGER_CATALOG_PASS' ELSE 'AUTO_TRIGGER_CATALOG_BLOCKED' END;
ROLLBACK;"""
