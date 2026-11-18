"""Execute real MR and generated-CD policies; no SQL, remote API or live CD writes."""
import ast
import hashlib
import os
from pathlib import Path
import re

import pytest

from migration_sql_policy import inspect_sql
import patch_controller as pc


PURE = """CREATE FUNCTION evidence_guard() RETURNS trigger LANGUAGE plpgsql AS $body$
BEGIN RAISE EXCEPTION 'immutable; DELETE is forbidden' USING ERRCODE='23514'; END;
$body$;
CREATE TRIGGER evidence_immutable BEFORE UPDATE OR DELETE ON evidence
FOR EACH ROW EXECUTE FUNCTION evidence_guard();
"""


@pytest.mark.parametrize('name', ['V76__add_bm_ad_photos.sql', 'V97__add_test_business_billing_ledger.sql'])
def test_existing_pure_trigger_migrations_need_no_human_hash(name):
    sql = (Path(__file__).parents[2] / 'backend/src/main/resources/db/migration' / name).read_text(encoding='utf-8')
    assert inspect_sql(sql, reviewed=False) == []


@pytest.mark.parametrize('sql', [PURE, 'CREATE TABLE evidence(id BIGINT);\n' + PURE,
    PURE.replace('evidence_guard', 'public.evidence_guard').replace('ON evidence', 'ON public.evidence'),
    PURE.replace('BEGIN RAISE', "BEGIN /* nested /* text */ comment */ IF TG_OP = 'DELETE' THEN RAISE").replace("; END;", '; ELSE RETURN NEW; END IF; END;'),
])
def test_pure_trigger_pair_is_real_ddl_even_without_other_statements(sql):
    assert inspect_sql(sql, reviewed=False) == []


BAD_BODIES = [
    'BEGIN DELETE FROM evidence; RETURN OLD; END;',
    'BEGIN UPDATE evidence SET id=1; RETURN NEW; END;',
    'BEGIN INSERT INTO evidence VALUES(1); RETURN NEW; END;',
    'BEGIN EXECUTE \'DROP TABLE evidence\'; RETURN NEW; END;',
    "BEGIN PERFORM pg_sleep(1); RETURN NEW; END;",
    'BEGIN IF public.danger() THEN RETURN NEW; END IF; RETURN OLD; END;',
    'BEGIN IF EXISTS(SELECT 1) THEN RETURN NEW; END IF; RETURN OLD; END;',
    'BEGIN IF NEW.id = (SELECT 1) THEN RETURN NEW; END IF; RETURN OLD; END;',
    'BEGIN RETURN public.danger(); END;',
    'BEGIN NEW.id := 1; RETURN NEW; END;',
    'BEGIN LOOP RETURN NEW; END LOOP; END;',
    'DECLARE x int; BEGIN RETURN NEW; END;',
    "BEGIN RAISE EXCEPTION public.danger(); END;",
    "BEGIN RAISE EXCEPTION 'x' USING ERRCODE=public.danger(); END;",
    "BEGIN IF TG_OP='DELETE' THEN RETURN OLD; END;",
    "BEGIN IF TG_OP='DELETE' THEN RETURN OLD; END IF; RETURN NEW; END; DROP TABLE evidence;",
]


@pytest.mark.parametrize('body', BAD_BODIES)
@pytest.mark.parametrize('reviewed', [False, True])
def test_hash_approval_cannot_bypass_rejected_function_body(body, reviewed):
    sql = 'CREATE TABLE evidence(id BIGINT);\n' + PURE.replace("BEGIN RAISE EXCEPTION 'immutable; DELETE is forbidden' USING ERRCODE='23514'; END;", body)
    assert inspect_sql(sql, reviewed=reviewed)


@pytest.mark.parametrize('sql', [
    PURE.replace('RETURNS trigger', 'RETURNS void'),
    PURE.replace('CREATE FUNCTION', 'CREATE OR REPLACE FUNCTION'),
    PURE.replace('LANGUAGE plpgsql AS', 'LANGUAGE plpgsql SECURITY DEFINER AS'),
    PURE.replace('LANGUAGE plpgsql AS', 'LANGUAGE plpgsql SET search_path=public AS'),
    PURE.replace('BEFORE UPDATE OR DELETE', 'AFTER UPDATE OR DELETE'),
    PURE.replace('BEFORE UPDATE OR DELETE', 'BEFORE INSERT'),
    PURE.replace('FOR EACH ROW', 'FOR EACH STATEMENT'),
    PURE.replace('EXECUTE FUNCTION evidence_guard()', 'EXECUTE FUNCTION other_guard()'),
    PURE.replace('CREATE FUNCTION evidence_guard()', 'CREATE FUNCTION other_schema.evidence_guard()'),
    PURE.replace('EXECUTE FUNCTION evidence_guard()', 'EXECUTE FUNCTION public.evidence_guard()'),
    PURE.replace('CREATE FUNCTION evidence_guard()', 'CREATE FUNCTION public.evidence_guard()'),
    PURE + PURE,
    PURE + 'DELETE FROM evidence;',
    PURE + 'DO $$ BEGIN RETURN; END; $$;',
    PURE + "CREATE TABLE t (id INT NOT NULL); ALTER TABLE t ADD COLUMN n INT NOT NULL;",
])
def test_unsafe_shape_linkage_or_mixed_sql_is_not_automatic(sql):
    assert inspect_sql(sql, reviewed=False)


def generated_cd_scope():
    sources = os.environ.get('F104_REVIEWED_SOURCES')
    if not sources:
        pytest.skip('exact reviewed production controller fixture not supplied')
    original = (Path(sources) / 'f104-auto-deploy').read_bytes()
    assert hashlib.sha256(original).hexdigest() == pc.TARGETS[pc.AUTO_DEPLOY]['original']
    tree = ast.parse(pc.apply(original.decode(), pc.TARGETS[pc.AUTO_DEPLOY]['edits']))
    nodes = []
    for node in tree.body:
        name = getattr(node, 'name', '')
        if name in {'validate_sql', 'drop_reviewed_triggers', 'reduce_automatic_triggers', 'automatic_trigger_catalog_sql', 'bootstrap_db'} or name.startswith('_AT') or name.startswith('_at_'):
            nodes.append(node)
        elif isinstance(node, ast.Assign) and any(isinstance(t, ast.Name) and t.id.startswith('_AT') for t in node.targets):
            nodes.append(node)
    def fail(code):
        raise SystemExit(code)
    scope = {'re': re, 'hashlib': hashlib, 'fail': fail, 'say': lambda *_: None,
             'reviewed_migration_hashes': lambda: set()}
    exec(compile(ast.Module(body=nodes, type_ignores=[]), '<generated-cd-policy>', 'exec'), scope)
    return scope


@pytest.mark.parametrize('name', ['V76__add_bm_ad_photos.sql', 'V97__add_test_business_billing_ledger.sql'])
def test_generated_cd_accepts_original_migrations_without_a_review_hash(name, tmp_path):
    scope = generated_cd_scope()
    file = tmp_path / name
    original = Path(__file__).parents[2] / 'backend/src/main/resources/db/migration' / name
    file.write_bytes(original.read_bytes())
    scope['validate_sql']([(int(name[1:3]), file)], 73)


@pytest.mark.parametrize('sql,allowed', [(PURE, True), ('CREATE TABLE evidence(id INT);' + PURE, True),
    (PURE + '-- only a trailing comment\n', True),
    (PURE + "'not an executable DDL statement';", False),
    ('-- genuinely empty\n', False), (PURE + 'DROP TABLE evidence;', False)])
def test_generated_cd_and_mr_agree_without_review_records(sql, allowed, tmp_path):
    scope = generated_cd_scope()
    file = tmp_path / 'V100__automatic.sql'
    file.write_text(sql, encoding='utf-8')
    try:
        scope['validate_sql']([(100, file)], 99)
        cd_allowed = True
    except SystemExit:
        cd_allowed = False
    assert cd_allowed is allowed
    assert (inspect_sql(sql, reviewed=False) == []) is allowed


@pytest.mark.parametrize('body', BAD_BODIES)
def test_generated_cd_rejects_dangerous_body_without_hash_bypass(body, tmp_path):
    scope = generated_cd_scope()
    sql = 'CREATE TABLE evidence(id BIGINT);\n' + PURE.replace("BEGIN RAISE EXCEPTION 'immutable; DELETE is forbidden' USING ERRCODE='23514'; END;", body)
    file = tmp_path / 'V100__unsafe.sql'
    file.write_text(sql, encoding='utf-8')
    scope['reviewed_migration_hashes'] = lambda: {hashlib.sha256(file.read_bytes()).hexdigest()}
    with pytest.raises(SystemExit):
        scope['validate_sql']([(100, file)], 99)


@pytest.mark.parametrize('body', [
    'BEGIN ' + "IF TG_OP='DELETE' THEN " * 40 + 'RETURN OLD; ' + 'END IF; ' * 40 + 'END;',
    "BEGIN IF " + 'NOT ' * 100 + "TRUE THEN RETURN OLD; END IF; RETURN NEW; END;",
    "BEGIN IF public.to_jsonb(NEW) IS NOT NULL THEN RETURN NEW; END IF; RETURN OLD; END;",
    "BEGIN IF TG_OP=E'DELETE' THEN RETURN OLD; END IF; RETURN NEW; END;",
])
def test_excessive_or_unknown_expression_is_rejected_without_execution(body):
    sql = PURE.replace("BEGIN RAISE EXCEPTION 'immutable; DELETE is forbidden' USING ERRCODE='23514'; END;", body)
    assert inspect_sql(sql, reviewed=False)


def test_catalog_block_stops_actual_bootstrap_before_staging_or_writes(tmp_path):
    import tempfile
    scope = generated_cd_scope()
    file = tmp_path / 'V100__automatic.sql'
    file.write_text(PURE, encoding='utf-8')
    def forbidden_stage(*args):
        raise AssertionError('catalog must be checked before staging')
    scope.update(tempfile=tempfile, CD=tmp_path, PG='synthetic-db',
                 db_connection=lambda: ('synthetic-user', 'synthetic-db', 'synthetic-password'),
                 migration_source=lambda *args: (tmp_path, 100, [(100, file)]),
                 db_version=lambda *args: 99, free_memory_kib=lambda: 99999999,
                 db_sql=lambda *args: 'AUTO_TRIGGER_CATALOG_BLOCKED', stage_services=forbidden_stage)
    with pytest.raises(SystemExit, match='AUTO_TRIGGER_CATALOG_UNSAFE'):
        scope['bootstrap_db']('a' * 40, tmp_path)


@pytest.mark.parametrize('reply', ['', 'PASS', 'AUTO_TRIGGER_CATALOG_BLOCKED', 'unexpected\nAUTO_TRIGGER_CATALOG_PASS'])
def test_catalog_checker_requires_exact_sanitized_success(reply, tmp_path):
    scope = generated_cd_scope()
    file = tmp_path / 'V100__automatic.sql'
    file.write_text(PURE, encoding='utf-8')
    scope['db_sql'] = lambda *args: reply
    with pytest.raises(SystemExit, match='AUTO_TRIGGER_CATALOG_UNSAFE'):
        scope['_at_verify_catalog']('db', 'user', 'db', [(100, file)], 99)
