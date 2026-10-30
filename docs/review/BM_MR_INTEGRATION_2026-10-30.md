# BM MR 준비 통합 검증

- 원격 develop `fb0b175` 반영. 앱 루트의 새 이용 규칙 동의 Modal과 기존 TelemetryObserver를 모두 유지하고 전체 테스트 명령에도 양쪽 테스트를 포함한다.
- 원격 모든 브랜치의 migration 목록을 확인했다. 현재 V88~V92가 다른 기능에 사용 중이다. 우리 지표/문의/성과 SQL은 원격 브랜치 어느 곳에도 올라간 적 없는 로컬 신규 파일이다(원래 구현 커밋의 원격 포함 브랜치 없음).
- 미공개 로컬 파일만 V88→V93(서비스 지표), V89→V94(문의), V90→V95(성과)로 이동. 각각 Git blob 해시가 이전 파일과 동일해 SQL 본문 불변을 확인했다. 원격 V1~V92·운영 DB·Flyway history/repair는 변경하지 않았다.
- `MigrationVersionUniquenessTest`는 통합 직후 중복 88/89/90을 정확히 실패로 재현했다. 수정 뒤 고유 버전 검사 및 실제 PostgreSQL migration/기능 검증을 실행한다.
- FE-046 MR에는 아직 develop에 없던 서버 선행 구현이 포함된다. 기존 BE-018/040/041 전체를 자동 Done 처리하는 MR이 아니며 미정 정책·매출 데이터 소스·외부 제공자 작업은 남는다. 관리자 MR은 FE-046 MR 병합 후에 병합한다.
- 운영 수집/접수·외부 업체 전달·광고 활성화·과금·운영 배포·MR 병합 없음.

최종 실행 결과는 MR 본문과 이 문서에 기록한다. 이전 기준의 결과는 `BM_CONNECTIONS_VERIFICATION.md`를 참조하되, migration 번호는 현재 V93~V95가 우선한다.
