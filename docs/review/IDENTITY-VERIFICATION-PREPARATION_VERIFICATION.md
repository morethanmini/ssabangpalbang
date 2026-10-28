# BE-078 본인확인 준비 검증 기록

작업: S15P31F104-269 / 2026-10-28 / 기준 develop `91b2f3a`.

## 실행 기록

| 단계 | 실제 관찰 |
| --- | --- |
| 기존 기준선 | 기본 backend test BUILD SUCCESSFUL in 8m 9s. 3,527 cases / failures 0 / errors 0 / skipped 37 |
| Task 1 RED | 새 domain 타입 부재로 compileTestJava 실패. BUILD FAILED in 17s |
| Task 1 GREEN | 검증 모델 38 cases / 실패·오류·건너뜀 0. BUILD SUCCESSFUL in 31s |
| Task 2 RED | HTTP 20 cases 중 12개 실패: 미등록 capability가 404(기대 200/400/405), 등록된 소유 핸들러 0(기대 1). 나머지 인증/실인증 경로 부재 검증은 통과 |
| Task 2 GREEN | 전체 신규 58 cases(모델 38 + HTTP 20) / 실패·오류·건너뜀 0. BUILD SUCCESSFUL in 50s |

명령(backend 기준):
- `./gradlew test --tests '*identityverification.IdentityVerificationAttemptTest' --no-daemon --console=plain`
- `./gradlew test --tests '*identityverification.IdentityVerificationCapabilitiesHttpTest' --no-daemon --console=plain`
- 전체 신규: `./gradlew test --tests '*identityverification.*' --no-daemon --console=plain`

## 전체 기본 회귀

- `./gradlew test --no-daemon --console=plain`: **BUILD SUCCESSFUL in 9m 1s**, test task 실제 실행.
- JUnit XML 469개 집계: **3,585 cases / failures 0 / errors 0 / skipped 37**. 실제 실행 3,548 cases 통과. 신규 58 cases도 포함한다.
- `git diff --check`, staged diff check 통과. 기존 deprecation/unchecked 및 JVM class-sharing 경고가 있어 경고 없는 실행이라고 보고하지 않는다.
- backend 신규 identityverification 패키지·테스트·문서만 변경했다. frontend·기존 권한 설정·DB/Flyway·운영 설정은 변경하지 않았다.
- 독립 최종 리뷰는 아직 대기 중이다. 이 결과만으로 실제 인증·거주 인증 출시를 승인하지 않는다.

## 검증 한계·후속 관문

- 제공자 대역은 test 소스의 합성 참조·상태·시각만 사용한다. 실명/전화/CI/DI/증빙/실제 인증값을 사용하지 않았다.
- MVC 테스트는 실제 앱 보안 체인/controller/service/직렬화와 JWT provider 대역을 사용한다. 운영 JWT 암호 검증·전체 서비스/인프라·실제 제공자 암호 검증은 이 테스트가 아니다.
- 동일 인스턴스의 순차·동시 재호출 거부만 검증한다. DB/분산 replay 방지·서버 재시작·인증 결과 재사용·실명 암호화/파기·거주 증빙/배지 연동을 검증했다고 주장하지 않는다.
- 기본 Gradle test는 postgres/stt-kafka-e2e/matching-eval 태그를 제외한다. 이 Task는 schema/Flyway를 바꾸지 않으며 선택 통합 테스트나 실기기 검증을 실행했다고 주장하지 않는다.
- 실제 인증 및 개인정보 수집·운영 공개/배포는 하지 않는다. BE-074 전체 인수 및 INF-004를 Done 처리하지 않는다.
