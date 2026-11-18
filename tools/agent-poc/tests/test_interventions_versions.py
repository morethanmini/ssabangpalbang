"""Human intervention count, and harness-version / model / period comparison (S15P31F104-277)."""

import dataclasses
import json
import re
import tempfile
import unittest
from pathlib import Path

import tests.test_views as views  # module import: a bare PanelTest name here would be collected again
from agentpoc import blind, compare, metrics
from agentpoc.pipeline import Runner
from agentpoc.store import version_label
from tests.support import ARMS, FakeAgent, Fixture

ROLES = {"implement": True}
DASHBOARDS = Path(__file__).resolve().parents[1] / "observability" / "grafana" / "dashboards"


def _evaluate(store, run, **values):
    row = {"schema": "agentpoc.evaluation.v1", "run_id": run["run_id"], "arm": run["arm"],
           "task_id": run["task_id"], "experiment_id": run.get("experiment_id"), "blind": True}
    row.update(values)
    store.append("evaluations.jsonl", row)


class VersionLabelTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()

    def tearDown(self):
        self.fx.close()

    def test_run_and_eval_series_carry_version_and_model_but_no_unique_values(self):
        run = Runner(self.fx.config(executor=FakeAgent())).start()
        text = metrics.render(self.fx.store, ROLES)
        runs = [line for line in text.splitlines() if line.startswith("agentpoc_runs_total{")]
        evals = [line for line in text.splitlines() if line.startswith("agentpoc_eval_total{")]
        self.assertEqual(len(runs), 1)
        self.assertEqual(len(evals), 1)
        for line in runs + evals:
            self.assertIn('harness_version="h1"', line)
            self.assertIn('model="test-model"', line)
            self.assertNotIn("day=", line, "run dates must not become labels")
        self.assertNotIn(run["run_id"], text)
        self.assertNotIn(run["started_at"][:10], "\n".join(runs + evals))

    def test_missing_version_is_labelled_unknown_not_dropped(self):
        cfg = self.fx.config(executor=FakeAgent())
        Runner(dataclasses.replace(cfg, arms={**ARMS, "harness_version": None})).start()
        text = metrics.render(self.fx.store, ROLES)
        self.assertIn('harness_version="unknown"', text)

    def test_two_versions_stay_two_series(self):
        cfg = self.fx.config(executor=FakeAgent())
        Runner(cfg).start()
        Runner(dataclasses.replace(cfg, arms={**ARMS, "harness_version": "h2"})).start()
        text = metrics.render(self.fx.store, ROLES)
        self.assertEqual(len(re.findall(r"^agentpoc_runs_total\{", text, re.M)), 2)


class FixedVersionLabelTest(unittest.TestCase):
    """git's short hash grew from 7 to 8 characters between S1 attempts (563891d -> 563891df)."""

    FULL = "563891df" + "0" * 32

    def setUp(self):
        self.fx = Fixture()

    def tearDown(self):
        self.fx.close()

    def test_label_is_fixed_length_for_old_short_and_new_full_hashes(self):
        for value in ("563891d", "563891df", self.FULL):
            self.assertEqual(version_label(value), "563891d")
        self.assertEqual(version_label(None), "unknown")
        self.assertEqual(version_label("h1"), "h1", "a non-hash label is kept as set in arms.json")

    def test_old_and_new_records_of_one_commit_are_one_series_and_comparable(self):
        cfg = self.fx.config(executor=FakeAgent())
        Runner(dataclasses.replace(cfg, arm="before", arms={**ARMS, "harness_version": "563891df"})).start()
        Runner(dataclasses.replace(cfg, arm="before", arms={**ARMS, "harness_version": "563891d"})).start()
        for _ in range(2):
            Runner(dataclasses.replace(cfg, arms={**ARMS, "harness_version": self.FULL})).start()
        text = metrics.render(self.fx.store, ROLES)
        versions = set(re.findall(r'^agentpoc_runs_total\{[^}]*harness_version="([^"]+)"', text, re.M))
        self.assertEqual(versions, {"563891d"})
        row = compare.build(self.fx.store)["tasks"][0]
        self.assertEqual(row["before"]["harness_versions"], ["563891d"])
        self.assertEqual(row["after"]["harness_versions"], ["563891d"])
        self.assertFalse(row["verdict"].startswith("비교 불가"), row["verdict"])

    def test_new_records_store_the_full_hash(self):
        from agentpoc import cli
        self.assertRegex(cli.load_arms()["harness_version"] or "", r"^[0-9a-f]{40}$")


class InterventionMetricTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()

    def tearDown(self):
        self.fx.close()

    def test_count_and_denominator_only_include_recorded_runs(self):
        first = Runner(self.fx.config(arm="before", executor=FakeAgent())).start()
        second = Runner(self.fx.config(arm="before", executor=FakeAgent())).start()
        _evaluate(self.fx.store, first, human_interventions=2, human_minutes=5)
        _evaluate(self.fx.store, second, human_minutes=1)  # count not recorded: not a zero
        text = metrics.render(self.fx.store, ROLES)
        self.assertIn('agentpoc_human_interventions_total{arm="before",experiment="exp-001"} 2', text)
        self.assertIn('agentpoc_human_interventions_recorded_runs_total{arm="before",experiment="exp-001"} 1',
                      text)
        self.assertIn('agentpoc_human_evaluated_runs_total{arm="before",experiment="exp-001"} 2', text)

    def test_zero_is_a_measured_count(self):
        run = Runner(self.fx.config(arm="after", executor=FakeAgent())).start()
        _evaluate(self.fx.store, run, human_interventions=0)
        text = metrics.render(self.fx.store, ROLES)
        self.assertIn('agentpoc_human_interventions_total{arm="after",experiment="exp-001"} 0', text)
        self.assertIn('agentpoc_human_interventions_recorded_runs_total{arm="after",experiment="exp-001"} 1',
                      text)

    def test_regrading_a_run_keeps_only_the_latest_grade(self):
        run = Runner(self.fx.config(arm="after", executor=FakeAgent())).start()
        _evaluate(self.fx.store, run, human_interventions=5, human_minutes=10)
        _evaluate(self.fx.store, run, human_interventions=2, human_minutes=4)
        text = metrics.render(self.fx.store, ROLES)
        self.assertIn('agentpoc_human_interventions_total{arm="after",experiment="exp-001"} 2', text)
        self.assertIn('agentpoc_human_interventions_recorded_runs_total{arm="after",experiment="exp-001"} 1',
                      text)
        self.assertIn('agentpoc_human_minutes_total{arm="after",experiment="exp-001"} 4', text)

    def test_no_recorded_count_renders_no_series(self):
        run = Runner(self.fx.config(arm="before", executor=FakeAgent())).start()
        _evaluate(self.fx.store, run, human_minutes=1)
        text = metrics.render(self.fx.store, ROLES)
        self.assertNotIn("agentpoc_human_interventions_total{", text)
        self.assertNotIn("agentpoc_human_interventions_recorded_runs_total{", text)


class BlindInterventionTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()
        self.tmp = tempfile.TemporaryDirectory()
        self.out = Path(self.tmp.name) / "blind"
        self.poc = Path(__file__).resolve().parents[1]

    def tearDown(self):
        self.tmp.cleanup()
        self.fx.close()

    def test_count_must_be_a_non_negative_integer(self):
        Runner(self.fx.config(arm="before", executor=FakeAgent())).start()
        code = blind.pack(self.fx.store, self.out, self.poc, "exp-001")["created"][0]
        for bad in (1.5, -1, True, float("inf"), float("nan"), "3", 100_001, 10 ** 400):
            with self.assertRaises(ValueError, msg=repr(bad)):
                blind.score(self.fx.store, self.out, code, {"human_interventions": bad})
        with self.assertRaises(ValueError):  # the CLI path now has the panel's cap too
            blind.score(self.fx.store, self.out, code, {"human_minutes": 1e9})
        self.assertEqual(self.fx.store.read("evaluations.jsonl"), [])
        blind.score(self.fx.store, self.out, code, {"human_interventions": 3.0})
        row = self.fx.store.read("evaluations.jsonl")[0]
        self.assertEqual(row["human_interventions"], 3)
        self.assertIsInstance(row["human_interventions"], int)

    def test_readme_asks_for_the_count(self):
        Runner(self.fx.config(arm="before", executor=FakeAgent())).start()
        code = blind.pack(self.fx.store, self.out, self.poc, "exp-001")["created"][0]
        self.assertIn("--human-interventions", (self.out / code / "README.txt").read_text(encoding="utf-8"))


class PanelInterventionTest(views.PanelTest):
    def test_panel_validates_and_stores_the_count(self):
        _, body = self.call("POST", "/api/runs", {"task_id": "T0", "arm": "before", "mode": "verify"})
        run_id = json.loads(body)["run_id"]
        for bad in (1.5, -2, True, "4", float("nan"), float("inf"), 100_001):
            status, data = self.call("POST", f"/api/runs/{run_id}/evaluation", {"human_interventions": bad})
            self.assertEqual(status, 400, bad)
            self.assertIn("INVALID_HUMAN_INTERVENTIONS", data.decode())
        # A 400-digit integer used to overflow math.isfinite and fail with a server error.
        status, data = self.call("POST", f"/api/runs/{run_id}/evaluation", {"human_minutes": 10 ** 400})
        self.assertEqual(status, 400)
        self.assertIn("INVALID_HUMAN_MINUTES", data.decode())
        self.assertEqual(self.ctx.store.read("evaluations.jsonl"), [])
        status, data = self.call("POST", f"/api/runs/{run_id}/evaluation", {"human_interventions": 4})
        self.assertEqual(status, 201)
        self.assertEqual(json.loads(data)["human_interventions"], 4)


# PanelTest's own tests already run in test_views; do not run them twice here.
for _name in [n for n in vars(views.PanelTest) if n.startswith("test_")]:
    setattr(PanelInterventionTest, _name, None)


class CompareVersionTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()

    def tearDown(self):
        self.fx.close()

    def _runs(self, arm, arms=ARMS, n=2):
        cfg = self.fx.config(arm=arm, executor=FakeAgent())
        return [Runner(dataclasses.replace(cfg, arms=arms)).start() for _ in range(n)]

    def test_same_model_and_version_is_compared_and_interventions_reported(self):
        for run in self._runs("before"):
            _evaluate(self.fx.store, run, human_interventions=3)
        for run in self._runs("after"):
            _evaluate(self.fx.store, run, human_interventions=1)
        row = compare.build(self.fx.store)["tasks"][0]
        self.assertEqual(row["before"]["median_human_interventions"], 3)
        self.assertEqual(row["after"]["median_human_interventions"], 1)
        self.assertEqual(row["after"]["models"], ["test-model"])
        self.assertEqual(row["after"]["harness_versions"], ["h1"])
        self.assertFalse(row["verdict"].startswith("비교 불가"), row["verdict"])
        table = compare.to_markdown(compare.build(self.fx.store))
        self.assertIn("사람 개입(횟수)", table)
        self.assertIn("| test-model | h1 |", table)

    def test_missing_count_stays_unmeasured(self):
        self._runs("before")
        self._runs("after")
        row = compare.build(self.fx.store)["tasks"][0]
        self.assertIsNone(row["after"]["median_human_interventions"])

    def test_mixed_models_are_not_comparable(self):
        self._runs("before", arms={**ARMS, "model_id": "other-model"})
        self._runs("after")
        self.assertEqual(compare.build(self.fx.store)["tasks"][0]["verdict"], "비교 불가(모델 혼재)")

    def test_mixed_after_harness_versions_are_not_comparable(self):
        self._runs("before")
        self._runs("after", n=1)
        self._runs("after", arms={**ARMS, "harness_version": "h2"}, n=1)
        self.assertEqual(compare.build(self.fx.store)["tasks"][0]["verdict"],
                         "비교 불가(After 하네스 버전 혼재)")


class DashboardTest(unittest.TestCase):
    @staticmethod
    def _board(uid):
        return json.loads((DASHBOARDS / f"{uid}.json").read_text(encoding="utf-8"))

    @staticmethod
    def _exprs(board):
        return [t.get("expr", "") for p in board["panels"] for t in p.get("targets", [])]

    def test_compare_board_filters_by_version_and_model(self):
        board = self._board("agentpoc-compare")
        names = [v["name"] for v in board["templating"]["list"]]
        self.assertEqual(names, ["experiment", "harness_version", "model"])
        titles = [p["title"] for p in board["panels"]]
        self.assertIn("사람 개입 횟수 평균(실행당)", titles)
        version_exprs = [e for e in self._exprs(board) if "$harness_version" in e]
        self.assertGreaterEqual(len(version_exprs), 4)
        for expr in version_exprs:
            self.assertIn('model=~"$model"', expr)
            self.assertIn('experiment=~"$experiment"', expr)

    def test_period_uses_dashboard_time_range_not_a_date_label(self):
        board = self._board("agentpoc-compare")
        period = [e for e in self._exprs(board) if "$__range" in e]
        self.assertGreaterEqual(len(period), 2)
        for expr in period:
            self.assertIn("offset $__range", expr)
            self.assertIn("* 0", expr, "series that start inside the range must count from 0")
        for uid in ("agentpoc-compare", "agentpoc-overview"):
            for expr in self._exprs(self._board(uid)):
                self.assertNotIn("day", expr, f"{uid}: run panels must not group by a date label")
                self.assertNotIn("run_id", expr)

    def test_every_run_series_is_scoped_to_the_selected_experiment(self):
        # Regression: a stray control byte in the scoping regex left $experiment unapplied, so
        # pilot, scoring-check and main runs were summed together on every panel.
        source = (DASHBOARDS.parents[1] / "build_dashboards.py").read_bytes()
        self.assertFalse(any(b < 32 and b not in (9, 10, 13) for b in source), "control byte in generator")
        series = re.compile(r"\bagentpoc_(?!history_|role_)[a-z_]+(\{[^}]*\})?")
        checked = 0
        for uid in ("agentpoc-compare", "agentpoc-overview"):
            for expr in self._exprs(self._board(uid)):
                for match in series.finditer(expr):
                    checked += 1
                    self.assertIn('experiment=~"$experiment"', match.group(1) or "", f"{uid}: {match.group(0)}")
        self.assertGreater(checked, 20)

    def test_intervention_average_divides_by_recorded_runs(self):
        board = self._board("agentpoc-compare")
        panel = next(p for p in board["panels"] if p["title"] == "사람 개입 횟수 평균(실행당)")
        expr = panel["targets"][0]["expr"]
        self.assertIn("agentpoc_human_interventions_total", expr)
        self.assertIn("agentpoc_human_interventions_recorded_runs_total", expr)


if __name__ == "__main__":
    unittest.main()
