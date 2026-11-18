# BM 사진 모듈 검증·인수 기록

2026-10-27. develop e17b97d에서 시작한 `codex/S15P31F104-213-bm-ad-photos`. 시작 커밋 1214445 push 후 Jira In Progress 확인. 사용자 승인에 따라 MR !88 생성, MR 준비 중 최신 develop 6067080까지 통합하고 아래 재검증 완료. 병합·운영 배포는 수행하지 않음.

## MR !88 동시 병합 대응 (최종)

- 0a52dce 검증 후 develop 6067080에 다른 작업의 V74 차단 인덱스가 병합됨. 테스트 DB에서 `Found more than one migration with version 74` 오류 재현.
- 이번 미병합 사진 SQL만 V74→V76, V75→V77로 이동. SQL 본문이 이전 커밋과 동일함을 비교 확인. 기존 develop V74와 기존 V51/V52 등은 변경하지 않음. 운영 DB 적용·repair 없음.
- 번호 수정 후 집중 단위 67/67 + 실제 PostgreSQL 82/82 다시 통과(`BUILD SUCCESSFUL`).
- 전역 ERD 제약 검증에서 신규 사진 테이블 매니페스트 누락 1건 RED 확인 후, FK·UNIQUE·CHECK 기대 목록을 추가. 지연 FK는 정확히 1건이며 `bm_photo_collection.fk_bm_photo_current_revision`만 INITIALLY DEFERRED임을 검증. ERD 검증 5/5 GREEN. 기존 제약 검증을 제외하거나 느슨하게 하지 않음.
- 관리자 360/360 + build/typecheck, 앱 174/174 + typecheck 통과 결과는 동일 UI 소스에서 유지. 아래 이전 시점의 V74/V75 기록은 당시 실행 이력이며 현재 파일명은 V76/V77임.

## MR 전 최신 develop 통합 검증

- 기준: 0a52dced2651bf164a9806f0fb1d8ce0e18822c6. 관리자 공통 API 충돌은 새 `ApiError.data` 전달과 사진용 `requestBlob`을 모두 보존하여 해결.
- 백엔드 집중 단위 회귀 67/67, PostgreSQL 회귀 82/82 통과(실패·오류·skip 0, `BUILD SUCCESSFUL`).
- 관리자 전체 360/360 및 TypeScript/production build 통과. 기존 chunk-size 경고만 유지.
- 앱 전체 174/174 및 TypeScript 통과.
- fetch한 develop과 F104 MR head 2~86에 V74/V75 충돌 없음. 기존 적용 마이그레이션 수정·운영 DB 변경 없음.
- 전체 backend suite 미완주와 실 Gateway/네이티브/전체 입력 폼 연동 대기 경계는 아래 기록대로 유지.

## 실행 결과

| 검증 | 결과 |
| --- | --- |
| Docker | Desktop 재시작 후 Linux engine 29.8.0 응답 |
| 사진/관련 백엔드 집중 단위 회귀 | 67/67 통과. 정책/코덱/Gateway/기존 BM HTTP·인증 포함 |
| 사진 PostgreSQL | HTTP 6 + 승인/감사/경합 13 + 업로드/정리 12 + FK/스키마 3 = 34/34 통과 |
| 확대 PostgreSQL 회귀 | 위 34 + 캠페인 10 + 매물 18 + 제휴 13 + 제휴 관리자 HTTP 7 = 82/82 통과 |
| 관리자 웹 | 전체 30/30, TypeScript, production build 통과. 기존 500kB chunk 경고 유지 |
| 앱 | 전체 `npm test` 161/161, 광고 53/53, TypeScript 통과. 변경 파일 ESLint 별도 통과 |
| 전체 backend `test postgresTest` | **미완주**. 약 13분간 Jackson JsonMixinModuleEntries의 광범위 클래스패스/파일시스템 탐색 확인(jcmd). 이 작업이 띄운 worker만 종료하여 Gradle exit -1. assertion 실패로 기록하지 않으며 전체 통과 주장 금지. postgresTest는 별도 위 집중 명령으로 검증 |
| Flyway 번호 | 최종 fetch develop 및 F104 MR head 2~82 기존 최댓값 V73, 신규 V74/V75 충돌 없음. 공유 DB 적용/repair/기존 migration 변경 없음 |

주요 명령:

```text
backend: gradlew test --tests '*BmPhoto*Test' --tests '*MediaGatewayClientTest' --tests '*MediaGatewayConfigurationTest' --tests '*BmAdminSessionIntegrationTest' --tests '*AdminPresaleCampaignHttpTest' --tests '*PartnerAdminHttpTest' --tests '*ListingAdminHttpTest' --tests '*PresaleCampaignServiceTest'
backend: gradlew postgresTest --tests '*BmPhoto*Test' --tests '*PresaleCampaignPostgresTest' --tests '*PropertyListingPostgresTest' --tests '*PartnerProfilePostgresTest' --tests '*PartnerAdminHttpPostgresTest'
admin: npm test / npm run typecheck / npm run build
frontend: npm test / npm run test:advertising / npm run typecheck
frontend: npm exec eslint -- src/features/advertising/{adPhotos.ts,useAdPhotos.ts,AdPhotoGallery.tsx,SponsoredCard.tsx,adModel.ts}
```

## 실제 컴포넌트 브라우저 검증

- 관리자 DEV 전용 어댑터: 3장 선택 → 정확히 3 READY, 키보드 순서 이동·대표 선택·근거 수정·적용 후 부모 version 2 확인. 저장 전에는 기존 서버 목록 유지.
- 첫 파일만 503 실패 예시에서 성공한 2장만 편집 목록 추가, 재시도 성공. A/B 전환 후 B에는 A 사진 없음. stale A→B→A/URL 해제/닫힌 편집기 대기 작업은 별도 모델 테스트 RED→GREEN.
- 390px 기존 레이아웃 RED: document 511/content 135 → 반응형 메뉴 수정 후 document 375/content 375. 같은 권한 메뉴 Drawer 열림 확인. 데스크톱 메뉴 유지.
- 앱 실제 공통 카드/갤러리 + **외부 이미지 I/O만 로컬 fixture로 대체**: 0장 공간 없음, 1장 1/1·양쪽 버튼 비활성, 20장 대표 시작 2/20→다음 3/20, 대상 변경 후 대표로 초기화. 전부 실패 시 작은 대체 안내, 320px/24px 글꼴에서 카운터·이동 버튼과 가로 넘침 없음(document 305/viewport 320).
- 예시 이미지는 저장소에 있는 배치 검토용 이미지/직접 그린 도형이며 실제 광고나 업체의 사진이 아니다. 네이티브 Android/iOS·실 저장소 E2E 통과로 해석하지 않는다.

## 미완료·운영 경계

1. Gateway BM_AD_IMAGE 용도/불변 확정/24h signed PUT/verify 재시도/CORS/정리의 실제 비운영 저장소 E2E: INF-008과 확인 필요. 기본 비활성/503.
2. FE-036 세 유형 전체 입력 폼에 연결하고 부모 targetVersion으로 수정/검수 연동 검증 필요. 전체 FE-036 Done 아님.
3. FE-026 상세 화면은 develop에 없어 공통 갤러리 연결 대기. 별도 dirty 브랜치 수정 보존.
4. 전체 backend suite 미완주 원인 해소 후 재실행 필요. 운영 배포/실데이터 파일 삭제/피드 공개는 수행하지 않음.

## 최종 독립 리뷰

독립 리뷰 범위 e17b97d..bfa2169, 읽기 전용으로 진행. Critical/Minor 없음, Important 2건 수용 후 단일 수정 패스.

1. 완료 응답 유실/만료 grant 재시도: 기존 파이프라인에서 5건 RED(READY 후 PREPARE 503, 중복 PUT, 만료 재사용, 취소 후 계속 실행 등) → 단계 보존 `runPhotoUpload` GREEN. 실제 훅이 이 실행기를 사용한다. prepare 만료 재응답의 구분 코드 RED→GREEN, 추가 만료 응답 유실 복구 포함 관리자 전체 30/30. 서버 READY 후에는 같은 assetId/completeId로 완료 확인만 재개한다.
2. 잘못된 크기 임시 객체 정리: 실제 PG `wrongSizeBytesExpireWithoutBlockingLaterCleanupCandidates`와 `cleanupDeletesTemporaryBytesButDoesNotMarkAnUnknownFinalKeyDeleted` RED→GREEN. 알려진 임시 키는 먼저 제거하고, 확정 키 조회 장애는 미해결로 남겨 재시도한다. 삭제 이후에도 verify 매핑을 보존하는 Gateway 계약을 명시했고, 확대 PG 82/82 통과.

리뷰어가 실저장소, 전체 폼, 없는 FE-026 상세/네이티브 글꼴, 실제 광고 공개·과금·장기 보관 정책, 전체 백엔드 성공 판정을 보류한 항목은 위 미완료 경계로 유지한다. 새 동작을 운영 준비 완료로 간주하지 않는다. 전체 판단/비용 기록은 `BM-PHOTOS_EXECUTION_LOG.md`에 보존한다.
