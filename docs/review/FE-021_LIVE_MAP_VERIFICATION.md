# FE-021 LIVE 지도 연결 검증

## 사용자 최종 UI 수정(2026-10-29)

분양·미분양 지도 마커/선택 카드/목록 카드의 배지를 `광고`로 통일했다. campaignType 데이터·제목·상세 정보와 기존 제휴 배지는 유지한다.
실제 마커/카드 배지 회귀2건을 기존 코드에서 RED 확인 후 수정했고 해당 UI wiring5/5 및 프론트 전체271/271, TypeScript/변경 ESLint exit0으로 검증했다. backend·노출 정책·운영 설정 변경은 없다.
로컬 예시 미리보기를 다시 빌드했다. 브라우저 자동 제어 연결 오류로 이 수정 후 열린 탭의 새 스크린샷은 확인하지 못했으며, 아래 기존 UI 검증과 구분한다.

대상 S15P31F104-177 / codex/S15P31F104-177-presale-feed-adapter / develop5423209 기준.
MR 준비 시 구현 단위를 FE-044(S15P31F104-271)로 분리했다. 최종 MR 브랜치는 `codex/S15P31F104-271-presale-live-map`이며 기존177 커밋은 보존한다. FE-021은 Android/실서버 인수 전 In Progress 유지. 분리 Task의 담당은 jaemyungp47,3SP·S02이며 상위 Story의5SP·S02는 변경하지 않았다.
최종 MR 준비 재검증: frontend 전체271/271 pass,0fail/skip; TypeScript 및 변경 TS/TSX ESLint exit0. PostgreSQL9개 묶음91건의 Gradle 결과는 UP-TO-DATE/BUILD SUCCESSFUL로 재확인했다. backend 구현·스키마·운영 설정은 기존3622건 검증 이후 변경하지 않았다.
2026-10-29 사용자 승인: 지도3·선택1·단지6개 간격·목록2·동일 광고10분. 선택 헤더도 목록 총2개에 포함한다.

## 코드 범위

- 실제 앱 JWT LIVE/DISABLED allow-list, 최대5페이지 keyset, 취소/계정/viewport 경계 및 LIVE20초 주기/신선도30초 재검증.
- 기존 마커/카드/아파트 행 재사용. 10/29 사용자 최종 수정으로 분양/미분양 배지는 `광고`로 통일(내부 유형 유지). 검색·자치구·core·찜·매물/제휴 영역은 확장하지 않음.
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
| 계정 표시 상태 | 숨김/복원/계정 격리·읽기/쓰기 실패·자기 쿨다운·이탈/세션 간 대기 경합·최신 저장 보존·신선도·숫자 상세 경로9건 GREEN |
| 실제 공유 UI wiring | 지도3/목록2/선택 총량/6행 간격/일반 행 순서·core/다른 유형 차단, 실제 마커 JSX·새 응답 시계 갱신·재검증 present callback4건 GREEN |
| 실제 HTTP QueryObserver | LIVE 안전 캐시·재검증503 광고 제거·일반 단지 캐시 보존, 기존 계정/bounds 취소 회귀 GREEN |
| frontend 전체 npm test |270/270 pass,0fail/skip(16개 하위 명령 모두 실행) |
| TypeScript / 변경 TS·TSX ESLint | exit0 / exit0(오류·경고 없음) |

백엔드 전체 기본 회귀:473 suites/3622 tests,3585 pass+기존37 skip,0fail/error,9분13초.
PostgreSQL9개 회귀 묶음:91/91 pass,0fail/error/skip,2분13초. 캠페인 LIST 정책2개도 실제 HTTP/DB 경로에서 확인했다.

## 독립 리뷰 및 수정

단일 독립 리뷰: Critical0 / Important2 / Minor1. Important 두 건은 실제 재현 테스트4건을 먼저 실패시킨 후 수정했다.

- 새 응답 전에 표시 시계 갱신. 실제 조회 queryFn과 bridge present callback으로 정상 재조회가 자기10분 제한을 발동하지 않는지 검증.20초 polling/30초 신선도 headroom으로 정상 지연 공백을 줄이고, 진행 중 재검증 공백은 실제 화면 이탈과 구분한다. 실패/실제 이탈/만료는 계속 비노출한다.
- 동일 저장 키의 세션 간 load/read-modify-write를 공유 queue로 직렬화한다. 이전 저장의 지연 완료·오래된 snapshot이 새 숨김 결과를 덮어쓰지 않는지 두 인스턴스로 검증한다.
- Minor 보류: 오래된 shownAt 이력 정리. 미정인 숨김 ID 보존 기간과 혼합하지 않는다.
- 판단:20초 polling은30초 신선도에 여유를 두는 기술 선택이며 이전30초 주기보다 요청량이 약1.5배다. 노출 개수/간격/재노출10분 정책은 그대로다.
- 판단: Android·실서버 인수는 확인 전 완료로 보지 않는다(기기/운영 설정 통합 위험 미검증). 상세·신고·과금은 각 별도 업무로 남기며 해당 기능은 아직 미연결이다. 미정인 숨김 기간·가격·이의제기는 운영 전 팀 합의가 필요하다.

리뷰 수정 후 최종 프론트 전체270/270, 타입/변경 ESLint exit0, PostgreSQL9개/91건(변경 없음으로 Gradle UP-TO-DATE 재확인) 통과. 기본 백엔드 구현은 위3622건 실행 이후 변경하지 않았다. 새 전체 리뷰를 반복하지 않고 Important4재현의 RED→GREEN과 전체 회귀로 수정 효과를 확인했다.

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
