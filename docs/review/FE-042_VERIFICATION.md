# FE-042 검증 기록 (2026-10-28)

## 자동 검증

- 실제 HTTP RED: 16건 중 신규 경계9건 실패(상세 경로 없음). 구현 후16/16 통과.
- Backend 전체 기본 `gradlew test`: 3,452건, 실패/오류0, 조건부37 skip, exit0. postgres/stt-kafka-e2e/matching-eval 태그는 기존 기본 테스트 정책대로 제외. schema/migration 변경 없음.
- FE 신규 모델/요청/공식 링크7건 RED→GREEN, 실제 preview 선택·갤러리 연결2건 RED→GREEN. 기존 매물 사진7건 회귀 통과.
- FE `npm test`: 210건 통과. 별도 homeVisitState7건 통과. TypeScript 및 변경 TS/TSX ESLint 통과.
- 미검수·비정상 URL, 만료/중지, 확인 중 URL/캠페인 변경, unmount(null), opener 실패, 큰 원화 금액, 잘못된/누락 공급·가격, 인증/core/route/abort/세션 경계 검증.

## 화면 확인

- 로컬4334 ReactNativeWeb는 실제 PresaleDetailScene·공통 갤러리·AdPreviewExperience 실행. 광고 데이터·지도 배경·사진 transport·auth/router는 검토 fixture. 기존4333 교체하지 않음.
- 390px 기본 상세·사진·공식 안내 확인창 및 취소 확인. 확인창 대기 중 만료 후 이동하기를 눌렀을 때 실제 외부 이동 없이 이용 불가 안내 확인.
- 320px에서 줄바꿈/사진2장 경계·무사진 영역 제거·공급/가격 미제공·미검수 링크 버튼 비활성 확인. 최종 독립 리뷰 결과는 아래 추가 기록.
- 실제 앱 경로의 차단 응답 화면, 지도 마커→선택 카드→상세→원래 선택 카드 복귀, 목록→동일 캠페인 상세 연결 확인. 상세에서는 하단 탭을 숨기고 복귀 시 복원.
- 화면 증빙은 자료 폴더 `tmp/fe042-ui-evidence/presale-detail-390.png`. 웹에 보이는 단지/광고/수치는 예시이고 실제 게시 자료가 아님.

## 남은 인수

## 독립 리뷰

- 범위 d7a2ee2..9a98f7e. read-only reviewer: Critical/Important/Minor 모두 없음, 비공개 선행 구현 범위 병합 가능 판정.
- 리뷰어가 신규 상세·기존 매물·preview gate·사진·광고 모델43건을 별도 실행하여43/43 통과 확인. 운영 공개나 FE-022 전체 완료 판정이 아님.
- 코드 리뷰 뒤에는 이 검증 문서와 실행 기록만 보충했으며 제품 코드 변경 없음.

### 남은 실서비스 인수

실제 광고 source·승인된 공개 DTO·공식 링크 게시/공개 승인, Android Mapbox·기기 back·접근성·외부 브라우저는 별도 인수. 운영 광고·실제 공식 사이트 이동·문의·과금 미실행. FE-022 전체 인수는 미완료이며 미정 정책은 팀 합의 필요 유지.
