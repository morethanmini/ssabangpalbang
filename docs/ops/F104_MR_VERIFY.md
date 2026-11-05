# F104 MR 병합 전 검증(S15P31F104-278, OPS-CICD-003)

develop 대상 MR마다 **develop에 병합한 결과**를 Jenkins에서 검사하고, 결과를 GitLab 커밋 상태 `f104-mr-verify`로 남긴다. GitLab "파이프라인 성공 시에만 병합"을 켜면 실패한 MR은 병합할 수 없다. 기존 develop CI(`F104-backend-ci`)와 EC2 자동 CD는 바꾸지 않는다.

## 1. 구성

| 파일 | 역할 |
|---|---|
| `infra/ci/mr-verify/Jenkinsfile` | 잡 `F104-mr-verify` 정의. 5분마다 1건, 동시 실행 1개, 60분 제한 |
| `infra/ci/mr-verify/mr_verify.py` | GitLab API: 다음 검증 MR 선택, 커밋 상태 기록(표준 라이브러리만, 토큰은 헤더로만) |
| `infra/ci/mr-verify/run_checks.sh` | 자원 관문, develop 병합, 바뀐 경로별 검사, 격리 컨테이너 실행, 운영 health 기록 |
| `infra/ci/mr-verify/gradle-memory.init.gradle` | 컨테이너 안 test 메모리(develop CI init script와 같은 값) |
| `infra/ci/mr-verify/tests/` | 63개 테스트(선택·상태·토큰 비노출·관문·병합·격리·중단·CD 경로·`flyway-guard` 연계) |

**흐름**: 관문(develop CI 실행 중이거나 `MemAvailable` < 4096MiB면 이번 주기 건너뜀) → develop 외 대상 MR에 "검증 대상 아님" `success` 표시 → 선택(target develop·같은 프로젝트·draft 아님, 그 브랜치 상태가 없는 SHA 중 가장 오래 기다린 1건) → `running` → MR head를 develop에 `--no-ff` 병합 → `backend/` 변경이면 `./gradlew test`, `frontend/` 변경이면 `npm ci && npm run typecheck && npm test` → `failed` 또는 `flyway-guard` 확인 후 `success`.

**`flyway-guard` 연계(!206 H1)**: 검사가 통과해도 `success`는 `mr_verify.py pass`로만 올린다. MR의 현재 head SHA가 검증한 SHA와 같고, MR head pipeline이 그 SHA의 것이며, **그 SHA·브랜치·pipeline ID에 속한 `flyway-guard` 중 가장 최근 실행(재시도 포함, id 최대)**이 가드 봇(`FLYWAY_GUARD_AUTHOR_ID`, 기본 33948)이 쓴 `success`일 때만 그 pipeline ID로 `success`를 기록한다. 결과 없음·failed·pending·running·canceled·skipped·다른 작성자·다른 SHA/pipeline의 PASS·재시도 전 PASS는 모두 `canceled`(재시도 대상)로 남겨 병합을 막고 Jenkins 빌드도 실패로 끝난다. `status ... success`는 CLI에서 거부한다.

**상태 의미**: `success`·`failed`는 그 SHA에서 끝(새 push = 새 SHA라 다시 검증). `canceled`는 인프라 오류(이미지 받기·복사 실패, 메모리 초과 종료, 시간 초과, 자원 보호 중단)라 최대 3회 다시 시도. `running`이 60분 넘게 멈추면 다시 시도. 같은 SHA를 다시 검증하려면 잡을 **Build with Parameters → `FORCE_MR_IID`=MR 번호**로 실행한다.

**실행 중 보호**: 30초마다 운영 health·메모리를 기록하고, 그 사이 develop CI가 시작되거나 `MemAvailable` < 1536MiB가 되면 검사 컨테이너를 멈추고 `canceled`(재시도)로 남긴다.

## 2. 격리(배포 큐·운영 보호)

- 잡 정의·스크립트는 항상 **develop 브랜치**에서 읽는다. MR이 검증 방법을 바꿀 수 없다.
- MR 코드는 `.mr-verify/src`에 데이터로만 받고, 실행은 `docker create` → `git archive | docker cp -` → `docker start -a`의 일회용 컨테이너에서만 한다. **바인드 마운트 없음**(Jenkins 홈·Docker 소켓·호스트 경로가 컨테이너에 없다). 마운트는 검증 전용 의존성 캐시 볼륨(`f104-mr-verify-gradle`, `f104-mr-verify-npm`)뿐이다.
- 컨테이너 제한(기본값, 환경변수로 조정): `--memory 3072m`(swap 동일), `--cpus 1.5`, `--pids-limit 2048`, `--cap-drop ALL`, `no-new-privileges`. Gradle은 빌드를 클라이언트 JVM 안에서 실행(768m, metaspace 384m), test JVM 1024m(metaspace 256m, 40클래스마다 새 JVM, fork 1) → 최대 약 2.6GB.
- 네트워크: 검사 컨테이너는 전용 브리지 `f104-mr-verify`(컨테이너 간 통신 끔)에만 붙는다. 의존성 내려받기에 인터넷이 필요하므로, **호스트에서 이 네트워크가 메타데이터 서비스·호스트·사설 대역에 닿지 못하게 막는 것이 설치 조건**이다(3-1).
- 공유 캐시: 매 실행 전 develop 쪽 명령이 Gradle 캐시의 `init.d`·`gradle.properties`를 지운다(앞선 MR이 심은 설정 차단). npm은 lock 파일 해시로 무결성을 확인한다.
- 검증 잡은 `f104-cd/requests/*.ready`·`.f104-ci-sha`·archive를 쓰지 않는다. CD 컨트롤러는 `jobs/F104-backend-ci`만 읽는다(`infra/cd/ops/lib.sh` `JOB`, `infra/cd/patch_controller.py` 빌드 glob). 테스트 `test_isolation.py`가 두 쪽을 함께 확인한다.
- develop CI 잡 폴더는 "실행 중인가"를 보려고 최신 빌드 로그 끝만 읽는다(`lib.sh`와 같은 규칙).

## 3. 설치(사용자 실행, 운영 Jenkins·GitLab 변경)

### 3-1. 설치 전 확인(읽기 전용)
Jenkins 컨테이너 안에서 `bash`, `git`(2.39.1 이상), `docker`(CLI·데몬 접근), `python3`(없으면 `python:3.12.7-alpine3.20` 컨테이너로 대신 실행, 설치 때 digest로 고정 권장) 유무, `/proc/meminfo`의 `MemTotal`·`MemAvailable`, 운영 app·ai 컨테이너 이름을 확인한다. **메모리 기준값(시작 4096MiB, 중단 1536MiB, 컨테이너 3072m)은 실측 전 추정값**이라 이 확인 결과로 조정한다.

설치 조건(운영 서버 변경, 사용자 승인 후):
- 실행기(executor) **2개 이상**: 1개면 검증이 최대 60분 동안 develop CI와 자동 CD를 지연시킨다(2개면 develop CI가 시작될 때 검증이 스스로 중단한다).
- EC2 메타데이터: IMDSv2 필수 + hop limit 1(컨테이너에서 IAM 자격증명을 받지 못하게).
- `DOCKER-USER` 규칙: `f104-mr-verify` 네트워크 대역에서 `169.254.169.254`·호스트 주소·사설 대역(10/8, 172.16/12, 192.168/16)으로 가는 트래픽 차단(인터넷만 허용). 네트워크는 첫 검증 때 만들어지므로 미리 `docker network create --driver bridge -o com.docker.network.bridge.enable_icc=false f104-mr-verify`로 만들고 대역을 확인한다.

### 3-2. 상태 기록 토큰
GitLab 프로젝트 → Settings → Access tokens: 이름 `f104-mr-verify-status`, 역할 **Developer**, 범위 **`api`**(커밋 상태 기록에 필요한 최소 범위), 만료일 지정. 값은 Jenkins 자격증명(Secret text, ID `f104-gitlab-status-token`)에만 넣고 채팅·Jira·Git·로그에 남기지 않는다.

### 3-3. Jenkins 잡
New Item → Pipeline `F104-mr-verify` → Pipeline script from SCM: 저장소 URL·읽기 자격증명은 `F104-backend-ci`와 같게, Branch `*/develop`, Script Path `infra/ci/mr-verify/Jenkinsfile`. 처음 실행에서 "Scripts not permitted"가 나오면 표시된 서명(`scm.userRemoteConfigs` 등)만 승인한다.
선택 환경변수(Manage Jenkins → System → Environment variables): `MR_VERIFY_HEALTH_CONTAINERS`(운영 app·ai 컨테이너 이름, 공백 구분), `MR_VERIFY_MIN_AVAILABLE_MIB`, `MR_VERIFY_MEMORY`, `MR_VERIFY_CPUS`.

**시범 운영 스위치(기본 꺼짐)**: `MR_VERIFY_AUTO`가 `true`가 아니면 5분 정기 실행은 아무 상태도 남기지 않고 끝난다(빌드 설명 `trial mode`). 이때는 Build with Parameters의 `FORCE_MR_IID`로 지정한 MR 하나만 검증한다. GitLab "Pipelines must succeed"가 켜져 있어 `true`로 바꾸는 순간 모든 develop MR의 병합 조건이 되므로, 시험이 끝난 뒤에만 켠다.

### 3-4. 실측(AC1·3·4·5)
1. 시범 모드(`MR_VERIFY_AUTO` 없음)에서 시험 MR 2건: 정상 변경 1건, 일부러 실패하는 단위 테스트 1건을 각각 `FORCE_MR_IID`로 실행 → MR 화면에 `f104-mr-verify` PASS/FAIL 확인(AC1·2). 다른 MR에는 상태가 생기지 않는지도 확인한다.
2. "Pipelines must succeed"(2026-11-02 이미 켜짐, `flyway-guard`와 함께 적용) 상태에서 실패 시험 MR의 병합 시도가 거부되는지 확인(AC3). 시험 MR은 병합하지 않고 닫는다.
3. 팀 공지(MR당 검증 약 15~20분 동안 병합 불가, 실패 시 수정 push 또는 `FORCE_MR_IID` 재검증) 뒤 `MR_VERIFY_AUTO=true` → 열린 develop MR이 순서대로 검증되고, develop 외 대상 MR은 "검증 대상 아님" `success`로 막히지 않는지 확인한다.
4. 검증 성공 뒤 기존 `snapshot`으로 CD 큐에 MR SHA의 `.ready`가 없고 컨트롤러가 대상을 바꾸지 않았는지 확인(AC4).
5. 검증 빌드 로그의 `HEALTH_BEFORE`·`HEALTH_SAMPLE`·`HEALTH_AFTER`(app·ai health, `AVAILABLE_MIB`, 검증 컨테이너 메모리)로 실행 중 운영 health 유지 확인(AC5).

## 4. 멈추기·되돌리기

- 검증 잡이 멈추거나 오판하면 먼저 `MR_VERIFY_AUTO`를 지워 시범 모드로 되돌린다(새 상태가 더 생기지 않음). 이미 `running`·`failed`로 막힌 MR은 `FORCE_MR_IID` 재검증으로 푼다. "Pipelines must succeed"를 끄면 `flyway-guard` 차단도 함께 풀리므로 마지막 수단이다.
- 운영 health가 떨어지면 잡 Disable이 우선이다. 남은 컨테이너는 `run_checks.sh cleanup`(라벨 `com.ssabangpalbang.mr-verify`만 지움).
- 토큰은 GitLab에서 Revoke, Jenkins 자격증명 삭제.

## 5. 한계

- `flyway-guard` 연계는 `success`를 올리는 시점의 GitLab 기록만 본다. 가드·exporter가 지금 정상 가동 중인지(최근 poll·export 신선도)는 확인하지 않는다. `success`를 올린 뒤 같은 SHA에 새 pipeline이 생기면 그 pipeline에는 `f104-mr-verify`가 없다(새 push는 새 SHA라 다시 검증된다).

- 상태는 SHA 단위다. 검사 뒤 develop이 바뀌어도 기존 `success`는 그대로다(병합 전 다시 보려면 MR에 새 커밋).
- `backend/`·`frontend/` 밖(`ai/`, `media-gateway/`, `admin/`, 문서) 변경은 검사 대상이 아니어서 `success`("검사 대상 없음")로 남는다. 필요하면 후속으로 검사를 추가한다.
- PostgreSQL·Kafka Testcontainers 테스트(`postgresTest` 등)는 Docker 소켓이 필요해 MR 검증에서 돌리지 않는다. develop CI 범위 그대로다.
- 의존성 캐시 볼륨은 MR 사이에 공유된다(배포 이미지 빌드와는 공유하지 않음). init 설정은 매번 지우지만, 저장소에 Gradle 의존성 검증(verification-metadata)이 없어 캐시된 jar 교체까지는 막지 못한다.
- 상태 토큰(Developer, `api`)은 develop 병합도 할 수 있는 권한이라, 유출은 운영 배포 위험과 같게 다룬다(만료 짧게, 의심 시 즉시 Revoke).
