"""Real Git/CLI fixtures catch history mutation, version aliases and forged approval input."""
import hashlib
import importlib
import json
import os
from pathlib import Path
import subprocess
import sys

import pytest

from test_migration_sql_policy import TRIGGER

HERE = Path(__file__).resolve().parent
SCRIPT = HERE / "migration_guard.py"
MIGRATIONS = "backend/src/main/resources/db/migration"
V1 = b"CREATE TABLE a(id BIGINT PRIMARY KEY);\n"
V2 = b"CREATE TABLE b(id BIGINT PRIMARY KEY);\n"


def guard():
    try:
        return importlib.import_module("migration_guard")
    except ModuleNotFoundError:
        pytest.fail("migration guard is not implemented")


def codes(base, head, reviewed=()):
    return {f.code for f in guard().check_snapshots(base, head, set(reviewed))}


def test_no_change_does_not_recheck_historical_non_additive_sql():
    old = {"V1__old.sql": b"INSERT INTO a VALUES(1);"}
    assert codes(old, old) == set()


def test_additive_new_version_passes():
    assert codes({"V1__a.sql": V1}, {"V1__a.sql": V1, "V2__b.sql": V2}) == set()


@pytest.mark.parametrize("head", [
    {"V1__a.sql": V1 + b"-- changed\n"}, {},
    {"V1__renamed.sql": V1}, {"V2__a.sql": V1},
])
def test_base_file_cannot_be_edited_deleted_or_renamed(head):
    assert "IMMUTABLE_MIGRATION_CHANGED" in codes({"V1__a.sql": V1}, head)


@pytest.mark.parametrize("name", ["V1__other.sql", "V01__other.sql", "V1.0__other.sql", "V1_0_0__other.sql"])
def test_equivalent_flyway_version_spellings_are_duplicates(name):
    assert "DUPLICATE_VERSION" in codes({"V1__a.sql": V1}, {"V1__a.sql": V1, name: V2})


def test_out_of_order_new_version_is_blocked():
    assert "OUT_OF_ORDER_VERSION" in codes({"V3__a.sql": V1}, {"V3__a.sql": V1, "V2__b.sql": V2})


def test_copying_an_old_script_to_a_new_number_is_blocked():
    assert "DUPLICATE_SCRIPT_BODY" in codes({"V1__a.sql": V1}, {"V1__a.sql": V1, "V2__copy.sql": V1})


@pytest.mark.parametrize("name", ["R__x.sql", "afterMigrate.sql", "U2__x.sql", "nested/V2__x.sql", "V2__x.SQL", "V2__.sql"])
def test_non_versioned_nested_or_malformed_sql_fails_closed(name):
    assert "UNSUPPORTED_MIGRATION_FILE" in codes({"V1__a.sql": V1}, {"V1__a.sql": V1, name: V2})


def test_pure_trigger_uses_grammar_not_a_human_hash_and_mutations_are_rechecked():
    data = TRIGGER.encode()
    sha = hashlib.sha256(data).hexdigest()
    base = {"V1__a.sql": V1}
    head = {**base, "V2__evidence.sql": data}
    assert codes(base, head) == set()
    assert codes(base, head, {sha}) == set()
    assert codes(base, {**base, "V2__evidence.sql": data + b"\n"}, {sha}) == set()
    unsafe = data.replace(b"RAISE EXCEPTION 'immutable; do not DELETE';", b"DELETE FROM evidence; RETURN OLD;")
    assert 'UNSUPPORTED_SQL' in codes(base, {**base, 'V2__evidence.sql': unsafe}, {hashlib.sha256(unsafe).hexdigest()})


def test_hash_does_not_approve_dml_and_invalid_utf8_is_blocked():
    unsafe = b"DELETE FROM a WHERE id=1;"
    assert "UNSUPPORTED_SQL" in codes({"V1__a.sql": V1}, {"V1__a.sql": V1, "V2__x.sql": unsafe}, {hashlib.sha256(unsafe).hexdigest()})
    assert "INVALID_UTF8" in codes({}, {"V1__x.sql": b"\xff"})


def git(repo, *args):
    env = {**os.environ, "GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_NOSYSTEM": "1", "GIT_TERMINAL_PROMPT": "0"}
    p = subprocess.run(["git", "-C", str(repo), "-c", "commit.gpgsign=false", "-c", "core.autocrlf=false", *args], input=b"", capture_output=True, env=env, timeout=20)
    assert p.returncode == 0, p.stderr.decode(errors="replace")
    return p.stdout.decode().strip()


@pytest.fixture()
def repo(tmp_path):
    p = tmp_path / "repo"
    p.mkdir()
    git(p, "init", "-q")
    git(p, "config", "user.name", "Guard fixture")
    git(p, "config", "user.email", "guard@example.invalid")
    m = p / MIGRATIONS
    m.mkdir(parents=True)
    (m / "V1__a.sql").write_bytes(V1)
    git(p, "add", ".")
    git(p, "commit", "-qm", "base")
    return p


def cli(repo, base, *extra):
    return subprocess.run([sys.executable, str(SCRIPT), "--repo", str(repo), "--base", base, "--head", "HEAD", *extra], capture_output=True, text=True, timeout=20)


def test_cli_reads_git_blobs_not_working_tree_and_returns_pass(repo):
    base = git(repo, "rev-parse", "HEAD")
    (repo / MIGRATIONS / "V1__a.sql").write_bytes(b"DROP TABLE a;")
    p = cli(repo, base)
    assert p.returncode == 0, p.stdout + p.stderr
    assert "MIGRATION_GUARD=PASS" in p.stdout


def test_cli_missing_base_is_error_not_an_empty_baseline(repo):
    p = cli(repo, "does-not-exist")
    assert p.returncode == 2
    assert "MIGRATION_GUARD=ERROR" in p.stdout


def test_cli_block_reports_hash_but_never_sql_or_literal_contents(repo):
    base = git(repo, "rev-parse", "HEAD")
    data = b"INSERT INTO a VALUES ('DO_NOT_LOG_THIS_LITERAL');"
    (repo / MIGRATIONS / "V2__bad.sql").write_bytes(data)
    git(repo, "add", ".")
    git(repo, "commit", "-qm", "unsafe")
    p = cli(repo, base)
    assert p.returncode == 1
    assert hashlib.sha256(data).hexdigest() in p.stdout
    assert "DO_NOT_LOG_THIS_LITERAL" not in p.stdout + p.stderr
    assert "INSERT INTO" not in p.stdout + p.stderr


def test_git_executable_sql_is_rejected(repo):
    git(repo, "update-index", "--chmod=+x", MIGRATIONS + "/V1__a.sql")
    git(repo, "commit", "-qm", "mode change")
    with pytest.raises(guard().GuardError, match="UNSUPPORTED_FILE_MODE"):
        guard().load_git_snapshot(repo, "HEAD")


def test_git_symlink_to_directory_cannot_hide_migrations(repo):
    blob = git(repo, "hash-object", "-w", "--stdin")  # empty symlink blob, input bytes never executed
    git(repo, "update-index", "--add", "--cacheinfo", "120000," + blob + "," + MIGRATIONS + "/hidden")
    git(repo, "commit", "-qm", "symlink")
    with pytest.raises(guard().GuardError, match="UNSUPPORTED_FILE_MODE"):
        guard().load_git_snapshot(repo, "HEAD")


def test_review_file_parser_is_explicit_and_malformed_records_error(tmp_path):
    p = tmp_path / "reviews"
    p.write_text("# public hashes\n" + "a" * 64 + "  V2__x.sql reviewed=2026-11-02T00:00:00Z\n")
    assert guard().load_reviews(p, strict=False) == {"a" * 64}
    p.write_text("approve-everything\n")
    with pytest.raises(guard().GuardError, match="INVALID_REVIEW_RECORD"):
        guard().load_reviews(p, strict=False)


def test_json_output_escapes_untrusted_filename_controls():
    findings = guard().check_snapshots({}, {"V1__x\nFORGED_PASS.sql": V1}, set())
    assert findings
    encoded = guard().render_findings(findings)
    assert "\nFORGED_PASS" not in encoded
    for line in encoded.splitlines():
        json.loads(line)
