# BE-033 도메인 제약·권한 회귀 검증

## 기준선

- 요구사항: `BE-033`
- Sprint: Sprint 4
- 기준 문서: 요구사항 정의서 확정본, ERD v7, API 명세 확정본
- 선행 요구사항: `QA-005`

## 구현 범위

- 임장 원본 현장 기록은 현재 세션 참여자 또는 스터디장만 조회할 수 있다.
- 권한 거부 응답에는 현장 원문과 미디어 접근 URL이 포함되지 않는다.
- `Member.passwordHash`는 Jackson 직렬화 대상에서 제외한다.
- 임장 시작 멱등 충돌 로그에는 저장·요청 fingerprint 원문을 남기지 않는다.
- 동일 STT DONE 결과를 PostgreSQL에서 동시에 처리해도 현장 기록과 음성 cleanup 작업은 각각 한 건만 생성한다.
- 실제 Embedded Kafka가 동일 STT DONE을 중복 전달해도 최종 PostgreSQL 상태가 한 번만 반영된다.
- Flyway가 구성한 현재 PostgreSQL 스키마를 ERD v7 기준선과 후속 승인 마이그레이션을 합친 독립 매니페스트와 대조한다.
- FK 삭제 정책, CHECK 식, 인덱스 컬럼·순서·방식·predicate, VIEW 핵심 정의를 검증한다.
- 핵심 조회는 `EXPLAIN (FORMAT JSON)`에서 확정 인덱스를 사용할 수 있어야 한다.

## 자동 검증

| 검증 | 증빙 테스트 |
|---|---|
| 무토큰·위변조 토큰 401 | `Be033AuthorizationRestAssuredTest` |
| 참여자·스터디장 원본 허용 | `Be033AuthorizationRestAssuredTest` |
| 비참여·강퇴·비멤버 원본 미노출 403 | `Be033AuthorizationRestAssuredTest` |
| 삭제 기록·STT 음성 원본 키 제외 | `Be033AuthorizationRestAssuredTest` |
| 토큰·비밀번호·원문·fingerprint 로그 미노출 | `Be033AuthorizationRestAssuredTest` |
| 동일 오프라인 요청 재사용·다른 payload 거부·DB 1행 | `Be033AuthorizationRestAssuredTest` |
| 비밀번호 해시 직렬화 차단 | `MemberTest` |
| fingerprint 로그 원문 제거 | `FieldVisitStartServiceTest` |
| FK·UNIQUE·CHECK 전체 목록·정의 | `Be033ErdV7ConstraintPostgresTest` |
| 인덱스 컬럼·순서·방식·predicate 및 `post_hot_metric` VIEW | `Be033ErdV7ConstraintPostgresTest` |
| 대표 제약 위반 SQLSTATE·제약 이름 | `Be033ErdV7ConstraintPostgresTest` |
| 스터디·임장·리포트·게시판·챗봇·STT 실행계획 | `Be033CoreQueryPlanPostgresTest` |
| 동일 STT DONE 직접 동시 처리 및 Embedded Kafka 중복 소비 1회 | `SttResultHandlerPostgresConcurrencyTest` |
| STT cleanup 저장 실패 전체 롤백 | `SttResultHandlerIntegrationTest` |

## 실행 명령

Windows 로컬:

```powershell
cd backend
.\gradlew.bat test
.\gradlew.bat postgresTest
```

AI 회귀:

```text
python -m pytest -q ai/tests
```

Jenkins 브랜치 검증은 다음 게이트를 순서와 무관하게 모두 통과해야 한다.

1. 백엔드 이미지 빌드 중 기본 JUnit 5 테스트
2. Jenkins 호스트 기본 Java 17 또는 21로 Gradle 8.14.3을 부트스트랩하고, 고정된 Foojay resolver가 탐지하거나 프로비저닝한 Java 17 toolchain과 기존 Docker 데몬을 사용하는 전체 `postgresTest`
3. 격리된 AI 컨테이너의 pytest

호스트 기본 Java가 17 또는 21이 아니거나 Docker 데몬을 사용할 수 없으면 파이프라인은 capability 단계에서 명확히 실패한다. Backend 컴파일·테스트는 호스트 기본 Java와 관계없이 `JavaLanguageVersion.of(17)` toolchain을 유지한다. Gradle은 Agent에서 탐지한 JDK 17을 우선 재사용하고, 일치하는 로컬 JDK가 없으면 `org.gradle.toolchains.foojay-resolver-convention` 1.0.0을 통해 Gradle User Home에 toolchain을 프로비저닝한다. 따라서 JDK 17을 Agent에 미리 설치할 필요는 없지만, cold start에는 고정된 settings plugin과 JDK toolchain을 받을 외부 네트워크가 필요하다. resolver 해석 또는 다운로드가 실패하면 다른 Java 버전으로 대체하지 않고 파이프라인을 실패시킨다. `Validate Configuration`은 비용이 큰 빌드 전에 tracked `backend/settings.gradle`, 고정 resolver 버전, Java 17 toolchain 선언을 검증한다. Docker 소켓을 빌드 컨테이너에 마운트하거나 별도 Gradle 이미지를 사용하지 않는다.
PostgreSQL 단계는 `$VERIFY_COMMIT`의 `backend`와 `infra/postgres`만 임시 디렉터리에 풀어 실행하므로 Jenkins 작업공간의 미추적·잔존 파일 영향을 받지 않는다.
기존 `local` 프로필과 `localhost:5432`에 의존하던 아파트·지역 PostgreSQL 통합 테스트 5개도 동일 Testcontainer 팩토리를 사용하므로 Jenkins 호스트의 별도 데이터베이스에는 의존하지 않는다.

## 2026-08-02 로컬 검증 결과

- `gradlew.bat compileTestJava --no-daemon`: 성공.
- `gradlew.bat test --no-daemon`: 1,799건 실행, 실패 0건, 오류 0건, 건너뜀 34건.
- `SttResultHandlerIntegrationTest`: cleanup 저장 실패 전체 롤백 케이스를 포함해 성공.
- 전체 `postgresTest` 32개 클래스: 로컬에 Docker 실행 환경이 없어 미실행. Jenkins 필수 게이트에서 모든 `postgres` 태그 테스트를 실행한다.
- AI pytest: 이 작업 PC에 Python 실행기가 없어 로컬 미실행. 기존 Jenkins 격리 AI 테스트 게이트는 유지한다.
- `git diff --check`: 성공.

## 완료 판정

- 현재 상태는 `in-progress`다. Jenkins의 전체 PostgreSQL·AI 게이트 성공 증빙 전에는 `done`으로 변경하지 않는다.
- 기본 JUnit은 성공했고, PostgreSQL·AI 게이트는 Docker/Python이 준비된 Jenkins에서 성공해야 완료로 판정한다.
- 거부 응답 및 로그에 비밀번호, 전체 토큰, 현장 원문, fingerprint 원문이 없다.
- PostgreSQL 제약·인덱스·VIEW 매니페스트와 실행계획 검증이 성공한다.
- API 계약과 운영 스키마는 변경하지 않는다.
