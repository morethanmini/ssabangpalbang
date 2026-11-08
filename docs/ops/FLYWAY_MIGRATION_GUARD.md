# Flyway 변경 사전 가드 (OPS-FLYWAY-001 / S15P31F104-280)

## 왜 필요한가

V51→V53 같은 적용 이력 변경과 미지원 SQL을 운영 CD에서 처음 발견하지 않도록 한다. 가드는 SQL을 실행하지 않고 Git blob을 검사한다. 2026-11-05 사용자 승인 정책은 검증 가능한 순수 트리거에 한해 개별 사람의 해시 승인을 자동 문법 검사로 대체한다. 기존 이력 보호·백업·격리 복원·Flyway 검증을 제거하거나 자동 통과시키지 않는다. 아래 정책은 **코드 기준**이며 운영 설치 전에는 기존 live 정책이 계속 적용된다.

## 사람 승인 없는 자동 트리거 정책 (v5)

- V76·V97에서 사용하는 인자 없는 PL/pgSQL trigger 함수와 같은 파일의 `BEFORE UPDATE/DELETE ... FOR EACH ROW` 연결만 자동 검증한다. 단순 unquoted 이름과 public schema만 지원한다.
- 본문은 BEGIN/END, IF/ELSIF/ELSE, OLD/NEW 필드·TG_OP·NULL/고정 리터럴의 순수 조건식, OLD/NEW의 to_jsonb 및 고정 키 제외, 고정 메시지/SQLSTATE의 RAISE EXCEPTION, RETURN NEW/OLD/NULL만 허용한다. `SELECT/PERFORM`, 동적 SQL, 임의 호출·대입·루프·SECURITY DEFINER·search_path 변경 등은 거부한다.
- 함수/트리거 참조 불일치·중복, INSERT/AFTER/statement trigger, 알 수 없는 문법은 거부한다. 사람이 해시를 등록해도 이 제한을 우회하지 못한다. 전체 PostgreSQL/PLpgSQL의 안전성을 증명하는 범용 파서는 아니다.
- 검증된 함수/트리거 쌍만 있는 파일은 유효한 DDL이므로 허용한다. 실제 빈 파일·주석뿐인 파일, 뒤에 붙인 미지원 일반 SQL은 계속 거부한다. 함수 안 위험 코드와 주석/문자열 속 단어를 구분한다.
- 기존 번호·파일명·checksum·이력 불변 검사 및 일반 additive SQL 제한은 그대로다. 승인 export의 신선도/H1 연계 계약도 유지하지만, 통과한 순수 트리거마다 운영자가 새 승인 해시를 등록할 필요는 없다.
- **MR PASS는 문법 부분집합 판정이지 실제 DB의 함수 해석까지 증명하지 않는다.** CD는 DB 변경 전과 실마이그레이션 직전에 읽기 전용 트랜잭션/pg_catalog 고정 경로로 카탈로그를 확인한다. 격리 복원 DB에서 실제 마이그레이션 후 `pg_trigger.tgfoid`가 검증한 public 함수에 연결되는지도 확인한 뒤에만 운영 마이그레이션을 허용한다.
- 생성 역할의 현재 schema는 public이어야 하고 qualified/unqualified 함수 연결을 혼용하지 않는다. pg_catalog 밖의 to_jsonb, 관련 builtin 피연산자 연산자·사용자 implicit cast/행 cast, 대상 테이블의 사용자 타입·I/O 등 불확실한 dispatch는 `AUTO_TRIGGER_CATALOG_UNSAFE`로 차단한다. 이는 보수적 검사이므로 무해한 확장/오버로드도 거부할 수 있다. 미확인 카탈로그는 사람이 해시를 등록해 통과시키지 않는다. 표준 카탈로그와 배포 중 DDL 통제가 신뢰 전제이며 악의적인 DB superuser·모든 동시 카탈로그 변경까지 방어한다고 주장하지 않는다.

## 개발자 로컬 검사

Python 3.10+ 표준 라이브러리만 필요하다. 임의로 전역 패키지/Git hook 설정을 바꾸지 않는다.

```sh
git fetch --no-tags origin refs/heads/develop:refs/remotes/origin/develop
python infra/cd/migration_guard.py --repo . --base origin/develop --head HEAD
```

검사는 작업 폴더가 아닌 커밋의 바이트를 본다. 미커밋 변경은 검사 대상이 아니다. 이미 develop에 있는 SQL의 수정·삭제·이름/권한 변경, 중복/동등 버전(V1/V01/V1.0 등), 낮은 번호, 콜백·중첩·심볼릭 링크는 차단한다. 새 파일에 대해서만 SQL 정책을 적용한다. 단순 `ADD NOT NULL`처럼 이전 앱 INSERT를 깨는 변경도 기본값 없이는 차단한다.

최신 develop의 마이그레이션이 소스 브랜치에 빠져 있어도 차단하므로, 오래된 브랜치는 최신 develop을 반영한 후 다시 검사한다. 운영 CD가 허용하지 않는 SEQUENCE·EXTENSION·CONCURRENTLY 인덱스·일부 COMMENT/ALTER 형식은 일반 additive 분류에 해당해도 사전 차단한다.
현행 CD가 해석하지 못하는 복잡한 따옴표 식별자(공백·구분자·이스케이프 또는 금지 키워드 포함)도 보수적으로 거부한다. 일반적인 단순 식별자와 문자열 리터럴은 별도로 처리한다.
`$` 포함 식별자·`${...}`/`$1` placeholder, 파일명 설명의 `-`/`.` 및 `R__` repeatable migration도 현재 허용하지 않는다. PostgreSQL 자체의 지원 여부가 아니라 **현행 F104 CD와의 교집합**을 검사하는 정책이다. 검사를 끄거나 해시 승인으로 우회하지 않고 운영 담당자와 별도 변경 설계를 검토한다.

`--reviews <public-copy>`는 로컬 참고용일 뿐 운영 승인 증거가 아니다. 서버 CI는 MR 외부의 보호된 검토 기록만 사용한다. 편의용 `infra/cd/hooks/pre-push`는 기존 hook과 충돌 여부를 확인한 뒤 명시적으로 연결한다. MR 병합 전에는 다른 작업 브랜치가 아직 가드를 포함하지 않을 수 있으므로 전역 hooksPath를 바꾸지 않는다.

종료 코드: `0 PASS`, `1 BLOCKED`, `2 ERROR`. 파일명은 JSON escape되며 SQL 원문/리터럴/API 오류 본문/토큰은 로그로 출력하지 않는다.

## 차단 시 조치

- `IMMUTABLE_MIGRATION_CHANGED`: 기존 파일은 원래대로 복구하고 새 버전으로 별도 변경 작성. 이미 적용된 파일 번호를 옮기거나 Flyway repair로 숨기지 않는다.
- `DUPLICATE_VERSION` / `OUT_OF_ORDER_VERSION`: 최신 develop을 반영하고 사용하지 않은 높은 번호 선택. 동시 MR은 병합 전에 재검증한다.
- `UNSUPPORTED_SQL` / `UNSUPPORTED_TRIGGER_SQL_*`: 해시 승인만으로는 통과하지 않는다. 자동 허용 문법 밖의 함수·DO·DML·DROP 등은 별도 안전한 변경 설계가 필요하다. 검사 경계를 넓히거나 SQL 본문을 가린 채 승인하지 않는다.
- `AUTO_TRIGGER_CATALOG_UNSAFE`: 현재 schema·동명 callable/operator/cast·타입 또는 실제 트리거 연결의 불확실성이다. 운영 DB를 임의 수정하지 말고 정제된 코드와 검사 환경을 기록한 뒤 별도 안전한 SQL/환경 설계를 검토한다. 네트워크/조회 오류도 성공으로 처리하지 않는다.
- `STALE_SOURCE` / `STALE_TARGET` / `STALE_REVIEWS`: 입력이 검사 중 바뀌었으므로 새 입력으로 다시 검사한다. 이전 커밋 결과를 새 커밋 성공으로 돌리지 않는다.
- 검토 export/API/인증 오류: 새 성공으로 처리하지 않는다. 설정·운영 가용성을 복구한 뒤 재실행한다.

## 운영 담당자: 병합 전 트리거 검토 등록

**이 절차는 기존 v4 운영 release와 과거 승인 이력의 호환용이다.** v5 자동 정책을 MR guard와 CD 양쪽에 설치한 뒤에는 허용된 순수 트리거의 개별 해시 등록이 필요 없으며, 미지원 함수는 해시로도 통과하지 않는다. 이 문서의 코드 변경만으로 기존 서버의 검토 조건이 사라지지는 않는다.

현행 `ops/migreview.sh`는 성공한 develop CI의 파일만 읽으므로 병합 전 승인이 필요한 경우 아래 경로를 사용한다. 반드시 사람의 SQL 본문 검토가 먼저다. CI는 이 명령을 호출하지 않으며 `--confirm-reviewed`를 자동으로 붙이지 않는다.

```sh
# F104의 신뢰 가능한 서버 checkout에서, 실제 MR 번호로 변경
git fetch --no-tags origin refs/heads/develop:refs/remotes/origin/develop refs/merge-requests/NNN/head:refs/remotes/origin/mr/NNN
# 원격 F104, 최신 MR 소스 SHA, 새 파일의 정확한 SHA-256을 직접 대조/검토
sudo python3 /usr/local/lib/f104-migration-guard/current/ops/migration_review.py \
  --repo /path/to/trusted/f104/checkout --mr NNN --source-sha FULL_40_HEX_SHA \
  --filename V100__example.sql --sha256 FULL_64_HEX_SHA256 \
  --reviewed-by ACTUAL_OPERATOR --confirm-reviewed
```

`/etc/f104-reviewed-migrations.sha256`(기존 root 소유, group/world 쓰기 금지, 심볼릭 링크 금지)에 append만 한다. 원본 migration·기존 이력·CD 컨트롤러는 바꾸지 않는다. 파일이 한 바이트라도 달라지면 이전 승인으로 통과하지 않는다. 승인해도 CD가 허용하는 body-only PL/pgSQL trigger 함수와 단순 trigger 외 SQL은 통과하지 않는다.

## CI 신뢰 경계·구성

- 전용 `F104-flyway-guard` 잡은 전체 앱 빌드 담당 OPS-CICD-003/278과 별개다. `F104-backend-ci`, ready 파일, 기존 배포 컨트롤러를 변경하지 않는다.
- Python 실행 코드/의존 모듈은 root가 `/opt/f104-migration-guard/releases/<검토한 Git SHA>/`에 설치한다. Jenkinsfile은 그 절대 경로를 고정한다. MR의 스크립트나 Jenkinsfile은 실행하지 않는다.
- 신뢰된 잡 정의 안의 bootstrap이 **release 코드를 import하기 전** `/`부터 release까지 디렉터리와 실행 파일·의존 모듈 5개를 `lstat`으로 검사한다(`trigger_sql_policy.py` 포함). 경로는 소문자 40자리 SHA의 직접 자식만 허용하며 root 소유·group/world 쓰기 금지·심볼릭 링크 금지를 확인한다. 별도 bytecode cache는 거부하고 `python -I`로 환경·작업 폴더의 Python 주입을 차단한다. release를 `sys.path`에 추가하지 않고 의존 모듈 4개를 검증한 정확한 source 경로에서 순서대로 로드하므로 동일 이름의 미검증 package나 표준 라이브러리 shadow 파일을 실행하지 않는다. 설치 시 source 파일만 복사하며 `__pycache__`를 포함하지 않는다.
- 신뢰 가정: 서버의 root 소유·운영체제로 관리되는 Python 3 실행 파일과 시스템 표준 라이브러리는 신뢰한다. `python3 -I`는 환경/작업 폴더 주입을 제한하지만, 이 bootstrap이 Python 실행 파일·시스템 표준 라이브러리 경로의 소유권·권한까지 별도로 검사하는 것은 아니다.
- SCM은 F104 develop 및 MR 객체만 읽는다. MR 소스는 checkout/실행하지 않는다. 같은 프로젝트(1456075)에서 develop을 대상으로 한 MR만 검증한다.
- 호스트 root의 별도 `f104-migration-review-export.timer`가 30초마다 실제 승인 파일을 소유자·권한·심볼릭 링크까지 확인하고 **공개 해시 기록만** Jenkins의 root-owned `/opt/f104-migration-guard/review-snapshot.json`으로 원자적으로 전달한다. SQL·키·DB·운영 환경변수는 전달하지 않으며 `/etc`나 운영 볼륨을 Jenkins에 mount하지 않는다.
- 스냅샷은 90초가 지나거나 5초 넘게 미래 시간이면 거부한다. 호스트 승인 파일 읽기가 실패하면 오류 스냅샷을 게시한다. exporter 중단·복사 실패도 TTL 이후 차단된다. 생성 시각만 바뀐 export는 새 승인으로 보지 않는다.
- 잡은 동시 1개, 4분 제한, 1분 간격이다. root exporter는 96MiB/CPU25%/15초 제한이다. 새 토큰은 승인된 F104 프로젝트 한정 Developer `api`, 30일 만료, Jenkins ID `f104-gitlab-migration-status`. 이는 상태 기록만의 세분화된 권한이 아니라 해당 프로젝트 API 권한이므로 다른 용도로 재사용하지 않는다.
- GitLab 상태 이름은 `flyway-guard`. 매번 Git blob을 실제 검사하며, 공개 상태 문자열을 검증 근거로 신뢰하지 않는다. 현재 인증된 봇이 현재 MR pipeline에 기록한 동일 소스·develop·승인 digest·가드 버전·동일 판정(성공 또는 같은 실패 코드)일 때만 중복 상태 쓰기를 생략한다. 이 경우에도 입력 신선도를 다시 확인한다. 입력 또는 pipeline이 검사 중 바뀌면 성공을 기록하지 않는다. 봇 자신의 식별은 고정된 GitLab `/api/v4/user` 읽기만 추가 사용한다. API/입력 오류로 실제 검사를 마치지 못한 경우 중복 실패 캐시를 재사용하지 않는다.
- 검사 전 장애의 노이즈: exporter 중단·export 만료·Git 읽기 오류 등으로 blob 검사와 신선도 확인을 끝내지 못하면, worker가 실행되는 동안 열린 각 대상 MR에 매분 `pending → failed`가 새로 기록되어 status 행·알림·웹훅이 반복될 수 있다. 일시 오류 뒤 회복된 입력으로 이전 실패를 재사용하지 않기 위한 의도된 동작이며, 장애 원인 복구 후 실제 재검증으로 정상화를 확인한다.
- fork/닫힌 MR/개별 API 오류가 한 건 있어도 나머지 MR 검사를 계속하고 전체 잡은 비정상 결과를 표시한다.
- F104의 `Pipelines must succeed`는 활성화되어 있으나 **특정 외부 status 이름의 필수 실행을 보장하는 기능은 아니다**. 전체 CI만 있는 성공 pipeline이 생길 수 있어 278과의 H1 연동 검증 전에는 완전한 병합 차단을 주장하지 않는다. 다른 프로젝트 설정은 바꾸지 않는다.

### 롤아웃 순서

1. 가드 코드 테스트·독립 리뷰·커밋 → 공개 코드만 host와 Jenkins의 root-owned release 디렉터리에 설치. 토큰 원문을 archive·스크립트·로그에 넣지 않는다.
   v5에서는 `trigger_sql_policy.py`를 포함한 모듈 5개와 bootstrap/digest를 함께 교체해야 한다. CD는 검토한 보호 도구의 `patch_controller.py` v5가 공통 파서 원문을 컨트롤러에 내장한다. 기존 정확한 원본/backup hash 대조·self-test·원자 교체를 유지하며 앱 release/MR 경로에서 정책을 import하지 않는다. 운영 설치/patch 실행은 별도 승인 후 담당자가 수행하고, MR 가드만 먼저 완화하여 CD는 계속 사람 승인을 요구하는 불일치를 방치하지 않는다.
2. root exporter unit/timer 설치 후 root-owned/신선도/실제 승인 digest 일치 확인. 기존 CD timer/service는 변경하지 않는다.
3. `Jenkinsfile.migration-guard`의 `__GUARD_RELEASE__`만 검토한 SHA로 치환한 별도 잡과 승인된 secret binding 구성. 처음에는 자동 실행을 보류하고 수동 검증한다.
4. F104 테스트용 MR에서 정상 PASS, 의도된 미지원 SQL FAIL, source/target 변경 재검증을 확인한다. 실제 업무 이슈/운영 데이터는 사용하지 않는다. 실패 MR의 `ci_must_pass`/비활성 병합 버튼을 확인하며, 승인 없는 MR 병합 API 호출은 하지 않는다.
5. 기존 열린 MR을 검사한 뒤 1분 polling과 F104 병합 필수 검사를 활성화한다. 소스·설정·상태 기록의 SHA와 증거를 Jira 280에 기록한다. 미구성 항목이 있으면 Done으로 숨기지 않는다.

### 한계

이 검사는 SQL의 실행 성공·대용량 DDL 부하·모든 보안 취약점을 보장하지 않는다. 실제 DB의 Flyway 검증/백업/격리 복원이 계속 필요하다. GitLab tier/설정에 따라 새 target 병합/승인 취소와 polling 사이의 짧은 경합이 있을 수 있다. 보호된 develop 최신 반영 후 재검증을 원칙으로 하고, merged-results/merge-trains를 이용하지 않는 환경에서 완전한 원자적 병합 보장을 주장하지 않는다. 관리자 우회나 만료된 봇 토큰도 자동으로 복구했다고 가정하지 않는다.

특히 exporter의 90초 TTL은 **다음 worker 실행 시** 검증된다. worker가 멈추면 이미 기록된 GitLab PASS가 자동 만료되지 않는다. status 생성 시각도 중복 쓰기 생략 때문에 heartbeat가 아니다. 별도 신선도 연계 없이 과거 PASS만 확인하는 방식은 fail-closed라고 부르지 않는다.

운영 감시·장애 대응·권한/278 연동 인계는 [2026-11-02 검토 대응 기록](FLYWAY_GUARD_REVIEW_20261102.md)을 따른다. 이 문서 추가가 실제 모니터·우회·노드·권한 변경을 실행했다는 뜻은 아니다.

## 검증

```sh
python -m pytest infra/cd -q
python -m unittest discover -s infra/scripts/tests -p test_backup_restore_guards.py
```

테스트용 Linux root 환경에서만 실행하는 승인 파일 append/권한 테스트는 별도로 확인한다. Windows skip은 해당 검증 완료를 의미하지 않는다.

공식 API 근거: [GitLab external commit statuses](https://docs.gitlab.com/ci/ci_cd_for_external_repos/external_commit_statuses/), [Commits API](https://docs.gitlab.com/api/commits/#set-commit-pipeline-status). 외부 상태는 기존 pipeline에 붙거나 external pipeline을 만들 수 있으므로 중복 pipeline과 source ref를 주의한다.
