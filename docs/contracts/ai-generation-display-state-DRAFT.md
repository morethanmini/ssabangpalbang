# AI 생성 표시 상태 계약 (DRAFT)

> **상태: DRAFT — 확정 계약이 아닙니다.** 리포트·체크리스트·챗봇 응답에 이 상태를 붙이는 연결과 FE 표시 문구는 해당 응답의 담당자와 FE 담당자(박효정, FE-013·014)가 확인한 뒤에 확정합니다. `docs/API.md`는 바꾸지 않았습니다.
> 작성: 윤다인(S15P31F104-121, AI-014 1단계), 2026-10-26. 근거: Jira 121 본문, ADMIN-002 A0·B1 실행 기록(`ai_execution_run`).

## 1. 목적

AI가 만든 결과와 기본 양식으로 제공된 결과를 사용자가 구분해서 볼 수 있게, **실행 기록이 보장하는 사실만** 표시 상태로 바꾸는 규칙입니다. 기록이 없거나 서로 맞지 않으면 추측하지 않고 `UNKNOWN`("이력 확인 불가")으로 둡니다.

구현(1단계): `AiGenerationDisplay.of(...)`(`backend/.../aiexecution`) — 순수 판정 함수와 단위 테스트까지입니다. **아직 어떤 API 응답에도 연결되어 있지 않습니다.**

## 2. 표시 상태 `AiGenerationDisplayState`

| 상태 | 사용자 문구(안, FE 확정 전) | 판정 조건(Run 기준) |
| --- | --- | --- |
| `AI_GENERATED` | AI로 생성됨 | `status=SUCCEEDED`, `fallback_tier=NONE`, `result_adopted=true`, 재사용 아님 |
| `DEFAULT_FORM` | 기본 양식으로 제공됨 | `status=SUCCEEDED`, `fallback_tier ∈ {CATALOG, HARDCODED, DETERMINISTIC}`, 재사용 아님 |
| `REUSED` | 이전에 만든 결과를 보여 드려요 | `status=SUCCEEDED`, `reuse_type ∈ {EXISTING_RESULT, CONCURRENT_RESULT}` |
| `FAILED` | 생성에 실패했어요 | `status=FAILED` |
| `IN_PROGRESS` | (진행 상태, 표시 문구 없음) | `status ∈ {PENDING, IN_PROGRESS}`이고 최근에 갱신된 실행 |
| `UNKNOWN` | 이력을 확인할 수 없어요 | Run 없음, 오래 열려 결과 unknown(`record_state=INCOMPLETE`), 모르는 값, 필수 필드 누락·모순 |

## 3. AI 호출 공개 `AiCallDisclosure` (상태와 별도 축)

`ai_called`가 true → `CALLED`, false → `NOT_CALLED`, 기록 없음·재사용·`INCOMPLETE` → `UNKNOWN`.
**AI를 호출한 뒤 결과를 쓰지 않은 기본 양식(`DEFAULT_FORM` + `CALLED`)을 "AI 미호출/무료"로 표시하지 않습니다**(호출비가 발생할 수 있음, Jira 처리 조건). 성공 상태는 품질·사실을 보증하지 않습니다.

## 4. 원칙

- 개인정보·프롬프트·모델 비밀값은 상태에 넣지 않습니다(코드·불리언만 사용).
- 과거 데이터에 기록이 없으면 `UNKNOWN`입니다. 새 값(알 수 없는 폴백 단계 등)이 생겨도 `UNKNOWN`으로 안전하게 처리됩니다.
- 재사용(`REUSED`)은 원래 결과가 AI였는지 이 Run만으로 알 수 없어 호출 여부를 단정하지 않습니다.

## 5. 미정 (팀 합의 필요 — 이 문서는 확정하지 않음)

1. **「일부 기본 항목 적용」(부분 폴백)**: 현재 실행 기록에는 "일부 항목만 기본값"을 구분하는 필드가 없어 판정하지 않습니다. 필요하면 A0 기록에 필드를 추가해야 하며 DB 변경 합의가 필요합니다.
2. 생성 실패 뒤 **재시도·재생성 버튼 노출 조건**과 재시도 횟수·비용 상한(Jira 121 미정 정책).
3. 이 상태를 붙일 **응답 위치**: 리포트 상세·체크리스트 응답·챗봇 메시지(각 응답 담당자 확인).
4. 사용자 문구 최종안과 "성공 ≠ 품질 보증" 안내 위치(FE).
5. 유해 출력 신고(FE-013·014)·필터 개선·재생성 시 사용자 편집 보호와의 연결.

## 6. 일정·후속

- 선행 ADMIN-002(208): 기록·조회 병합 완료. FE-013·014는 진행 중이며 이 1단계와 무관하게 진행됩니다.
- 2단계: §5의 합의 후 응답 연결과 통합 검증. 그 전에는 121을 완료로 처리하지 않습니다.
