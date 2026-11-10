import http.client
import json
import re
import unittest

from agentpoc import compare, metrics, otlp, panel
from agentpoc.pipeline import Runner
from tests.support import ARMS, FakeAgent, Fixture

ROLES = {"implement": True, "be_agent": False}


class MetricsTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()

    def tearDown(self):
        self.fx.close()

    def test_unmeasured_tokens_are_not_rendered_as_zero(self):
        agent = FakeAgent()
        original = agent.__call__

        def no_usage(phase, run, ws):
            result = original(phase, run, ws)
            result.tokens = {k: None for k in result.tokens}
            result.token_source = None
            result.cost_usd_estimate = None
            return result
        Runner(self.fx.config(arm="before", executor=no_usage)).start()
        text = metrics.render(self.fx.store, ROLES)
        self.assertNotIn("agentpoc_tokens_total{", text)
        self.assertNotIn("agentpoc_cost_usd_estimate_total{", text)
        self.assertIn('agentpoc_token_measurement_total{arm="before",experiment="exp-001",measured="false",phase="single_agent"} 1', text)

    def test_measured_series_and_bounded_labels(self):
        run = Runner(self.fx.config(executor=FakeAgent())).start()
        text = metrics.render(self.fx.store, ROLES)
        self.assertIn('experiment="exp-001",kind="input",model="test-model",phase="implement"} 100', text)
        self.assertIn('agentpoc_role_implemented{phase="be_agent"} 0', text)
        self.assertIn('agentpoc_gate_total{arm="after",experiment="exp-001",result="SUCCEEDED"} 1', text)
        self.assertNotIn(run["run_id"], text, "run_id must not become a label")


class CompareTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()

    def tearDown(self):
        self.fx.close()

    def test_no_samples_means_not_comparable(self):
        report = compare.build(self.fx.store)
        self.assertEqual(report["samples"], 0)
        self.assertIn("비교 불가", compare.to_markdown(report))

    def test_quality_first_verdict(self):
        for _ in range(2):
            Runner(self.fx.config(arm="before", executor=FakeAgent())).start()
            Runner(self.fx.config(arm="after", executor=FakeAgent(implement_ok=False))).start()
        report = compare.build(self.fx.store)
        row = report["tasks"][0]
        self.assertEqual(row["before"]["n"], 2)
        self.assertEqual(row["before"]["hidden_pass_rate"], 1.0)
        self.assertEqual(row["after"]["hidden_pass_rate"], 0.0)
        self.assertTrue(row["verdict"].startswith("품질 열위"))
        self.assertIsNone(row["after"]["ac_rate"], "no human scoring yet -> unmeasured")
        self.assertIn("미측정", compare.to_markdown(report))

    def test_one_sample_per_arm_is_not_comparable(self):
        Runner(self.fx.config(arm="before", executor=FakeAgent())).start()
        Runner(self.fx.config(arm="after", executor=FakeAgent())).start()
        self.assertTrue(compare.build(self.fx.store)["tasks"][0]["verdict"].startswith("비교 불가"))


class OtlpTest(unittest.TestCase):
    def test_trace_shape_and_unmeasured_attributes_omitted(self):
        fx = Fixture()
        try:
            run = Runner(fx.config(allow_llm=False)).start()
        finally:
            fx.close()
        payload = otlp.build_trace(run)
        spans = payload["resourceSpans"][0]["scopeSpans"][0]["spans"]
        self.assertEqual(len({s["traceId"] for s in spans}), 1)
        self.assertTrue(all(len(s["spanId"]) == 16 for s in spans))
        child = next(s for s in spans if s["name"] == "impact")
        keys = {a["key"] for a in child["attributes"]}
        self.assertNotIn("gen_ai.usage.input_tokens", keys)
        self.assertEqual(child["status"]["code"], 2)

    def test_non_loopback_endpoint_rejected(self):
        for bad in ("http://10.0.0.5:4318/v1/traces", "https://127.0.0.1:4318/v1/traces",
                    "file://127.0.0.1/etc/passwd"):
            with self.assertRaises(ValueError):
                otlp.check_endpoint(bad)
        otlp.check_endpoint("http://127.0.0.1:4318/v1/traces")


class PanelTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()
        ctx = panel.PanelContext(store=self.fx.store, repo=self.fx.repo, runs_root=self.fx.runs,
                                 arms=ARMS, tasks=[self.fx.task()], allow_execute=False,
                                 allow_llm=False, grafana_url="http://127.0.0.1:3000")
        self.ctx = ctx
        # Windows sometimes fails listen() on a fresh ephemeral port (WinError 10014); retry.
        for attempt in range(5):
            try:
                self.server = panel.serve(ctx, 0)
                break
            except OSError:
                if attempt == 4:
                    raise
        self.port = self.server.server_address[1]

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.fx.close()

    def call(self, method, path, body=None, token=True, host=None):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=30)
        headers = {"Content-Type": "application/json", "Host": host or f"127.0.0.1:{self.port}"}
        if token:
            headers["X-AgentPoc-Token"] = self.ctx.token
        conn.request(method, path, body=json.dumps(body) if body is not None else None, headers=headers)
        response = conn.getresponse()
        data = response.read()
        conn.close()
        return response.status, data

    def test_listens_on_loopback_only(self):
        self.assertEqual(self.server.server_address[0], "127.0.0.1")

    def test_page_embeds_token_and_lists_unimplemented_roles(self):
        status, body = self.call("GET", "/", token=False)
        self.assertEqual(status, 200)
        self.assertIn(self.ctx.token, body.decode())
        status, body = self.call("GET", "/api/config", token=False)
        roles = json.loads(body)["roles"]["after"]
        self.assertFalse(next(r for r in roles if r["key"] == "be_agent")["implemented"])
        self.assertEqual(json.loads(body)["modes"], ["verify"])

    def test_post_requires_token_and_loopback_host(self):
        body = {"task_id": "T0", "arm": "after", "mode": "verify"}
        self.assertEqual(self.call("POST", "/api/runs", body, token=False)[0], 403)
        self.assertEqual(self.call("POST", "/api/runs", body, host="evil.example:80")[0], 403)
        self.assertEqual(self.call("GET", "/api/runs", host="evil.example:80")[0], 403)

    def test_verify_run_allowed_execute_refused_when_disabled(self):
        status, body = self.call("POST", "/api/runs", {"task_id": "T0", "arm": "after", "mode": "verify"})
        self.assertEqual(status, 201)
        run_id = json.loads(body)["run_id"]
        self.assertEqual(self.call("GET", f"/api/runs/{run_id}")[0], 200)
        status, _ = self.call("POST", "/api/runs", {"task_id": "T0", "arm": "after", "mode": "execute"})
        self.assertEqual(status, 403)
        self.assertEqual(self.call("POST", f"/api/runs/{run_id}/resume", {})[0], 403)

    def test_evaluation_validation(self):
        _, body = self.call("POST", "/api/runs", {"task_id": "T0", "arm": "before", "mode": "verify"})
        run_id = json.loads(body)["run_id"]
        self.assertEqual(self.call("POST", f"/api/runs/{run_id}/evaluation",
                                   {"ac_met": 5, "ac_total": 3})[0], 400)
        self.assertEqual(self.call("POST", f"/api/runs/{run_id}/evaluation",
                                   {"human_minutes": -1})[0], 400)
        self.assertEqual(self.call("POST", f"/api/runs/{run_id}/evaluation", {"human_minutes": True})[0], 400)
        self.assertEqual(self.call("POST", f"/api/runs/{run_id}/evaluation",
                                   {"human_minutes": float("nan")})[0], 400)
        status, row = self.call("POST", f"/api/runs/{run_id}/evaluation",
                                {"human_minutes": 12, "ac_met": 3, "ac_total": 3, "regressions": 0})
        self.assertEqual(status, 201)
        self.assertTrue(json.loads(row)["blind"])

    def test_bad_length_token_and_run_id_are_refused(self):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        conn.putrequest("POST", "/api/runs")
        conn.putheader("Host", f"127.0.0.1:{self.port}")
        conn.putheader("Content-Length", "-1")
        conn.putheader("X-AgentPoc-Token", self.ctx.token)
        conn.endheaders()
        self.assertEqual(conn.getresponse().status, 400)
        conn.close()
        status, _ = self.call("POST", "/api/runs", {"task_id": "T0", "arm": "after"}, token=False)
        self.assertEqual(status, 403)
        for run_id in ("NUL", "CON", "..%2F..%2Fx", "a1102115652-6672ea.json"):
            self.assertEqual(self.call("GET", f"/api/runs/{run_id}")[0], 404)

    def test_no_dangerous_endpoints(self):
        for path in ("/api/push", "/api/merge", "/api/deploy", "/api/reset", "/api/runs/x/delete"):
            self.assertEqual(self.call("POST", path, {})[0], 404)
        with open(panel.__file__, encoding="utf-8") as handle:
            source = handle.read()
        self.assertIsNone(re.search(r'"/api/(push|merge|deploy|reset)', source))


if __name__ == "__main__":
    unittest.main()
