# FE-024 제휴 조회·상세 시트 검증

2026-10-26 / Jira S15P31F104-182 / 기준 develop 5682bc4. 기존 분리 worktree 재사용.
브랜치 `codex/S15P31F104-182-partner-placement`. 시작 커밋 d3ba566 원격 푸시 후 실제 Jira In Progress 확인. 설계 075d057을 사용자가 승인하고 세부 구현·테스트를 위임했다.

## 구현 범위

- 앱 JWT 제휴 조회는 항상 DISABLED/빈 응답. 서버 단지 ID→현재 서울 자치구를 확인한다. 실제 ACTIVE/BM 관리자 세션에만 승인 후보의 최소 미리보기를 제공한다.
- 현재 사업자·버전·상태/삭제와 프로필·계약·소재 필수값을 재검사한다. scalar join/keyset으로 후보 수에 따른 N+1을 피한다.
- 연락처·관리자/사업자 식별자·계약/사용권 근거·원본 소재 참조는 DTO에 없다. 가격 안내의 비공개 source도 제외한다. 실제 이미지 URL·문의 전송·청구 기능 없음.
- 실제 앱 상세 라우트에서만 세션·단지·업종별 비활성 조회를 연결한다. pure 상세 Scene에 QueryClient 의존성을 넣지 않는다. core·비로그인·화면 이탈/백그라운드 gate, 쿠키 제외/no-store, 취소·늦은 응답 격리. AdvertisingSource는 여전히 null이다.
- 기존 상세 시트·SponsoredCard·중개 매물을 보존하고 제휴 업종 필터를 추가했다. 정상/빈 결과·숨김은 개발 전용 fixture로 검증한다. fixture maxCount=3은 예시 세 카드용이며 운영 정책이 아니다.
- 새 테이블·인덱스·Flyway·ERD·라이브러리 의존성 변경 없음. 기존 SP·Sprint·담당자 유지, 실제 공개/Jira Done/배포는 하지 않는다.

## TDD와 자동 검증

1. 최초 HTTP RED: 8건 중 신규 앱 경로 404, 기존 숫자 ID 경로가 preview를 받아 400 등 6건 실패. 실제 인증 경계를 통과한 뒤 신규 경로가 없음을 확인했다.
2. PostgreSQL RED: PartnerFeedService/PartnerFeedQuery 부재 컴파일 실패. 구현 후 새 feed 15/15, 기존 partner 13/13, 새 실제 BM 로그인 HTTP 8/8 통과. 실패·오류·skip 0.
3. 승인 후 수정/중지/삭제, 현재 사업자 버전/업종/중지/삭제, 서울 전체/해당 구 및 업종, 계약 시작 포함·종료 제외, 비적격 빈 스캔 페이지의 커서, 소재 근거 손상, 원문 비노출/비변경을 검증했다. stale managed entity가 있어도 별도 커밋된 사업자 중지를 조회에서 반영한다. 5개 후보에 SQL 4회(관리자 2 + 단지 1 + 후보 join 1).
4. 프론트 RED: partnerFeed.ts, 이후 partnerCards.ts가 없는 상태에서 각 새 테스트 실행 실패를 확인했다. 어댑터·실제 QueryClient/QueryObserver + loopback HTTP·필터 GREEN. 관련 광고 테스트 47/47 통과.
5. 최종 frontend 전체 `npm test`: 13개 스크립트 합계 **139/139 통과**, 실패/취소/skip 0. `npm run typecheck` exit 0. 변경 TS/TSX/MJS 12개 ESLint exit 0, 오류·경고 0. 서식 정리 후 반복 검증했다.
6. 전체 backend + BM PostgreSQL 회귀, 임시 2GB Test JVM 적용: **BUILD SUCCESSFUL in 14m 13s**.
   - 기본: **419 suites / 총 3,042 / 통과 3,005 / 기존 조건부 skip 37 / 실패·오류 0**.
   - PostgreSQL: **10 suites / 91 통과 / skip·실패·오류 0**.
   - Testcontainers 종료 시 일부 Hikari pool의 closed-connection 검증 경고가 있었다. 테스트 결과 실패는 없으며 운영 DB 연결 상태에 대한 증거로 해석하지 않는다. 기본 JVM 512MB 통과를 주장하거나 tracked build 설정을 변경하지 않는다.
7. `git diff --check` 및 기존 migration 무변경을 확인했다. 최종 코드 a609514에서 전체 frontend·타입·린트와 backend/PG 검증 명령을 재실행해 exit 0을 확인했다. backend는 입력 무변경으로 UP-TO-DATE였으며 위 XML 통계를 재확인했다.

### 재현 명령

```powershell
cd backend
.\gradlew.bat test --tests '*BmPartnerFeedHttpTest' postgresTest --tests '*PartnerFeedPostgresTest' --tests '*PartnerProfilePostgresTest' --console=plain
# 전체 실행은 임시 init 파일에 tasks.withType(Test).configureEach { maxHeapSize='2g'; maxParallelForks=1 } 사용
.\gradlew.bat -I <임시-init.gradle> test postgresTest --tests '*Partner*PostgresTest' --tests '*Broker*PostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*PresaleCampaignPostgresTest' --tests '*BmAdmin*PostgresTest' --tests '*BmActorMigrationPostgresTest' --console=plain
cd ../frontend
npm test
npm run typecheck
```

Gradle 캐시와 Docker 접근, 프론트 loopback HTTP는 로컬 권한이 필요하다. 샌드박스에서 최소 Node HTTP 재현도 fetch EACCES였고 같은 테스트를 로컬 네트워크 허용 상태에서 통과했다. 이를 제품 코드 변경이나 통신 재시도로 덮지 않았다.

## 시각·상호작용 검증

기존 RN-web 검토 도구에 변경된 실제 AdPreviewExperience/ApartmentDetailScene/AdPlacements/PartnerServiceSection/SponsoredCard를 번들링했다. 새 임시 headless Edge 프로필과 로컬 127.0.0.1 서버만 사용했다. 지도/라우팅 경계는 기존 웹 검토 shim, 데이터는 명시적 가상 fixture다.

- 390×844, 320×640: 전체·이사·인테리어 선택, 미해당 카드 제외, 기존 중개 매물 유지, 숨김 성공 후 해당 업종 빈 상태, 다른 업종 재선택, 닫기 동작을 자동 확인. 페이지 JS 오류 0.
- 모든 상태의 화면을 저장·육안 확인했다. 시트/닫기/필터·카드·빈 상태가 깨지거나 겹치지 않았다. 긴 내용은 시트 안에서 스크롤 가능하다.
- 320px에서 브라우저 글자/줄높이를 140%로 늘리는 보조 스트레스를 적용해 닫기와 하단 카드 스크롤을 확인했다. 이는 Android 접근성 fontScale나 실제 네이티브 글꼴/기기 렌더 검증을 대신하지 않는다.
- QA 화면과 기계 판정은 상위 작업 자료 폴더 `artifacts/fe024/`에 보관했다. 운영 데이터/개인정보/비밀값은 포함하지 않는다.

## 남은 경계

실계정·운영 HTTPS/CORS/Redis·APK 설치/화면 focus/AppState·실제 Android 확대 글꼴·공개 소재 공급·부하/배포는 미검증이다. 후기 연동, 실제 제휴 공개/선정 순위, 신고·운영 중지 전파(BE-043), FE-025/BE-040 동의/상담, 청구는 후속이다. 미확정 가격·빈도·실적·이의제기 정책은 null/팀 합의 필요로 유지한다. 내부 후보 적격이나 이 테스트를 외부 출시 승인으로 확대 해석하지 않는다.

## 최종 독립 리뷰

새 컨텍스트의 독립 리뷰가 `5682bc4..a609514` 전체를 검토했다. Critical·Important 0, 승인된 제한 구현 기준 병합 가능 판정이다. 제품 코드 수정은 없었으며 아래 Minor와 범위 판단을 유지한다. 이 판정은 실제 병합·운영 공개 승인이 아니다.

### 경미한 유보 사항

- 320px 전체 필터 상태 캡처(`detail-all-320.png`)는 시트 전환 중 헤더만 보여 해당 상태의 안정된 전체 배치를 증명하지 못한다. 제품 결함 증거는 아니며 다른 필터·숨김·빈 상태·확대 글꼴 캡처와 구분한다. 안정화 후 전체/하단 재캡처는 미실시로 남긴다. 위 “모든 상태” 육안 확인 기록을 모든 상태의 완전한 시각 증거 확보로 해석하지 않는다.

### 검토에서 제외한 항목에 대한 최종 판단

1. Android APK·접근성 fontScale·focus/AppState·Mapbox는 네이티브 검증 전까지 미검증이다. 웹 캡처로 대체하지 않는다. 이 판단이 틀리면 기기 레이아웃/수명주기 오류가 남을 수 있다.
2. 실계정·운영 HTTPS/CORS/Redis·부하·배포는 로컬 검증과 분리해 출시 관문으로 유지한다. 확인 없이 출시하면 인증/연결/운영 장애 위험이 있다.
3. 공개 소재 공급·광고 활성화·선정 순위·노출 수/재노출은 승인 범위대로 비활성/미정 유지한다. 이 경계가 의도와 다르면 실제 제휴 카드는 계속 보이지 않으며 추가 연결 작업이 필요하다.
4. 후기·신고/운영 중지 공개 전파·실제 동의/상담/개인정보 전달·청구는 후속으로 유지한다. 이 의존성을 무시하고 공개하면 안전한 운영/상담 흐름이 완성되지 않는다.
5. 가격·실적·이의제기 기간 등 미합의 사업 정책은 null/팀 합의 필요로 둔다. 잘못된 가정이면 상품/정산 확정이 지연되지만 임의 과금은 발생시키지 않는다.
6. 시작 커밋 외 완료 코드 원격 푸시·MR·병합·배포·Jira Done은 실행하지 않는다. 별도 요청 전까지 로컬 브랜치를 보존하며, 그동안 팀원이 원격에서 완료 구현을 검토할 수 없는 비용이 있다.

## 사용자 요청에 따른 MR 준비 검증

2026-10-26 사용자가 UI/UX 검토 후 푸시·MR 생성을 요청했다. 기존 카드·색상·시트 스타일, 최소 44px 업종 탭, 선택/빈 결과 안내는 유지한다. 실제 광고 비활성 및 운영 공개·상담·청구 미연결 경계도 유지한다. 위 6번의 초기 원격 보류는 이번 푸시·MR 요청으로 해제되지만 병합·배포·수동 Jira Done은 승인 범위가 아니다.

- 최신 원격 develop `7bfec523459a9c715790bd020f78bf8318e40114`를 현재 작업 브랜치에 통합했다. `frontend/package.json` 테스트 실행 목록의 충돌 1곳은 develop의 회원 차단 테스트와 FE-024의 제휴 테스트를 모두 보존하도록 해결했다. 의존성·잠금 파일·Flyway는 추가 변경하지 않았다.
- 통합 결과의 frontend 전체 `npm test`: 14개 스크립트 / **143건 통과**, 실패·skip 0. 타입 검사와 변경 TS/TSX/MJS 12개 린트 exit 0.
- 통합 결과의 backend 전체 `test`: **420 suites / 총 3,048건 / 3,011건 통과 / 기존 조건부 skip 37 / 실패·오류 0**.
- BM PostgreSQL 선택 회귀에 최신 develop의 `AiExecutionAdminQueryPostgresTest`를 추가해 **11 suites / 100건 통과 / skip·실패·오류 0**. 전체 명령 `BUILD SUCCESSFUL in 6m 55s`. 임시 2GB Test JVM만 사용했다.
- `git diff --check`와 staged diff 검사 통과. 현재 develop 대비 기존 migration 파일 변경 없음.
- 추가 화면 확인 요청으로 실제 컴포넌트의 390px 전체/시트 내부 스크롤·이사·인테리어·숨김 후 빈 상태를 재캡처했고 페이지 JS 오류 0이었다. `artifacts/fe024/gallery-*.png`는 상위 작업 자료 폴더의 예시 데이터 캡처이며 운영 광고나 네이티브 검증이 아니다. 320px 전체 캡처의 기존 유보 사항은 별도로 유지한다.
