"""SQL policy of the reviewed f104-auto-deploy with patch release 5 (S15P31F104-280).

Pure validation trigger migrations pass without a human hash, while arbitrary bodies
remain blocked even with a matching hash; ordinary SQL meets the original rules. Needs F104_REVIEWED_SOURCES
like test_release_simulation.py. Optionally F104_DEVELOP_MIGRATIONS=<dir of develop migrations>.
"""
import hashlib
import importlib.util
import os
import sys
import types
from pathlib import Path

import pytest

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import patch_controller as pc  # noqa: E402

SOURCES = os.environ.get('F104_REVIEWED_SOURCES')
pytestmark = pytest.mark.skipif(not SOURCES, reason='F104_REVIEWED_SOURCES not set')

TRIGGER_SQL = """CREATE TABLE bm_revision (id BIGINT PRIMARY KEY, note VARCHAR(10) NOT NULL);

CREATE FUNCTION bm_reject_change() RETURNS TRIGGER LANGUAGE plpgsql AS $body$
BEGIN
    RAISE EXCEPTION 'immutable' USING ERRCODE='23514';
END;
$body$;
CREATE TRIGGER bm_revision_immutable BEFORE UPDATE OR DELETE ON bm_revision
    FOR EACH ROW EXECUTE FUNCTION bm_reject_change();
"""


@pytest.fixture()
def ctl(tmp_path, monkeypatch, capsys):
    data = (Path(SOURCES) / 'f104-auto-deploy').read_bytes()
    if hashlib.sha256(data).hexdigest() != pc.TARGETS[pc.AUTO_DEPLOY]['original']:
        pytest.skip('not the reviewed original')
    src = tmp_path / 'ctl.py'
    src.write_text(pc.apply(data.decode('utf-8'), pc.TARGETS[pc.AUTO_DEPLOY]['edits']), encoding='utf-8', newline='\n')
    sys.modules.setdefault('fcntl', types.SimpleNamespace(flock=lambda *a: None, LOCK_EX=2, LOCK_NB=4))
    spec = importlib.util.spec_from_file_location('ctl_policy', src)
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    reviewed = set()
    monkeypatch.setattr(m, 'reviewed_migration_hashes', lambda: reviewed)

    def run(sql, review=False, name='V76__x.sql', current=73):
        f = tmp_path / name
        f.write_text(sql, encoding='utf-8', newline='\n')
        if review:
            reviewed.add(hashlib.sha256(f.read_bytes()).hexdigest())
        try:
            m.validate_sql([(int(name[1:].split('__')[0]), f)], current)
            code = 'PASS'
        except SystemExit:
            code = 'STOP'
        return code, capsys.readouterr().out
    run.module, run.reviewed = m, reviewed
    return run


def test_pure_trigger_migration_passes_without_human_review(ctl):
    code, out = ctl(TRIGGER_SQL)
    assert code == 'PASS' and 'NON_DESTRUCTIVE_DDL_POLICY=PASS' in out


def test_reviewed_trigger_migration_passes(ctl):
    code, out = ctl(TRIGGER_SQL, review=True)
    assert code == 'PASS', out
    assert 'HUMAN_REVIEWED_MIGRATION=' not in out and 'NON_DESTRUCTIVE_DDL_POLICY=PASS' in out


def test_changed_bytes_are_revalidated_not_blocked_for_missing_hash(ctl):
    ctl(TRIGGER_SQL, review=True)
    code, out = ctl(TRIGGER_SQL + "COMMENT ON TABLE bm_revision IS 'x';\n")
    assert code == 'PASS', out
    code, out = ctl(TRIGGER_SQL.replace("RAISE EXCEPTION 'immutable' USING ERRCODE='23514';", 'DELETE FROM bm_revision; RETURN OLD;'), review=True)
    assert code == 'STOP' and 'UNSUPPORTED_TRIGGER_SQL_' in out


@pytest.mark.parametrize('extra,stop', [
    ("DELETE FROM member;\n", 'DESTRUCTIVE_OR_DATA_CHANGING_SQL_REQUIRES_REVIEW'),
    ("DO $x$ BEGIN DELETE FROM member; END $x$;\n", 'UNSUPPORTED_TRIGGER_SQL_'),
    ("CREATE FUNCTION f2() RETURNS void LANGUAGE plpgsql AS $f$ BEGIN END $f$;\n", 'UNSUPPORTED_TRIGGER_SQL_'),
    ("CREATE TRIGGER t2 AFTER INSERT ON bm_revision FOR EACH ROW WHEN (true) EXECUTE FUNCTION bm_reject_change();\n",
     'UNSUPPORTED_TRIGGER_SQL_'),
    ("DROP TABLE member;\n", 'DESTRUCTIVE_OR_DATA_CHANGING_SQL_REQUIRES_REVIEW'),
])
def test_reviewed_file_cannot_carry_anything_else(ctl, extra, stop):
    code, out = ctl(TRIGGER_SQL + extra, review=True)
    assert code == 'STOP' and 'STOP=' + stop in out


@pytest.mark.skipif(not os.environ.get('F104_DEVELOP_MIGRATIONS'), reason='F104_DEVELOP_MIGRATIONS not set')
def test_develop_v74_to_v77_pass_without_a_v76_review(ctl, capsys):
    d = Path(os.environ['F104_DEVELOP_MIGRATIONS'])
    v76 = next(d.glob('V76__*.sql'))
    files = sorted(((int(p.name[1:].split('__')[0]), p) for p in d.glob('V*__*.sql')))
    ctl.module.validate_sql(files, 73)
    out = capsys.readouterr().out
    for v in ('V74', 'V76', 'V77'):
        assert any(line.startswith('NON_DESTRUCTIVE_DDL_POLICY=PASS FILE=' + v) for line in out.splitlines()), out
