# 자동 트리거 정책 검증 — 2026-11-05

## 승인·범위

- S15P31F104-280 / !206, 기존 브랜치 `codex/S15P31F104-280-flyway-premerge-guard`, base `268d8a68` 재사용. Jira In Progress 확인. 새 착수 커밋/푸시·업무/SP 중복 없음.
- 사용자 승인: V76/V97처럼 자동 검증 가능한 트리거는 개별 사람의 해시 승인 없이 통과. 임의 함수/위험 SQL·기존 이력 보호는 유지. MR/CD 둘 다 코드로 구현하며 live 반영은 별도.
- 운영 서버·기존 DB/컨테이너·Jenkins·권한·토큰·H1/!200·MR 병합·SQL 바이트를 변경하지 않았다. 이번 검증은 로컬 코드 검증이며 현재 서버 정책을 바꾼 증거가 아니다.

## RED → GREEN

| 범위 | 관측 |
| --- | --- |
| 자동 정책·원본 V76/V97·위험 본문 | 기존 구현에서 40 failed / 31 passed. 새 MR 파서 첫 단계 51 passed |
| MR/CD 차등·기존 보호 | 212 passed / 전용 fixture 옵션 1 skipped. full 환경에서 이후 옵션도 실행 |
| 리터럴만 남은 일반 SQL | CD가 빈 파일로 오인하는 1건 RED → 토큰 검사로 수정 |
| 독립 리뷰: schema 연결 | qualified/unqualified 혼용 2건 RED → 정확한 이름 보존·참조 일치 검사 |
| 독립 리뷰: 카탈로그 | 실제 bootstrap 조기 차단·정확한 응답 검증 RED → read-only catalog gate 추가 |
| 독립 리뷰: 운영 패키지 | 실제 PrintOnly payload에 새 모듈 누락 RED → 모듈 포함 및 staged patcher --help 시작 GREEN |
| 리뷰 보완 관련 | 96 passed (1.58s), 실패/skip 없음 |

첫 전체 격리 Linux 실행: infra/CD **317 passed (313.00s)** + 백업/복원 unittest **24 passed**. 이후 독립 리뷰 보완이 있어 최종 전체 실행 결과는 아래에 별도로 기록한다.

## 실제 PostgreSQL·패키지 검증

- `ops/tests/Test-AutomaticTriggerCatalog.ps1 -Python <local-python>`: 캐시된 PostgreSQL17.11, `--pull=never`, 네트워크/포트 없음, 전용 tmpfs, 새 합성 DB만 사용. 다른 DB·볼륨을 읽지 않았으며 자기 컨테이너만 제거했다.
- pg_catalog 밖의 실제 `to_jsonb(evidence)` 오버로드·관련 사용자 연산자·행→JSON cast·사용자 enum 컬럼을 차단. 카탈로그 조사 중 합성 proof_log에 행이 생기지 않음을 확인했다.
- 실제 함수/trigger가 없으면 후속 binding 검사 실패, 올바른 연결은 PASS, SECURITY DEFINER 변경은 실패.
- V76·V97 원본 SQL을 각각 단순 선행 테이블이 있는 합성 DB에 **변경 없이 적용**하고 적용 전 catalog 및 적용 후 tgfoid/타입 검사를 PASS했다. 실제 운영/Flyway 전체 배포 검증으로 표현하지 않는다.
- `ops/tests/Test-AutomaticTriggerPackage.ps1 -Python <local-python>`: 실제 wrapper PrintOnly 결과에서 public source3개를 복원해 `python -I <staged-patcher> --help` 성공. SSH/서버 patch는 실행하지 않았다.

## 독립 리뷰·판단

- Important3건: runtime overload/캐스트·연산자 dispatch, 이름 정규화로 인한 다른 함수 연결, 운영 transport의 새 모듈 누락. 모두 위 재현과 검증으로 보완했다. 정적 구문 통과만으로 runtime purity를 주장하지 않는다.
- production catalog/roles/search_path와 live 악용 여부: 조사하지 않음. CD는 표준 카탈로그·public 생성 schema·불확실한 확장 실패 조건을 실제 적용 환경에서 자동 확인해야 한다. 기존 설정이나 과거 PASS를 그 증거로 대신하지 않는다.
- live 설치/H1: 미수행·미해결 유지. 새 모듈5개와 bootstrap/digest 및 CD v5가 함께 설치돼야 하며 개별 해시 승인 제거만 먼저 적용하지 않는다.
- 모든 허용 본문의 PostgreSQL/사업 규칙 정확성: 범용 PLpgSQL 증명기가 아님. 원본 두 예시는 합성 DB 적용 성공을 확인했고 실제 운영 데이터의 Flyway/격리 복원/보존 검증은 계속 필요하다.
- 기존 일반 additive CHECK/default의 전체 보안 감사는 이번 변경 범위가 아니다. 신규 자동 트리거에 필요한 관련 catalog 검사만 추가했으며 전체 DB/악의적인 superuser·원자적 동시 DDL 방어를 주장하지 않는다.
- 리뷰어는 전체 CD/백업 회귀를 재실행하지 않았으므로 최종 실행 증거는 주 실행자의 로그로 확인한다. 리뷰 중 잘못 지정한 이미지 태그가 일부 다운로드를 시작했지만 중단했고 그 컨테이너는 생성되지 않았다. 후속 재현은 캐시된17.11·pull금지 환경만 사용했다.

## 최종 전체 검증

- 독립 리뷰 보완을 포함한 최종 현재 소스: 격리 Linux `pytest infra/cd -q` **326 passed (261.34s), fail/skip 0**, 백업 복원 `unittest` **24 passed (0.699s)**. 합계 **350건**.
- 최종 두 PowerShell 도구를 외부 Python 경로 인자로 다시 실행해 `AUTOMATIC_TRIGGER_PACKAGE=PASS`, `AUTOMATIC_TRIGGER_CATALOG_POSTGRES=PASS` 및 원본 V76/V97 적용 전·후 PASS를 확인했다.
- `git diff --check` 통과. migration 경로 diff 없음. 운영 설치·배포·Jenkins pin 교체·원격 완료 코드 push·MR 병합·Done 처리 없음.
- 로그: 자료 작업 트리의 `tmp-auto-trigger-final.log` 및 관련 RED/GREEN 로그. 테스트 helper는 기존 fixture 소스만 읽고 신규 컨테이너 내부에서 실행했다. 실제 운영 환경 검사/설치 증거와 혼동하지 않는다.

## 최신 develop 통합·푸시 전 재검증

- 사용자 푸시 요청에 따라 최신 확인된 `origin/develop` `14242ce2b700004b096ba0eb9b4ca590a2cec7ed`를 정상 merge한 코드 기준 `5bcb8268`에서 재검증했다. 충돌·rebase·force push 없이 팀 변경을 보존했고, target 대비 migration 경로 diff는 없다(V100 포함).
- 격리 Linux `pytest infra/cd -q`: **326 passed (235.54s), fail/skip 0**. 로그 `tmp-auto-trigger-prepush.log`.
- 최신 develop에 추가된 로그 개인정보 검사를 포함한 `unittest discover -s infra/scripts/tests -p test_*.py`: **30 passed (34.123s)**. 합계 **356건**. 최초 실행은 앱 소스 mount 누락으로 stale allowlist 1건이 실패했고, backend Java·AI 소스를 읽기 전용 mount한 동일 테스트 재실행에서 통과했다. 검사/allowlist 자체는 수정하지 않았다. 로그 `tmp-auto-trigger-prepush-scripts.log`.
- 실제 wrapper 패키지와 합성 PostgreSQL 검사를 다시 실행해 `AUTOMATIC_TRIGGER_PACKAGE=PASS`, 원본 V76/V97 `ORIGINAL_MIGRATION_AUTOMATIC=PASS`, `AUTOMATIC_TRIGGER_CATALOG_POSTGRES=PASS`를 확인했다. 운영 DB·서버에 적용하지 않았다.
- `git diff --check` 통과. 이 문서 갱신 후 기존 !206 브랜치에 정상 push할 예정이며, 원격 HEAD/CI 확인 결과는 MR에 별도로 남긴다. 로컬 테스트를 원격 CI 성공으로 표현하지 않는다.
- **병합 보류 조건 유지:** !200에서 담당자가 H1 연계(동일 source SHA·pipeline의 유효하고 최신인 `flyway-guard` 성공만 허용)를 구현하고 누락/실패/대기/소스·pipeline 변경/오래된 PASS 시나리오를 검증한 뒤 재리뷰가 필요하다. !200의 선행 병합 자체가 필수라는 뜻은 아니며, !206만 green인 상태도 H1 해소 증거가 아니다. 개별 SQL 해시 승인 제거는 MR 리뷰 승인 제거가 아니다.
