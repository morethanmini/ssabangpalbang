# Agent Harness POC (S15P31F104-277)

개발용 Claude 에이전트 하네스의 효과를 **같은 과제·같은 모델·같은 채점 기준**으로 재기 위한 로컬 실험 도구다.
서비스 AI 운영 모니터링(ADMIN-002, S15P31F104-208)과는 데이터·화면·지표를 공유하지 않는다.

> **상태(2026-11-09): 실험 종료, 실험용 PoC로 유지 — 팀 기본 개발 방식으로 도입하지 않음(보류).**
> - 시범 T1(조건별 1회): Before·After 모두 숨긴 테스트 4/4, After는 모델 호출 3회로 출력 토큰 +88.84%·CLI 추정 비용 +108.91%, 준비 단계를 뺀 에이전트·검사 시간 +3.76%. 표본 1개라 "비교 불가(표본 부족)".
> - 본 실험 T5: 1회차 After가 호출당 예산 상한($1.5)에 닿아 채점 전 중단, 사전 중단 조건에 따라 나머지 실행 안 함(비교 표본 0쌍).
> - 품질·생산성 개선이 입증되지 않아 팀 전체 도입은 보류한다. 다시 검증하려면 과제 규모에 맞춘 예산과 별도 승인이 필요하다. 비용 값은 모두 CLI 추정이며 실제 청구액이 아니다.

- 운영 서버·운영 DB·GitLab·Jira에 접근하지 않는다. 실행 모드의 작업 폴더는 저장소 밖(기본 `C:/SSAFY/f104-poc-runs/`)에 `base_commit` 스냅샷(`git archive`)으로 새로 만든 저장소다. remote·팀 이력·정답 커밋이 없어 push할 곳도, 정답을 엿볼 곳도 없다.
- 에이전트·명령·git 하위 프로세스는 허용 목록 환경변수만 받는다(Jira·GitLab·DB 토큰 미전달). 하네스 쪽 git은 훅·fsmonitor를 끄고 실행한다. 에이전트 프롬프트는 stdin으로 넘겨 cmd.exe 해석을 피하고, `arms.json`에서 MCP 서버를 비우고 push·원격·웹 도구를 금지한다.
- 채점 직전에 숨긴 테스트(정답 커밋)와 빌드·테스트 설정(`protected_paths`, 시작 커밋)을 **원본 저장소에서** 복원한다. 에이전트가 바꾼 설정 파일 수는 `protected_files_restored`로 기록한다.
- `.claude/` 하네스 설정은 읽지도 바꾸지도 않는다(역할 프롬프트는 `experiment/prompts/`에 따로 둔다).
- 수집하는 값: 단계·시도 상태, 시작·종료 시각, 종료 코드, 테스트 건수, 공급자가 돌려준 토큰, Claude Code CLI 추정 비용. **프롬프트·응답·코드·환경변수·비밀값·개인정보는 저장하지 않는다**(`agentpoc/redact.py`가 저장 전에 거부).
- 측정하지 못한 값은 `null`이며 0으로 바꾸지 않는다. 비용은 항상 "추정"(CLI 단가표)이고 실제 청구액이 아니다.

## 구성

| 경로 | 역할 |
|---|---|
| `agentpoc/pipeline.py` | 단계 러너(검증·실행 모드, 명령 허용 목록·거부 목록, 자동 재시도 상한 2, 실패 단계 재개, 숨긴 채점 테스트) |
| `agentpoc/history.py` | 기존 하네스 기록 수집: Claude 세션 기록(토큰 실측, 응답당 1회), `cost-state`(CLI 추정 비용), merge-gate 파일(플래그만) |
| `agentpoc/metrics.py` | 저장소 → Prometheus `/metrics`(라벨은 arm·phase·status·task_id·purpose·model·harness_version·kind와 운영 이력의 day만. run_id·실행 날짜는 라벨로 두지 않음) |
| `agentpoc/otlp.py` | 실행 1건 = trace 1개, 단계 시도 = span(OTLP/HTTP JSON, 127.0.0.1만) |
| `agentpoc/compare.py` | Before/After 표(품질 우선 판정, 표본 부족·모델 혼재·After 하네스 버전 혼재 시 "비교 불가") |
| `agentpoc/panel.py`·`panel.html` | 개발팀 전용 컨트롤 패널(127.0.0.1) |
| `experiment/` | 과제 카탈로그·조건 설정·역할 프롬프트·실험 규약 |
| `observability/` | OTel Collector·Prometheus·Tempo·Grafana compose(포트는 모두 127.0.0.1), 대시보드 3종 |

## 실행 (Windows, `tools/agent-poc`에서)

```bash
python -X utf8 -m unittest discover -s tests -t .
python -X utf8 -m agentpoc import-history
python -X utf8 -m agentpoc run T1-be-nearby-broker --arm after --mode verify
python -X utf8 -m agentpoc serve-panel
python -X utf8 -m agentpoc compare
```

- `import-history`는 `~/.claude/projects/C--SSAFY-S15P31F104`와 `privateDocs/dev-loop/*/merge-gate.json`을 읽기만 한다. 결과는 `data/`(git 제외)에 쓴다.
- 실행 모드(`--mode execute`)는 복제본을 만들고 명령을 실제로 돌린다. 에이전트 단계는 `--allow-llm`이 없으면 `BLOCKED(LLM_NOT_APPROVED)`로 남는다. **`--allow-llm`은 실제 LLM 호출(구독 사용량 소모)이므로 사용자 승인 뒤에만 쓴다.** 러너는 호출 전 `claude auth status`로 claude.ai 구독 로그인(`authMethod=claude.ai`, `apiProvider=firstParty`)인지 확인하고, API 키·apiKeyHelper·게이트웨이·클라우드 제공자 설정이 있으면 `BLOCKED(AUTH_*)`로 멈춘다. `ANTHROPIC_API_KEY`는 에이전트 프로세스에 넘기지 않는다. 저장된 로그인의 갱신 토큰 만료도 파일 필드로 확인한다(`auth status`는 만료된 로그인도 `loggedIn=true`로 보고함). 에이전트 호출이 실패하면 채점하지 않고 즉시 멈춘다. 인증 문제로 멈춘 실행은 `ENV_ERROR`(환경·인증 문제)로 기록돼 비교표에서 빠지고 이어서 실행(resume)할 수 없다. 오류로 끝난 호출의 0 토큰은 측정값이 아니므로 미측정으로 남긴다.
- 비용 안전장치(`run`):
  - `--budget-per-call <USD>`: 호출당 Claude Code `--max-budget-usd`를 덮어쓴다.
  - `--run-budget-usd <USD>`: 에이전트 호출 **전에** "누적 추정 비용 + 호출당 상한"이 넘으면 호출하지 않는다(`RUN_BUDGET_REACHED`). 비용 값이 빠진 호출이 있으면 멈추고(`BUDGET_UNKNOWN_COST`), 호출당 상한이 없으면 시작하지 않는다(`NO_PER_CALL_CAP`).
  - `--max-attempts 1`: 자동 재시도를 끈다.
  - `--experiment pilot-001`: 시범을 본 실험과 섞이지 않게 실험 ID를 따로 둔다.
- 실행 목적(`purpose`): `experiment`만 Before/After 표본이다. `scoring-check`는 LLM 없이 채점 경로만 확인한 실행이며, 에이전트 단계가 `SKIPPED`로 남고 비교표에서 빠진다. 검증 모드(`mode=verify`)는 명령을 실행하지 않는 정의 점검이다.
- 패널 ↔ Grafana: 실행마다 `trace_id = sha256(run_id)` 앞 32자다. 패널 상세의 "trace 보기"가 같은 trace를 Grafana(Tempo)에서 연다. Grafana의 루트 span 속성 `agentpoc.run_id`로 `http://127.0.0.1:8765/#run=<run_id>`를 열면 같은 실행이 선택된다.
- 관측 스택: `observability/.env.example`을 `.env`로 복사해 로컬 전용 비밀번호를 넣고 `docker compose -f observability/docker-compose.yml --env-file observability/.env up -d`. 이미지는 2026-11-02 승인 뒤 이 PC에 받아 두었으므로 다시 띄울 때는 `--pull never`로 추가 다운로드를 막는다. 대시보드 JSON은 `python observability/build_dashboards.py`로 다시 만든다.
- 대시보드 필터: 모든 실행 패널은 `실험` 변수로 걸러진다. Before/After 화면은 `하네스 버전`(실행 시점 `.claude` 마지막 커밋 해시의 앞 7자리. 실행 기록에는 전체 해시를 저장하고, git 짧은 해시로 남은 이전 기록도 같은 7자리로 묶는다)·`모델` 변수가 있고, 채점 경로 검증(`purpose=scoring-check`)은 빼고 실험 실행만 센다.
- 기간 비교: 실행 날짜를 라벨로 두지 않고 Grafana 시간 범위를 쓴다. "선택 기간" 패널은 범위 시작 전 30일(Prometheus 보존 기간) 안의 마지막 값과 현재 값의 차이로, 그 기간에 Prometheus가 처음 수집한 실행만 센다. 관측 스택이 꺼져 있던 동안 기록된 실행은 다시 켠 뒤 처음 수집한 시각에 잡히고, 스택을 다시 켜도 이미 수집한 실행을 다시 세지 않는다. 지표 라벨이 바뀐 직후(예: 라벨 추가 배포)에는 기존 실행이 새 시계열로 한 번 다시 잡힌다.
- 사람 개입 횟수: 블라인드 채점 때 `blind-score <code> --human-interventions K`(또는 패널 채점 `human_interventions`)로 0 이상의 정수를 기록한다. 기록하지 않은 실행은 0이 아니라 미측정이고, Grafana 평균의 분모에서도 빠진다.

## 역할 표시

| 단계 | 구현 | 비고 |
|---|---|---|
| Orchestrator | 있음 | POC 러너가 단계 순서·재시도 상한을 결정(결정적) |
| Impact | 있음 | 영향 조사 역할 프롬프트(`f104-impact-investigator`와 같은 책임) |
| BE Agent / FE Agent | **미구현** | `.claude/agents`에 독립 BE·FE 에이전트가 없다. 성공으로 세지 않는다 |
| Implement | 있음 | 주 세션 1개가 BE·FE를 모두 구현 |
| Lint/Tests | 있음 | 과제별 허용 명령(Gradle·vitest·pytest) |
| CodeChecker | 있음 | 리뷰 역할 프롬프트, 마지막 줄 `BLOCKING=<n>`만 기록 |
| Gate | 있음 | 테스트 통과 + 차단 지적 0 + 가드 거부 0 |
| Evaluation | 있음 | 원래 MR의 테스트를 실행 직전에 복원해 채점(두 조건 공통, 작업 시간에서 제외) |

## 내부 API (개발팀 전용, 127.0.0.1)

공개 서비스 API(`docs/API.md`)와 무관한 로컬 도구 API다. 서버는 127.0.0.1에만 바인딩하고 `Host`가 루프백이 아니면 403이다.
POST는 페이지에 심긴 프로세스별 토큰(`X-AgentPoc-Token`)이 필요하다. push·병합·배포·DB·reset·작업 폴더 삭제 엔드포인트는 없다.

| Method | Path | 설명 | 실패 |
|---|---|---|---|
| GET | `/api/config` | 모드(검증·실행 허용 여부), LLM 허용 여부, 조건별 역할(구현 여부), Grafana 링크 | — |
| GET | `/api/tasks` | 과제 id·제목·영역·난이도·상태·원본 MR | — |
| GET | `/api/runs` | 실행 목록(id·과제·조건·모드·상태·시간·trace_id·가드 거부 수) | — |
| GET | `/api/runs/{runId}` | 실행 상세(단계별 시도, 토큰·비용·테스트·원인 코드) | 404 `RUN_NOT_FOUND` |
| POST | `/api/runs` | `{task_id, arm: before\|after, mode: verify\|execute}`. 검증 모드는 201과 결과, 실행 모드는 202 | 400 `INVALID_TASK_OR_ARM`, 403 `MODE_NOT_ALLOWED`, 409 `RUN_IN_PROGRESS` |
| POST | `/api/runs/{runId}/resume` | 실행 모드에서 실패·차단 단계부터 새 복제본으로 재개(단계당 최대 3회 시도) | 404 `RUN_NOT_FOUND`, 403 `MODE_NOT_ALLOWED`, 409 `RUN_IN_PROGRESS`·`RETRY_LIMIT`·`NOTHING_TO_RESUME`·`RESUME_ONLY_EXECUTE_MODE` |
| POST | `/api/runs/{runId}/evaluation` | 사람 블라인드 채점 `{human_minutes, human_interventions, ac_met, ac_total, regressions}`. 각 값은 생략하거나 0~100000의 유한한 숫자(불리언 불가), `human_interventions`는 정수. 기록에는 실행의 실험 ID·조건이 함께 남는다 | 404 `RUN_NOT_FOUND`, 400 `INVALID_HUMAN_MINUTES`·`INVALID_HUMAN_INTERVENTIONS`·`INVALID_AC_MET`·`INVALID_AC_TOTAL`·`INVALID_REGRESSIONS`·`AC_MET_GT_TOTAL` |
| GET | `/api/compare` | Before/After 표(JSON + markdown) | — |

공통: 토큰 누락·불일치 403 `TOKEN_REQUIRED`, 루프백이 아닌 Host 403 `HOST_NOT_ALLOWED`, `Content-Length`가 음수이거나 10KB 초과·JSON 오류·객체가 아닌 본문 400 `INVALID_BODY`, 텍스트로 보이는 값 400 `UNSAFE_VALUE`, 형식이 다른 `runId`(예: `a1102115652-6672ea`가 아닌 값) 404 `RUN_NOT_FOUND`, 정의되지 않은 경로 404 `NOT_FOUND`. GET 응답의 실행 상세에는 작업 폴더의 로컬 절대 경로(`workspace`)가 들어 있으므로 이 패널을 외부에 노출하지 않는다.

## 한계(현재)

- 실험 과제 6건 중 T1만 명세가 고정됐다(`SPEC_FROZEN_V1`). 나머지는 `DRAFT_SPEC_PENDING`이며 `spec_text`를 고정하기 전에는 실행 모드에서 막힌다.
- Claude Code 2.1.283 도움말로 `--strict-mcp-config`·`--mcp-config`·`--allowedTools`·`--disallowedTools`·`--max-budget-usd`·`--permission-mode`가 있는 것은 확인했다(`--setting-sources`·`--max-turns`는 없어 쓰지 않음). 실제 실행에서 이 제한이 지켜지는지, 복제본마다 `npm ci`·AI 가상환경 준비 시간 분리는 **NOT_VERIFIED**다.
- 단계 명령의 출력은 실행 폴더 `logs/<단계>-<시도>.log`에만 남는다(저장 기록·지표·trace에는 종료 코드와 건수만).
- 하네스 운영 이력의 `checkout_branch_key`는 세션이 시작된 폴더의 브랜치다. 예약 회차가 메인 폴더에서 돌기 때문에 실제 작업 이슈와 다를 수 있다.
- 남은 위험(2026-11-02 보안 리뷰 반영 후): 테스트 건수는 도구가 출력한 요약 줄을 믿는다(숨긴 테스트·설정 파일은 복원하지만 다른 소스는 에이전트 소유). `HOME`·`USERPROFILE`·`APPDATA`는 Gradle·npm·Claude 인증에 필요해 넘기므로, 에이전트가 고친 빌드 스크립트가 사용자 홈의 파일을 읽을 수 있다. 실험 PC의 홈에 팀 자격증명을 두지 않거나 별도 Windows 계정에서 실행하는 것을 권장한다. 원문 차단은 휴리스틱(160자 이하 한 줄은 키·연락처 형식이 아니면 허용)이다.
