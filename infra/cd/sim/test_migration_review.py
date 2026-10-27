"""SQL policy of the reviewed f104-auto-deploy with patch release 4 (S15P31F104-228).

A dollar-quoted migration (V76 trigger function, 2026-10-27) passes only when its exact sha256 is
in the review list, its dollar bodies belong to body-only trigger functions and its triggers are
plain; everything else in the file still meets the original rules. Needs F104_REVIEWED_SOURCES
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


def test_unreviewed_trigger_migration_still_stops(ctl):
    code, out = ctl(TRIGGER_SQL)
    assert code == 'STOP' and 'STOP=DOLLAR_QUOTED_SQL_REQUIRES_REVIEW' in out and 'SHA256=' in out


def test_reviewed_trigger_migration_passes(ctl):
    code, out = ctl(TRIGGER_SQL, review=True)
    assert code == 'PASS', out
    assert 'HUMAN_REVIEWED_MIGRATION=V76__x.sql' in out and 'NON_DESTRUCTIVE_DDL_POLICY=PASS' in out


def test_review_does_not_cover_a_changed_file(ctl):
    ctl(TRIGGER_SQL, review=True)
    code, out = ctl(TRIGGER_SQL + "COMMENT ON TABLE bm_revision IS 'x';\n")
    assert code == 'STOP' and 'DOLLAR_QUOTED_SQL_REQUIRES_REVIEW' in out


@pytest.mark.parametrize('extra,stop', [
    ("DELETE FROM member;\n", 'DESTRUCTIVE_OR_DATA_CHANGING_SQL_REQUIRES_REVIEW'),
    ("DO $x$ BEGIN DELETE FROM member; END $x$;\n", 'DOLLAR_QUOTED_SQL_REQUIRES_REVIEW'),
    ("CREATE FUNCTION f2() RETURNS void LANGUAGE plpgsql AS $f$ BEGIN END $f$;\n", 'DOLLAR_QUOTED_SQL_REQUIRES_REVIEW'),
    ("CREATE TRIGGER t2 AFTER INSERT ON bm_revision FOR EACH ROW WHEN (true) EXECUTE FUNCTION bm_reject_change();\n",
     'DESTRUCTIVE_OR_DATA_CHANGING_SQL_REQUIRES_REVIEW'),
    ("DROP TABLE member;\n", 'DESTRUCTIVE_OR_DATA_CHANGING_SQL_REQUIRES_REVIEW'),
])
def test_reviewed_file_cannot_carry_anything_else(ctl, extra, stop):
    code, out = ctl(TRIGGER_SQL + extra, review=True)
    assert code == 'STOP' and 'STOP=' + stop in out


@pytest.mark.skipif(not os.environ.get('F104_DEVELOP_MIGRATIONS'), reason='F104_DEVELOP_MIGRATIONS not set')
def test_develop_v74_to_v77_pass_once_v76_is_reviewed(ctl, capsys):
    d = Path(os.environ['F104_DEVELOP_MIGRATIONS'])
    v76 = next(d.glob('V76__*.sql'))
    files = sorted(((int(p.name[1:].split('__')[0]), p) for p in d.glob('V*__*.sql')))
    ctl.reviewed.add(hashlib.sha256(v76.read_bytes()).hexdigest())
    ctl.module.validate_sql(files, 73)
    out = capsys.readouterr().out
    for v in ('V74', 'V76', 'V77'):
        assert any(line.startswith('NON_DESTRUCTIVE_DDL_POLICY=PASS FILE=' + v) for line in out.splitlines()), out
