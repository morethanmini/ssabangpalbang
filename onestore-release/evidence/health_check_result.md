# Production health evidence — v1.0.1

- Overall status: **PARTIAL PASS**
- Release commit: `265e6d9379fe56776f8090ae5e8c7b59288fd163`
- Jenkins production smoke: `PASS` in Jira Release record
- Authenticated app/API path: `PASS` on 2026-08-07 +09:00

## Verified public behavior

| Check | Result | Evidence |
|---|---|---|
| Release APK login | PASS | dedicated review account authenticated |
| Home/My data API | PASS | prepared studies returned and rendered |
| AI report list/detail API | PASS | prepared 역삼경남 report returned and rendered |
| Login session recovery | PASS | app relaunch retained authenticated session |
| Notification permission denial | PASS | app remained usable |

## Not captured in this package

| Check | Status |
|---|---|
| Raw `/actuator/health` response | NOT CAPTURED |
| WebSocket 101/STOMP one-minute hold | NOT RUN |
| Nginx certificate issuer/expiry snapshot | NOT CAPTURED |
| Spring/FastAPI image digest | NOT CAPTURED |
| PostgreSQL/Redis/Kafka/model-cache volume identity | NOT CAPTURED |

Jira Release 기록의 production smoke 성공과 인증된 앱 동선은 확인했지만, 위 운영 인프라
세부 증빙까지 모두 수집했다는 뜻은 아니다. Secret/header 원문은 기록하지 않는다.
