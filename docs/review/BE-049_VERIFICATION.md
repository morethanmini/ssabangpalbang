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
- 최신 develop 통합 상태의 기본 전체 suite: 411 suites / 총2,988건 / 2,951건 통과 / 37건 조건부 건너뜀 / 실패·오류0. 5m47s, BUILD SUCCESSFUL. 건너뛴 로컬 인프라 테스트를 통과로 계산하지 않는다.
- 최종 독립 리뷰: Critical0 / Important0 / 경미한 후속 테스트 보강1묶음. 코드 검토와 격리 테스트 기준 내부 API MR 준비 상태이며 운영 출시 완료는 아니다.

## 독립 리뷰

최신 develop 1ee3ac5 통합 후 5742600 기준, 새로운 컨텍스트의 읽기 전용 리뷰 수행. Critical0 / Important0. 리뷰 당시 유보했던 전체 suite도 이후 위 수치로 성공했다. 이후 변경은 검증 결과 문서뿐이며 제품 코드는 동일하다.

경미한 후속 테스트: 다른 관리자·다른 UUID가 같은 사업자를 동시에 생성하는 경합(기존 테스트는 동일 관리자 잠금에서 직렬화됨), 보완/반려 후 재제출, 명시적 EXPIRED 전환. 현재 사업자 잠금/UNIQUE·전이 구현은 검토했으나 이 경로의 직접 회귀 테스트는 부족하다. 신규 결함이 아닌 테스트 보강 항목으로 보류한다.

리뷰에서 판단을 유보한 운영 항목은 아래 미정 정책/외부 조건과 같다. 법적 인증·공개 표시/책임자, 보관/가격/재확인 정책, BE-050 실제 공개/관리자 UI, 운영 실계정/배포 검증을 이번 코드 완료와 혼동하지 않는다.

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
5. 공식 확인 방식/법적 효력/공개 항목/책임자는 미정 유지. 공개 전 공식 검증 연동·표시 정책을 보완할 가능성이 있음.
6. 재확인·보관/파기·다중 사무소·복원·가격/이의제기 기간은 임의 확정하지 않음. 합의 후 수명주기/저장/상업 정책 구현이 추가될 수 있음.
7. BE-050 실제 공개와 관리자 UI는 별도. 다음 단계에서 화면·매물 구현과 종단간 검증이 필요함.
8. 운영 HTTPS/Redis/실계정/V56 적용은 검증하지 않음. 격리 테스트로 잡히지 않는 환경 차이는 스테이징에서 검증해야 함.

## 기본 suite에서 조건부 건너뛴 테스트

| 클래스(공통 패키지 생략) | 건수 |
| --- | ---: |
| SocialSignupLocalIntegrationTest | 1 |
| RefreshTokenStoreLocalIntegrationTest | 2 |
| SocialSignupTokenStoreLocalIntegrationTest | 1 |
| PostDeleteRepositoryLocalIntegrationTest | 3 |
| PostDetailRepositoryLocalIntegrationTest | 3 |
| PostListRepositoryLocalIntegrationTest | 2 |
| PostUpdateRepositoryLocalIntegrationTest | 2 |
| HomeQueryRepositoryLocalIntegrationTest | 4 |
| LocalInfrastructureConnectionTest | 3 |
| MemberPreferenceRepositoryLocalIntegrationTest | 1 |
| MemberPublicProfileRepositoryLocalIntegrationTest | 1 |
| MemberRepositoryLocalIntegrationTest | 3 |
| MemberStudyRepositoryLocalIntegrationTest | 1 |
| FcmTokenServiceLocalIntegrationTest | 4 |
| ReportRepositoryLocalIntegrationTest | 5 |
| StudyRepositoryLocalIntegrationTest | 1 |

별도 실행한 PostgreSQL 55건에는 건너뜀 없이 모두 통과했다. 운영 인프라 연결 검증을 이 결과로 대신하지 않는다.

## 남은 외부 조건

- V56은 아직 운영 적용하지 않음. 병합/배포 전 번호 충돌·백업·스테이징 Flyway 확인 필요. 기존 이력 repair/초기화 금지.
- 실제 운영 HTTPS/Redis/관리자 실계정에서 별도 연동 확인 필요. 테스트는 비밀값 없는 가상 계정 및 격리 데이터 사용.
- BE-050 매물 노출의 종단간 검증은 후속. 외부 게시 false 유지.
- 공식 확인 절차/공개 표시 항목·책임자·재확인/만료 주기·보관/파기·다중 사무소/삭제 복원·가격/실적/이의제기 기간은 팀 합의 필요.
