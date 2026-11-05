import base64
import datetime as dt
import hashlib
import importlib
import json

import pytest


RECORDS = ("a" * 64 + "  V2__evidence.sql reviewed=fixture\n").encode()
NOW = dt.datetime(2026, 11, 2, 8, 0, 0, tzinfo=dt.timezone.utc)


def gate():
    return importlib.import_module("migration_mr_gate")


def artifact(**updates):
    value = {"schema": 1, "generated_at": NOW.isoformat(), "status": "ok",
             "source_sha256": hashlib.sha256(RECORDS).hexdigest(),
             "records_b64": base64.b64encode(RECORDS).decode()}
    value.update(updates)
    return json.dumps(value).encode()


def parse(raw, now=NOW):
    m = gate()
    if not hasattr(m, "parse_review_export"):
        pytest.fail("protected public review export parser not implemented")
    return m.parse_review_export(raw, now=now)


def test_fresh_protected_export_uses_source_digest_not_export_timestamp():
    first = parse(artifact())
    second = parse(artifact(generated_at=(NOW + dt.timedelta(seconds=10)).isoformat()), NOW + dt.timedelta(seconds=10))
    assert first.hashes == frozenset({"a" * 64})
    assert first.digest == hashlib.sha256(RECORDS).hexdigest() == second.digest


@pytest.mark.parametrize("raw", [artifact(status="error"), artifact(schema=2), artifact(source_sha256="b" * 64),
    artifact(records_b64="!!bad!!"), artifact(generated_at="not-a-date"),
    artifact(generated_at=(NOW - dt.timedelta(seconds=91)).isoformat()),
    artifact(generated_at=(NOW + dt.timedelta(seconds=6)).isoformat()), b"not-json"])
def test_unavailable_stale_forged_or_malformed_exports_never_supply_approval(raw):
    with pytest.raises(gate().GuardError):
        parse(raw)


def test_oversized_export_is_rejected_before_json_parsing():
    with pytest.raises(gate().GuardError, match="REVIEW_EXPORT_LIMIT"):
        parse(b" " * (2 * 1024 * 1024 + 1))


def test_exporter_serializes_only_public_review_bytes(tmp_path):
    try:
        exporter = importlib.import_module("export_migration_reviews")
    except ModuleNotFoundError:
        pytest.fail("protected review exporter not implemented")
    value = exporter.export_payload(RECORDS, now=NOW)
    assert parse(value).hashes == frozenset({"a" * 64})
    assert "SQL" not in value.decode()
