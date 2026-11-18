# MR !48 — 운영 적용 V51 복구 검증

2026-10-26 / MR !48 원본 `3bd6804`의 테스트·문서 보완. 병합·배포·운영 DB 수정은 포함하지 않는다.

## 근거와 수정 범위

- 읽기 전용 운영 조회에서 업체 V51(checksum `415702483`)과 STT V52(`1869457710`)가 10/24 성공 적용된 것을 확인했다. 운영에는 V53이 적용돼 있지 않았다.
- 복구된 업체 V51은 적용 원본 커밋 `ed58077`의 파일과 Git blob `2c449e898af0c1d307696fd6538486f1324e99fc`가 같다. 이번 보완은 해당 SQL과 다른 운영 SQL을 변경하지 않는다.
- MR 원본에서 V53을 기대한 `BusinessMigrationVersionTest` 1건, `AdminBusinessPostgresTest` 13건 중 1건이 실패함을 재현했다. PostgreSQL 나머지12건은 통과했다.
- 두 테스트를 운영 V51 기준으로 수정하고 실제 Flyway 해석 결과의 V51/V52 파일·체크섬을 확인한다. 제거한 V53을 재사용하거나 생명주기 DDL을 다시 실행하지 않도록 보호한다.
- 실제 PostgreSQL에서 V51/V52까지 적용한 DB에 기존 SUSPENDED 업체를 넣고 최신 체인으로 업그레이드한다. 두 적용 이력 전체가 그대로이며 업체 상태·과거 행위자가 보존되고, V53 재실행 없이 Flyway validate가 성공하는지 추가 검증한다.
- API·ERD·BE-039/BE-044 현재 안내를 정정한다. 과거 검증 기록은 삭제하지 않고 역사 기록임을 명시한다.

## 실행과 결과

- `gradlew.bat clean test --tests '*BusinessMigrationVersionTest' --console=plain`: 통과1/실패0. clean으로 이전 브랜치의 생성된 V53/V57 리소스 혼입을 방지했다.
- PostgreSQL BM 회귀: 7개 클래스56건 통과/실패0/오류0/건너뜀0. 사업자14건(신규 V51/V52 업그레이드 포함), 중개사19건, 캠페인10건, 관리자 세션·권한·행위자 이관13건. `BUILD SUCCESSFUL in 1m 30s`.
- backend 기본 전체 suite(2GB worker): 411개 클래스/총2,988건 중2,951건 통과, 기존 로컬 인프라 조건부37건 건너뜀, 실패0/오류0. `BUILD SUCCESSFUL in 4m 10s`. 건너뛴37건은 통과 건수에 포함하지 않는다.

실행 명령:

```powershell
cd backend
.\gradlew.bat clean test --tests '*BusinessMigrationVersionTest' --console=plain
.\gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --tests '*Broker*PostgresTest' --tests '*PresaleCampaignPostgresTest' --tests '*BmAdmin*PostgresTest' --tests '*BmActorMigrationPostgresTest' --console=plain
.\gradlew.bat -I <임시-init.gradle> test --console=plain
```

임시 init 설정은 `allprojects { tasks.withType(Test).configureEach { maxHeapSize='2g'; maxParallelForks=1 } }`다. 기존 기본512MB에서 전체 suite의 임베디드 Kafka/Spring 컨텍스트 누적 OOM을 확인한 환경이므로 테스트 실행에만 2GB를 부여한다. 저장소 빌드·운영 메모리 설정은 바꾸지 않는다.

## 독립 리뷰

`d8f6cd5..6847e32` 읽기 전용 독립 리뷰: Critical0/Important0/Minor1. V51 원본 blob과 후속 SQL 무변경, PostgreSQL56건 결과 XML도 별도로 확인했다. Minor는 API가 연결하는 BE-044 과거 기록의 현재 버전 혼동으로, 상단 정정 안내와 최신 검증 링크를 추가했다. 리뷰 후 제품·테스트 코드 변경 없이 검증 문서만 갱신한다.

리뷰어는 운영 재감사·다른 환경의 과거 버전 이관·병합/배포/repair를 직접 검증하지 않았고, 리뷰 당시 진행 중인 전체 suite를 통과로 간주하지 않았다. 운영 증거는 이번 작업 전 읽기 전용 조회를 근거로 한다. 이후 전체 suite 종료와 XML 집계로 위 최종 결과를 확인했다. 리뷰 이후 변경은 BE-044 과거 기록의 정정 안내와 이 검증 기록뿐이다.

## 배포 전 경계

- 운영 적용 V51/V52 원본과 체크섬 보존. repair·이력 UPDATE/DELETE·DB 초기화·새 마이그레이션 발행 없음.
- 업체 V52/V53 또는 STT V51을 별도로 적용한 다른 환경까지 자동 호환한다고 주장하지 않는다. 해당 환경은 별도 이관 검토가 필요하다.
- 독립 리뷰와 최종 결과를 기록한 뒤 MR 소스 브랜치에 일반 푸시한다. 병합 및 Jenkins/CD 실행은 담당자의 별도 절차다.
