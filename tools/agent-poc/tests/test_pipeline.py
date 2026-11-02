import copy
import dataclasses
import subprocess
import unittest
from pathlib import Path

from agentpoc.pipeline import (BLOCKED, FAILED, MAX_ATTEMPTS, NOT_IMPLEMENTED, PLANNED, SUCCEEDED,
                               GuardViolation, RunConfig, Runner, check_command, check_commit,
                               check_subdir, parse_claude_json, parse_test_counts)
from tests.support import ARMS, FakeAgent, Fixture


def phase(run, key):
    return next(p for p in run["phases"] if p["key"] == key)


def last(run, key):
    return phase(run, key)["attempts"][-1]


class GuardTest(unittest.TestCase):
    ALLOW = [["python", "-m", "unittest"]]

    def test_deny_list_wins_over_allowlist(self):
        for argv in (["git", "push", "origin"], ["git", "reset", "--hard"], ["glab", "mr", "merge"],
                     ["python", "-m", "unittest", "--force"], ["ssh", "ec2"],
                     ["curl", "https://ssabangpalbang.kr/api"]):
            with self.subTest(argv=argv):
                with self.assertRaises(GuardViolation):
                    check_command(argv, self.ALLOW + [argv[:2]])

    def test_command_outside_allowlist_is_refused(self):
        with self.assertRaises(GuardViolation):
            check_command(["python", "evil.py"], self.ALLOW)
        check_command(["python", "-m", "unittest", "discover"], self.ALLOW)

    def test_shell_metacharacters_refused_even_after_allowed_prefix(self):
        for extra in ("&", "calc|more", "%USERPROFILE%", "a>b", 'x"y'):
            with self.subTest(extra=extra):
                with self.assertRaises(GuardViolation):
                    check_command(["python", "-m", "unittest", extra], self.ALLOW)

    def test_subdir_and_commit_validation(self):
        for bad in ("/Windows", "\\\\server\\share", "C:\\Windows", "../x", "a/../../b"):
            with self.subTest(bad=bad):
                with self.assertRaises(GuardViolation):
                    check_subdir(bad)
        check_subdir("backend")
        for bad in ("--upload-pack=x", "HEAD", "", None):
            with self.assertRaises(GuardViolation):
                check_commit(bad)
        self.assertEqual(check_commit("ea3c1bf7c23e"), "ea3c1bf7c23e")


class ParseTest(unittest.TestCase):
    def test_test_counts_from_tool_summaries(self):
        self.assertEqual(parse_test_counts("12 tests completed, 2 failed, 1 skipped"),
                         {"passed": 10, "failed": 2, "skipped": 1})
        self.assertEqual(parse_test_counts(" Tests  1 failed | 37 passed (38)"),
                         {"passed": 37, "failed": 1, "skipped": 0})
        self.assertIsNone(parse_test_counts("no summary here"))
        coloured = "\x1b[2m      Tests \x1b[22m \x1b[1m\x1b[32m19 passed\x1b[39m\x1b[22m\x1b[90m (19)\x1b[39m"
        self.assertEqual(parse_test_counts(coloured), {"passed": 19, "failed": 0, "skipped": 0})

    def test_claude_json_usage_measured_or_null(self):
        measured = parse_claude_json('{"usage":{"input_tokens":5,"output_tokens":7},'
                                     '"total_cost_usd":0.12,"num_turns":3,"result":"끝\\nBLOCKING=2"}')
        self.assertEqual(measured.tokens["input"], 5)
        self.assertEqual(measured.token_source, "provider_usage")
        self.assertEqual(measured.cost_source, "claude_code_cli_estimate")
        self.assertEqual(measured.review_blocking, 2)
        forged = parse_claude_json('{"usage":{"input_tokens":"<img src=x onerror=alert(1)>",'
                                   '"output_tokens":true},"total_cost_usd":"NaN"}')
        self.assertIsNone(forged.tokens["input"])
        self.assertIsNone(forged.tokens["output"])
        self.assertIsNone(forged.cost_usd_estimate)
        self.assertIsNone(forged.token_source)
        missing = parse_claude_json('{"result":"ok"}')
        self.assertIsNone(missing.tokens["input"])
        self.assertIsNone(missing.token_source)
        self.assertIsNone(missing.cost_usd_estimate)
        self.assertEqual(parse_claude_json("not json").error_class, "AGENT_OUTPUT_UNPARSABLE")


class RunnerTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()

    def tearDown(self):
        self.fx.close()

    def test_runs_root_inside_repo_is_refused(self):
        config = self.fx.config()
        config.runs_root = self.fx.repo / "runs"
        with self.assertRaises(GuardViolation):
            Runner(config)

    def test_verify_mode_executes_nothing_and_marks_unimplemented_roles(self):
        run = Runner(self.fx.config(mode="verify", allow_llm=False)).start()
        self.assertEqual(run["status"], "VERIFIED")
        self.assertEqual(last(run, "be_agent")["status"], NOT_IMPLEMENTED)
        self.assertEqual(last(run, "fe_agent")["status"], NOT_IMPLEMENTED)
        self.assertEqual(last(run, "implement")["status"], PLANNED)
        self.assertFalse(self.fx.runs.exists(), "verify mode must not create workspaces")

    def test_verify_mode_lists_every_gap(self):
        run = Runner(self.fx.config(mode="verify", spec_text="", hidden_tests={})).start()
        self.assertEqual(run["status"], BLOCKED)
        self.assertEqual(last(run, "implement")["error_class"], "SPEC_NOT_FROZEN")
        self.assertEqual(last(run, "evaluation")["error_class"], "NO_COMMAND_DEFINED")

    def test_disallowed_command_is_blocked_and_counted(self):
        run = Runner(self.fx.config(mode="verify", check_commands=[
            {"cwd": ".", "argv": ["git", "push"]}])).start()
        self.assertEqual(last(run, "lint_tests")["status"], BLOCKED)
        self.assertEqual(run["guard_violations"], 1)

    def test_execute_without_llm_approval_blocks_agent_phases(self):
        run = Runner(self.fx.config(allow_llm=False)).start()
        self.assertEqual(run["status"], BLOCKED)
        self.assertEqual(last(run, "impact")["error_class"], "LLM_NOT_APPROVED")
        self.assertEqual(phase(run, "evaluation")["attempts"], [], "untouched base is not scored")

    def test_after_arm_success_path_with_real_commands(self):
        agent = FakeAgent()
        run = Runner(self.fx.config(executor=agent)).start()
        self.assertEqual(run["status"], SUCCEEDED, run)
        self.assertEqual(last(run, "lint_tests")["status"], SUCCEEDED)
        self.assertEqual(last(run, "gate")["status"], SUCCEEDED)
        self.assertEqual(last(run, "evaluation")["status"], SUCCEEDED)
        self.assertEqual(last(run, "evaluation")["tests"]["passed"], 1)
        self.assertEqual(last(run, "implement")["tokens"]["input"], 100)
        workspace = Path(run["workspace"])
        remotes = subprocess.run(["git", "-C", str(workspace), "remote"], capture_output=True, text=True)
        self.assertEqual(remotes.stdout.strip(), "", "workspace must have no remote to push to")
        self.assertTrue((workspace / "test_hidden.py").exists())
        self.assertIn(str(self.fx.runs), str(workspace))

    def test_workspace_has_no_team_history_or_solution_objects(self):
        seen = {}

        def peek(phase, run, workspace):
            if phase.key == "single_agent":
                seen["solution"] = subprocess.run(
                    ["git", "-C", str(workspace), "cat-file", "-e", self.fx.solution + "^{commit}"],
                    capture_output=True).returncode
                seen["log"] = subprocess.run(["git", "-C", str(workspace), "log", "--all", "--format=%s"],
                                             capture_output=True, text=True).stdout.split("\n")
                seen["hidden_file"] = (workspace / "test_hidden.py").exists()
            return FakeAgent()(phase, run, workspace)
        Runner(self.fx.config(arm="before", executor=peek)).start()
        self.assertNotEqual(seen["solution"], 0, "solution commit must not be readable by the agent")
        self.assertFalse(seen["hidden_file"])
        self.assertTrue(all(s.startswith("agentpoc") for s in seen["log"] if s))

    def test_tampered_build_config_is_restored_before_scoring(self):
        run = Runner(self.fx.config(arm="before", executor=FakeAgent(tamper=True),
                                    protected_paths=["build.cfg"])).start()
        self.assertEqual(run["protected_files_restored"], 1)
        self.assertEqual((Path(run["workspace"]) / "build.cfg").read_text(), "strict = true\n")

    def test_invalid_commit_id_blocks_evaluation(self):
        run = Runner(self.fx.config(mode="verify", base_commit="--upload-pack=calc")).start()
        self.assertEqual(last(run, "evaluation")["error_class"], "INVALID_COMMIT_ID")

    def test_review_blocking_triggers_limited_retry(self):
        agent = FakeAgent(blocking=(1, 0))
        run = Runner(self.fx.config(executor=agent)).start()
        self.assertEqual(len(phase(run, "implement")["attempts"]), 2)
        self.assertEqual(last(run, "gate")["status"], SUCCEEDED)
        self.assertEqual(run["status"], SUCCEEDED)

    def test_retry_limit_then_gate_fails_but_evaluation_still_scores(self):
        agent = FakeAgent(blocking=(1,))
        run = Runner(self.fx.config(executor=agent)).start()
        self.assertEqual(len(phase(run, "implement")["attempts"]), MAX_ATTEMPTS)
        self.assertEqual(last(run, "gate")["status"], FAILED)
        self.assertEqual(run["status"], FAILED)
        self.assertEqual(last(run, "evaluation")["status"], SUCCEEDED)

    def test_worst_case_agent_calls_are_bounded(self):
        """Cost cap basis: After <= 1 impact + 3 implement + 3 review = 7 calls, Before = 1."""
        after = FakeAgent(blocking=(1,))  # reviewer never satisfied -> every retry is used
        Runner(self.fx.config(executor=after)).start()
        self.assertEqual(len(after.calls), 7)
        self.assertEqual(after.calls.count("implement"), MAX_ATTEMPTS)
        self.assertEqual(after.calls.count("code_checker"), MAX_ATTEMPTS)
        before = FakeAgent(implement_ok=False)
        Runner(self.fx.config(arm="before", executor=before)).start()
        self.assertEqual(before.calls, ["single_agent"])

    def _budget_config(self, per_call, run_budget, **kwargs):
        arms = copy.deepcopy(ARMS)
        for arm in arms["arms"].values():
            arm["claude_args"] = ["--max-budget-usd", str(per_call)] if per_call is not None else []
        return dataclasses.replace(self.fx.config(**kwargs), arms=arms, run_budget_usd=run_budget)

    def test_run_budget_stops_before_a_call_that_could_exceed_it(self):
        # each fake call costs 0.01; cap 1.00 per call; budget 1.02 -> 3 calls fit, the 4th does not
        agent = FakeAgent(blocking=(1,))
        run = Runner(self._budget_config(1.0, 1.02, executor=agent)).start()
        self.assertEqual(len(agent.calls), 3)
        blocked = [a for p in run["phases"] for a in p["attempts"] if a["error_class"] == "RUN_BUDGET_REACHED"]
        self.assertEqual(len(blocked), 1)
        self.assertEqual(run["status"], BLOCKED)
        self.assertEqual(run["per_call_budget_usd"], 1.0)

    def test_unknown_cost_stops_further_paid_calls(self):
        agent = FakeAgent()
        original = agent.__call__

        def no_cost(phase, run, ws):
            result = original(phase, run, ws)
            result.cost_usd_estimate = None
            return result
        run = Runner(self._budget_config(1.0, 10.0, executor=no_cost)).start()
        self.assertEqual(agent.calls, ["impact"])
        self.assertEqual(last(run, "implement")["error_class"], "BUDGET_UNKNOWN_COST")

    def test_run_budget_requires_a_per_call_cap(self):
        agent = FakeAgent()
        run = Runner(self._budget_config(None, 5.0, executor=agent)).start()
        self.assertEqual(agent.calls, [])
        self.assertEqual(last(run, "impact")["error_class"], "NO_PER_CALL_CAP")

    def test_single_attempt_pilot_makes_at_most_three_after_calls(self):
        agent = FakeAgent(blocking=(1,))
        config = dataclasses.replace(self.fx.config(executor=agent), max_attempts=1)
        run = Runner(config).start()
        self.assertEqual(agent.calls, ["impact", "implement", "code_checker"])
        self.assertEqual(last(run, "gate")["status"], FAILED)
        self.assertEqual(run["max_attempts"], 1)

    def test_scoring_check_runs_are_never_comparison_samples(self):
        from agentpoc import compare
        for arm in ("before", "after"):
            for _ in range(2):
                config = dataclasses.replace(self.fx.config(arm=arm, executor=FakeAgent()),
                                             purpose="scoring-check")
                Runner(config).start()
        self.assertEqual(compare.build(self.fx.store)["samples"], 0)

    def test_wrong_implementation_fails_hidden_tests(self):
        agent = FakeAgent(implement_ok=False)
        run = Runner(self.fx.config(arm="before", executor=agent)).start()
        self.assertEqual(last(run, "single_agent")["status"], SUCCEEDED)
        self.assertEqual(last(run, "evaluation")["status"], FAILED)

    def test_resume_from_failed_phase_uses_new_workspace_and_respects_limit(self):
        agent = FakeAgent(fail_implement_times=1)
        runner = Runner(self.fx.config(arm="before", executor=agent))
        run = runner.start()
        self.assertEqual(run["status"], FAILED)
        first_ws = run["workspace"]
        resumed = Runner(self.fx.config(arm="before", executor=agent)).resume(run["run_id"])
        self.assertEqual(resumed["status"], SUCCEEDED)
        self.assertNotEqual(resumed["workspace"], first_ws)
        self.assertEqual(len(phase(resumed, "single_agent")["attempts"]), 2)
        with self.assertRaises(ValueError):
            Runner(self.fx.config(arm="before", executor=agent)).resume(run["run_id"])

    def test_phase_records_have_no_free_text(self):
        Runner(self.fx.config(executor=FakeAgent())).start()
        rows = self.fx.store.read("phases.jsonl")
        self.assertTrue(rows)
        self.assertTrue(all("spec_text" not in r and "add 구현" not in str(r) for r in rows))


class RunConfigDefaultsTest(unittest.TestCase):
    def test_unknown_mode_rejected(self):
        fx = Fixture()
        try:
            with self.assertRaises(ValueError):
                Runner(RunConfig(repo=fx.repo, runs_root=fx.runs, store=fx.store, arms=ARMS,
                                 task=fx.task(), arm="after", mode="deploy"))
        finally:
            fx.close()


if __name__ == "__main__":
    unittest.main()
