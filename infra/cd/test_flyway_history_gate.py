"""Unit tests for flyway_history_gate. Run: python -m pytest infra/cd -q"""
import os
from pathlib import Path

import pytest

import flyway_history_gate as gate

REPO_MIGRATIONS = Path(os.environ.get(
    "F104_MIGRATIONS",
    Path(__file__).resolve().parents[2] / "backend/src/main/resources/db/migration"))

V1 = "CREATE TABLE a (id BIGINT PRIMARY KEY);\n"
V2 = "CREATE TABLE b (id BIGINT PRIMARY KEY, a_id BIGINT REFERENCES a(id) ON DELETE CASCADE);\n"


def write(directory, files):
    directory.mkdir(parents=True, exist_ok=True)
    for name, body in files.items():
        (directory / name).write_bytes(body.encode("utf-8"))
    return directory


def history_file(tmp_path, rows):
    path = tmp_path / "history.tsv"
    path.write_text("".join(f"{v}\t{s}\t{c}\t{ok}\n" for v, s, c, ok in rows), encoding="utf-8")
    return path


def run(tmp_path, files, rows, capsys):
    migrations = write(tmp_path / "migration", files)
    code = gate.main(["--history", str(history_file(tmp_path, rows)), "--migrations", str(migrations)])
    return code, capsys.readouterr().out


def applied(version, name, body):
    return (version, name, gate.flyway_checksum(body.encode("utf-8")), "t")


def test_pending_additive_migration_passes(tmp_path, capsys):
    code, out = run(tmp_path, {"V1__a.sql": V1, "V2__b.sql": V2}, [applied("1", "V1__a.sql", V1)], capsys)
    assert code == 0
    assert "PENDING_MIGRATION=2:V2__b.sql:ADDITIVE" in out
    assert out.strip().endswith("FLYWAY_GATE=PASS")


def test_applied_migration_renamed_to_new_version_is_blocked(tmp_path, capsys):
    # 2026-10-26 incident: applied V51 file moved to V53 in develop.
    code, out = run(tmp_path, {"V1__a.sql": V1, "V3__b.sql": V2},
                    [applied("1", "V1__a.sql", V1), applied("2", "V2__b.sql", V2)], capsys)
    assert code == 1
    assert "APPLIED_MIGRATION_MISSING_IN_RELEASE=2:V2__b.sql" in out
    assert "FLYWAY_GATE=BLOCKED" in out


def test_applied_migration_renamed_same_version_is_blocked(tmp_path, capsys):
    code, out = run(tmp_path, {"V1__renamed.sql": V1}, [applied("1", "V1__a.sql", V1)], capsys)
    assert code == 1
    assert "APPLIED_MIGRATION_RENAMED=1:V1__a.sql->V1__renamed.sql" in out


def test_edited_applied_migration_is_blocked(tmp_path, capsys):
    code, out = run(tmp_path, {"V1__a.sql": V1 + "-- edited\n"}, [applied("1", "V1__a.sql", V1)], capsys)
    assert code == 1
    assert "APPLIED_MIGRATION_CHECKSUM_CHANGED=1:" in out


def test_line_endings_and_bom_do_not_change_checksum():
    lf = gate.flyway_checksum(b"CREATE TABLE a (\n  id BIGINT\n);\n")
    assert gate.flyway_checksum(b"CREATE TABLE a (\r\n  id BIGINT\r\n);\r\n") == lf
    assert gate.flyway_checksum("﻿CREATE TABLE a (\n  id BIGINT\n);\n".encode("utf-8")) == lf


def test_failed_applied_row_is_blocked(tmp_path, capsys):
    row = applied("1", "V1__a.sql", V1)[:3] + ("f",)
    code, out = run(tmp_path, {"V1__a.sql": V1}, [row], capsys)
    assert code == 1
    assert "FAILED_APPLIED_MIGRATION=1" in out


def test_out_of_order_pending_version_is_blocked(tmp_path, capsys):
    code, out = run(tmp_path, {"V1__a.sql": V1, "V2__b.sql": V2, "V3__c.sql": "CREATE TABLE c (id INT);"},
                    [applied("1", "V1__a.sql", V1), applied("3", "V3__c.sql", "CREATE TABLE c (id INT);")],
                    capsys)
    assert code == 1
    assert "OUT_OF_ORDER_PENDING_MIGRATION=2:V2__b.sql" in out


@pytest.mark.parametrize("name", ["R__purge.sql", "sub/V2__drop.sql", "afterMigrate.sql", "U2__undo.sql"])
def test_scripts_flyway_runs_outside_top_level_versions_are_blocked(tmp_path, capsys, name):
    # Flyway scans locations recursively and runs repeatable/callback scripts too.
    (tmp_path / "migration" / name).parent.mkdir(parents=True, exist_ok=True)
    code, out = run(tmp_path, {"V1__a.sql": V1, name: "DELETE FROM a;"}, [applied("1", "V1__a.sql", V1)], capsys)
    assert code == 1
    assert f"UNSUPPORTED_MIGRATION_FILE={name}" in out


@pytest.mark.parametrize("sql", [
    "DELETE FROM a;",
    "COMMENT ON TABLE a IS E'x\\'';\nDROP TABLE a; -- '",
    'CREATE TABLE "it\'s" (id INT);\nDROP TABLE a; -- \'',
    "ALTER TABLE a ADD COLUMN x INT NOT NULL;",
    "UPDATE a SET id = 1;",
    "INSERT INTO a VALUES (1);",
    "DROP TABLE a;",
    "ALTER TABLE a DROP COLUMN id;",
    "ALTER TABLE a RENAME TO z;",
    "ALTER TABLE a RENAME COLUMN id TO x;",
    "ALTER TABLE a ALTER COLUMN id TYPE TEXT;",
    "ALTER TABLE a ALTER COLUMN id SET NOT NULL;",
    "ALTER TABLE a ADD COLUMN x INT, DROP COLUMN id;",
    "TRUNCATE a;",
    "DO $$ BEGIN DELETE FROM a; END $$;",
    "CREATE FUNCTION f() RETURNS void AS $fn$ DELETE FROM a $fn$ LANGUAGE sql;",
    "GRANT ALL ON a TO public;",
])
def test_non_additive_statements_require_review(sql):
    assert gate.classify(sql)


@pytest.mark.parametrize("sql", [
    V2,
    "CREATE UNIQUE INDEX ux ON a(id) WHERE id > 0;",
    "COMMENT ON TABLE a IS 'DELETE everything; DROP TABLE a';",
    "-- DROP TABLE a;\nALTER TABLE a ADD COLUMN deleted_at TIMESTAMPTZ;",
    "ALTER TABLE a ADD COLUMN x BIGINT REFERENCES a(id), ALTER COLUMN y DROP NOT NULL, "
    "ADD CONSTRAINT ck CHECK (x IS NULL OR x > 0);",
    "CREATE TABLE t (action VARCHAR(10) CHECK (action IN ('UPDATE','DELETE')), updated_at TIMESTAMPTZ);",
    "ALTER TABLE a ADD COLUMN x INT NOT NULL DEFAULT 0;",
    "COMMENT ON COLUMN a.id IS E'line\\nbreak';",
    'CREATE TABLE "Mixed Case" (id INT);',
])
def test_additive_statements_pass(sql):
    assert gate.classify(sql) == []


@pytest.mark.skipif(not REPO_MIGRATIONS.is_dir(), reason="repository migrations not available")
def test_repository_v60_is_additive_and_v51_matches_production_checksum():
    sources, unsupported = gate.read_sources(REPO_MIGRATIONS)
    assert unsupported == []
    # Production flyway_schema_history recorded V51 with checksum 415702483 (Jira 228, 2026-10-26).
    assert sources["51"]["script"] == "V51__business_lifecycle_and_soft_delete.sql"
    assert sources["51"]["checksum"] == 415702483
    assert gate.classify(sources["60"]["sql"]) == []
