"""Operator-only review validation and protected append; never touches the real /etc list."""
import hashlib
import importlib
import os
from pathlib import Path
import stat

import pytest

from test_migration_guard import MIGRATIONS, git, repo  # noqa: F401
from test_migration_sql_policy import TRIGGER


def module():
    try:
        return importlib.import_module("ops.migration_review")
    except ModuleNotFoundError:
        pytest.fail("pre-merge operator review entrypoint is not implemented")


@pytest.fixture()
def reviewed_candidate(repo):
    git(repo, "remote", "add", "origin", "https://lab.ssafy.com/s15-final/S15P31F104.git")
    base = git(repo, "rev-parse", "HEAD")
    data = TRIGGER.encode()
    (repo / MIGRATIONS / "V2__evidence.sql").write_bytes(data)
    git(repo, "add", ".")
    git(repo, "commit", "-qm", "trigger candidate")
    head = git(repo, "rev-parse", "HEAD")
    return repo, base, head, hashlib.sha256(data).hexdigest()


def test_review_candidate_matches_exact_regular_git_blob(reviewed_candidate):
    repo, base, head, digest = reviewed_candidate
    assert module().validate_candidate(repo, base, head, "V2__evidence.sql", digest) == digest


def test_wrong_expected_hash_cannot_be_registered(reviewed_candidate):
    repo, base, head, _ = reviewed_candidate
    with pytest.raises(module().GuardError, match="REVIEW_HASH_MISMATCH"):
        module().validate_candidate(repo, base, head, "V2__evidence.sql", "a" * 64)


def test_reviewed_dml_is_still_not_eligible(reviewed_candidate):
    repo, base, _, _ = reviewed_candidate
    data = b"DELETE FROM a;"
    (repo / MIGRATIONS / "V2__evidence.sql").write_bytes(data)
    git(repo, "add", ".")
    git(repo, "commit", "-qm", "not allowed")
    head = git(repo, "rev-parse", "HEAD")
    with pytest.raises(module().GuardError, match="REVIEW_POLICY_REJECTED"):
        module().validate_candidate(repo, base, head, "V2__evidence.sql", hashlib.sha256(data).hexdigest())


def test_review_cannot_be_for_a_different_remote(reviewed_candidate):
    repo, base, head, digest = reviewed_candidate
    git(repo, "remote", "set-url", "origin", "https://elsewhere.invalid/other.git")
    with pytest.raises(module().GuardError, match="UNTRUSTED_REMOTE"):
        module().validate_candidate(repo, base, head, "V2__evidence.sql", digest)


@pytest.mark.skipif(os.name != "posix" or os.getuid() != 0, reason="protected review append is exercised in isolated Linux root test environment")
def test_protected_append_is_idempotent_and_preserves_previous_records(tmp_path):
    p = tmp_path / "reviews.sha256"
    p.write_text("a" * 64 + "  V1__old.sql reviewed=fixture\n")
    p.chmod(0o644)
    before = p.read_bytes()
    m = module()
    assert m.append_review(p, "b" * 64, "V2__new.sql", 7, "c" * 40, "operator.fixture") is True
    assert m.append_review(p, "b" * 64, "V2__new.sql", 7, "c" * 40, "operator.fixture") is False
    assert p.read_bytes().startswith(before) and p.read_text().count("b" * 64) == 1
    assert stat.S_IMODE(p.stat().st_mode) == 0o644


@pytest.mark.skipif(os.name != "posix", reason="Linux ownership/mode behavior")
def test_writable_or_symlink_review_file_is_never_appended(tmp_path):
    p = tmp_path / "reviews.sha256"
    p.write_text("")
    p.chmod(0o666)
    with pytest.raises(module().GuardError, match="UNTRUSTED_REVIEW_FILE"):
        module().append_review(p, "b" * 64, "V2__new.sql", 7, "c" * 40, "operator.fixture")
    p.chmod(0o644)
    link = tmp_path / "link"
    link.symlink_to(p)
    with pytest.raises(module().GuardError, match="UNTRUSTED_REVIEW_FILE"):
        module().append_review(link, "b" * 64, "V2__new.sql", 7, "c" * 40, "operator.fixture")
