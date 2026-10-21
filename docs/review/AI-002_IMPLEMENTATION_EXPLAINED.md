# AI-002 구현 설명서

개인 맞춤 임장 체크리스트 생성(AI-002)의 실행·역할·테스트 요약이다.

## 한 줄 요약

Android → Spring Boot(권한·저장·멱등) → FastAPI(프롬프트·LLM) → 외부 LLM → FastAPI 검증 → Spring 저장 → PostgreSQL.

GPU, Jupyter, 로컬 Hugging Face/PyTorch 모델은 사용하지 않는다. FastAPI는 CPU에서 외부 LLM REST API만 호출한다.

## 역할 분리

### Spring Boot (`backend/`)

- JWT 인증, ACTIVE 스터디 멤버 검증
- `field_session` / `field_participant` 상태 검증
- 온보딩·아파트·스터디 개인화 입력 조립
- FastAPI `POST /internal/v1/checklists/generate` 호출 (`RestChecklistAiClient`)
- 실패 시 production fallback (`FallbackChecklistProvider`)
- `checklist` / `checklist_item` 저장, UNIQUE 충돌 재조회
- 공개 API
  - `POST /api/v1/studies/{studyId}/field-visit/checklist/generate`
  - `GET /api/v1/studies/{studyId}/field-visit/checklist`
- `field_record` COUNT (본인 + item + `deleted_at IS NULL`)

### FastAPI (`ai/`)

- 내부 요청 수신·Pydantic 입력 검증 (`extra=forbid`)
- 프롬프트 생성
- OpenAI-compatible Provider 호출
- JSON 파싱 + Pydantic + JSON Schema 검증
- 검증된 items 반환
- DB/인증/스터디 권한 미처리

## 주요 Java 파일

| 경로 | 역할 |
| --- | --- |
| `fieldvisit/controller/ChecklistController.java` | 공개 POST/GET |
| `fieldvisit/service/ChecklistService.java` | 생성·조회 오케스트레이션 |
| `fieldvisit/service/ChecklistAiOrchestrator.java` | AI 호출 vs fallback |
| `fieldvisit/service/FallbackChecklistProvider.java` | deterministic 기본 10항목 |
| `fieldvisit/service/ChecklistWriter.java` | REQUIRES_NEW 원자 저장 |
| `fieldvisit/client/RestChecklistAiClient.java` | FastAPI RestClient |
| `fieldvisit/config/FieldVisitAiProperties.java` | base URL·timeout 설정 |
| `fieldvisit/repository/FieldRecordCountRepository.java` | recordCount 집계 |

## 주요 Python 파일

| 경로 | 역할 |
| --- | --- |
| `ai/app/main.py` | FastAPI 앱·health |
| `ai/app/api/checklist.py` | 내부 generate 라우트 |
| `ai/app/schemas/checklist.py` | Pydantic 계약 |
| `ai/app/prompts/checklist_prompt.py` | 프롬프트 |
| `ai/app/providers/llm_provider.py` | Provider Port + OpenAI-compatible |
| `ai/app/services/checklist_service.py` | 생성·스키마 검증 |

## Spring ↔ FastAPI 계약

- 경로: `POST /internal/v1/checklists/generate`
- Request/Response JSON 필드명은 Java DTO와 Python Pydantic이 동일
- 공유 fixture: `contracts/ai-002/checklist_generate_request.json`, `checklist_generate_response.json`
- 추가 필드: Pydantic `extra="forbid"`

## Provider

환경변수 (`infra/.env.local`, Python 직접 실행과 Docker Compose 공통, Git ignore됨):

- `AI_PROVIDER` (기본/권장 `gms-gemini`)
- `AI_API_BASE_URL` (예: `https://gms.ssafy.io/gmsapi/generativelanguage.googleapis.com`)
- `AI_API_KEY` (GMS Key, `x-goog-api-key` 헤더로 전달)
- `AI_MODEL` (예: `gemini-3.5-flash`)

Secret은 `.env` / `.env.local` 등 비추적 파일에만 둔다. `.env.example`에는 변수명만 있다.
OpenAI-compatible Provider도 `AI_PROVIDER=openai-compatible`로 선택 가능하다.

## Fallback 항목 (MVP)

총 최대 10개. priorities가 유효하면 해당 관점 템플릿을 앞에 배치한 뒤 공통 항목으로 채운다.

공통 관점:

1. 교통 — 출퇴근 혼잡도
2. 안전 — 단지 출입 통제
3. 보행 — 유모차·휠체어 이동성
4. 주차 — 방문 차량 주차
5. 소음 — 단지 내부 소음
6. 생활편의 — 생활 인프라
7. 단지환경 — 공용부 관리 상태
8. 주변환경 — 주변 공사·혐오시설
9. 단지환경 — 조경·휴게 공간
10. 안전 — 화재·대피 동선

우선순위 매핑: TRANSPORT/SAFETY/EDUCATION/COMMERCIAL/WALKABILITY/GREEN_SPACE/PARKING/NOISE

원인 구분(`ChecklistFallbackReason`): 온보딩 부족, 연결 실패, timeout, 5xx, 빈 응답, 잘못된 JSON, 스키마/필드/title/displayOrder 오류 등. 사용자 응답에는 원인 미노출.

## 실행 방법

### FastAPI (로컬)

```bash
cd ai
pip install -r requirements.txt
python -m uvicorn app.main:app --host 0.0.0.0 --port 8000
```

### Spring (로컬)

```bash
cd backend
.\gradlew.bat bootRun --args='--spring.profiles.active=local'
```

기본 AI base URL: `http://localhost:8000`  
환경변수: `FIELD_VISIT_AI_BASE_URL`

### Docker Compose (local)

`infra/docker-compose.local.yml`에 `ai` 서비스가 포함된다.

```bash
cd infra
docker compose -f docker-compose.local.yml up -d ai
```

Spring에서는 `FIELD_VISIT_AI_BASE_URL=http://ai:8000`을 사용한다.

## 테스트

```bash
# Python
cd ai
pytest

# Java AI-002 단위
cd backend
.\gradlew.bat test --tests "com.ssafy.ssabangpalbang.fieldvisit.*"
.\gradlew.bat test --tests "com.ssafy.ssabangpalbang.fieldvisit.contract.*"
.\gradlew.bat test --tests "*OpenApiDocumentationTest.ChecklistGenerate*"

# PostgreSQL 제약
.\gradlew.bat postgresTest --tests "*FieldVisitChecklistPostgresConstraintTest*"
```

실제 유료 LLM API는 자동 테스트에서 호출하지 않는다. 로컬 E2E smoke에서만
`infra/.env.local`의 GMS Key로 최소 횟수 호출한다.

## 로컬 E2E smoke 결과 (2026-07-29)

실행 환경:

- FastAPI: `http://localhost:8000` (`uvicorn app.main:app`)
- Spring: `http://localhost:8080` (profile `local`)
- Swagger UI: `http://localhost:8080/swagger-ui/index.html`
- PostgreSQL/Redis/Kafka: Docker Compose local
- Provider: `gms-gemini` + `gemini-3.5-flash`
- Fixture: `docs/review/AI-002_E2E_FIXTURE.sql`, `AI-002_E2E_FIXTURE_EXTRA.sql`

| 시나리오 | 결과 |
| --- | --- |
| FastAPI health | OK |
| FastAPI → GMS 직접 호출 | HTTP 200, items=10 |
| POST generate (study 30) | 201 `CHECKLIST_GENERATE_SUCCESS`, **isFallback=false**, checklistId=1, total=11 |
| POST 재요청 | 200 `CHECKLIST_ALREADY_EXISTS`, 동일 checklistId=1, DB 중복 없음 |
| GET checklist | 200, 동일 checklist, readOnly=false |
| recordCount | field_record 1건 삽입 후 item recordCount=1 / textCount=1 |
| FastAPI 중지 fallback (study 31) | 201 `CHECKLIST_FALLBACK_GENERATE_SUCCESS`, isFallback=true, total=10 |
| 로그 reason | `AI_CONNECTION_FAILED` (응답 body에 미노출) |
| session ENDED | 409 `FIELD_VISIT_ALREADY_ENDED` |
| participant ENDED | 409 `FIELD_PARTICIPANT_ALREADY_ENDED` + 체크리스트 전용 message |
| 비로그인 | 401 |
| ACTIVE 멤버 아님 | 403 `CHECKLIST_GENERATE_FORBIDDEN` |

DB 최종:

- checklist 2건 (AI 1 + fallback 1)
- checklist_item 11 + 10
- study A 재요청 시 checklist 행 증가 없음

## 미해결 위험

- API Key가 없으면 FastAPI Provider 호출이 실패하고 Spring이 fallback으로 응답한다(의도된 동작).
- 동시 생성 시 외부 AI가 두 번 호출될 수 있다(MVP 수용). DB UNIQUE로 최종 1건만 저장된다.
- develop의 `SttResultHandlerIntegrationTest` 기존 실패가 있으면 전체 `test` 태스크는 실패할 수 있다. AI-002 범위와 분리해 확인한다.
- `AI-002_FULL_CODE_REVIEW.md`는 외부 리뷰용으로 생성하며, 정책상 commit하지 않고 untracked로 둘 수 있다.
- 로컬 E2E fixture는 검증용이며 BE-014 대체 운영 시드가 아니다.
