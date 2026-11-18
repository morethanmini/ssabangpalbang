import json
import subprocess
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

from agentpoc import compare, pipeline
from agentpoc.pipeline import (AGENT_AUTH_ENV, BLOCKED, ENV_ERROR, FAILED, PhaseResult, Runner,
                               login_state_block, parse_claude_json, subscription_auth_block)
from tests.support import Fixture


def status(**fields):
    body = {"loggedIn": True, "authMethod": "claude.ai", "apiProvider": "firstParty", **fields}
    return subprocess.CompletedProcess([], 0, stdout=json.dumps(body), stderr="")


def write_login(config: Path, refresh_in_seconds=86400 * 30, access=True, refresh=True):
    oauth = {"accessToken": "a" if access else "", "refreshToken": "r" if refresh else "",
             "expiresAt": int((time.time() + 3600) * 1000),
             "refreshTokenExpiresAt": int((time.time() + refresh_in_seconds) * 1000),
             "subscriptionType": "team"}
    (config / ".credentials.json").write_text(json.dumps({"claudeAiOauth": oauth}), encoding="utf-8")


class AuthPreflightTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.config = Path(self.tmp.name) / "cfg"
        self.config.mkdir()
        write_login(self.config)
        self.env = {"CLAUDE_CONFIG_DIR": str(self.config), "PROGRAMDATA": str(Path(self.tmp.name) / "pd")}

    def tearDown(self):
        self.tmp.cleanup()

    def check(self, result, **kwargs):
        with mock.patch.object(pipeline.subprocess, "run", return_value=result):
            return subscription_auth_block("claude", self.env, **kwargs)

    def test_subscription_login_passes(self):
        self.assertIsNone(self.check(status()))

    def test_api_key_or_other_provider_is_blocked(self):
        self.assertEqual(self.check(status(authMethod="api_key")), "AUTH_NOT_SUBSCRIPTION")
        self.assertEqual(self.check(status(apiProvider="bedrock")), "AUTH_NOT_SUBSCRIPTION")
        self.assertEqual(self.check(status(loggedIn=False)), "AUTH_NOT_SUBSCRIPTION")
        bad = subprocess.CompletedProcess([], 1, stdout="not json", stderr="")
        self.assertEqual(self.check(bad), "AUTH_STATUS_UNKNOWN")

    def test_api_key_helper_or_env_in_settings_is_blocked(self):
        (self.config / "settings.json").write_text('﻿{"apiKeyHelper": "x"}', encoding="utf-8")
        self.assertEqual(self.check(status()), "AUTH_API_KEY_CONFIGURED")
        (self.config / "settings.json").write_text('{"env": {"ANTHROPIC_API_KEY": "x"}}', encoding="utf-8")
        self.assertEqual(self.check(status()), "AUTH_API_KEY_CONFIGURED")

    def test_api_key_is_never_forwarded_to_the_agent(self):
        self.assertNotIn("ANTHROPIC_API_KEY", AGENT_AUTH_ENV)
        with mock.patch.dict(pipeline.os.environ, {"ANTHROPIC_API_KEY": "k", "ANTHROPIC_BASE_URL": "u"}):
            env = pipeline.safe_env({k: pipeline.os.environ[k] for k in AGENT_AUTH_ENV
                                     if k in pipeline.os.environ})
        self.assertFalse({"ANTHROPIC_API_KEY", "ANTHROPIC_BASE_URL"} & set(env))

    def test_stale_login_is_blocked_even_when_auth_status_says_logged_in(self):
        """S1 (2026-11-02): auth status said loggedIn=true while the refresh token had expired."""
        write_login(self.config, refresh_in_seconds=-130 * 3600)
        self.assertEqual(self.check(status()), "AUTH_LOGIN_EXPIRED")
        write_login(self.config, refresh_in_seconds=600)
        self.assertIsNone(self.check(status()))
        self.assertEqual(self.check(status(), min_valid_seconds=2400), "AUTH_LOGIN_EXPIRED",
                         "the login must outlive the agent timeout")
        write_login(self.config, access=False, refresh=False)  # what the logged-out file looks like
        self.assertEqual(self.check(status()), "AUTH_LOGIN_MISSING")
        (self.config / ".credentials.json").unlink()
        self.assertEqual(login_state_block(self.env), "AUTH_LOGIN_MISSING")

    def test_passive_login_check_runs_no_cli(self):
        with mock.patch.object(pipeline.subprocess, "run") as run:
            self.assertIsNone(login_state_block(self.env))
        run.assert_not_called()


class AgentErrorParsingTest(unittest.TestCase):
    def test_error_without_usage_is_unmeasured_not_zero(self):
        result = parse_claude_json('{"is_error":true,"result":"Not logged in · Please run /login",'
                                   '"usage":{"input_tokens":0,"output_tokens":0},"total_cost_usd":0}')
        self.assertEqual(result.status, FAILED)
        self.assertEqual(result.error_class, "AGENT_AUTH_ERROR")
        self.assertEqual(set(result.tokens.values()), {None})
        self.assertIsNone(result.token_source)
        self.assertIsNone(result.cost_usd_estimate)
        self.assertIsNone(result.cost_source)

    def test_error_with_real_usage_keeps_measurement(self):
        result = parse_claude_json('{"is_error":true,"result":"budget","total_cost_usd":0.4,'
                                   '"usage":{"input_tokens":10,"output_tokens":5}}')
        self.assertEqual(result.error_class, "AGENT_ERROR")
        self.assertEqual(result.tokens["input"], 10)
        self.assertEqual(result.cost_usd_estimate, 0.4)

    def test_auth_classification_sources(self):
        self.assertEqual(parse_claude_json('{"is_error":true,"api_error_status":401}').error_class,
                         "AGENT_AUTH_ERROR")
        self.assertEqual(parse_claude_json("", stderr="Invalid API key").error_class, "AGENT_AUTH_ERROR")
        self.assertEqual(parse_claude_json("garbage").error_class, "AGENT_OUTPUT_UNPARSABLE")
        other = parse_claude_json('{"is_error":true,"result":"Overloaded"}')
        self.assertEqual(other.error_class, "AGENT_ERROR")
        self.assertIsNone(other.tokens["input"])


class AgentFailureFlowTest(unittest.TestCase):
    def setUp(self):
        self.fx = Fixture()

    def tearDown(self):
        self.fx.close()

    def run_with(self, result):
        return Runner(self.fx.config(arm="before", executor=lambda *_: result)).start()

    @staticmethod
    def phase(run, key):
        return next(p for p in run["phases"] if p["key"] == key)

    def test_agent_error_stops_without_scoring(self):
        run = self.run_with(PhaseResult(FAILED, "AGENT_ERROR"))
        self.assertEqual(run["status"], FAILED)
        self.assertEqual(self.phase(run, "evaluation")["attempts"], [])
        self.assertNotIn("failure_category", run)

    def test_auth_error_is_environment_not_experiment(self):
        run = self.run_with(PhaseResult(FAILED, "AGENT_AUTH_ERROR"))
        self.assertEqual(run["status"], ENV_ERROR)
        self.assertEqual(run["failure_category"], "ENVIRONMENT_AUTH")
        self.assertEqual(self.phase(run, "evaluation")["attempts"], [])
        self.assertEqual(compare.build(self.fx.store)["samples"], 0)
        with self.assertRaises(ValueError) as raised:
            Runner(self.fx.config(arm="before", executor=lambda *_: None)).resume(run["run_id"])
        self.assertEqual(str(raised.exception), "ENV_ERROR_START_NEW_RUN")

    def test_preflight_block_is_environment_error(self):
        run = self.run_with(PhaseResult(BLOCKED, "AUTH_LOGIN_EXPIRED"))
        self.assertEqual(run["status"], ENV_ERROR)
        self.assertEqual(self.phase(run, "evaluation")["attempts"], [])

    def test_login_broken_during_call_is_classified_as_auth(self):
        runner = Runner(self.fx.config(arm="before"))
        failed = subprocess.CompletedProcess([], 1, stdout='{"is_error":true,"result":"Overloaded"}',
                                             stderr="")
        with mock.patch.object(pipeline, "subscription_auth_block", return_value=None), \
                mock.patch.object(pipeline, "login_state_block", return_value="AUTH_LOGIN_MISSING"), \
                mock.patch.object(pipeline.shutil, "which", return_value="claude"), \
                mock.patch.object(pipeline.subprocess, "run", return_value=failed), \
                mock.patch.object(Path, "read_text", return_value="{{SPEC}}"):
            result = runner._claude(runner.phases[1], {}, Path(self.fx.tmp.name))
        self.assertEqual(result.error_class, "AGENT_AUTH_ERROR")


if __name__ == "__main__":
    unittest.main()
