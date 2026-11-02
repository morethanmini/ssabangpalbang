import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from agentpoc import pipeline
from agentpoc.pipeline import AGENT_AUTH_ENV, subscription_auth_block


def status(**fields):
    body = {"loggedIn": True, "authMethod": "claude.ai", "apiProvider": "firstParty", **fields}
    return subprocess.CompletedProcess([], 0, stdout=json.dumps(body), stderr="")


class AuthPreflightTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.config = Path(self.tmp.name) / "cfg"
        self.config.mkdir()
        self.env = {"CLAUDE_CONFIG_DIR": str(self.config), "PROGRAMDATA": str(Path(self.tmp.name) / "pd")}

    def tearDown(self):
        self.tmp.cleanup()

    def check(self, result):
        with mock.patch.object(pipeline.subprocess, "run", return_value=result):
            return subscription_auth_block("claude", self.env)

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


if __name__ == "__main__":
    unittest.main()
