# FE-021 LIVE 지도 연결 검증

대상 S15P31F104-177 / codex/S15P31F104-177-presale-feed-adapter / develop5423209 기준.
2026-10-29 사용자 승인: 지도3·선택1·단지6개 간격·목록2·동일 광고10분. 선택 헤더도 목록 총2개에 포함한다.

## 코드 범위

- 실제 앱 JWT LIVE/DISABLED allow-list, 최대5페이지 keyset, 취소/계정/viewport 경계 및 LIVE30초 재검증.
- 기존 마커/카드/아파트 행 재사용. 분양/미분양 배지만 구분하며 검색·자치구·core·찜·매물/제휴 영역은 확장하지 않음.
- 계정별 SecureStore 숨김/최근 표시 시각, 계속 표시 중인 광고의 자기 쿨다운 제외, 이탈/재시작 복원·실패/경합 처리.
- 기존 숫자 campaignId 상세 경로 연결. FE-022 성공 상세/사진, BE-043 실제 신고, BE-041 청구 이벤트는 별도.
- backend LIVE 정책만 변경. 운영 delivery-enabled 기본false, DISABLED/preview null 정책, schema/Flyway/ERD/의존성/배포는 변경하지 않음.

## 자동 검증 환경과 증거

Windows PowerShell / Node22.23.1 / 기존 frontend node_modules / Java17 / Docker PostgreSQL Testcontainers.
기존 프론트 baseline247/247 pass. 샌드박스 localhost EACCES는 동일 elevated HTTP200 probe로 환경 제한임을 확인하고 HTTP 테스트만 접근 가능한 환경에서 실행.

| 검증 | 결과 |
|---|---|
| LIVE 어댑터 TDD | 기존 코드에서8건 중5건 LIVE 거부로 RED →18/18(기존 DISABLED 포함) GREEN |
| 서버 정책 TDD | PostgreSQL20건 중1건 maxCount 기대3/실제null RED →20/20 GREEN |
| 계정 표시 상태 | 숨김/복원/계정 격리·읽기/쓰기 실패·자기 쿨다운·이탈 대기 경합·신선도·숫자 상세 경로7건 GREEN |
| 실제 공유 UI wiring | 지도3/목록2/선택 총량/6행 간격/일반 행 순서·core/다른 유형 차단, 실제 SponsoredMarker JSX 배지/선택 콜백2건 GREEN |
| 실제 HTTP QueryObserver | LIVE 안전 캐시·재검증503 광고 제거·일반 단지 캐시 보존, 기존 계정/bounds 취소 회귀 GREEN |
| frontend 전체 npm test |266/266 pass,0fail/skip(16개 하위 명령 모두 실행) |
| TypeScript / 변경 TS·TSX ESLint | exit0 / exit0(오류·경고 없음) |

전체 백엔드와 추가 PostgreSQL 회귀, 최종 독립 리뷰는 실행 결과 확인 후 아래에 기록한다.

## 인수 검증 구분

UI 검증은 Node에서 **실제 컴포넌트 함수/JSX 및 선택·삽입 로직**을 실행한 계약 검증이다. 네이티브 Mapbox 렌더·제스처나 브라우저 전체 화면 검증으로 표현하지 않는다.
이번 작업에서 실제 Android APK/Mapbox의 좌표 충돌·축척·작은 화면/확대 글꼴·백그라운드 복귀를 검증하지 않았다. 운영 서버 LIVE 승인 광고를 생성하거나 gate를 켜지 않았다.
따라서 이 코드는 로컬 구현·자동 회귀 완료 대상이며, 위 Android/실서버 인수 전에는 FE-021 전체를 Done으로 바꾸지 않는다. 현재 담당/SP/스프린트는 유지한다.

## 남은 인수 체크리스트

- GPS Android 테스트 환경에서 MAP/LIST bounds 요청과 유효 캠페인만 표시되는지 확인.
- 3개 마커/선택 카드1개·스크롤6개 간격/총량2개, 일반 마커·터치·시트·리스트 순서 확인.
- 지도 이동/줌/검색/자치구/앱 복귀·로그아웃/계정 전환 시 늦은 응답 비노출 확인.
- 테스트 캠페인 중지·만료의 재검증 반영 및 숨김/10분 제한/재시작 복원 확인.
- 화면 크기/글꼴 확대·네트워크 실패·저장 실패에서 일반 아파트 탐색 정상 확인.

운영 활성화·실광고 데이터 변경·네이티브 빌드/배포·MR 병합은 별도 승인 작업이다.
