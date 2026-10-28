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
- 독립 최종 리뷰: fresh context, 읽기 전용 `91b2f3a..25e8300`. Critical/Important/Minor 및 수정이 필요한 계획 결함 없음. **BE-078 비활성 준비 범위에 한해 병합 가능** 판정. 실제 인증·거주 인증 출시 승인이 아니다.
- 리뷰어는 테스트를 재실행하지 않았다. 실행 로그의 실제 test task와 성공을 읽고 기존 XML을 독립 집계해 위 수치와 신규 58 cases를 확인했다. 독립 재실행 증명과 구분한다.
- 구현 로컬 커밋: `58abeb7`(내부 모델), `25e8300`(차단 조회/API·ERD·요구사항·테스트). `93b19f0`은 원격 착수 표시일 뿐 구현 완료 증빙이 아니다.

## 리뷰에서 범위 밖으로 남긴 판단과 비용

| 검토 항목 | 최종 판단 | 이 경계를 무시하면 생기는 위험 |
| --- | --- | --- |
| 실제 제공자 선정·계약·SDK·키·응답/콜백 암호 검증 | 실제 어댑터/경로 없이 후속 BE-074에 남김 | 위조 인증 수용 |
| 실제 요청 생성의 회원·제공자 참조 결합 | 향후 서버 어댑터에서 별도 검증. 현재 모델은 이미 신뢰된 바인딩만 평가 | 다른 사람의 결과 연결 |
| DB 고유 제약·다중 인스턴스·재시작·다른 모델 간 중복/재사용 | 단일 객체 보호와 구분해 미구현으로 유지 | 중복 인증 수용 |
| 네트워크 지연·타임아웃·재시도·조회 도중 만료 | 실제 어댑터 연동 때 검증. 현재는 제공받은 신뢰 시각으로 평가 | 기한 후 결과 수용 |
| 제품 TTL/재사용 기간·운영 시계 동기화 | 숫자를 임의 확정하지 않고 미정/미검증 유지 | 인증 유효기간 오판 |
| 이름 수집·암호화·관리자 접근·30일 파기·증빙 수명주기 | 실제 수집 자체가 없는 상태로 유지, 확정 정책은 후속 구현 | 개인정보 노출·과다 보관 |
| 거주 신청·심사·배지·리뷰·앱 연결 | 준비 모델과 비활성 조회만 완료, 실제 자격 부여 없음 | 근거 없는 인증 표시 |
| 운영 JWT 암호 검증·인프라/배포·선택 통합 테스트 | 기존 보안 체인/MVC 대역·기본 suite 증빙으로 한정 | 실환경 인증/연동 장애 미발견 |
| INF-004 실기기/AAB 및 현재 Jira 상태 | 실기기 인수는 남김. 실행자가 Jira를 직접 재조회: 269 IP/3SP/S02, 217 To Do/5SP/S03, 133 IP/5SP/S02 | 출시 호환성 누락·완료 상태 오보고 |

보류한 Minor 수정은 없다. 위 항목은 발견된 현재 결함이 아니라, 미구현 기능을 완료로 오해하지 않기 위한 범위 판단이다.

## 검증 한계·후속 관문

- 제공자 대역은 test 소스의 합성 참조·상태·시각만 사용한다. 실명/전화/CI/DI/증빙/실제 인증값을 사용하지 않았다.
- MVC 테스트는 실제 앱 보안 체인/controller/service/직렬화와 JWT provider 대역을 사용한다. 운영 JWT 암호 검증·전체 서비스/인프라·실제 제공자 암호 검증은 이 테스트가 아니다.
- 동일 인스턴스의 순차·동시 재호출 거부만 검증한다. DB/분산 replay 방지·서버 재시작·인증 결과 재사용·실명 암호화/파기·거주 증빙/배지 연동을 검증했다고 주장하지 않는다.
- 기본 Gradle test는 postgres/stt-kafka-e2e/matching-eval 태그를 제외한다. 이 Task는 schema/Flyway를 바꾸지 않으며 선택 통합 테스트나 실기기 검증을 실행했다고 주장하지 않는다.
- 실제 인증 및 개인정보 수집·운영 공개/배포는 하지 않는다. BE-074 전체 인수 및 INF-004를 Done 처리하지 않는다.
