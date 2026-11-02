"""Behavior tests: lexical ambiguity and review must never become an automatic SQL bypass."""
import importlib

import pytest


TRIGGER = """CREATE TABLE evidence (id BIGINT PRIMARY KEY);
CREATE FUNCTION evidence_guard() RETURNS trigger LANGUAGE plpgsql AS $body$
BEGIN RAISE EXCEPTION 'immutable; do not DELETE'; END;
$body$;
CREATE TRIGGER evidence_immutable BEFORE UPDATE OR DELETE ON evidence
FOR EACH ROW EXECUTE FUNCTION evidence_guard();
"""


def policy():
    try:
        return importlib.import_module("migration_sql_policy")
    except ModuleNotFoundError:
        pytest.fail("migration SQL policy is not implemented")


@pytest.mark.parametrize("sql", [
    "CREATE TABLE x (id BIGINT PRIMARY KEY);",
    "CREATE TABLE x (id BIGINT REFERENCES y(id) ON DELETE CASCADE);",
    "ALTER TABLE x ADD COLUMN note TEXT;",
    "ALTER TABLE x ADD COLUMN n INT NOT NULL DEFAULT 0;",
    "CREATE UNIQUE INDEX ix ON x(id);",
    "COMMENT ON TABLE x IS 'DROP TABLE x; $$ this is a literal';",
    'CREATE TABLE "DROP; DELETE" (id INT);',
    "/* outer /* DROP TABLE x */ still comment */ CREATE TABLE x (id INT);",
    "COMMENT ON TABLE x IS E'quoted\\\' ; DROP TABLE x';",
    "-- $$ DELETE FROM x;\nCREATE TABLE x (id INT);",
])
def test_additive_sql_does_not_execute_words_inside_literals_or_comments(sql):
    assert policy().inspect_sql(sql, reviewed=False) == []


@pytest.mark.parametrize("sql", [
    "DELETE FROM x;", "INSERT INTO x VALUES (1);", "UPDATE x SET id=1;",
    "DROP TABLE x;", "TRUNCATE x;", "ALTER TABLE x DROP COLUMN id;",
    "ALTER TABLE x RENAME TO y;", "ALTER TABLE x ALTER COLUMN id TYPE TEXT;",
    "ALTER TABLE x ADD COLUMN n INT NOT NULL;",
    "DO $$ BEGIN DELETE FROM x; END; $$;",
    "CREATE FUNCTION f() RETURNS void LANGUAGE plpgsql AS $$BEGIN END;$$;",
    "CREATE OR REPLACE FUNCTION f() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN RETURN NEW;END;$$;",
    TRIGGER + "DELETE FROM x;",
    TRIGGER.replace("LANGUAGE plpgsql AS", "LANGUAGE plpgsql SECURITY DEFINER AS"),
    TRIGGER.replace("FOR EACH ROW EXECUTE", "FOR EACH ROW WHEN (true) EXECUTE"),
    "CREATE TABLE x(id INT); SELECT pg_sleep(60);",
])
def test_approval_never_allows_dml_arbitrary_functions_or_other_unsupported_sql(sql):
    assert policy().inspect_sql(sql, reviewed=True)


def test_unreviewed_trigger_requires_human_review():
    assert "REVIEW_REQUIRED" in policy().inspect_sql(TRIGGER, reviewed=False)


def test_reviewed_body_only_trigger_is_cd_compatible():
    assert policy().inspect_sql(TRIGGER, reviewed=True) == []


@pytest.mark.parametrize("sql", [
    "COMMENT ON TABLE x IS 'unterminated;",
    'CREATE TABLE "unterminated (id INT);',
    "/* never closed CREATE TABLE x(id INT);",
    "CREATE FUNCTION f() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN END;",
    "COMMENT ON TABLE x IS E'unterminated\\'",
    "CREATE TABLE x(id INT);\x00",
])
def test_malformed_lexical_input_fails_closed_without_hanging(sql):
    assert "MALFORMED_SQL" in policy().inspect_sql(sql, reviewed=True)


def test_repository_v97_passes_only_with_review():
    from pathlib import Path
    sql = (Path(__file__).parents[2] / "backend/src/main/resources/db/migration/V97__add_test_business_billing_ledger.sql").read_text(encoding="utf-8")
    assert "REVIEW_REQUIRED" in policy().inspect_sql(sql, reviewed=False)
    assert policy().inspect_sql(sql, reviewed=True) == []
