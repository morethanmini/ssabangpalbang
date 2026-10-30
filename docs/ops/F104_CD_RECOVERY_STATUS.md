# F104 CD 복구 현황 (S15P31F104-228)

- 최종 갱신: 2026-10-27 14:30 KST, 기준 develop `91680af`
- 목표: develop 병합 → Jenkins `F104-backend-ci` SUCCESS → 기존 `f104-auto-deploy` timer가 Spring·FastAPI를 운영에 자동 교체 → health 통과
- 비밀값은 이 문서·로그에 쓰지 않는다. 운영 서버 명령은 EC2 키를 가진 사람이 실행한다(Claude는 운영 SSH 금지).

## 0. 2026-10-27 앱 배포 실패(#48 `d234e94`, #49 `ad67eb5`) 근본 원인

두 golive 모두 `STOP=APP_AUTO_RELEASE_IMAGE_OR_HEALTH_FAILED` → `APP_AUTO_ROLLBACK=PASS`. 운영 DB는 V73까지 적용됐고 앱은 이전 이미지(`0522482deb65`)로 돌아갔다.

| 근거 | 내용 |
|---|---|
| 실패 지점(코드) | `f104-auto-deploy` `app_deploy`: ① `docker image inspect ssabangpalbang-backend:f104-<sha12>`로 `target_id` 기록 → ② `f104-deploy-app <sha>` 실행 → ③ `try_health(APP, target_id)`가 `컨테이너 Image == target_id`·running·healthy를 210초 기다림 → 거짓이면 이 STOP |
| `f104-deploy-app`는 성공했다 | 두 실행 모두 journal에 `COMMAND_FAILED=f104-deploy-app`가 없다(`cmd()`는 0이 아니면 반드시 출력). 즉 deploy-app은 자기 health 루프(이미지 태그 일치 + 컨테이너 healthy + 공개 `/actuator/health` 200)를 통과하고 `APP_DEPLOY_AND_HEALTH=PASS`로 끝났다. 새 Spring 앱은 V73 DB에서 정상 기동했다(prod 프로필 Flyway `validate-on-migrate: true`, `ddl-auto: none`) |
| 어긋난 조건 | `f104-deploy-app`는 컨트롤러가 이미 빌드한 같은 태그를 무조건 `docker build`로 다시 만든다. Docker BuildKit은 provenance attestation(빌드 시각 포함)을 이미지 index에 넣으므로 containerd 이미지 저장소에서는 캐시가 전부 맞아도 빌드마다 이미지 ID가 바뀐다. 컨테이너는 새 ID로 떴고 컨트롤러는 ①의 옛 ID와 비교했다 → 이미지 불일치 |
| 재현 | 로컬 Docker 29.8(containerd 저장소)에서 같은 내용·같은 라벨을 다른 디렉터리에서 두 번 빌드: ID `114e0a7d…` → `3f54524f…`(첫 이미지는 목록에서도 사라짐). `--provenance=false`면 두 번 모두 `2034d2e8…`. 실제 컨트롤러·deploy-app 코드(검토 sha256 일치 원문 + 서버에 설치된 패치 1·2)로 돌린 시뮬레이션이 운영 출력과 같은 순서(빌드 2회, deploy-app PASS, STOP, 롤백 PASS, 실패 표시)를 재현했고, 빌드 ID가 유지되는 조건에서는 같은 코드가 PASS |
| 운영 정황 | 운영 app 컨테이너 이미지 `39374f7b…`와 태그 `f104-0522482deb65`(`f197c05ef336`)는 revision 라벨이 같은데 ID가 다르다(같은 커밋을 두 번 빌드). 운영 이미지 저장소 종류와 두 빌드 로그의 ID는 `diagnose` 단계가 직접 읽어 판정한다(아래). 판정이 다르면 배포하지 않는다 |
| 수정(패치 3차) | `f104-deploy-app`: 이 SHA의 revision 라벨을 가진 이미지가 이미 있으면 다시 빌드하지 않고 그 이미지를 쓴다(`BACKEND_IMAGE_REUSED`, `BACKEND_IMAGE_ID` 기록). 컨트롤러의 이미지 ID 검사는 그대로 둔다(완화하지 않음) |
| 같은 경로의 추가 차단 조건 | ① ops `deploy` 검증의 Compose 파일 목록 비교: 2026-10-26부터 `f104-compose`가 `cd/f104-image-pins.compose.yml`을 붙이므로 AI 컨테이너(10-23 생성)가 교체되면 목록이 바뀌어 성공한 배포를 `CONFIG_DRIFT COMPOSE_OVERRIDES`로 롤백했을 것(11:09 실행에서 앱 쪽으로 이미 발생) → 이미지만 지정하는 핀 파일(검사)만 비교에서 제외 ② `ad67eb5`에 실패 표시가 있어 timer(`--once`)가 이 SHA를 건너뜀 → `diagnose`가 원인을 이 수정으로 판정한 경우에만 `--retry-failed` ③ Compose가 `AI_IMAGE`를 무시하는 핀이면 AI 교체가 이미지 불일치로 실패 → 배포 전 `docker compose config`로 실제 이미지 확인 ④ 실패 원인이 다시 뭉개지지 않게: 컨트롤러가 실패 조건(`HEALTH_CHECK_FAILED=… REASON=IMAGE_MISMATCH/CONTAINER_EXITED/UNHEALTHY/NOT_HEALTHY_IN_210S/GMS_KEY_MISMATCH`, 이미지 ID, exit code, OOM, 마지막 probe)을 출력하고 롤백 전 실패 컨테이너 로그를 보존, deploy-app도 health 실패 시 상태·공개 HTTP 코드·로그 보존 |

## 1. 현재 상태

| 항목 | 상태 | 근거 |
|---|---|---|
| 운영 Spring·FastAPI | #52 `91680af` (2026-10-27 13:28 golive) | app 이미지 `29c8efbb…`·AI 이미지 `5caf8712…`, 두 revision 라벨 모두 `91680af02fac…`, healthy, 내부 health UP, 공개 `/actuator/health` 200, `/account/delete` 200, `/v3/api-docs` 200, `/.well-known/assetlinks.json` 401(7절) |
| 운영 health | 200 | 공개 `/actuator/health` |
| 운영 Flyway | V73(2026-10-27 11:09 컨트롤러 적용: 백업·격리 복원·행 수 83테이블 보존 확인 후 `PRODUCTION_FLYWAY_MIGRATION=PASS VERSION=73`) | 이하 이전 기록: V59 시점 CI #44 `577645d` 소스 최상위 V68. 미적용 V60·V66·V67·V68(V61~V65 없음). 운영 이력 57건 대비 게이트 PASS(적용분 체크섬 동일, 4건 모두 추가형). 기존 컨트롤러 SQL 정책은 V68의 FK `ON DELETE CASCADE`에서 멈춤 → 패치로 해결(V60~V68 통과, 파괴적 CASCADE는 계속 차단 확인) |
| develop Flyway | V60 | `V60__add_property_listing.sql` |
| V60 안전성 | 추가형(정적 판단 + 게이트) | 새 테이블 2개·인덱스·기존 테이블 FK만. DML·DROP·RENAME 없음. 이전 앱 호환은 정적 판단(ddl-auto none, Flyway 기본값은 미래 버전 무시). 운영 데이터 사본 검증은 `rehearsal` 몫 |
| Jenkins CI 메모리 | Jenkins 홈 init script(`f104-ci-memory.gradle`, 로그 `F104_CI_MEMORY_INIT_APPLIED=YES`) | test JVM 힙 1024m, metaspace 256m, 40클래스마다 새 JVM, fork 1. 저장소 `backend/build.gradle`은 바꾸지 않는다(같은 설정이 운영 이미지 빌드까지 바꾸므로 MR에서 제외, develop 그대로). #47 전체 테스트 12분 28초 SUCCESS |
| CD timer | active/enabled(2026-10-27 13:28, 컨트롤러 `8158af05…` 검토값 일치) | |
| 기존 컨트롤러 | 검토 완료(2026-10-27 snapshot, sha256 `e6c2c485…` 등) | Jenkins 성공 큐(`f104-cd/requests/*.ready` + 빌드 archive SHA + `SUCCESS`)로 대상 선택, 락, 새 migration은 백업→격리 복원→Flyway→행 수 보존 확인 후 운영 적용(V58→V59 실적), 이미지 revision 라벨·ID 검증, 앱·AI 롤백을 이미 한다. 결함 4건은 `infra/cd/patch_controller.py`로 고친다(아래) |
| 2026-10-27 snapshot 실패 원인 | 수정 | ssh 사용자 ubuntu는 Docker 소켓 권한이 없어 모든 `docker` 조회가 실패했고, 필수 조회 실패에도 PASS가 나왔다. `/home/ubuntu/apps/S15P31F104`는 git 저장소가 아니다. 이제 모든 `docker`는 `sudo -n`, git은 Jenkins workspace만 쓰고, 필수 조회 실패는 FAIL |
| CD 중단 원인(2026-10-26) | 확인 | `f104-deploy-app` 150초 health 대기 중 실패 2회 → 자동 롤백 → timer 정지. 당시는 `BACKEND_IMAGE` 핀 수정(20:08 KST) 전 |

## 2. 이번 변경

| 파일 | 내용 |
|---|---|
| (`backend/build.gradle`) | 변경 없음. 처음 MR에 넣었던 test 메모리 설정은 Jenkins init script와 중복이라 되돌렸다 |
| `infra/cd/flyway_history_gate.py` | 운영 `flyway_schema_history`와 릴리즈 `db/migration` 비교. 적용된 버전의 누락·이름 변경·체크섬 변경(V51→V53 사고), 실패 이력, out-of-order, 최상위 `V*.sql` 외 스크립트(R__·하위 폴더·콜백), 비추가형 SQL(DML·DROP·RENAME·타입 변경·SET NOT NULL·기본값 없는 NOT NULL 컬럼 추가) 차단 |
| `infra/cd/test_flyway_history_gate.py` | 게이트 단위 테스트 38건(저장소 V51 체크섬 415702483 = 운영 값, V60 추가형 포함) |
| `infra/cd/patch_controller.py` + `test_patch_controller.py` | 기존 컨트롤러 3개 파일을 검토한 바이트(sha256 일치)에만 정확히 1회씩 치환, 문법 검사·`--self-test` 뒤 원자 교체, 원본은 `<파일>.before-228`. ① 성공 SHA가 있어도 Jenkins workspace HEAD가 더 새 빌드(실행 중·실패)면 계속 건너뛰던 문제 → 커밋 존재 + develop 조상 확인으로 교체 ①-2 SQL 정책이 모든 `CASCADE`를 막아 새 테이블 FK의 `ON DELETE CASCADE`(V68)도 차단 → FK 동작만 허용, `DROP … CASCADE`·`TRUNCATE`는 계속 차단 ①-3 배포 중 더 새 CI 성공이 생기면 이미지 빌드 뒤·마이그레이션 직전에 배포를 취소(`CI_REVISION_MOVED_DURING_BOOTSTRAP`)해 develop 병합이 잦으면 끝나지 않음 → 고정한 SHA가 여전히 SUCCESS+`.ready`면 계속 진행하고 다음 timer 실행이 최신 성공으로 갱신 ② 실패한 SHA를 1분마다 배포·롤백 반복 → 실패 표시 후 새 CI 성공이나 `--retry-failed`까지 건너뜀 ③ `f104-deploy-app` health 대기 150초 → 360초 ④ AI 이미지 staging이 유휴 Gradle daemon을 "CI 실행 중"으로 오인(명령줄에 `org.gradle.launcher`) → 실행 중 wrapper·test executor만 판단 |
| `infra/cd/ops/lib.sh` + `snapshot.sh` `controller.sh` `rehearsal.sh` `deploy.sh` `timer.sh` `watch.sh` | 운영 호스트에서 실행하는 단계. 모든 단계는 먼저 `sudo -n`·Docker API·컨테이너 접근을 확인한다 |
| `infra/cd/ops/Invoke-F104Ops.ps1` | Windows PowerShell에서 단계 스크립트를 ssh로 실행, 로그는 `infra/cd/ops/out/`(git 제외) |
| `infra/cd/ops/tests/stub_test.sh`, `mask_samples.txt` | docker·systemctl 등을 흉내 내 배포·차단·롤백·마스킹·진단·watch 판단 45개 시나리오 검증 |
| `infra/cd/patch_controller.py` 패치 3차(2026-10-27) | ⑤ `f104-deploy-app`가 컨트롤러가 빌드·기록한 이미지를 재사용(0절 근본 원인) ⑥ health 실패 조건·이미지 ID·exit code·OOM·마지막 probe 출력, 실패 컨테이너 로그 보존(`status/<sha>.auto-{app,ai}-container.log`, `<sha>.app-failed-container.log`, 600). 서버의 1·2차 적용본(`667cff24…`, `552652f7…`)에서 원본 백업 기준으로 3차까지 올리고(`UPGRADING_FROM_RELEASE_2/1`), 결과 `8158af05…`, `0e7d806f…` |
| `infra/cd/ops/diagnose.sh` | 읽기 전용. 실패 표시가 있는 SHA마다 컨트롤러 빌드 ID와 deploy-app 빌드 ID, deploy-app 판정, 컨트롤러 STOP을 대조해 `CAUSE`를 증명하고 `ops-228/diagnosis/<sha>.cause`에 기록. 이미지 저장소 종류, Compose 실제 이미지, 핀 파일, OOM, 메모리·디스크, 내부·공개 health 확인. 원인이 증명되지 않았거나 이번 수정으로 고쳐지지 않는 원인이면 FAIL(배포 진행 안 함) |
| `infra/cd/sim/` | 실제 컨트롤러 `main()`과 실제 `f104-deploy-app`(검토 원문 + 패치)를 가짜 docker·compose·curl로 실행하는 통합 시뮬레이션 12개. 검토 원문은 저장소에 넣지 않으며 `F104_REVIEWED_SOURCES`가 없으면 건너뛴다 |

기존 Jenkins, Compose, `/usr/local/sbin/f104-*` 컨트롤러, systemd unit은 재설치·교체하지 않는다. 배포는 `systemctl start f104-auto-deploy.service`로 기존 컨트롤러를 실행해서만 하고 `f104-deploy-app`을 직접 부르거나 승인 파일을 만들지 않는다(컨트롤러가 SHA별 승인 파일을 만들고 지운다는 것은 인계 기록이며 원문 미확인). 롤백만 `f104-compose`로 이전 이미지를 직접 다시 지정한다.

## 3. 실행 절차 (EC2 키 보유자, Windows PowerShell)

기본값: 키 `$HOME\.ssh\ssafy-f104\K15F104T.pem`, 대상 `ubuntu@k15f104.p.ssafy.io`(`-KeyPath`, `-Target`으로 변경). 로그는 `infra\cd\ops\out\`(git 제외). Claude는 운영 SSH가 금지되어 있어(`f104_guard.py`) 이 명령을 직접 실행하지 않는다.

```powershell
cd C:\SSAFY\S15P31F104-worktrees\S15P31F104-228\infra\cd\ops; powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step golive
```

`golive` = `diagnose`(읽기 전용, 원인 미증명이면 여기서 정지) → `controller`(패치 3차) → `deploy` → `timer`. 처음 설치 때의 `release` = `snapshot` → `controller` → `rehearsal` → `deploy` → `timer`. 첫 FAIL에서 멈추고 원인 코드(`F104_OPS_FAIL_REASON`)와 로그 경로를 출력한다. 위험도가 다른 변경은 앞 단계 PASS가 확인돼야만 진행한다(컨트롤러 교체 → 리허설 PASS → 실제 배포 검증 PASS → timer). timer가 켜진 뒤에는 사람 명령 없이 develop의 새 CI 성공이 자동 배포된다. 그 증거 수집만 따로 실행한다.

```powershell
powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step watch -WatchMinutes 90
```

| 단계 | 운영 영향 | 하는 일 |
|---|---|---|
| (모든 단계) | 없음 | `sudo -n`, Docker API, Jenkins·app·ai·postgres 컨테이너 접근 확인. 실패하면 정확한 원인으로 FAIL |
| diagnose | 없음(읽기 전용, `ops-228/diagnosis/`에 판정 파일만) | 0절 원인 증명, 운영에서만 보이는 배포 조건 확인 |
| snapshot | 없음(읽기 전용) | systemd·journal, 컨트롤러 sha256과 `f104-auto-deploy --check`, CI 성공 큐, 상태 표시, 컨테이너 이미지 ID·revision, Flyway 이력, Jenkins 빌드·메모리, Nginx 경로. 필수 조회 실패 시 FAIL |
| controller | 컨트롤러 3개 파일 교체(백업 보존) | `patch_controller.py`: 검토한 sha256일 때만, 문법 검사·`--self-test` 뒤 원자 교체. 재실행 시 `ALREADY_PATCHED`. 결과 sha256을 timer 검토값으로 기록 |
| rehearsal | 운영 DB·컨테이너 변경 없음. 호스트에 덤프 파일·임시 컨테이너(종료 시 삭제)·Flyway 이미지(없으면 pull) | 최신 CI SUCCESS SHA(develop) → 이력 게이트 → 디스크 여유 → 운영 `pg_dump -Fc`+sha256+`pg_restore --list` → `--network none` 임시 PostgreSQL 복원 → Flyway 11.7.2 migrate·validate → 기존 모든 테이블 행 수 동일 → `rehearsal/<sha>.pass` |
| deploy | Spring·AI 컨테이너 교체(DB migration은 컨트롤러가 자체 백업·격리 리허설 후 적용) | 배포·CI 빌드 진행 중이면 중단, 대상이 컨트롤러 `--check`의 대상과 같아야 함, 신규 migration이면 리허설 필수 → 이전 이미지 롤백 태그 → `systemctl start f104-auto-deploy.service` 종료까지 대기 → 이미지 revision=SHA, healthy, 내부·공개 health, Flyway 최상위=릴리즈, Compose override·보호 환경변수 불변 → 실패 시 이전 이미지 롤백 |
| timer | 기존 timer `enable --now` | 컨트롤러가 검토·패치본이고 운영이 최신 CI SUCCESS일 때만 |
| watch | 없음(읽기 전용) | 기준은 마지막 ops 검증 배포의 SHA(`deployments/*.env`). 더 새 CI SUCCESS SHA가 app·AI revision, healthy, 공개 health 200이 되면 Jenkins 로그(`Started by`), 그 SHA의 컨트롤러 journal(시각 포함), 기준 이후 ops deploy·retry 실행 0건, 보호 환경변수 해시가 기준과 같음, Flyway 실패 이력 0, 내부 health를 출력. 그 SHA의 timer 배포가 실패하면 실패 조건을 출력하고 바로 FAIL |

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
| `CONTROLLER_NOT_REVIEWED` | 컨트롤러 sha256이 검토·패치값과 다름 | `-Step controller` 후 재실행. 서버에서 컨트롤러가 다시 바뀌었으면 snapshot으로 재검토 |
| `SUDO_NONINTERACTIVE_UNAVAILABLE` / `DOCKER_API_UNAVAILABLE` / `CONTAINER_NOT_RUNNING` | 접근 사전 확인 실패 | 원인 문구대로 조치(서버 계정 sudo, Docker 서비스, 컨테이너 상태) |
| `REQUIRED_CHECKS_FAILED` | snapshot의 필수 조회 실패 | `REQUIRED_FAIL=` 줄과 호스트의 `RAW_ERROR_LOG`(600) 확인 |
| `CONTROLLER_PATCH_FAILED` | 컨트롤러가 검토 후 바뀜, 치환 기준 불일치, 문법·self-test 실패 | 원본은 그대로. 메시지 원문을 Claude에게 전달 |
| `TARGET_DIFFERS_FROM_CONTROLLER` | Jenkins 로그 기준 SHA와 컨트롤러 큐 SHA가 다름 | 진행 중 빌드 종료 후 재실행. 반복되면 Jenkins 잡의 `.ready` 작성 단계 확인 |
| `SSH_CONNECTION_FAILED` | ssh 종료 코드 255 | 키 경로·네트워크·호스트 키 확인 |
| `PRODUCTION_NOT_ON_LATEST_CI_SUCCESS` | timer 활성화 거부 | `deploy` 먼저(새 빌드가 timer로 배포될 예정이면 `-TimerForce`) |
| `APP_FAILURE_CAUSE_NOT_ADDRESSED` | `diagnose`: 실패한 앱 배포의 원인이 증명되지 않았거나 이번 수정으로 고쳐지지 않는 원인(`APP_NOT_HEALTHY_IN_DEPLOY_APP` 등) | 출력의 `CONTROLLER_BUILD_ID`·`DEPLOY_APP_BUILD_ID`·`DEPLOY_APP_RESULT`·`CONTAINER_ERROR` 줄을 Claude에게 전달. 배포하지 않음 |
| `RELEASE_PATH_CONDITION_FAILED` | `diagnose`: Compose가 컨트롤러의 이미지를 쓰지 않음 또는 핀 파일에 이미지 외 설정 | 서버 설정 확인 |
| `RELEASE_FIX_NOT_INSTALLED` | 패치 3차가 서버에 없음 | `controller` 단계 먼저 |
| `PINS_FILE_NOT_IMAGES_ONLY` / `COMPOSE_IGNORES_IMAGE_OVERRIDE` | 핀 파일에 이미지 외 설정 / Compose가 `BACKEND_IMAGE`·`AI_IMAGE`를 무시 | 서버 설정 확인. 컨트롤러는 실행되지 않음 |
| `RELEASE_FAILED_BEFORE_CAUSE_NOT_ADDRESSED` | 대상 SHA에 실패 표시가 있고 `diagnose`가 이번 수정으로 고쳐지는 원인을 증명하지 않음 | `diagnose` 결과 확인. 표시를 손으로 지우지 않음 |
| `CONTROLLER_EVIDENCE HEALTH_CHECK_FAILED=… REASON=…` | 컨트롤러가 실패한 조건(이미지 불일치, 컨테이너 종료, unhealthy, 시간 초과, AI 비밀값 불일치) | 함께 나오는 `DEPLOY_APP`·`CONTAINER_ERROR` 줄과 호스트의 보존 로그로 원인 수정 |

## 5. 백업·롤백

- 백업: `rehearsal`이 `/home/ubuntu/.config/ssabangpalbang-f104/cd/ops-228/rehearsal-<UTC>/prod-<UTC>.dump`(+`.sha256`, mode 600)에 남긴다. 회원 데이터가 들어 있으므로 보존 기간·삭제는 팀 결정이 필요하다(스크립트는 지우지 않고 개수만 출력). → **30일**(S15P31F104-230, develop). 복원 검증된 최신 덤프 1개는 다음 백업이 생길 때까지 보호. 정리는 `infra/backup/f104-backup-retention`(운영 `/etc/cron.daily`, 2026-10-29 적용), 기준은 [BE-031.md](../requirements/BE-031.md) "백업". BE-016이 처음 정한 7일·정리 스크립트는 철회했다.
- 앱 롤백: `deploy`가 실행 전 이미지를 `ssabangpalbang-backend:f104-rollback-<UTC>`, `ssabangpalbang-ai:f104-rollback-<UTC>`로 태그하고, 검증 실패 시 `BACKEND_IMAGE=`/`AI_IMAGE=` + `f104-compose up -d --no-deps --no-build app|ai`로 되돌린다. 저장소 `infra/docker-compose.prod.yml`의 ai는 `ssabangpalbang-ai:prod` 고정이라, AI 롤백은 서버의 `AI_IMAGE` override(인계 기록상 2026-10-26 적용)에 의존한다. 롤백 성공은 이미지 ID·health·설정 불변을 다시 비교해 판정한다.
- DB: 자동 롤백하지 않는다. 게이트가 추가형 migration만 통과시키므로 이전 앱이 새 스키마에서 동작한다. 복원이 필요하면 별도 승인 후 격리 검증을 거쳐 진행한다(운영 DB 덮어쓰기 금지).

## 6. 검증 결과

| 검증 | 결과 |
|---|---|
| 게이트·컨트롤러 패치 pytest | 46 passed(게이트 38, 패치 8: 검토 해시 불일치 거부, 기준 정확히 1회, self-test 실패 시 원본 유지, 재실행, dry-run, 백업) |
| 컨트롤러 패치 기준 | 2026-10-27 snapshot의 실제 원문에서 기준 문자열 각 1회 확인, 패치된 `f104-deploy-app`·`f104-cd-services-worker` `bash -n` PASS. Python 원문 전체 구문 검사·`--self-test`는 서버에서 교체 전에 수행 |
| 단계 스크립트 `bash -n`, PowerShell 구문, 생성 원격 스크립트 6종 `bash -n` | PASS |
| 실행기 실패 처리(Windows PowerShell 5.1, ssh 대체 함수) | 단계 FAIL이면 그 단계에서 멈추고 exit 1, 모두 PASS면 exit 0, PASS 줄이 있어도 ssh 종료 코드 255면 `SSH_CONNECTION_FAILED` |
| stub 동작 테스트 | 21 passed: sudo 불가·Docker API 불가 사전 확인, snapshot 필수 조회 실패 시 FAIL, 컨트롤러와 대상 불일치, 정상 배포, 리허설 누락, SUCCESS 없음, V51형 이름 변경, 중복 실행, CI 빌드 진행 중, develop 밖 SHA, 컨트롤러 차단, 비정상 앱 롤백, 보호 환경변수 변경(`FAIL_CONFIG_DRIFT`), 이미지 변화 없는 설정 변경, Flyway 불일치, 이미 대상이면 검증만, timer 거부·미검토 컨트롤러·활성화, 비밀값·이메일 마스킹. 이 스크립트의 판단만 검증하며 실제 컨트롤러 동작은 검증하지 않는다 |
| 로컬 `test`, `build.gradle` 프로파일만(develop `a5a4fa1`, Gradle daemon 768m, worker 1) | 3066건, 1건 실패(`KafkaSttDispatchAdapterEmbeddedKafkaTest`, `java.net.SocketException: Bad address: listen`), OOM 없음, 12분 36초. 같은 클래스 단독 실행 PASS |
| 로컬 `test`, Jenkins 홈 init script와 같은 프로파일(develop - 파트너 피드 1커밋) | 3055건, 3건 실패(`ChatWebSocketConfigTest`, 같은 SocketException), OOM 없음, 14분 20초. 같은 클래스 단독 실행 PASS |
| 로컬 `postgresTest`(Testcontainers, 빈 DB에서 V1~V60) | 491건 중 5건 실패, 모두 컨텍스트 기동 중 같은 SocketException(connect/listen). Flyway `Migrating schema "public" to version "60 - add property listing"` 10회 성공, `PropertyListingPostgresTest` 18/18·`ListingAdminHttpPostgresTest` 8/8·`MemberBlockPostgresTest` 7/7·`ContentReportPostgresTest` 7/7 PASS |
| 로컬 실패 해석 | `Bad address`(Windows Winsock WSAEFAULT)가 실행마다 다른 클래스의 소켓 connect/listen에서 무작위로 발생하고 단독 실행은 통과한다. 로컬 Windows 환경 문제로 판단하며, 전체 PASS는 Jenkins(Linux) 빌드로 판정해야 한다(NOT_VERIFIED) |
| 2026-10-27 패치 3차 | 패치·게이트 pytest 50 passed. 검토 원문(sha256 `e6c2c485…`·`57220aae…` 일치, 마스킹된 사본에서 복원해 해시로 확인)에 1·2차를 적용한 결과가 서버 `ALREADY_PATCHED` 값(`667cff24…`, `552652f7…`)과 같고, 그 상태에서 3차 업그레이드가 문법 검사·`--self-test`를 거쳐 `8158af05…`, `0e7d806f…` → 재실행 `ALREADY_PATCHED` |
| 통합 시뮬레이션(`infra/cd/sim`, 실제 컨트롤러·deploy-app 코드) | 12 passed: 2차본으로 10-27 실패 재현, 빌드 ID가 유지되면 2차본도 PASS(원인 대조군), 3차본 정상 배포(빌드 1회, 기록한 이미지 실행, AI GMS_KEY 유지, 성공 표시), 앱 기동 실패(exit 1·OOM 137·unhealthy)마다 조건과 예외 로그 보존 후 롤백, 공개 health 실패(HTTP 코드 기록), 계정 삭제 URL 환경변수 불일치(컨테이너 교체 전 차단), AI 비밀값 변경(앱 롤백), AI 이미지를 무시하는 Compose 핀(이미지 불일치로 명명·양쪽 롤백), AI 기동 실패, 실패 SHA 건너뛰기와 `--retry-failed` |
| stub 동작 테스트(2026-10-27) | 41 passed. 추가 14: 핀 파일 때문의 Compose 목록 변화는 drift 아님, 다른 override는 여전히 drift, AI 비밀값 변경 drift(값 미출력), 패치 3차 미설치 거부, 핀 파일 이미지 외 설정 거부, Compose가 `AI_IMAGE` 무시 시 거부, 진단 없는 실패 SHA 거부, 진단된 실패 SHA는 `--retry-failed`, 컨트롤러 실패 시 조건·deploy-app 판정·예외 클래스 출력, 진단 4종(원인 증명, ID 같으면 미증명 정지, 앱 unhealthy는 다른 원인으로 정지, 앱 외 실패 표시는 통과), Compose 이미지 해석 실패 |
| 운영 단계 실행(2026-10-27 13:27~13:28 golive) | diagnose PASS(운영 containerd 저장소, `ad67eb5` 컨트롤러 빌드 `133d0ec69fba` ≠ deploy-app 재빌드 `0a9c3ad6275c`, `d234e94`도 같은 원인) → controller PASS(`667cff24…`→`8158af05…`, `552652f7…`→`0e7d806f…`) → deploy PASS(#52, 빌드 1회, `APP_LIVE_AUTO_DEPLOY=PASS`, `AI_LIVE_AUTO_DEPLOY=PASS`, Flyway 73, AI 비밀값 지문 동일) → timer PASS. 자동 배포(사람 명령 없는 다음 SHA)는 NOT_VERIFIED |

## 7. 남은 일

- 운영: 3절 실행. 결과(빌드 번호·SHA·이미지 ID·Flyway·health·timer·자동 배포 로그)로 이 문서 갱신
- 운영에서만 확인되는 위험: 운영 Docker가 containerd 저장소인지와 두 빌드 로그의 이미지 ID(→ `diagnose`가 판정, 다르면 정지), 핀 파일 내용과 Compose의 `AI_IMAGE` 반영(→ `diagnose`·`deploy` 사전 확인), 새 AI 이미지의 실제 기동(로컬에서 실행하지 않음, 실패 시 조건·로그 보존 후 롤백), 메모리·디스크 여유(출력만), 배포 중 외부 요인(SMTP·Kafka·Redis 장애)
- 실패 표시가 남은 `d234e94`는 더 새 SHA가 배포되면 대상이 아니므로 그대로 둔다(기록 보존)
- ~~덤프 보존 기간·삭제 정책(회원 데이터 포함) 팀 결정~~ → 30일(S15P31F104-230, `f104-backup-retention` cron.daily, 5절)
- `backend/Dockerfile`이 CI가 이미 통과한 테스트를 이미지 빌드에서 다시 돌린다(배포 시간 증가). 줄일지는 별도 결정
- `/account/delete`, 신고·차단 API는 최신 Spring 배포 뒤 판정(develop `AuthSecurityConfiguration`은 `/account/delete`를 공개한다)
- `/.well-known/assetlinks.json`: 운영 Nginx는 모든 경로를 Spring으로 보내 401. `infra/nginx/install-app-link-assets.sh`는 Android **릴리스 서명 SHA-256 지문**이 있어야 설치된다(디버그·임시값 거부). 지문은 앱 출시(EAS #133) 담당 자료라 아직 없다
- `SSABANGPALBANG_MEMBER_PURGE_ENABLED`는 계정 삭제 E2E 전까지 false 유지(`deploy`가 변경을 감지하면 `FAIL_CONFIG_DRIFT`로 멈춘다). 활성화 절차는 8-1-1
- 관리자 웹 공개(#221)·EAS(#133)는 이 범위 밖

## 8. 계정 삭제 설정·도메인 전환(INF-003) 운영 협조 (2026-10-27)

### 8-1. 회원 파기(`SSABANGPALBANG_MEMBER_PURGE_ENABLED`) — 활성화 보류

| 확인 | 결과(develop `0a52dce` 코드 기준) |
|---|---|
| 플래그가 켜는 것 | `MemberDataPurgeScheduler`(`@ConditionalOnProperty`) 하나. 매시 정각(Asia/Seoul) `member_withdrawal.status='PENDING' AND purge_scheduled_at <= now()`를 100건씩, 회원 1명당 트랜잭션 1개로 처리 |
| 14일 기준 | `purge_scheduled_at = requested_at + 14일`(탈퇴 요청 시각, 시각 단위). 그 전 로그인 복구는 `CANCELLED` |
| 지우는 것 | `social_account`, `member_preference`, `apartment_favorite`, `report_favorite`, `follow`(양방향), `member_block`(양방향), `notification`(수신), `fcm_token` 삭제. `content_report.reporter_id` NULL. 선택 시 게시글·댓글 soft delete. 회원 행 익명화(이메일·닉네임·비밀번호·프로필 등), Redis refresh token 폐기, 원장 `COMPLETED` |
| **남는 것(개인정보 포함)** | `chat_message`(본문·이미지 파일), `chatbot_conversation`·`chatbot_message`, `field_record`(글 메모·사진·음성)와 `field_record_transcript_segment`(음성 전사), `file_meta`(저장 키·원본 파일명)와 저장소의 사진·음성 원본, `field_visit_route.geometry`(GPS 경로), `member_review`(작성·수신 리뷰 본문), `stt_job`·`photo_job`, 리더였던 `study` 제목 등. 저장소 코드 주석도 "채팅·챗봇·사진·음성 같은 GPS/후속 단계 데이터는 아직 다루지 않는다"고 적는다 |
| 정책과의 관계 | 앱은 "14일 뒤 개인정보를 파기해요", 웹 `/account/delete`는 지우는 항목만 나열하고 남는 항목(채팅·사진·음성·위치·리뷰)을 알리지 않는다. 켜면 위 데이터가 남은 채 원장이 `COMPLETED`가 된다 |
| 부작용 | 탈퇴자가 리더인 진행 중 스터디는 취소되고 참여자에게 알림이 간다(되돌릴 수 없음) |
| 실패·중복 | `FOR UPDATE SKIP LOCKED` + `PENDING` 재확인으로 중복 없음, 회원 단위 롤백. 회원 상태가 `WITHDRAWN`이 아닌 대상은 예외 후 매시 재시도(100건 이상 쌓이면 뒤 대상이 처리되지 않음) |
| 판단 | **보류(false 유지).** 필요한 수정: ① 위 남는 데이터의 파기 또는 익명화 범위 결정과 구현(저장소 원본 포함) ② 남기는 데이터가 있다면 앱·웹·개인정보처리방침에 항목·기간 고지 ③ 이미 `COMPLETED`된 회원도 확장 파기가 처리하도록 설계 ④ 켜기 직전 운영 백업과 `envcheck`의 대상 건수 확인 |
| 운영 건수 | `envcheck`가 건수만 출력(즉시 파기 대상, 24시간·14일 내, 콘텐츠 삭제 선택, 상태 불일치, 원장 없는 탈퇴 회원, 취소될 스터디, 남는 데이터 행 수). 실행 전 NOT_VERIFIED |

#### 8-1-1. BE-016(S15P31F104-55) 이후 절차 (2026-10-29 작성, 2026-10-30 갱신)

> **2026-10-30 갱신:** [BE-031.md](../requirements/BE-031.md) "검증"에 운영 파기 플래그가 **2026-10-28 `true`로 켜졌다**는 기록이 있다(`PURGE_ENABLE_RESULT=PASS`, 즉시 대상 0명, 14일 안 6명). 이 문서 작성 시점(10-27 확인)과 달라 아래 3·7단계의 "켜기 전 승인·스위치"는 이미 지난 일이 됐다. BE-016에서 운영 상태를 다시 확인하지는 않았다(`retentioncheck`의 `CONTAINER SSABANGPALBANG_MEMBER_PURGE_ENABLED`로 확인). 플래그가 켜져 있으면 5단계 backfill SQL을 커밋하는 순간 그 회원들이 다음 정각에 파기되므로, 4단계 백업과 5단계 승인은 그대로 지킨다.

위 표는 develop `0a52dce` 기준 판단 기록이다. BE-016이 판단 칸의 ①~③을 다음처럼 처리했고, ④와 켜는 단계는 아래 절차로 진행한다. 보존 범위 정본은 [DATA_RETENTION_INVENTORY.md](../privacy/DATA_RETENTION_INVENTORY.md) 2-3절이다.

- ① 파기 범위: 탈퇴자가 actor인 팔로우·신청 알림 삭제, 신청 소개글 NULL, `deleteContents=true`면 보낸 쪽지 삭제와 게시글·댓글·아파트 리뷰 본문 비움(게시글 제목도 고정 문구, 이미 삭제된 행 포함), 실패·미요청 STT 음성 24시간 만료 정리. 스터디장이 쓴 스터디 본문은 공동 기록이라 남기고 고지한다. 원장 없는 탈퇴 회원은 V85이 아니라 아래 5단계의 수동 SQL로 처리한다(V85은 인덱스만, CD 마이그레이션 게이트가 INSERT를 막음).
- ② 고지: API.md와 웹 `/account/delete`는 같은 MR에서 맞춘다. 앱 `settings.tsx` 문구는 Deferred(frontend).
- ③ 이미 `COMPLETED`인 회원: `retentioncheck`의 `COMPLETED_REPURGE_DECISION`이 `NOT_NEEDED`일 때만 진행한다. `NEEDED`면 멈추고 재파기 방식을 정한다(스케줄러는 `COMPLETED` 원장을 다시 고르지 않는다).

**순서(앞 단계가 끝나야 다음으로 간다)**

| # | 단계 | 확인 방법 | 기록 |
|---|---|---|---|
| 1 | BE-016 MR(T3 파기 확장, T4 V85 인덱스, T5 STT 만료 정리, 파기 스케줄러 로그 마스킹)이 develop에 병합되고 CD로 운영에 배포됨 | `-Step watch` 또는 `snapshot`: 운영 이미지 revision이 병합 SHA 이후, Flyway top ≥ 83 | SHA·Flyway |
| 2 | 계정 삭제 E2E(테스트 계정) | 로컬: 테스트 계정으로 팔로우·신청·쪽지·챗봇·임장 기록 생성 → 탈퇴 → `purge_scheduled_at`을 과거로 당긴 DB에서 플래그 on 1회 실행 → 인벤토리 "삭제" 행 0행, 게이트웨이 원본 404. 운영: 테스트 계정 탈퇴 접수가 `PENDING` 원장을 만드는지만 확인(운영 DB 시각은 바꾸지 않음) | `docs/review/BE-016_VERIFICATION.md` |
| 3 | 승인 | 1~2 결과와 사전 `-Step retentioncheck` 건수를 Dani에게 전달하고 승인을 받음. 플래그가 이미 켜져 있으므로(위 갱신) 승인 대상은 5단계 backfill이다. 가장 이른 파기 기한(2026-11-10 14:06 KST) 전에 BE-016이 배포돼 있어야 그 회원들이 확장 범위로 파기된다 | 승인 시각·승인자 |
| 4 | backfill 직전 백업 | `-Step rehearsal`로 당일 덤프 생성(또는 승인된 백업), `retentioncheck`의 `DUMP_NEWEST_AGE_DAYS=0` | 덤프 경로·sha256 |
| 5 | 원장 없는 탈퇴 회원 backfill SQL 1회(사람이 실행, Q5) | 아래 SQL. 실행 전 대상 수(2026-10-27 운영 3명)를 세고, INSERT 행 수가 같을 때만 `COMMIT`, 다르면 `ROLLBACK` 후 멈춤. 기존 원장 행은 바꾸지 않는다 | 대상 수·INSERT 행 수 |
| 6 | `-Step retentioncheck` PASS | `WITHDRAWN_MEMBERS_WITHOUT_LEDGER=0`, `CONTAINER SSABANGPALBANG_MEMBER_PURGE_ENABLED` 값 기록(BE-031 기록상 `true`), `COMPLETED_REPURGE_DECISION` 값 기록(10-28 이후 BE-016 배포 전 파기된 회원이 있으면 `NEEDED`일 수 있음 → 재파기 방식 결정) | 건수만 BE-016_VERIFICATION |
| 7 | (플래그가 꺼져 있을 때만) 스위치 켜기 | 아래 "켜는 단계" | 켠 시각 |

5단계 SQL(운영 DB, 쓰기 세션). `psql`을 열어 한 문장씩 실행하고 결과를 확인한 뒤 직접 `COMMIT`한다. 스크립트로 한 번에 흘려보내지 않는다.

```sql
BEGIN;
SELECT count(*) FROM member m
 WHERE m.status = 'WITHDRAWN'
   AND NOT EXISTS (SELECT 1 FROM member_withdrawal w WHERE w.member_id = m.id);
INSERT INTO member_withdrawal (member_id, channel, delete_contents, status, requested_at, purge_scheduled_at)
SELECT m.id, 'APP', FALSE, 'PENDING', COALESCE(m.deleted_at, m.updated_at), COALESCE(m.deleted_at, m.updated_at) + INTERVAL '14 days'
  FROM member m
 WHERE m.status = 'WITHDRAWN'
   AND NOT EXISTS (SELECT 1 FROM member_withdrawal w WHERE w.member_id = m.id);
-- INSERT 행 수가 위 count와 같으면 COMMIT, 다르면 ROLLBACK
COMMIT;
```

- 이 회원들은 탈퇴한 지 14일이 이미 지나 `purge_scheduled_at`이 과거다. 플래그가 켜져 있으면 **커밋 뒤 첫 정각 실행에서 바로 파기된다.** 플래그가 꺼져 있으면 원장만 생기고 켤 때까지 아무 일도 일어나지 않는다.
- `channel='APP'`, `delete_contents=FALSE`는 기록이 없어서 정한 기본값이다(작성 글은 남고 작성자 표시만 바뀐다).

**켜는 단계(사람이 실행, 플래그가 꺼져 있을 때만)**

- `envapply`는 파기 플래그를 바꾸지 않으며 BE-016에서도 코드를 바꾸지 않았다(Q6 결정). 현재 이 플래그를 켜는 검증된 단계는 **없다.**
- 필요한 것: 플래그 전용 승인 단계(예: `envapply`에 플래그 옵션 추가 — 위 선행 조건 확인, CD release lock, `.env.prod` 한 줄 변경, 같은 이미지로 app만 재생성, 다른 설정 해시 불변 확인, 실패 시 원복). `deploy`·`watch`는 `SSABANGPALBANG_MEMBER_PURGE_ENABLED`를 보호 환경변수로 비교하므로(`lib.sh` `PROTECTED_ENV`) 손으로 바꾸면 `watch`가 `PROTECTED_SETTINGS_CHANGED`로 실패한다. 이 단계는 별도 MR·리뷰로 만들고, 만들기 전에 담당자에게 확인한다.
- 켠 뒤 첫 정각(Asia/Seoul) 실행 후 `retentioncheck`: `WITHDRAWAL_PENDING_DUE_NOW=0`(5단계 backfill 원장 포함), `WITHDRAWAL_COMPLETED` 증가, `ACTOR_NOTIFICATIONS_COMPLETED=0`, `APPLICATION_INTROS_COMPLETED=0`, `SENT_MESSAGES_COMPLETED_DELETE_CONTENTS=0`. 결과는 건수만 BE-016_VERIFICATION에 남긴다.
- 문제가 생기면 플래그를 같은 단계로 `false`로 되돌린다. 이미 파기된 회원은 되돌릴 수 없고, 되살리려고 백업을 복원하지 않는다(복원 시에는 [INF-007](../INF-007_OPERATIONS.md) "Backup retention·복원 후 재파기" 절차를 따른다).

### 8-2. 문의 이메일·공개 주소

- 코드: `ssabangpalbang.account-deletion.contact-email`(`/account/delete` 폼·간편 로그인 확인·결과 페이지의 `mailto` 문의 줄), `ssabangpalbang.account-deletion.public-base-url`(카카오·네이버 본인 확인 `redirect_uri`).
- 2026-10-27 공개 `/account/delete`(HTTP 200)에 문의 줄이 없다. 운영 호스트의 Compose 파일은 git 저장소가 아니고 CD가 바꾸지 않으므로 develop의 !47(문의 키 전달)이 반영되지 않았을 수 있다 → `envcheck`로 확인.
- `envapply`: CD 컨트롤러의 release lock 아래에서 `.env.prod`(필요하면 호스트 Compose에 develop과 같은 한 줄)만 바꾸고, 같은 이미지로 app만 재생성, 다른 설정 해시·이미지 ID·Flyway·다른 컨테이너 불변을 확인하며, 실패 시 두 파일과 컨테이너를 되돌린다. 파기 플래그는 쓰지 않고 불변을 확인한다.
- 공개 주소를 `https://ssabangpalbang.kr`로 바꾸면 기존 `f104-deploy-app`이 `https://k15f104.p.ssafy.io`만 허용해 **이후 모든 자동 배포가 `CD_BLOCKED_ACCOUNT_DELETION_ENV`로 실패**한다 → 패치 4차(두 주소만 허용)를 `controller` 단계로 먼저 설치. `envapply -PublicBaseUrl`은 패치 4차 설치, 새 도메인 HTTPS의 `/actuator/health`·`/account/delete` 200, 카카오·네이버 콘솔의 새 콜백 등록 확인(`-OAuthCallbacksConfirmed`)이 없으면 거부한다. `k15f104.p.ssafy.io` API·WebSocket·health 경로는 그대로다.

### 8-3. INF-003 관리자 스크립트(`/home/sangmin-f104/130-apply-ssabangpalbang-kr.sh`)

- 사용자 홈의 파일은 소유자가 언제든 바꿀 수 있다. `domaincheck`(읽기 전용)로 소유자·권한·sha256·전문·참조 경로·위험 명령을 보고 검토한 뒤, 검토한 sha256과 같은 내용을 root 소유 경로에 고정해 실행해야 한다. 스크립트가 다른 파일(설정 템플릿 등)을 읽으면 그 파일도 같이 고정한다.
- develop(!82 병합 `c2fb4ed`)의 `infra/nginx/ssabangpalbang.conf`는 `map $ssabang_connection_upgrade`, `log_format ssabang_safe`, `upstream ssabangpalbang_backend`, `ssl_session_cache shared:SSABANG_SSL`을 전역으로 정의한다. 운영 `k15f104` 설정에 같은 이름이 있으면 `nginx -t`가 실패한다 → `domaincheck`의 `ALREADY_DEFINED` 줄로 확인.
- App Links 최종 판정은 실제 출시 앱 서명 SHA-256 지문 확인 전까지 하지 않는다.

### 8-4. 2026-10-27 15:44 운영 확인(`review`) 결과와 후속 조치

- 무인 자동 배포 1회 확인: golive(13:28, #52 `91680af`) 뒤 사람 명령 없이 app 컨테이너가 15:15 KST에 `0a52dce`(!82 등 병합본)로 교체됨. 15:44에는 #55 `6067080`(V74 포함)을 timer가 배포 중이었다(`watch`로 증빙 수집 예정).
- 회원 파기 대상(건수만): PENDING 5, 지금 기한 도래 0, 14일 안 도래 5(가장 이른 2026-11-10 14:06 KST), 원장 없는 탈퇴 회원 3(스케줄러가 처리하지 않음), 대상자의 남는 데이터 0행. 운영 Compose에는 파기 플래그 줄이 없고 컨테이너에도 없어 꺼져 있다(코드 기본값 false). 보류 유지.
- 문의 이메일: 운영 Compose·`.env.prod`·컨테이너 모두 없음 → `envapply`가 Compose 한 줄(develop과 동일)과 `.env.prod` 값을 넣는다.
- **자동 CD 차단 요인 발견**: develop `940ec40`(박재명, 15:44)의 `V76__add_bm_ad_photos.sql`이 PL/pgSQL 트리거 함수(`$body$`)를 만든다. 컨트롤러 정책은 달러 인용 SQL을 무조건 `DOLLAR_QUOTED_SQL_REQUIRES_REVIEW`로 멈추므로 이후 모든 develop 빌드(!73 병합 포함)가 운영에 반영되지 않는다(운영은 이전 버전 유지, 데이터 변경 없음).
  - 패치 4차: 사람이 검토한 **그 바이트**(sha256)가 root 소유 `/etc/f104-reviewed-migrations.sha256`에 있을 때만, 본문만 있는 `CREATE FUNCTION f() RETURNS TRIGGER LANGUAGE plpgsql`과 단순 `CREATE TRIGGER ... EXECUTE FUNCTION f()`를 허용한다. 파일의 나머지는 기존 규칙을 그대로 통과해야 하고, 백업·격리 복원·Flyway·행 수 검증도 그대로 한다. 한 글자만 바뀌어도 다시 검토가 필요하다.
  - V76 검토: 새 테이블 6개(CHECK·UNIQUE·기존 테이블 FK), 부분 유니크 인덱스, 새 테이블 간 FK 추가, 예외만 던지는 트리거 함수와 그 함수를 부르는 새 테이블 트리거 2개. 기존 데이터 변경 없음. sha256 `4a0920ba1d0466c68f0f4c0e14446d0575287b210d0e11472189881d8b3f745f`. V74(인덱스), V77(새 테이블)은 기존 규칙 통과. V75는 없음(번호 공백, Flyway 영향 없음).
  - `migreview` 단계가 CI 성공 빌드의 파일이 그 sha256과 같을 때만 기록한다.
- INF-003 스크립트 검수(sha256 `8131123b…`, 소유 `sangmin-f104` 644, 디렉터리 750):
  - 기존 사이트 파일 `ssabangpalbang-f104`의 `server_name`(80·443 두 블록)에 새 도메인을 더하고, 443 블록 첫 `location /` 앞에 앱 링크·공유 경로를 넣는다. 저장소 `ssabangpalbang.conf`를 설치하지 않으므로 전역 이름 충돌이 없다(운영에 해당 이름 0건). `/report/{id}`는 Spring `ReportShareLandingController`가 응답하므로 nginx 경로가 없어도 된다.
  - 보완이 필요한 점: 실제 인증서 요청 전 dry-run이 없고, 롤백이 nginx 파일만 되돌린다. 앱 링크 디렉터리를 `current/` 없이 개발자 계정 소유로 만들고 공유 파일·`assetlinks.json`은 배치하지 않는다(공식 도메인의 앱 링크 검증 파일과 랜딩 스크립트를 관리자 아닌 계정이 바꿀 수 있게 됨).
  - `domainapply`가 검수한 바이트를 root 소유 `/usr/local/lib/f104-ops/`(0700)에 고정하고, 스크립트의 `patch_conf`를 사본에 적용해 diff·443 블록 위치·`nginx -t`를 확인한다(plan). apply는 CD lock 아래에서 `/etc/nginx`·`/etc/letsencrypt` 백업(root 전용), 후보 적용, 공유 파일(root 소유, CI 검증 커밋에서), certbot dry-run, 스크립트의 certbot 명령, 두 도메인·HTTP→HTTPS·`/ws` 응답 불변·인증서·갱신 dry-run 확인, 실패 시 원래 사이트 파일 복원.
  - `assetlinks.json`은 Play 출시 앱 서명 SHA-256(EAS #133, 효정·재명 담당 확인)이 있어야 `infra/nginx/install-app-link-assets.sh`로 설치한다. 그 전까지 앱 링크 미완료.
- 실행 순서(운영 변경을 겹치지 않게): ① `prepare` = `controller`(패치 4차) → `migreview`(V76) → `envapply`(문의 이메일) → `domainapply` plan ② `머지승인` 후 MR !73 병합 → Jenkins → timer 자동 배포(V74·V76·V77 마이그레이션 포함) → `watch` ③ `domainapply -DomainMode apply` ④ 카카오·네이버 콜백 등록 확인 후 `envapply -PublicBaseUrl https://ssabangpalbang.kr -OAuthCallbacksConfirmed`.

### 8-5. 2026-10-27 17:15 `prepare` 결과와 수정

- `controller` PASS: 패치 4차 설치(`f104-auto-deploy` `8158af05…`→`3e0a5b70…`, `f104-deploy-app` `0e7d806f…`→`c61ae76d…`, self-test PASS). `migreview` PASS: V76 sha256 일치, `/etc/f104-reviewed-migrations.sha256`(root 644)에 기록, 컨트롤러가 기록을 읽음.
- 그 사이 무인 자동 배포가 한 번 더 됐다: 운영 `259ff1c`, Flyway 74(V74 자동 이행), 실패 이력 0. #60 `2f88159`(V76 포함)는 패치 4차 설치 전에 timer가 시도해 실패 표시가 남았다(원인 확인은 `resume`의 `diagnose`가 STOP 코드로 출력). timer는 이 SHA를 건너뛰고, 다음 develop 성공(MR !73 병합 포함)은 V76 검토 기록으로 이행된다.
- `envapply` FAIL `COMPOSE_ANCHOR_MISSING`(아무것도 바꾸지 않음): 운영 기본 Compose에는 계정 삭제 공개 주소 줄이 없고, 컨테이너의 값은 override 파일에서 온다. 수정: 실행 중 app 컨테이너의 `config_files` 라벨에 있는 파일 전부(Compose 순서, 나중 파일 우선)와 `.env.prod`를 백업하고, ① `.env.prod`에 값 설정 → ② Compose가 이미 그 값을 넘기면 끝(env_file 등) → ③ 아니면 키를 실제로 정의한 파일의 줄만 수정(리터럴 값) 또는 문의 키를 기본 주소 줄 옆(같은 들여쓰기·형식)에 추가 → ④ 기본 주소 줄도 없으면 기본 파일 app `environment` 블록 끝에 추가. 같은 키를 두 번 넣지 않고, 마지막 줄에 줄바꿈이 없어도 붙여 쓰지 않는다. 키 정의 위치(파일:줄, 값 없이)를 출력한다. 실패 시 모든 파일 원복.
- 검증용 stub에 Compose 렌더러(`tests/compose_render.py`: 파일 순서 병합, map/list 형식, env_file, `${VAR:-기본값}`)를 추가하고 운영과 같은 배치(기본 파일에 줄 없음, override에 공개 주소)로 실패 재현·성공·반복 실행·env_file·앵커 없음·리터럴 교체를 검증.
- 이어서 실행: `resume` = `diagnose`(읽기 전용) → `envapply` → `domainapply` plan. `controller`·`migreview`는 다시 하지 않는다.
