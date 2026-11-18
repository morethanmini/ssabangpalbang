# FE-014 챗봇 신고 모델 추적

- Jira: S15P31F104-120 (FE-014), 연계 S15P31F104-206 (AI-017)
- 기준: 신고 화면·신고 API는 기존 develop 구현을 사용한다. 이 문서는 남은 생성 버전 추적의 계약·검증 범위다.
- 완료 판정: 개발·검증 결과를 아래에 기록한다. 운영 완료는 MR 머지 후 V90 및 Backend → AI 배포와 실제 신규 답변 신고의 관리자 조회 확인으로 구분한다. 지라 상태를 자동 변경하지 않는다.

## 저장 경로

1. AI 제공사 응답에서 파싱한 JSON과 호출별 생성 정보를 함께 반환한다. 공유 provider 객체의 마지막 응답 변수에 저장하지 않아 동시 생성끼리 섞이지 않는다.
2. 최종 채택한 답변에 해당하는 `generation`만 FastAPI가 반환한다. 두 번째 생성이 실패하거나 버려지면 첫 번째 답변의 생성 정보를 유지한다.
3. Backend는 답변 본문과 생성 JSON을 같은 트랜잭션으로 저장한다.
4. 앱은 기존처럼 답변 ID만 신고 대상으로 보낸다. 모델 정보는 회원 입력을 신뢰하지 않고 서버 메시지에서 읽는다.
5. 최초 신고 접수 시 본문 사본과 생성 사본을 보존한다. 재신고로 사유·설명을 바꿔도 생성 사본은 변하지 않는다.
6. 관리자 AI_OPS 신고 상세의 `reports[].generation`으로 추적한다. 다른 권한·회원 API에 새 열람 경로를 열지 않으며 기존 상세 열람 감사 기록을 사용한다.

## 생성 정보 계약

| 필드 | 의미 |
| --- | --- |
| `mode` | `LLM`: 모델 답변, `TRANSACTION`: 실거래 SQL 기반 답변, `STATIC`: 근거 부족 고정 안내 |
| `provider` | 실제 호출 어댑터(`gms-gemini`, `openai-compatible`, `anthropic-messages`) |
| `modelName` | 해당 호출에 요청한 모델명/별칭 |
| `modelVersion` | 제공사 응답의 모델 식별값. Gemini는 바깥 응답 `modelVersion`, OpenAI 호환·Anthropic은 바깥 응답 `model`에서 읽음. 없거나 형식이 잘못됐으면 null |
| `promptVersion` | `sha256-` + `chatbot_prompt.py` 배포 소스 바이트의 SHA-256. 실제 배포된 프롬프트·렌더링 규칙을 식별하며 사용자 질문·근거는 저장하지 않음 |

모델 미사용 답변은 `mode`만 기록하고 나머지 필드를 null로 둔다. 추적을 시작하기 전의 답변·신고와 구버전 AI 응답은 전체 생성 정보가 null이며 현재 설정으로 보정하지 않는다. 제공사가 버전을 돌려주지 않았다면 정확한 내부 모델 스냅샷까지 알 수 있다고 주장하지 않는다.

원본 모델 응답 JSON의 임의 필드는 생성 정보로 신뢰하지 않는다. 모델에 요청하는 답변 스키마에는 생성 정보가 없고, 제공사 통신 어댑터와 서버가 따로 만든다. 키·토큰·endpoint·질문·전체 프롬프트·다른 대화 내역은 생성 메타데이터에 넣지 않는다.

제공사 필드 근거: [Gemini GenerateContentResponse](https://ai.google.dev/api/generate-content#v1beta.GenerateContentResponse), [OpenAI Chat Completions](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create). 응답값을 보존하는 것이며 별칭의 불변성을 보장하는 계약이 아니다.

## 호환·배포

- V90은 `chatbot_message.generation_json`, `content_report.generation_snapshot_json`의 nullable JSONB 열 두 개를 추가한다. 과거 데이터 backfill이나 기존 migration 수정은 없다.
- Backend는 선택 필드 `generation`이 없는 구버전 AI 응답을 허용한다. 회원 앱의 신고 요청·응답은 변경하지 않는다.
- 배포 순서: V90 포함 Backend → AI. 구버전 Backend가 새 AI 응답을 먼저 받으면 정보를 버릴 수 있으므로 소비자를 먼저 배포한다.
- 머지 직전 최신 develop의 마이그레이션 번호 충돌을 다시 확인한다. 공용 챗봇 생성·신고 저장 경로는 Dani/Backend 담당 리뷰가 필요하다.
- 문서화한 관리자 API에 생성 정보가 추가되며 별도 관리자 화면 UI 추가는 이 변경의 범위가 아니다.

## 검증

- 신규 AI 검사: 요청 별칭과 응답 버전 구분, 버전 누락·잘못된 형식, 동시 호출 격리, 첫/두 번째 생성 중 최종 채택한 답변과의 일치, 고정 안내·실거래의 모델 미사용, 과거 응답 호환, 프롬프트 소스 해시 일치.
- 공유 JSON fixture를 Python과 Java에서 읽고 두 fixture 사본이 바이트 단위로 같은지 검사한다.
- PostgreSQL: V90 포함 전체 migration을 적용하고 실제 `ChatbotAnswerWriter` 저장 → 신고 서비스 → 관리자 조회를 실행한다. 원본 생성 정보 변경·재신고·원본 삭제 뒤에도 최초 신고의 버전이 유지되는지 확인한다. 과거 답변 null과 미완료 답변 신고 거절도 확인한다.
- 실서비스 모델 호출·운영 배포는 이 로컬 검증과 구분한다. 실제 GMS가 모델 버전을 누락할 수 있으며 이때 요청 모델명만 알고 응답 버전은 null이다.

확인 결과(2026-10-30): 관련 AI 회귀 검사 224개 통과, PostgreSQL 통합 검사 13개 통과. Backend 전체 기본 검사 3,706개 중 3,669개 통과·37개 건너뜀, 실패·오류 0개. `git diff --check`도 통과했다. 이번 구현은 AI-017 전체 완료를 뜻하지 않는다.

- 2026-10-30: develop에서 221의 `V88__create_residence_evidence_file.sql`과 버전이 겹쳐(221이 먼저 머지) Flyway가 기동하지 않아 이 마이그레이션을 `V90__add_chatbot_generation_trace.sql`로 바꿨다(V89는 236). SQL 내용은 그대로다.
