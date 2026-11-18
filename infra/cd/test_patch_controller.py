"""Unit tests for patch_controller. Run: python -m pytest infra/cd -q"""
import hashlib
import sys

import pytest

import patch_controller as pc

PY_SOURCE = (
    "import sys\n"
    "def main():\n"
    "    if sys.argv[1:] == ['--self-test']:\n"
    "        print('SELF_TEST=PASS')\n"
    "main()\n"
)


def spec_for(path, source, edits, kind='python'):
    path.write_text(source, encoding='utf-8', newline='\n')
    return {'original': hashlib.sha256(source.encode()).hexdigest(), 'kind': kind, 'edits': edits}


@pytest.fixture(autouse=True)
def python_for_self_test(monkeypatch):
    monkeypatch.setattr(pc.sys, 'executable', sys.executable)


def test_patches_reviewed_file_atomically_and_keeps_backup(tmp_path):
    target = tmp_path / 'f104-auto-deploy'
    spec = spec_for(target, PY_SOURCE, [("    print('SELF_TEST=PASS')\n",
                                         "    print('patched')\n    print('SELF_TEST=PASS')\n")])
    new_hash = pc.patch(str(target), spec, dry_run=False)
    assert "print('patched')" in target.read_text()
    assert (tmp_path / 'f104-auto-deploy.before-228').read_text() == PY_SOURCE
    assert new_hash == hashlib.sha256(target.read_bytes()).hexdigest()
    assert sorted(p.name for p in tmp_path.iterdir()) == ['f104-auto-deploy', 'f104-auto-deploy.before-228']


def test_second_run_reports_already_patched(tmp_path, capsys):
    target = tmp_path / 'f104-auto-deploy'
    spec = spec_for(target, PY_SOURCE, [("main()\n", "main()  # fixed\n")])
    first = pc.patch(str(target), spec, dry_run=False)
    assert pc.patch(str(target), spec, dry_run=False) == first
    assert 'ALREADY_PATCHED' in capsys.readouterr().out


def test_file_with_first_release_is_upgraded_from_the_original_backup(tmp_path, capsys):
    target = tmp_path / 'f104-auto-deploy'
    first = ("main()\n", "main()  # first\n")
    second = ("import sys\n", "import sys  # second\n", 'v2')
    spec = spec_for(target, PY_SOURCE, [first])
    pc.patch(str(target), spec, dry_run=False)          # server state after the first release
    spec['edits'] = [first, second]
    pc.patch(str(target), spec, dry_run=False)
    assert target.read_text() == PY_SOURCE.replace("main()\n", "main()  # first\n").replace(
        "import sys\n", "import sys  # second\n")
    assert (tmp_path / 'f104-auto-deploy.before-228').read_text() == PY_SOURCE
    assert 'UPGRADING_FROM_RELEASE_1' in capsys.readouterr().out
    pc.patch(str(target), spec, dry_run=False)
    assert 'ALREADY_PATCHED' in capsys.readouterr().out


def test_file_with_second_release_is_upgraded_to_the_third(tmp_path, capsys):
    # Production state on 2026-10-27: releases 1 and 2 applied (ALREADY_PATCHED 667cff24...).
    target = tmp_path / 'f104-auto-deploy'
    first = ("main()\n", "main()  # first\n")
    second = ("import sys\n", "import sys  # second\n", 'v2')
    third = ("        print('SELF_TEST=PASS')\n", "        print('third')\n        print('SELF_TEST=PASS')\n", 'v3')
    spec = spec_for(target, PY_SOURCE, [first, second])
    pc.patch(str(target), spec, dry_run=False)
    spec['edits'] = [first, second, third]
    pc.patch(str(target), spec, dry_run=False)
    assert 'UPGRADING_FROM_RELEASE_2' in capsys.readouterr().out
    assert target.read_text() == pc.apply(PY_SOURCE, [first, second, third])
    assert (tmp_path / 'f104-auto-deploy.before-228').read_text() == PY_SOURCE


def test_release_levels():
    assert pc.release_level(("a", "b")) == 1
    assert pc.release_level(("a", "b", 'v2')) == 2
    assert pc.release_level(("a", "b", 'v3')) == 3


def test_patched_file_edited_on_server_is_refused(tmp_path):
    target = tmp_path / 'f104-auto-deploy'
    first = ("main()\n", "main()  # first\n")
    spec = spec_for(target, PY_SOURCE, [first])
    pc.patch(str(target), spec, dry_run=False)
    target.write_text(target.read_text() + "# hand edit\n")
    spec['edits'] = [first, ("import sys\n", "import sys  # second\n", 'v2')]
    with pytest.raises(ValueError, match='changed since review'):
        pc.patch(str(target), spec, dry_run=False)


def test_file_changed_since_review_is_refused(tmp_path):
    target = tmp_path / 'f104-auto-deploy'
    spec = spec_for(target, PY_SOURCE, [("main()\n", "main()  # fixed\n")])
    target.write_text(PY_SOURCE + "# edited on the server\n")
    with pytest.raises(ValueError, match='changed since review'):
        pc.patch(str(target), spec, dry_run=False)
    assert not (tmp_path / 'f104-auto-deploy.before-228').exists()


@pytest.mark.parametrize("source", [PY_SOURCE.replace("main()\n", ""), PY_SOURCE + "main()\n"])
def test_anchor_must_occur_exactly_once(tmp_path, source):
    target = tmp_path / 'f104-auto-deploy'
    spec = spec_for(target, source, [("main()\n", "main()  # fixed\n")])
    with pytest.raises(ValueError, match='exactly one occurrence'):
        pc.patch(str(target), spec, dry_run=False)
    assert target.read_text() == source


def test_failed_self_test_leaves_original_in_place(tmp_path):
    target = tmp_path / 'f104-auto-deploy'
    spec = spec_for(target, PY_SOURCE, [("    print('SELF_TEST=PASS')\n", "    print('broken')\n")])
    with pytest.raises(ValueError, match='self-test failed'):
        pc.patch(str(target), spec, dry_run=False)
    assert target.read_text() == PY_SOURCE
    assert [p.name for p in tmp_path.iterdir()] == ['f104-auto-deploy']


def test_dry_run_changes_nothing(tmp_path):
    target = tmp_path / 'f104-auto-deploy'
    spec = spec_for(target, PY_SOURCE, [("main()\n", "main()  # fixed\n")])
    pc.patch(str(target), spec, dry_run=True)
    assert target.read_text() == PY_SOURCE
    assert [p.name for p in tmp_path.iterdir()] == ['f104-auto-deploy']


def test_reviewed_controller_edits_are_well_formed():
    # Every edit replaces a distinct anchor and the auto-deploy additions keep valid Python.
    import textwrap
    for path, spec in pc.TARGETS.items():
        olds = [edit[0] for edit in spec["edits"]]
        assert len(olds) == len(set(olds)), path
        assert len(spec['original']) == 64
    for _, new, *_ in pc.TARGETS[pc.AUTO_DEPLOY]["edits"]:
        body = textwrap.dedent(new)
        if body.rstrip().endswith(':'):
            body += '    pass\n'
        # SQL-policy edits live inside the migration loop (v5 can continue).
        compile('def f():\n    for _ in [None]:\n' + textwrap.indent(body, '        ') + '        pass\n', 'snippet', 'exec')
