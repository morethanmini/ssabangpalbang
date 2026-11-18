import json
import os
import tempfile
import time
import unittest
from pathlib import Path

from agentpoc import blind, compare
from agentpoc.pipeline import SKIPPED, SUCCEEDED, Runner, junit_counts
from tests.support import FakeAgent, Fixture


class BlindTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()
        self.poc = Path(self.fx.tmp.name) / "poc"
        (self.poc / "experiment" / "rubrics").mkdir(parents=True)
        (self.poc / "experiment" / "rubrics" / "T0.md").write_text("1. add가 맞다\n", encoding="utf-8")
        self.out = Path(self.fx.tmp.name) / "blind"

    def tearDown(self):
        self.fx.close()

    def test_pack_hides_arm_and_role_notes_and_scores_by_code(self):
        def agent_with_notes(phase, run, ws):
            result = FakeAgent()(phase, run, ws)
            if phase.key == "impact":
                (ws / "AGENTPOC_IMPACT.md").write_text("after-only note\n", encoding="utf-8")
            return result
        after = Runner(self.fx.config(executor=agent_with_notes)).start()
        before = Runner(self.fx.config(arm="before", executor=FakeAgent())).start()

        result = blind.pack(self.fx.store, self.out, self.poc, "exp-001")
        self.assertEqual(len(result["created"]), 2)
        for code in result["created"]:
            patch = (self.out / code / "changes.patch").read_text(encoding="utf-8")
            readme = (self.out / code / "README.txt").read_text(encoding="utf-8")
            self.assertIn("calc.py", patch)
            self.assertNotIn("AGENTPOC_", patch, "role notes would reveal the After arm")
            self.assertNotIn("test_hidden.py", patch, "restored hidden tests are not the arm's work")
            for word in ("before", "after", after["run_id"], before["run_id"]):
                self.assertNotIn(word, readme)
            self.assertTrue((self.out / code / "rubric.md").exists())
        self.assertEqual(blind.pack(self.fx.store, self.out, self.poc, "exp-001")["created"], [])

        code = result["created"][0]
        blind.score(self.fx.store, self.out, code, {"ac_met": 1, "ac_total": 1, "regressions": 0,
                                                     "human_minutes": 3})
        row = self.fx.store.read("evaluations.jsonl")[0]
        mapping = json.loads((self.out / "mapping.json").read_text(encoding="utf-8"))
        self.assertEqual(row["run_id"], mapping[code])
        with self.assertRaises(ValueError):
            blind.score(self.fx.store, self.out, code, {"ac_met": 2, "ac_total": 1})
        with self.assertRaises(KeyError):
            blind.score(self.fx.store, self.out, "zzzzzz", {})


class SetupPhaseTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()

    def tearDown(self):
        self.fx.close()

    def test_setup_runs_first_and_is_excluded_from_work_time(self):
        setup = [{"cwd": ".", "argv": ["python", "-m", "unittest", "discover", "-s", ".", "-p", "nothing_*.py"]}]
        run = Runner(self.fx.config(arm="before", executor=FakeAgent(), setup_commands=setup)).start()
        phases = {p["key"]: p for p in run["phases"]}
        self.assertEqual(run["phases"][0]["key"], "setup")
        self.assertIn(phases["setup"]["attempts"][-1]["status"], (SUCCEEDED, "FAILED"))
        sample = compare.sample(run, None)
        if phases["setup"]["attempts"][-1]["status"] == SUCCEEDED:
            shared = phases["setup"]["attempts"][-1]["duration_ms"] + phases["evaluation"]["attempts"][-1]["duration_ms"]
            self.assertEqual(sample["work_ms"], run["duration_ms"] - shared)

    def test_missing_setup_is_skipped(self):
        run = Runner(self.fx.config(arm="before", executor=FakeAgent())).start()
        setup = next(p for p in run["phases"] if p["key"] == "setup")
        self.assertEqual(setup["attempts"][-1]["status"], SKIPPED)
        self.assertEqual(run["status"], SUCCEEDED)

    def test_failed_setup_stops_without_scoring(self):
        setup = [{"cwd": ".", "argv": ["python", "-m", "unittest", "no_such_module_x"]}]
        run = Runner(self.fx.config(arm="before", executor=FakeAgent(), setup_commands=setup)).start()
        evaluation = next(p for p in run["phases"] if p["key"] == "evaluation")
        self.assertEqual(evaluation["attempts"], [])


class JunitTest(unittest.TestCase):
    def test_counts_only_reports_written_by_this_command(self):
        with tempfile.TemporaryDirectory() as tmp:
            results = Path(tmp) / "build" / "test-results" / "test"
            results.mkdir(parents=True)
            old = results / "TEST-old.xml"
            old.write_text('<testsuite tests="9" failures="9" errors="0" skipped="0"/>', encoding="utf-8")
            past = time.time() - 3600
            os.utime(old, (past, past))
            since = time.time()
            (results / "TEST-a.xml").write_text('<testsuite tests="5" failures="1" errors="1" skipped="1"/>',
                                                encoding="utf-8")
            self.assertEqual(junit_counts(Path(tmp), since), {"passed": 2, "failed": 2, "skipped": 1})
            self.assertIsNone(junit_counts(Path(tmp) / "nowhere", since))


if __name__ == "__main__":
    unittest.main()
