# BE-046 검증 기록

## 최신 develop 통합 및 MR 준비 (2026-10-26)

통합 대상 develop `31eb0e6`에는 MR !48의 V51 복구/V53 제거와 신고 V57이 포함돼 있다. 실제 Flyway 해석 테스트로 중복 V57 실패를 먼저 재현했다. 아직 구현 코드가 원격 푸시·배포되지 않은 제휴 파일만 내용 변경 없이 V58로 이동하며, 적용된 V51/V52와 신고 V57은 수정하지 않는다. API.md 충돌은 제휴/신고 명세를 모두 보존한다. 이전 아래 결과는 V57이 미예약이던 최초 구현 시점 기록이며 최신 재검증 결과는 이 절에 남긴다.

- V51/V52 체크섬, 신고 V57/제휴 V58의 공존을 실제 PostgreSQL 테스트에 추가한다.
- 실제 버전 해석: 중복 V57 RED 이후 V58 이동·clean 재실행 GREEN1건. 제휴 SQL blob은 이동 전후 `c91210bd647518114d3aba870f1719f1d4f3e615`로 동일하다.
- BM·신고 PostgreSQL 통합: 10개 클래스83건 통과/실패0/오류0/건너뜀0 (`BUILD SUCCESSFUL in 2m 3s`). 제휴20/사업자14/중개사19/캠페인10/관리자 세션·권한·이관13/신고7건.
- 전체 backend 회귀(2GB worker): 415개 클래스/총3,011건 중2,974건 통과, 기존 조건부37건 건너뜀, 실패0/오류0 (`BUILD SUCCESSFUL in 7m 44s`). 건너뛴 항목은 통과 건수에 포함하지 않는다.
- 통합본 독립 리뷰 `31eb0e6..443f919`: Critical0/Important0/Minor0. 기존 운영/신고 SQL 무변경, 제휴 V58 내용 동일, 권한·현재 DB 가드·감사 원자성·API 명세 보존을 확인했다. 리뷰어도 PostgreSQL83건 결과 XML을 별도 확인했다. 운영 실계정/HTTPS/Redis·실배포, 미정 증빙/보관/상업 정책, 앱 노출·문의·청구·관리자 FE, 관련 없는 develop 기능 전체 검증은 이 리뷰의 확인 범위가 아니다. 이후 전체 suite 종료/XML 집계로 위 결과를 확인했으며 리뷰 이후 제품 변경 없이 검증 문서만 갱신했다.

## 최초 구현 검증 기록

2026-10-26 / S15P31F104-181 / 최신 develop 0b33a60에서 별도 작업 브랜치. 운영 DB·실계정·권한·배포는 변경하지 않았다.

## 구현 범위

제휴 프로필/서울 지역/소재 사용권/가격 안내/계약, 검수·보완·반려·중지·만료·논리 삭제·변경 이력, 실제 관리자 BM 세션 연결. 공통 사업자와 버전/상태를 연결한 내부 후보 가드 제공. 공개 광고/추천 API·개인정보 문의 전송·실청구는 비활성이다.

## 테스트 증빙

- 최초 RED: 아직 없는 partner DTO/service/domain 때문에 컴파일 실패(12 errors).
- PostgreSQL 핵심12건: 통과/실패0/건너뜀0. Flyway V57와 DDL validate 적용.
- 서로 다른 관리자·다른 UUID가 같은 사업자를 동시에 생성: 성공1/명확한 충돌1/프로필·감사 각1건.
- 기존 JPA 엔티티가 ACTIVE로 캐시돼도 별도 트랜잭션의 사업자 중지를 스칼라 후보 가드가 반영.
- 생성·수정·검수·중지·삭제 중 감사 실패는 전체 롤백. 사유·스냅샷·기존 검수 근거 보존.
- UNKNOWN 가격·후기 없음, 미승인·업종 불일치·사업자 변경/삭제, 보완/반려 재제출·중지/만료, 오래된 version, 가격/소재/계약/지역 경계 검증.
- 관리자 HTTP H2: 제휴7/기존 중개사무소7/기존 BM 세션7/캠페인 서비스10, 총31건 통과/실패0/건너뜀0. 미구현 경로404 RED7건 이후 GREEN.
- PostgreSQL 전체 BM 통합 회귀74건 통과/실패·오류·건너뜀0. 제휴19/중개사19/사업자13/분양10/관리자 세션·권한·행위자 이관13.
- 전체 기본 suite(임시 2GB worker): 412 suites/총2,995건 중2,958건 통과, 조건부 건너뜀37건, 실패0/오류0. `BUILD SUCCESSFUL in 7m 15s`. 기존 로컬 인프라 조건부 테스트16개 클래스의37건은 실행되지 않았으므로 통과 건수에 포함하지 않는다.

### 전체 suite 실행 환경

첫 실행은 기본 테스트 JVM의 `-Xmx512m`에서 Spring 컨텍스트 로딩 중 `OutOfMemoryError`가 발생했고, 임베디드 Kafka 스레드에도 전파됐다. 실행 중인 worker 인자와 물리 메모리 여유 32GB 이상을 확인한 뒤 해당 실행의 worker/wrapper만 종료했다. 기존 `postgresTest`가 이미 같은 이유로 2GB를 사용하는 것을 확인하고, 무시된 임시 Gradle init 스크립트에만 `maxHeapSize='2g'`, `maxParallelForks=1`을 지정해 전체 suite를 재실행했다. 테스트·애플리케이션 코드와 저장소의 기본 빌드 설정은 바꾸지 않았다. 기본 512MB 실행의 통과를 주장하지 않으며 CI 메모리 설정은 후속 확인 대상이다.

## 독립 리뷰

0b33a60..b50203c 기준 새로운 컨텍스트의 읽기 전용 리뷰. Critical0/Important0/Minor0. 수정이 필요한 정확성·동시성·권한·자료 보존 문제를 발견하지 못했다. 리뷰어도 PostgreSQL74건 결과 XML을 확인했다. 리뷰 당시 기본 전체 suite는 진행 중이었으며, 이후 위 2GB 전체 실행과 결과 XML 집계로 검증했다. 리뷰 이후 제품 코드 변경은 없고 검증·계획 문서만 갱신했다.

## 실행

```powershell
cd backend
.\gradlew.bat test --console=plain
.\gradlew.bat postgresTest --tests '*PartnerProfilePostgresTest' --tests '*PartnerAdminHttpPostgresTest' --tests '*Broker*PostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*PresaleCampaignPostgresTest' --tests '*BmAdmin*PostgresTest' --tests '*BmActorMigrationPostgresTest' --console=plain
```

전체 suite 재실행: 임시 init 파일에 `allprojects { tasks.withType(Test).configureEach { maxHeapSize='2g'; maxParallelForks=1 } }`를 넣고 `gradlew.bat -I <임시-init.gradle> test --console=plain`로 실행. 임시 파일은 개발 기록 정리 시 제거하며 위 설정으로 재현 가능하다.

## 구현 판단과 변경 비용

1. 기존 직접 구현 승인으로 내부 BE-046 범위에서 진행. 계약이 다르면 UI 연동 전 API 수정이 필요할 수 있음.
2. 업종·지역은 관계형, 소개/자료는 JSONB, 감사에는 전체 스냅샷. 다른 BM 모델을 재구조화하지 않음. 향후 다중 업종/프로필 또는 전용 버전 조회는 추가 확장 필요.
3. 후기 연동 없이 NONE/0/null, 참고 가격 UNKNOWN/quoteGuaranteed=false. 후기·정식 견적 통합은 별도 개발 필요. PM-018 광고/리드 과금은 확정하지 않음.
4. 실제 앱 노출/추천 순위/문의/청구는 후속으로 유지하고 비활성. 공개 API·동의·종단간 구현이 추가로 필요함.
5. 소재 저장소 권한/비식별화/보관·파기는 참조 밖의 통합 과제. 공개 전에 파일 서비스 보안·수명주기 검증이 필요함.
6. 근거 진위·공식 검수 책임은 수동/팀 정책으로 유지. 공식 인증이 필요해지면 검증 절차 연동이 추가됨.
7. 복수 프로필/복원은 미제공. 정책 변경 시 스키마·API 확장이 필요함.
8. 운영 HTTPS/Redis/실계정·배포/마이그레이션 상태는 확인하지 않음. 환경 차이로 인한 오류는 스테이징에서 별도 확인해야 함.
9. 전체 검증만 임시 2GB JVM으로 실행하고 CI 기본 메모리 설정 변경은 묶지 않음. CI가 512MB를 유지하면 별도 인프라 조정이 필요할 수 있음.

경미한 보류 사항: 독립 리뷰에서 발견된 항목 없음.

## 외부 조건

운영 HTTPS/Redis/실계정·V58 적용은 별도 스테이징 검증 필요. DB 적용 전 백업·번호 충돌 확인, 기존 Flyway repair/이력 변경/초기화 금지. 롤백은 앱 버전만 되돌리고 신규 테이블/감사 이력 보존.
관리자 화면·추천/문의 연결·실제 후기·소재 저장/비식별화·보관/파기·다중 프로필/삭제 복구·검수 책임·공개·가격/실적/이의제기·동의 정책은 후속/팀 합의 필요. 내부 candidateEligible=true를 공개/개인정보 전달 허가로 사용하지 않는다.
