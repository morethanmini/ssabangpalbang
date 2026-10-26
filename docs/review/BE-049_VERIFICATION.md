# BE-049 검증 및 BE-071 관련 연동 기록

2026-10-26 / Jira S15P31F104-186 / 로컬 격리 worktree. 운영 DB·계정·권한·배포는 변경하지 않았다.

## 범위

- 중개사무소 초안·조회·수정·검토/확인·보완/반려·중지/만료·논리 삭제·비공개 감사 API.
- BE-071 실제 관리자 쿠키/CSRF/활성 BM 권한 재사용. 일반 앱 JWT·다른 권한·권한 회수는 차단.
- 기존 BE-039 업체·BE-044 분양 캠페인 관리자 인증 회귀 포함. 공개 광고/매물 활성화 없음.

## 증빙

- TDD 최초: broker 기능 미존재로 컴파일 실패 → 구현.
- 관리자 HTTP: 라우트 부재 404로 5건 실패 → 실제 쿠키 흐름 5건 통과.
- 같은 초안 재저장: version1 기대/0 실제 실패 → details_revision 추가 후 통과. 현재 시각 정밀도와 무관한 감사·버전 증가.
- 선택적 확인 유효기한: 경계 시각부터 listingReady=false. 임의 기본 만료 주기는 만들지 않음.
- H2 관리자 HTTP·기존 로그인·캠페인 서비스: 24건 통과(추가 경계 2건 포함).
- PostgreSQL 최종 V56 통합 회귀: 55건 통과, skip0(사무소 서비스12/HTTP7, 기존 업체13/캠페인10, 관리자 인증/권한/행위자 이관13). 최초 53건 이후 경계 2건을 추가해 재실행.
- 최종 전체 suite/독립 리뷰 결과: 진행 중. 최종 결과 확인 전 완료/병합 준비로 간주하지 않는다.

## 실행 명령

```powershell
cd backend
.\gradlew.bat test --console=plain
.\gradlew.bat postgresTest --tests '*BrokerOfficePostgresTest' --tests '*BrokerAdminHttpPostgresTest' --tests '*PresaleCampaignPostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*BmAdmin*PostgresTest' --tests '*BmActorMigrationPostgresTest' --console=plain
```

초기 실행은 Docker 엔진 미기동 및 테스트 이미지 PostGIS apt 빌드 실패로 테스트 본문 이전에 실패했다. 사용자가 Docker를 기동한 뒤 동일 Dockerfile의 legacy 빌드를 다시 수행해 복구했다. 제품 Dockerfile/네트워크/DB 설정은 변경하지 않았다.
전체 suite의 첫 실행은 Windows 클래스패스 탐색 장기 실행 중 수동 중단했다. 같은 테스트 출력 폴더의 병렬 실행은 output.bin 잠금으로 실패해 이후에는 순차 실행한다. 최종 재실행 결과와 구분한다.

## 구현 판단과 비용

1. 기존 직접 구현 승인에 따라 내부 API 범위에서 별도 설계 재승인 없이 진행. 계약이 맞지 않으면 연동 전 내부 API 수정 필요.
2. 별도 revision 테이블 대신 감사에 변경 후 정보/검토 근거 전체 스냅샷 보존. 향후 버전별 전용 조회 화면에는 추가 projection/API가 필요할 수 있음.
3. Docker 복구 대기 중 동일 HTTP 계약을 H2에서도 추가 검증. H2만으로 DB 완료를 선언하지 않으며 PostgreSQL 검증을 별도 수행.
4. 동일 초안 저장도 version·사유 이력 증가. 무변경 저장에서도 추가 이력이 남는 비용이 있음.

## 남은 외부 조건

- V56은 아직 운영 적용하지 않음. 병합/배포 전 번호 충돌·백업·스테이징 Flyway 확인 필요. 기존 이력 repair/초기화 금지.
- 실제 운영 HTTPS/Redis/관리자 실계정에서 별도 연동 확인 필요. 테스트는 비밀값 없는 가상 계정 및 격리 데이터 사용.
- BE-050 매물 노출의 종단간 검증은 후속. 외부 게시 false 유지.
- 공식 확인 절차/공개 표시 항목·책임자·재확인/만료 주기·보관/파기·다중 사무소/삭제 복원·가격/실적/이의제기 기간은 팀 합의 필요.
