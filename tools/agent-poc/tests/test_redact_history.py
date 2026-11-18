import json
import tempfile
import unittest
from pathlib import Path

from agentpoc import history
from agentpoc.redact import UnsafeTelemetry, assert_safe, fingerprint, jira_key
from agentpoc.store import Store

PROMPT = "회원 홍길동의 비밀번호를 바꿔줘"


class RedactTest(unittest.TestCase):
    def test_numbers_codes_and_short_labels_are_allowed(self):
        assert_safe({"phase": "implement", "tokens": {"input": 10, "output": None}, "ok": True})

    def test_secret_email_phone_multiline_and_long_text_are_rejected(self):
        for value in ("sk-ant-api03-abcdefghijklmnop", "glpat-abcdefghijklmnopqrst",
                      "ghp_" + "a" * 30, "user@example.com", "010-1234-5678",
                      "line1\nline2", "x" * 200, "password=hunter2", "AKIA1234567890ABCDEF"):
            with self.subTest(value=value[:12]):
                with self.assertRaises(UnsafeTelemetry):
                    assert_safe({"field": value})

    def test_hex_ids_with_phone_like_digit_runs_are_allowed(self):
        # regression: a random trace_id containing "01012345678" was rejected as a phone number
        assert_safe({"trace_id": "a23bc01012345678d2582d9485b8aaaa", "commit": "0101234567890abc"})
        with self.assertRaises(UnsafeTelemetry):
            assert_safe({"note": "01012345678"})

    def test_store_refuses_unsafe_records(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = Store(tmp)
            with self.assertRaises(UnsafeTelemetry):
                store.append("x.jsonl", {"note": "token=abc123"})
            self.assertEqual(store.read("x.jsonl"), [])

    def test_fingerprint_keeps_no_text(self):
        result = fingerprint(PROMPT)
        self.assertEqual(set(result), {"sha256_12", "chars"})
        self.assertNotIn("홍길동", json.dumps(result, ensure_ascii=False))

    def test_jira_key_only(self):
        self.assertEqual(jira_key("feature/S15P31F104-208-add-ai-run-history"), "S15P31F104-208")
        self.assertIsNone(jira_key("develop"))


def _line(record: dict) -> str:
    return json.dumps(record, ensure_ascii=False) + "\n"


class HistoryTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        usage = {"input_tokens": 3, "output_tokens": 50, "cache_read_input_tokens": 1000,
                 "cache_creation_input_tokens": 200}
        assistant = {"type": "assistant", "requestId": "req1", "timestamp": "2026-10-30T01:00:05.000Z",
                     "gitBranch": "feature/S15P31F104-277-agent-harness-poc",
                     "message": {"id": "msg1", "model": "claude-opus-5-5", "usage": usage,
                                 "content": [{"type": "text", "text": PROMPT},
                                             {"type": "tool_use", "name": "Agent",
                                              "input": {"subagent_type": "f104-reviewer-security",
                                                        "prompt": PROMPT}},
                                             {"type": "tool_use", "name": "Skill",
                                              "input": {"skill": "f104-dev-loop"}}]}}
        lines = [
            _line({"type": "user", "timestamp": "2026-10-30T01:00:00.000Z",
                   "message": {"role": "user", "content": PROMPT}}),
            _line(assistant), _line(assistant), _line(assistant),  # streaming duplicates
            _line({"type": "cost-state", "totalCostUSD": 0.5, "hasUnknownModelCost": False,
                   "totalAPIDuration": 1000, "totalLinesAdded": 3, "totalLinesRemoved": 1,
                   "modelUsage": {"claude-opus-5-5": {"costUSD": 0.5}}}),
        ]
        (self.dir / "sess1.jsonl").write_text("".join(lines), encoding="utf-8")
        sub = self.dir / "sess1" / "subagents"
        sub.mkdir(parents=True)
        sub_assistant = {"type": "assistant", "requestId": "req2", "timestamp": "2026-10-30T01:02:00.000Z",
                         "message": {"id": "msg2", "model": "claude-sonnet-5-5",
                                     "usage": {"input_tokens": 7, "output_tokens": 9}, "content": []}}
        (sub / "agent-1.jsonl").write_text(_line(sub_assistant), encoding="utf-8")

    def tearDown(self):
        self.tmp.cleanup()

    def test_usage_counted_once_per_response_and_subagents_included(self):
        row = history.summarize_session(self.dir / "sess1.jsonl")
        main = next(u for u in row["usage"] if u["scope"] == "main")
        self.assertEqual((main["responses"], main["input_tokens"], main["output_tokens"]), (1, 3, 50))
        sub = next(u for u in row["usage"] if u["scope"] == "subagent")
        self.assertEqual((sub["input_tokens"], sub["output_tokens"]), (7, 9))
        self.assertIsNone(sub["cache_read_tokens"], "unreported kind must stay null, not 0")
        self.assertEqual(row["checkout_branch_key"], "S15P31F104-277")
        self.assertEqual(row["wall_seconds"], 120.0)

    def test_cost_is_labelled_estimate_and_harness_markers_found(self):
        row = history.summarize_session(self.dir / "sess1.jsonl")
        self.assertEqual(row["cli_cost_estimate"]["kind"], "ESTIMATE")
        self.assertEqual(row["cli_cost_estimate"]["total_usd"], 0.5)
        self.assertTrue(row["harness"]["dev_loop_skill"])
        self.assertEqual(row["harness"]["reviewer_calls"], 1)

    def test_no_prompt_text_and_record_passes_safety_check(self):
        row = history.summarize_session(self.dir / "sess1.jsonl")
        dumped = json.dumps(row, ensure_ascii=False)
        self.assertNotIn("홍길동", dumped)
        self.assertNotIn("sess1", dumped)  # session id hashed
        assert_safe(row)

    def test_merge_gate_flags_from_cp949_file(self):
        gate_dir = self.dir / "dev-loop" / "S15P31F104-208"
        gate_dir.mkdir(parents=True)
        gate = {"mr": 67, "created_at": "2026-10-26T09:00:00Z",
                "tests": ["backend 단위 75건 실패 0", "전체 회귀 NOT_VERIFIED"],
                "self_review": "리뷰 3종 완료", "open_items": []}
        (gate_dir / "merge-gate.json").write_bytes(json.dumps(gate, ensure_ascii=False).encode("cp949"))
        rows = history.import_gates(self.dir / "dev-loop")
        self.assertEqual(len(rows), 1)
        self.assertTrue(rows[0]["test_not_verified"])
        self.assertFalse(rows[0]["test_failure_reported"])
        self.assertEqual(rows[0]["issue_key"], "S15P31F104-208")
        assert_safe(rows[0])


if __name__ == "__main__":
    unittest.main()
