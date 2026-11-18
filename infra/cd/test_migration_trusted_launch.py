"""Execute the Jenkins bootstrap, not a second implementation of its policy.

Run only in an isolated Linux mount namespace/container: /opt/f104-migration-guard
must be a disposable test mount, never the live release directory.
"""
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

import pytest


ROOT = Path("/opt/f104-migration-guard")
MODULES = ("migration_mr_gate.py", "migration_guard.py", "migration_sql_policy.py", "flyway_history_gate.py", "trigger_sql_policy.py")


@pytest.fixture
def protected_release(tmp_path):
    if sys.platform != "linux" or os.geteuid() != 0:
        pytest.skip("requires isolated Linux root, not a Windows permissions simulation")
    if os.environ.get("F104_DISPOSABLE_TRUST_ROOT") != "1" or not os.path.ismount(ROOT):
        pytest.skip("requires a disposable mount at /opt/f104-migration-guard")
    ROOT.chmod(0o755)
    releases = ROOT / "releases"
    releases.mkdir(exist_ok=True)
    releases.chmod(0o755)
    release = releases / ("a" * 40)
    release.mkdir(mode=0o755)
    for name in MODULES:
        (release / name).write_text("", encoding="utf-8")
        (release / name).chmod(0o644)
    (release / "migration_guard.py").write_text("VALUE = 'protected-module'\n", encoding="utf-8")
    (release / "migration_mr_gate.py").write_text(
        "import sys, json, migration_guard\n"
        "print('ADAPTER_EXECUTED', sys.flags.isolated, migration_guard.VALUE)\n"
        "print(repr(sys.argv[1:]))\n", encoding="utf-8")
    # Test source is the trusted Jenkins inline payload actually used at launch.
    pipeline = Path(__file__).with_name("Jenkinsfile.migration-guard").read_text(encoding="utf-8")
    match = re.search(r"sh '''(#!/bin/sh\n.*?)\n'''", pipeline, re.S)
    assert match, "the actual Jenkins launch command must be exercised"
    try:
        yield release, match.group(1), tmp_path
    finally:
        ROOT.chmod(0o755)
        releases.chmod(0o755)
        if release.is_symlink():
            release.unlink()
        elif release.exists():
            shutil.rmtree(release)


def launch(context, release=None, **extra_env):
    root, payload, cwd = context
    env = dict(os.environ, TRUSTED_GUARD=str(root if release is None else release),
               WORKSPACE=str(cwd), REVIEW_EXPORT="/protected/review.json", **extra_env)
    return subprocess.run(
        ["/bin/sh", "-s"],
        input=payload, text=True, capture_output=True, cwd=cwd, env=env, timeout=10)


def assert_blocked(result):
    assert result.returncode != 0
    assert "ADAPTER_EXECUTED" not in result.stdout
    assert result.stdout.startswith("TRUSTED_GUARD=BLOCKED CODE=")
    assert "Traceback" not in result.stderr


def test_protected_release_executes_with_isolated_python_and_expected_cli(protected_release):
    result = launch(protected_release)
    assert result.returncode == 0, result.stderr
    assert "ADAPTER_EXECUTED 1 protected-module" in result.stdout
    assert repr(["--repo", str(protected_release[2]), "--no-fetch", "--review-export",
                 "/protected/review.json"]) in result.stdout


@pytest.mark.parametrize("name", MODULES)
def test_writable_imported_module_blocks_before_any_release_execution(protected_release, name):
    (protected_release[0] / name).chmod(0o664)
    assert_blocked(launch(protected_release))


@pytest.mark.parametrize("level", ["release", "releases", "root", "opt"])
def test_writable_directory_or_ancestor_blocks(protected_release, level):
    release = protected_release[0]
    target = {"release": release, "releases": release.parent, "root": ROOT, "opt": ROOT.parent}[level]
    target.chmod(0o775)
    try:
        assert_blocked(launch(protected_release))
    finally:
        target.chmod(0o755)


@pytest.mark.parametrize("level", ["module", "release", "releases"])
def test_symlink_in_trust_chain_blocks(protected_release, level):
    release = protected_release[0]
    target = {"module": release / "migration_guard.py", "release": release,
              "releases": release.parent}[level]
    saved = target.with_name(target.name + ".relocated")
    target.rename(saved)
    target.symlink_to(saved, target_is_directory=level != "module")
    try:
        assert_blocked(launch(protected_release))
    finally:
        target.unlink()
        saved.rename(target)


@pytest.mark.parametrize("level", ["module", "release", "ancestor"])
def test_non_root_owner_blocks(protected_release, level):
    release = protected_release[0]
    target = {"module": release / "migration_sql_policy.py", "release": release,
              "ancestor": ROOT}[level]
    os.chown(target, 12345, 12345)
    try:
        assert_blocked(launch(protected_release))
    finally:
        os.chown(target, 0, 0)


@pytest.mark.parametrize("path", ["relative", "/tmp/" + "a" * 40,
                                 str(ROOT / "releases/current"),
                                 str(ROOT / ("b" * 40)),
                                 str(ROOT / "releases" / ("A" * 40)),
                                 str(ROOT / "releases" / ("a" * 40) / "..")])
def test_only_exact_sha_release_path_is_accepted(protected_release, path):
    assert_blocked(launch(protected_release, path))


@pytest.mark.parametrize("kind", ["missing", "directory"])
def test_missing_or_non_regular_imported_module_blocks(protected_release, kind):
    module = protected_release[0] / "flyway_history_gate.py"
    module.unlink()
    if kind == "directory":
        module.mkdir()
    assert_blocked(launch(protected_release))


def test_pythonpath_and_working_directory_cannot_inject_release_imports(protected_release):
    injected = protected_release[2] / "migration_guard.py"
    injected.write_text("raise RuntimeError('INJECTED')\n", encoding="utf-8")
    injected.with_name("sitecustomize.py").write_text("print('INJECTED_STARTUP')\n", encoding="utf-8")
    result = launch(protected_release, PYTHONPATH=str(injected.parent))
    assert result.returncode == 0, result.stderr
    assert "ADAPTER_EXECUTED 1 protected-module" in result.stdout
    assert "INJECTED" not in result.stderr + result.stdout


def test_preexisting_bytecode_cache_is_not_a_trusted_source(protected_release):
    cache = protected_release[0] / "__pycache__"
    cache.mkdir(mode=0o777)
    assert_blocked(launch(protected_release))


def test_same_name_package_cannot_replace_the_checked_module_file(protected_release):
    package = protected_release[0] / "migration_guard"
    package.mkdir()
    (package / "__init__.py").write_text("raise RuntimeError('UNCHECKED_PACKAGE')\n", encoding="utf-8")
    result = launch(protected_release)
    assert result.returncode == 0, result.stderr
    assert "ADAPTER_EXECUTED 1 protected-module" in result.stdout
    assert "UNCHECKED_PACKAGE" not in result.stderr


def test_unchecked_release_file_cannot_shadow_standard_library(protected_release):
    (protected_release[0] / "json.py").write_text("raise RuntimeError('UNCHECKED_STDLIB')\n", encoding="utf-8")
    result = launch(protected_release)
    assert result.returncode == 0, result.stderr
    assert "ADAPTER_EXECUTED 1 protected-module" in result.stdout
    assert "UNCHECKED_STDLIB" not in result.stderr


def test_real_guard_dependency_graph_loads_without_release_on_sys_path(protected_release):
    for name in MODULES:
        shutil.copyfile(Path(__file__).with_name(name), protected_release[0] / name)
    # Stop before any API call. No token or operational endpoint is needed.
    result = launch(protected_release, F104_GITLAB_STATUS_TOKEN="")
    assert result.returncode == 2
    assert result.stdout.strip() == '{"error": "GITLAB_AUTH_REQUIRED"}'
    assert result.stderr == ""
