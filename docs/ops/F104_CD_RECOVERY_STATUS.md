# F104 CD 복구 현황 (S15P31F104-228)

- 최종 갱신: 2026-10-26 21:10 KST, 기준 develop `a5a4fa1`
- 목표: develop 병합 → Jenkins `F104-backend-ci` SUCCESS → 기존 `f104-auto-deploy` timer가 Spring·FastAPI를 운영에 자동 교체 → health 통과
- 비밀값은 이 문서·로그에 쓰지 않는다. 운영 서버 명령은 EC2 키를 가진 사람이 실행한다(Claude는 운영 SSH 금지).

## 1. 현재 상태

| 항목 | 상태 | 근거 |
|---|---|---|
| 운영 Spring | 구버전 | 2026-10-26 20:22 공개 `/v3/api-docs`에 신고·차단·계정 삭제 경로 없음, `/account/delete` 401, `/.well-known/assetlinks.json` 401 |
| 운영 health | 200 | 공개 `/actuator/health` |
| 운영 Flyway | V59(마지막 관측, 인계 기록) | 이번 `snapshot` 단계가 다시 읽는다 |
| develop Flyway | V60 | `V60__add_property_listing.sql` |
| V60 안전성 | 추가형(정적 판단 + 게이트) | 새 테이블 2개·인덱스·기존 테이블 FK만. DML·DROP·RENAME 없음. 이전 앱 호환은 정적 판단(ddl-auto none, Flyway 기본값은 미래 버전 무시). 운영 데이터 사본 검증은 `rehearsal` 몫 |
| Jenkins CI 메모리 | 저장소 고정(이번 MR) | `backend/build.gradle` test: 힙 1024m, metaspace 256m, 40클래스마다 새 JVM. 계획서(CI 환경에서만)와 달리 조건 없이 적용: `backend/Dockerfile`의 `gradlew clean test bootJar`는 CI 환경변수가 없는데 같은 테스트를 돌리기 때문. 로컬 `test`도 이 설정을 쓴다 |
| CD timer | inactive(마지막 관측, 인계 기록) | |
| 기존 컨트롤러 | 미검토 | 원문이 서버에만 있다. `snapshot`으로 받아 검토한다 |

## 2. 이번 변경

| 파일 | 내용 |
|---|---|
| `backend/build.gradle` | test 태스크 메모리 상한. Jenkins와 `backend/Dockerfile`의 test 단계 모두 적용 |
| `infra/cd/flyway_history_gate.py` | 운영 `flyway_schema_history`와 릴리즈 `db/migration` 비교. 적용된 버전의 누락·이름 변경·체크섬 변경(V51→V53 사고), 실패 이력, out-of-order, 최상위 `V*.sql` 외 스크립트(R__·하위 폴더·콜백), 비추가형 SQL(DML·DROP·RENAME·타입 변경·SET NOT NULL·기본값 없는 NOT NULL 컬럼 추가) 차단 |
| `infra/cd/test_flyway_history_gate.py` | 게이트 단위 테스트 38건(저장소 V51 체크섬 415702483 = 운영 값, V60 추가형 포함) |
| `infra/cd/ops/lib.sh` + `snapshot.sh` `rehearsal.sh` `deploy.sh` `timer.sh` `watch.sh` | 운영 호스트에서 실행하는 단계 |
| `infra/cd/ops/Invoke-F104Ops.ps1` | Windows PowerShell에서 단계 스크립트를 ssh로 실행, 로그는 `infra/cd/ops/out/`(git 제외) |
| `infra/cd/ops/tests/stub_test.sh`, `mask_samples.txt` | docker·systemctl 등을 흉내 내 배포·차단·롤백·마스킹 판단 17개 시나리오 검증 |

기존 Jenkins, Compose, `/usr/local/sbin/f104-*` 컨트롤러, systemd unit은 재설치·교체하지 않는다. 배포는 `systemctl start f104-auto-deploy.service`로 기존 컨트롤러를 실행해서만 하고 `f104-deploy-app`을 직접 부르거나 승인 파일을 만들지 않는다(컨트롤러가 SHA별 승인 파일을 만들고 지운다는 것은 인계 기록이며 원문 미확인). 롤백만 `f104-compose`로 이전 이미지를 직접 다시 지정한다.

## 3. 실행 절차 (EC2 키 보유자, Windows PowerShell)

기본값: 키 `$HOME\.ssh\ssafy-f104\K15F104T.pem`, 대상 `ubuntu@k15f104.p.ssafy.io`(`-KeyPath`, `-Target`으로 변경).

```powershell
cd C:\SSAFY\S15P31F104-worktrees\S15P31F104-228\infra\cd\ops
powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step snapshot
```

`snapshot` 로그를 Claude가 검토한 뒤(아래 확인 목록) 다음을 실행한다. 첫 FAIL에서 멈추고 원인 코드(`F104_OPS_FAIL_REASON`)와 로그 경로를 출력한다.

```powershell
powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step release
powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step timer -ReviewedControllerSha256 <검토한 컨트롤러 sha256>
powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step watch -WatchMinutes 90
```

`snapshot` 검토 확인 목록: 컨트롤러가 배포 대상을 고르는 방식(최신 SUCCESS, develop), 새 migration 처리(자체 검사·리허설 여부), 이미지 태그·라벨에 SHA가 남는지(`deploy` 검증이 이것으로 revision을 판단), `AI_IMAGE` override가 실제 Compose에 있는지(AI 롤백 경로), unit `Type`, Jenkins 최근 빌드의 OOM·메모리 프로파일 적용 줄.

| 단계 | 운영 영향 | 하는 일 |
|---|---|---|
| snapshot | 없음(읽기 전용) | systemd·journal, 컨트롤러 원문(마스킹), 컨테이너 이미지 ID·revision, Flyway 이력, Jenkins 최근 빌드·메모리, Nginx 경로. 앱 로그는 예외 클래스명만 |
| rehearsal | 운영 DB·컨테이너 변경 없음. 호스트에 덤프 파일·임시 컨테이너(종료 시 삭제, 이전 실행 잔여물도 삭제)·Flyway 이미지(없으면 pull) | 최신 CI SUCCESS SHA(develop) 확인 → 이력 게이트 → 디스크 여유(DB 크기×3+2GiB) → 운영 `pg_dump -Fc`+sha256+`pg_restore --list` → `--network none` 임시 PostgreSQL 복원 → Flyway 11.7.2(Spring Boot 3.5.16 관리 버전, `application-prod.yaml`과 같은 validate-on-migrate·baseline 설정) migrate·validate → 기존 모든 테이블 행 수 동일 → `rehearsal/<sha>.pass` |
| deploy | Spring·AI 컨테이너 교체 | 배포·CI 빌드 진행 중이면 중단, 대상은 develop의 최신 SUCCESS, 신규 migration이 있으면 해당 SHA 리허설 필수 → 이미 대상 SHA면 컨트롤러 없이 검증만 → 이전 이미지에 롤백 태그 → 컨트롤러 1회 실행 후 종료까지 대기 → 이미지 revision=SHA, 컨테이너 healthy, 내부·공개 health, Flyway 최상위=릴리즈·실패 이력 없음, Compose override·보호 환경변수 불변 → 실패 시 이전 이미지로 롤백(DB는 롤백하지 않음) |
| timer | 기존 timer `enable --now` | 컨트롤러 sha256이 검토값과 같고, 운영이 최신 CI SUCCESS를 실행 중일 때만 |
| watch | 없음 | 새 develop SHA가 CI SUCCESS 후 사람 명령 없이 운영에 반영되는지 관찰 |

`release` = `snapshot` → `rehearsal` → `deploy`. timer는 컨트롤러 검토값이 필요해 따로 실행한다. timer가 켜진 뒤의 자동 배포에는 이 저장소의 게이트·리허설이 끼지 않으므로, 컨트롤러가 새 migration을 어떻게 막는지 검토하는 것이 timer 활성화의 조건이다.

## 4. 실패 원인별 대응

| `F104_OPS_FAIL_REASON` | 의미 | 대응 |
|---|---|---|
| `NO_SUCCESSFUL_CI_BUILD` | 최근 20개 빌드에 develop checkout이 확인되는 SUCCESS 없음 | Jenkins 로그 확인(OOM이면 이번 MR 병합 후 재빌드) |
| `CI_BUILD_IN_PROGRESS` | CI 빌드 진행 중 | 끝난 뒤 재실행 |
| `TARGET_NOT_ON_DEVELOP` | SUCCESS SHA가 develop에 없음 | Jenkins 잡 브랜치 설정 확인 |
| `FLYWAY_HISTORY_GATE_BLOCKED` | 적용된 migration이 릴리즈에서 바뀜, 지원 밖 스크립트, 비추가형 SQL | 적용된 파일 원복 또는 migration 수정 MR. 운영 이력 repair 금지 |
| `REHEARSAL_REQUIRED` | 신규 migration인데 해당 SHA 리허설 없음 | `-Step rehearsal` |
| `INSUFFICIENT_DISK` | 호스트 디스크 부족 | 여유 확보 후 재실행 |
| `PG_RESTORE_FAILED` / `FLYWAY_MIGRATE_FAILED` / `ROW_COUNT_CHANGED` | 격리 DB에서 실패 | 출력은 예외 클래스·SQLSTATE 요약뿐. 원문은 호스트 `rehearsal-<UTC>/` 파일(600). migration 수정 MR. 운영 DB는 변경되지 않음 |
| `DEPLOY_ALREADY_RUNNING` | 컨트롤러 실행 중 | 끝난 뒤 재실행 |
| `DEPLOY_NOT_APPLIED` | 컨트롤러가 배포하지 않음(이전 이미지 그대로) | `CONTROLLER_MARKER` 줄의 차단 사유 확인 |
| `DEPLOY_VERIFY_FAILED` + `ROLLBACK=PASS` | 새 버전 검증 실패, 이전 이미지 복구 | `VERIFY_FAIL`·`APP_ERROR` 요약으로 원인 수정 |
| `DEPLOY_VERIFY_FAILED` + `ROLLBACK=FAIL` | 이미지 복구 실패 | 즉시 `snapshot` 후 수동 대응 |
| `ROLLBACK=FAIL_CONFIG_DRIFT`, `CONFIG_DRIFT_WITHOUT_IMAGE_CHANGE` | Compose override 또는 보호 환경변수(`SSABANGPALBANG_MEMBER_PURGE_ENABLED` 등)가 배포 전과 다름. 이미지 재지정으로는 되돌릴 수 없음 | 사람이 설정 파일을 확인·복구 |
| `CONTROLLER_NOT_REVIEWED` | 컨트롤러 sha256이 검토값과 다름 | `snapshot`으로 원문 검토 후 그 sha256으로 재실행 |
| `PRODUCTION_NOT_ON_LATEST_CI_SUCCESS` | timer 활성화 거부 | `deploy` 먼저(새 빌드가 timer로 배포될 예정이면 `-TimerForce`) |

## 5. 백업·롤백

- 백업: `rehearsal`이 `/home/ubuntu/.config/ssabangpalbang-f104/cd/ops-228/rehearsal-<UTC>/prod-<UTC>.dump`(+`.sha256`, mode 600)에 남긴다. 회원 데이터가 들어 있으므로 보존 기간·삭제는 팀 결정이 필요하다(스크립트는 지우지 않고 개수만 출력).
- 앱 롤백: `deploy`가 실행 전 이미지를 `ssabangpalbang-backend:f104-rollback-<UTC>`, `ssabangpalbang-ai:f104-rollback-<UTC>`로 태그하고, 검증 실패 시 `BACKEND_IMAGE=`/`AI_IMAGE=` + `f104-compose up -d --no-deps --no-build app|ai`로 되돌린다. 저장소 `infra/docker-compose.prod.yml`의 ai는 `ssabangpalbang-ai:prod` 고정이라, AI 롤백은 서버의 `AI_IMAGE` override(인계 기록상 2026-10-26 적용)에 의존한다. 롤백 성공은 이미지 ID·health·설정 불변을 다시 비교해 판정한다.
- DB: 자동 롤백하지 않는다. 게이트가 추가형 migration만 통과시키므로 이전 앱이 새 스키마에서 동작한다. 복원이 필요하면 별도 승인 후 격리 검증을 거쳐 진행한다(운영 DB 덮어쓰기 금지).

## 6. 검증 결과

| 검증 | 결과 |
|---|---|
| 게이트 pytest | 38 passed |
| 단계 스크립트 `bash -n`, PowerShell 구문, 생성 원격 스크립트 5종 `bash -n` | PASS |
| 실행기 실패 처리(Windows PowerShell 5.1, ssh 대체 함수) | 단계 FAIL이면 그 단계에서 멈추고 exit 1, 모두 PASS면 exit 0 |
| stub 동작 테스트 | 17 passed: 정상 배포, 리허설 누락, SUCCESS 없음, V51형 이름 변경, 중복 실행, CI 빌드 진행 중, develop 밖 SHA, 컨트롤러 차단, 비정상 앱 롤백, 보호 환경변수 변경(`FAIL_CONFIG_DRIFT`), 이미지 변화 없는 설정 변경, Flyway 불일치, 이미 대상이면 검증만, timer 거부·미검토 컨트롤러·활성화, 비밀값·이메일 마스킹. 이 스크립트의 판단만 검증하며 실제 컨트롤러 동작은 검증하지 않는다 |
| 로컬 `test`, `build.gradle` 프로파일만(develop `a5a4fa1`, Gradle daemon 768m, worker 1) | 3066건, 1건 실패(`KafkaSttDispatchAdapterEmbeddedKafkaTest`, `java.net.SocketException: Bad address: listen`), OOM 없음, 12분 36초. 같은 클래스 단독 실행 PASS |
| 로컬 `test`, Jenkins 홈 init script와 같은 프로파일(develop - 파트너 피드 1커밋) | 3055건, 3건 실패(`ChatWebSocketConfigTest`, 같은 SocketException), OOM 없음, 14분 20초. 같은 클래스 단독 실행 PASS |
| 로컬 `postgresTest`(Testcontainers, 빈 DB에서 V1~V60) | 491건 중 5건 실패, 모두 컨텍스트 기동 중 같은 SocketException(connect/listen). Flyway `Migrating schema "public" to version "60 - add property listing"` 10회 성공, `PropertyListingPostgresTest` 18/18·`ListingAdminHttpPostgresTest` 8/8·`MemberBlockPostgresTest` 7/7·`ContentReportPostgresTest` 7/7 PASS |
| 로컬 실패 해석 | `Bad address`(Windows Winsock WSAEFAULT)가 실행마다 다른 클래스의 소켓 connect/listen에서 무작위로 발생하고 단독 실행은 통과한다. 로컬 Windows 환경 문제로 판단하며, 전체 PASS는 Jenkins(Linux) 빌드로 판정해야 한다(NOT_VERIFIED) |
| 운영 단계 실행 | NOT_VERIFIED(운영 접근 필요) |

## 7. 남은 일

- 운영: 3절 실행. 결과(빌드 번호·SHA·이미지 ID·Flyway·health·timer·자동 배포 로그)로 이 문서 갱신
- 기존 컨트롤러 검토: `snapshot` 원문으로 대상 선택·migration 처리·이미지 태그·롤백을 확인하고, 결함이 있으면 수정본과 백업·해시·원자 교체 절차를 `infra/cd/`에 추가한다. 검토 전에는 timer를 켜지 않는다
- 덤프 보존 기간·삭제 정책(회원 데이터 포함) 팀 결정
- `backend/Dockerfile`이 CI가 이미 통과한 테스트를 이미지 빌드에서 다시 돌린다(배포 시간 증가). 줄일지는 별도 결정
- `/account/delete`, `/.well-known/assetlinks.json`, 신고·차단 API는 최신 Spring 배포 뒤 판정. assetlinks는 Android 패키지명·서명 지문 자료 확인 후 Nginx 정적 경로 작업(별도)
- `SSABANGPALBANG_MEMBER_PURGE_ENABLED`는 계정 삭제 E2E 전까지 false 유지(`deploy`가 변경을 감지하면 `FAIL_CONFIG_DRIFT`로 멈춘다)
- 관리자 웹 공개(#221)·EAS(#133)는 이 범위 밖
