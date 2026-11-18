# BE-079 검증 기록

기준 develop68f777d → 시작f5df947(원격 push/Jira In Progress 확인) → 공개 조회db87015 → 검수 사진66c8bfc.
Jira273/박재명/5SP/활성S02. 별도 public-read Task이며 FE-026 전체 완료 대상이 아니다.

## 구현·TDD

- 기존 HTTP/DTO 기준 회귀는 변경 전 통과. 실제 관리자 등록/검수→앱 JWT DETAIL LIVE/상세/정밀 금액 3건을 DISABLED/404에서 RED 확인 후 구현.
- 공개 조회/기존 비노출/권한·query 회귀: 50/50 pass(14+14+22),0fail/error/skip. 이 중 LIVE 클래스는 기존 관리자 계약8건도 상속해 함께 실행한다.
- 실제 PostgreSQL 사진/조회12건 중 8건이 사진 미구현/managed 비노출 누락으로 RED. 컴파일 이름 충돌은 기능 RED로 계산하지 않고 고친 뒤 재실행했다.
- 수정 뒤 실제 PostgreSQL 공개 조회/사진12건 + 기존 관리자 매물18건 =30/30 pass,0fail/error/skip. 관리 사진·권리 누락·현재 사본 삭제·다른 매물 UUID·I/O 중 매물 중지/중개사 EXPIRED/사진 revision 변경·동일 길이 변조 bytes 포함.
- 첫 GREEN의 사진 성공 1건500은 standalone MockMvc가 JSON 변환기만 등록해 byte[] 변환기를 빠뜨린 테스트 구성 오류였다. 실제 기본 변환기를 추가해 재실행한 30건을 최종 증거로 사용한다. 제품 코드를 우회하거나 테스트 단언을 약화하지 않았다.

환경: Windows/Java17/Docker29.8.0/PostgreSQL Testcontainers. Docker는 설치된 로컬 앱을 실행해 엔진 준비 후 검증했으며 운영 DB를 쓰지 않았다. PostgreSQL cleanup은 해당 테스트 전용 컨테이너의 photo collection만 TRUNCATE CASCADE하며 운영/로컬 서비스 DB에는 실행하지 않는다.

로그(자료 workspace tmp): be079-baseline.log, be079-task1-red/green.log, be079-task2-red/green.log, be079-full-backend.log. 실행 원장의 판단·리뷰 결과는 아래 기록으로 보존한다.

## 최종 게이트 현황

- `gradlew test`: BUILD SUCCESSFUL(7m41s), 479 suites / 3,679 tests / 0 failures / 0 errors / 37 skipped. 실제 실행 통과 3,642건. 기존 16개 LocalIntegration 클래스의 37건은 `RUN_LOCAL_INFRA_TESTS=true` 조건이 없어 제외된 것이며 통과로 계산하지 않는다. 기본 test 태스크가 제외하는 postgres/stt-kafka-e2e/matching-eval 전체를 실행했다는 의미도 아니다.
- 별도 관련 PostgreSQL 회귀는 30/30 통과(0 failure/error/skip). HTTP/query 50건은 위 기본 회귀에도 포함되므로 전체 수에 중복 합산하지 않는다.
- 독립 전체 브랜치 리뷰(68f777d..ed48056): Critical 0 / Important 0 / Minor 2. 아래 Minor 2건은 제품 기능 결함이 아닌 테스트·문서 보완 사항으로 기록하고 이번 수정 범위에는 넣지 않는다.
- `git diff --check 68f777d..HEAD` 통과. Flyway migration·frontend EAS/app config·package-lock 변경 없음.
- 완료 코드·문서는 로컬 커밋 상태. Jira273은 In Progress 유지하며 완료 코드 push/MR/병합·운영 적용·FE-026 Done을 수행하지 않는다.

## Deferred minors

1. 조회 중 검증 만료 테스트는 DB 상태를 EXPIRED로 바꾸며, 사진 I/O 도중 Clock이 validUntil을 넘는 순수 시간 경과를 따로 재현하지 않는다. HTTP 만료 경계와 코드 재확인은 있지만 향후 해당 경계의 회귀 검출 증거가 약해질 수 있다.
2. API 문서의 안전 사본 조회 실패503 설명은 저장 객체 자체가 없는 경우404로 변환되는 예외를 충분히 구분하지 않는다. 향후 LIVE 클라이언트의 오류 처리 설계 시 혼동할 수 있으므로 FE-026 연결 시 명확화 대상이다.

## 판단·경계

- 기존 scalar projection을 새 snapshot에서 검증하는 접근은 작성자 선택이다. 관리자 DTO 재사용/공개 복제 schema보다 노출·정합 위험이 적지만 후보당 사진 조회 비용이 있다.
- null 광고 노출 정책·확인일 최대 기간 미정, 기존 중개사 검증 만료 기준만 적용. 운영 활성화 전 정책/공개·개인정보·법정 표시 검토가 남는다.
- 운영 gate 기본false·실광고/실데이터·배포/청구·Flyway/ERD·의존성 변경 없음. 현재 FE-026 앱은 LIVE를 소비하지 않으므로 연결 전 gate를 활성화하지 않는다.
- FE-021/022는 2026-10-30 사용자의 명시적 앱 실행 인수 생략 요청으로 Done 전환했다. 앱/실서버 검증 통과로 재분류하지 않았고 Jira 설명·댓글에 승인 범위를 남겼다.

## Rulings I made

1. 반복 승인 질문 없이 기존 Java17/Spring/JPA/JDBC와 공개 scalar snapshot 방식을 선택했다. 관리자 DTO나 복제 schema로 인한 정보 노출·중복 정합 위험을 줄이기 위함이다. 판단이 틀리면 구조·성능을 다시 설계해야 하며 후보당 사진 조회 비용은 부하 측정 전이다.
2. 광고 빈도·개수·확인일 최대 기간은 null/미정, 운영 gate는 기본false로 유지했다. 기존 정책을 새로 확정하지 않기 위함이며 실제 활성화 전 정책 검토가 남는다.
3. standalone PG HTTP fixture에 누락된 기본 ByteArray 변환기를 추가했다. 제품 우회가 아닌 실제 HTTP 응답 검증을 위한 구성 보완이다. 잘못된 fixture는 HTTP 결함을 숨길 위험이 있어 관련30건을 모두 재실행했다.
4. 전체 회귀 실행 중 독립 읽기 전용 리뷰를 병행했다. 제품 코드를 변경하지 않고 두 결과를 모두 기다렸다. 미완료 테스트를 통과로 오인할 위험은 최종 실행 결과 확인으로 해소했다.
5. FE-026 LIVE adapter·캐시/세션·사진 UI·앱 실행은 기존188 범위로 남겼다. 이번은 별도 서버 선행 작업이며 앱 연결 전 gate를 켜지 않는다. 실제 앱에서 LIVE 매물을 제공하는 완료 상태는 아직 아니다.
6. FE-021/022 완료는 사용자 승인에 따른 인수 생략일 뿐 native/운영 테스트 통과가 아니다. 이 승인 범위를 Jira·요구사항에 남겼으며 native 연동 결함 가능성까지 배제하지는 못한다.
7. 운영 gate 활성화·배포·실광고·실데이터·청구·MR 병합은 수행하지 않았다. 별도 승인 경계를 유지한 결과로 이번 결과는 운영 출시 증거가 아니다.
8. 광고 빈도·개수·확인일 최대 기간·보존/법적 정책은 리뷰 대상에서 확정하지 않았다. 공개 조회 기반만 제공하며 향후 활성화에는 정책 결정과 적정성 검토가 필요하다.
9. 후보당 사진 조회와 기존 공통 모듈 구조를 유지하고 성능 리팩터링은 하지 않았다. 기존 크기 제한 페이지의 정확성을 우선했으며 실제 규모에서 N+1 비용이 커질 수 있다.
10. 외부 스토리지 운영 설정이나 권한 보유자가 DB·승인 버전·해시를 함께 변조하는 상황은 이번 검증 범위가 아니다. 실제 PostgreSQL과 통제된 storage I/O로 검증했으며 운영 설정 오류나 특권 침해까지 보장하지 않는다.
