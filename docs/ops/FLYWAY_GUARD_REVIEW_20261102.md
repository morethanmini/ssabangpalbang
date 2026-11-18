# MR !206 검토 대응·운영 인계 (S15P31F104-280)

이 문서는 검토 대응과 운영 절차이며 배포 승인서가 아니다. 신규 로컬 보완 코드는 기존 live release와 구분한다. 토큰·SQL 본문·운영 환경변수는 기록하지 않는다.

## 1. H1: 278 연동 — 병합 전 미해결 조건

윤다인 담당 OPS-CICD-003/278의 전체 MR CI와 연계한다. 280에서 278 브랜치를 임의 수정하거나 담당자를 바꾸지 않는다. [기존 검토 스레드 요청](https://lab.ssafy.com/s15-final/S15P31F104/-/merge_requests/206#note_2974053)에 아래 계약을 남겼으며, **요청 전달은 구현 완료가 아니다**.

- 전체 CI 성공 직전 동일한 MR source SHA·ref·현재 head pipeline의 `flyway-guard` 성공을 확인. guard 작성자는 F104 전용 봇 id33948이어야 한다.
- 누락·pending/running·failed/canceled/skipped, 다른 source/ref/pipeline/작성자, API 오류는 전체 CI 성공으로 변환하지 않는다. 전체 CI status 기록도 검증한 pipeline id를 고정한다.
- 과거 PASS 존재만으로 정상 가동을 판정하지 않는다. 마지막에 보호된 가드를 직접 재평가하거나 신뢰 가능한 최근 실제 검증/worker·export 신선도를 함께 확인하는 구현이 필요하다. 공개 status 생성 시각은 heartbeat가 아니다.
- 전체 CI만 성공/guard 누락, 실패·대기 guard, source/pipeline/target 변경, exporter 중단, worker 중단 뒤 잔류 PASS 시나리오를 각각 검증하고 source·pipeline·가드 버전·결과를 남긴다. 담당 구현과 시나리오 증거를 확인하기 전 H1을 resolve하지 않는다.

## 2. 감시 기준과 현재 한계

권장 운영 담당: 인프라 윤다인, 280 코드·연동 확인 박재명. 실제 알림 수신자와 자동 경보 임계치는 팀 확인 필요. 이번 변경으로 별도 alert/권한/노드를 생성하지 않는다.

| 확인 대상 | 읽기 전용 확인과 판정 |
| --- | --- |
| Export | timer/service 최근 실행, 보호된 snapshot의 생성 시각·error·digest 확인. 90초 초과/미래 5초 초과/읽기 오류는 unhealthy. 파일 mtime만으로 승인 유효성 판단 금지 |
| Worker | 마지막 빌드 시작·종료 시각, queue 대기, stage 실행과 각 MR의 구조화된 결과 확인. `SUCCESS`만 찾지 않음: SQL 정책 차단만 있어도 잡은 `FAILURE`로 끝나는 것이 정상 |
| 실제 검사 완료 | 현재 open MR 수와 각 MR의 검사한 source/target·결과 행을 대조. API/로컬 읽기 error, checkout 실패·timeout·queue 정체는 정상 완료로 간주하지 않음. 전용 completed-poll metric은 아직 없음 |
| Liveness | 1분 polling/4분 timeout을 기준으로 2분 이상 새 시작이 없거나 4분 넘게 미종료/queue이면 우선 조사하는 권장 기준. 허용 공백·실제 자동 경보는 별도 확정 필요 |
| GitLab | 현재 SHA/ref/pipeline/작성자와 판정 확인. 이미 기록된 PASS는 worker 중단 시 자동 만료되지 않음 |
| 자원 | 현재 Jenkins executor2, `agent any`. 278 장시간 빌드와 guard queue 경합 확인. 전용 label/노드/용량 예약은 별도 운영 결정 |

MR 소스를 checkout하여 실행하는 전체 CI와 API 토큰을 쓰는 guard가 같은 노드를 공유할 때 OS/process 격리까지 보장한다고 주장하지 않는다. credential masking도 악성 코드로부터의 격리를 보장하지 않는다.

## 3. 장애·복구·버전 롤백

1. 새 MR 병합을 보류하고 source SHA·head pipeline·target SHA·신뢰 release SHA·마지막 실제 검사 시각과 **정제된 오류 코드만** Jira280에 기록한다. 과거 PASS로 대신 병합하지 않는다.
2. 읽기 전용으로 exporter/service·snapshot 신선도, Jenkins queue/worker 완료, 토큰 유효기간/권한과 GitLab API 연결을 확인한다. 토큰 원문·인증 헤더·API 오류 본문·환경변수 전체를 출력하지 않는다.
3. 코드/설정 복구가 필요하면 별도 승인 후 **신규 guard 잡과 신규 export timer만** 중지한다. `F104-backend-ci`, 278 앱 CI, 운영 CD timer/worker, 앱·DB 컨테이너는 이 절차의 중지 대상이 아니다. 기존 설정과 검토한 release SHA를 비밀값 없이 기록한다.
4. 새 root-owned source-only release를 별도 SHA 경로에 설치하고 `/`부터의 소유권·쓰기 비트·링크·`__pycache__` 부재를 확인한다. 기존 release를 덮어쓰지 않는다. 신뢰된 inline 잡의 고정 SHA만 바꾼다. MR/작업 폴더의 Jenkinsfile을 로드하지 않는다.
5. 잘못된 guard 버전이면 이전 **검토된 보호 release와 잡 pin**으로 롤백한다. SQL·Flyway 이력·검토 해시를 임의 수정하거나 `repair`하지 않는다. 새 버전 고유 테스트가 이전 버전에 없는 경우 그 한계를 기록한다.
6. export 정상화→수동 guard 1회→정상/정책 차단 MR 및 H1 시나리오 확인→polling 재개 순으로 진행한다. 기존 실패를 success로 수동 덮어쓰지 않는다. live 적용과 코드 테스트 증거를 구분한다.

### 비상 우회는 자동 복구가 아님

worker 장애 때 자동 fail-open 금지. `Pipelines must succeed`를 끄면 F104의 **모든** 관련 MR 보호가 약해진다. 반드시 사용자의 별도 승인을 받고 F104에만 제한하여 원래 설정·사유·담당자·기한·영향 MR을 기록한다. 복구 후 원래 설정을 즉시 복원하고 누락/실패 검사가 병합을 막는지 다시 확인한다. 이 문서는 우회를 승인하거나 실제로 실행하지 않는다.

## 4. 토큰·검토 승인 관리

- 현재 프로젝트 한정 Developer `api` 토큰은 2026-12-02 만료. Jenkins id `f104-gitlab-migration-status`. 토큰/credential 원문은 티켓·문서·스크립트·로그로 복사하지 않는다.
- 만료 전 인프라 담당자가 같은 프로젝트·최소 허용 권한·기간의 교체 승인을 받아 발급→Jenkins 비밀 저장소 직접 교체→봇 id 갱신 시 278 계약도 수정→PASS/FAIL 실검증→이전 토큰 폐기 순으로 진행한다. 교체 자체와 기존 토큰 폐기는 이번 로컬 수정에 포함하지 않는다. 긴급 유출은 우선 해당 토큰을 폐기하고 신규 guard 실행/병합을 보류한다.
- 2026-11-02 확인값: credential scope는 `GLOBAL`, develop merge는 Developer+Maintainer, push는 No one. Developer `api`는 status 전용으로 제한되지 않는다. 폴더 전용 credential·Maintainer-only merge·분리 노드는 검토 권장안이며 **현재 적용했다고 쓰지 않는다**. 변경은 영향 확인·별도 승인 필요.
- 승인 파일 `/etc/f104-reviewed-migrations.sha256`은 root 소유·group/world 쓰기 금지·링크 금지. 취소할 때 인프라 담당자가 별도 승인 아래 백업→취소할 정확한 SHA-256 행만 제거한 임시 파일 검토→동일 소유권/권한의 원자적 교체→export digest 변경→현재 MR 재검증을 수행한다. 취소는 이미 실행된 SQL의 롤백이 아니다. 적용된 schema 수정은 새 migration으로 별도 설계한다.
- `migration_review.py`의 `flock`은 협조적 advisory lock이다. 기존 `ops/migreview.sh`와 수동 편집은 같은 lock을 따르지 않으므로 동시에 쓰지 않는다. 여러 승인 경로의 전역 잠금이라고 주장하지 않는다.
- MR 종료/브랜치 삭제는 승인 해시를 자동 취소하지 않는다. 승인은 정확히 같은 바이트에 남는다. 유효기간/종료 시 일괄 취소 정책은 팀 합의 필요이며 자동 삭제하지 않는다.

## 5. SQL 보수성·남은 한계

- 과거 v4의 function+trigger-only `EMPTY_MIGRATION` 거부는 2026-11-05 승인된 v5 자동 문법 정책으로 대체한다. 검증된 함수/트리거 쌍만 있으면 실제 DDL로 허용하며, 진짜 빈 파일·미지원 일반 SQL은 계속 거부한다. 과거 검토 기록은 당시 버전의 판정이며 현재 정책을 덮어쓰지 않는다.
- DML/DO/임의 함수·파괴적 변경은 해시만 승인해도 통과하지 않는다. 데이터 백업·격리 복원·영향 분석·수동 변경/새 CD 정책을 별도 검토해야 하며, 임의 allowlist나 승인 해시로 우회하지 않는다.
- repeatable migration, `$` 식별자/placeholder, 파일명 설명의 `-`/`.`은 현행 제한. 필요한 경우 별도 정책/CD 설계 없이 정규식만 넓히지 않는다.
- target 이동·승인 취소와 polling/병합 간 짧은 경합은 남는다. merge 방식/merged-results/merge train 도입은 이번 변경 범위가 아니다.
- `refs/merge-requests/*/head` fetch는 닫힌 MR ref도 가져와 비용이 늘 수 있다. 이번에는 refspec/공유 저장소 정리 정책을 변경하지 않으며 규모와 실행 시간을 관찰한다.

## 6. 검증 증거 기록 규칙

로컬 Linux의 root 권한·symlink·격리 Python 테스트, 정확한 검토 CD fixture, 전체 infra/CD 회귀 결과를 source commit과 함께 기록한다. Windows skip은 Linux 검증이 아니다. 새 코드가 통과해도 live release 교체·H1 owner 연동·병합 차단 시나리오가 남으면 전체280을 Done 처리하거나 review를 일괄 resolve하지 않는다.

## 7. 2026-11-05 재검토 문서 보완

[윤다인 재검토](https://lab.ssafy.com/s15-final/S15P31F104/-/merge_requests/206#note_2976151)의 비차단 참고 2건을 운영 가이드에 명시했다. 검사 전 exporter/export/Git 읽기 장애에서는 매분 `pending → failed` 재등록에 따른 알림·웹훅 노이즈가 발생할 수 있으며, 서버의 root 소유 OS 관리 Python 실행 파일·시스템 표준 라이브러리는 별도 경로 권한 검사 없이 신뢰한다.

실행 코드·테스트·SQL·Jenkins/live release·권한·토큰 설정은 변경하지 않는다. H1은 윤다인 담당 !200/278의 실제 연계·시나리오 검증 전까지 미해결로 유지하며, 이번 문서 보완이나 기존 코드의 테스트 통과를 H1 해결·Approve·병합 승인으로 간주하지 않는다.

검증: 기존 로컬 `f104-flyway-guard-tests:20261102` 이미지에서 현재 `infra/cd`만 읽기 전용 mount하고 네트워크 없이 `test_migration_mr_gate.py`·`test_migration_review_snapshot.py`를 실행해 **46 passed (3.95s)**. 같은 실패 재사용·일시 입력 오류·누락/만료 export 회귀를 확인했다. Windows 번들 Python에는 pytest가 없어 첫 시도는 실행되지 않았으며 성공으로 계산하지 않는다. 과거 전체 263건·보호 런처 권한 테스트를 이번에 다시 실행한 것은 아니다. `git diff --check` 통과 및 변경 파일이 운영 문서 2개뿐임을 확인했다.

## 8. 자동 트리거 정책 변경 — 2026-11-05

사용자가 검증 가능한 트리거의 개별 사람 승인을 제거하도록 승인했다. MR/CD는 같은 표준-library 파서로 순수 검증 트리거만 허용하며 해시가 있어도 임의 본문은 차단한다. V76/V97 SQL 바이트·번호는 수정하지 않는다. 공통 모듈은 보호 release의 5번째 파일로 검사·로드·digest에 포함하고 CD 패치 v5가 동일 소스를 내장한다.

승인 해시가 있으면 본문을 가리는 v4 가정을 유지한 채 조건만 삭제하지 않는다. 기존 승인 export의 신선도/worker 상태와 H1 연계는 별도로 유지한다. **서버 설치·CD patch 실행·Jenkins 잡 pin 교체·권한·비밀·MR 병합은 하지 않았다.** H1은 계속 !200/278 담당 연계·실증 전 미해결이다.

독립 리뷰의 runtime dispatch·이름 연결·운영 패키지 Important3건을 재현 후 보완했다. 최종 격리 Linux infra/CD326 + 백업 복원24 = **350건 통과**, 실제 격리 PostgreSQL의 overload/operator/cast/type/연결 검사 및 V76/V97 원본 적용, PrintOnly 실제 패키지 검증도 통과했다. 세부 범위·한계는 [자동 트리거 검증 기록](../review/OPS-FLYWAY-001_AUTOMATIC_TRIGGER_20261105.md)을 따른다.
