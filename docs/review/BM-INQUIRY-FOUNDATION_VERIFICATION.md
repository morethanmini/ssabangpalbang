# BE-077 문의 공통 기반 검증 기록

작업: S15P31F104-267 / 2026-10-28 / 기준 develop 24ed286.

## TDD 기록

| 단계 | 실행·관찰 |
| --- | --- |
| 기준선 | 기본 Gradle test BUILD SUCCESSFUL, 기존 backend 캐시 UP-TO-DATE(25초) |
| Task 1 RED | 문의 domain 타입이 아직 없어 compileTestJava 실패(15초) |
| Task 1 GREEN | 상태·동의 32 cases, 실패/오류 0, 실제 test 실행(25초) |
| Task 2 RED | HTTP 10 cases 중 7개 실패. 미등록 경로 404가 기대한 200/400/405와 달랐음. 인증 3개 이미 통과 |
| Task 2 GREEN | 동의 15 + 상태 17 + HTTP 10 = 42 cases, 실패/오류 0, 실제 test 실행(28초) |

실행 명령(backend 기준): `./gradlew test --tests '*inquiry.*' --no-daemon --console=plain`.
실제 앱 인증 체인·controller/service·응답 직렬화를 사용하며 JWT token provider만 테스트 대역을 사용한다.
전화번호·토큰·고객 문의 원문 등 실제 개인정보/비밀값으로 검증하지 않았다.

## 전체 회귀·독립 리뷰

기본 전체 테스트와 마지막 독립 리뷰 결과는 실행 완료 후 이 절에 기록한다. 이 중간 문서 자체는 통과 증빙이 아니다.

## 범위 제한

- 순수 상태 모델과 항상 비활성인 조회 API만 검증한다. 앱 UI/Android 기능·실제 문의 접수/업체 전달·삭제·과금 검증이 아니다.
- 기본 test 태스크는 postgres/stt-kafka-e2e/matching-eval 태그를 제외한다. 이 작업에서는 선택형 통합 테스트를 실행했다고 주장하지 않는다.
- DB/Flyway·운영 설정을 변경하지 않았고 운영 배포/개인정보 제공을 하지 않는다.
- BE-040 전체 미완료 상태 및 BE-016 계약 선행을 유지한다.
