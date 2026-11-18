"""BE-017: /internal/v1 routes require the shared internal token."""

import pytest
from fastapi.testclient import TestClient

from app.main import app

# Any internal route works: the dependency runs before the body is parsed.
INTERNAL_PATH = "/internal/v1/chatbot/answers"


@pytest.fixture
def client() -> TestClient:
    return TestClient(app)


@pytest.mark.parametrize(
    "headers",
    [{}, {"Authorization": "Bearer wrong"}, {"Authorization": "secret"}],
)
def test_internal_route_rejects_missing_or_wrong_token(
    monkeypatch: pytest.MonkeyPatch, client: TestClient, headers: dict
) -> None:
    monkeypatch.setenv("REPORT_INTERNAL_TOKEN", "secret")

    response = client.post(INTERNAL_PATH, json={}, headers=headers)

    assert response.status_code == 401
    assert response.json()["detail"]["code"] == "INTERNAL_UNAUTHORIZED"


def test_internal_route_accepts_matching_token(
    monkeypatch: pytest.MonkeyPatch, client: TestClient
) -> None:
    monkeypatch.setenv("REPORT_INTERNAL_TOKEN", "secret")

    response = client.post(
        INTERNAL_PATH, json={}, headers={"Authorization": "Bearer secret"}
    )

    # Past the token check, the empty body fails validation instead.
    assert response.status_code == 422


def test_internal_route_is_open_when_token_unset(
    monkeypatch: pytest.MonkeyPatch, client: TestClient
) -> None:
    monkeypatch.setenv("REPORT_INTERNAL_TOKEN", "")

    response = client.post(INTERNAL_PATH, json={})

    assert response.status_code == 422


def test_every_internal_route_has_the_token_check(
    monkeypatch: pytest.MonkeyPatch, client: TestClient
) -> None:
    monkeypatch.setenv("REPORT_INTERNAL_TOKEN", "secret")
    internal_paths = {
        path: operations
        for path, operations in app.openapi()["paths"].items()
        if path.startswith("/internal/")
    }

    assert len(internal_paths) == 6
    for path, operations in internal_paths.items():
        for method in operations:
            response = client.request(method, path.replace("{reportId}", "1"))
            assert response.status_code == 401, path


def test_health_stays_open(
    monkeypatch: pytest.MonkeyPatch, client: TestClient
) -> None:
    monkeypatch.setenv("REPORT_INTERNAL_TOKEN", "secret")

    assert client.get("/health").status_code != 401
