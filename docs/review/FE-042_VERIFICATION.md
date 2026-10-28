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

## 10/28 UI 수정 검증

- 분양 상세만 swipe opt-in, 다른 매물 갤러리 기본 유지. 사진 아래 조작 행 제거·우측 하단 작은 count·긴 안내/정보 제공 구역 삭제, 상단 광고주 한 줄 및 기준일/출처 유지.
- 최초 신규3건 RED→GREEN, 대표 사진 초기화 회귀1건 추가 RED→GREEN. offset/경계/잘못된 측정값, 실제 scroll/접근성 callback과 초기 layout 단발 위치 설정을 검증.
- 최종 `npm test`214건, 별도 home7, TypeScript·변경 TS/TSX ESLint 통과. Backend/API 변경 없음.
- 웹390px 실제 가로 스크롤1/2→2/2, 대표2번에서2/2→1/2 복귀, 단일1/1·모두실패시 count 없음·무사진 영역 숨김 확인. RNWeb는 마우스 드래그 자체가 아닌 가로 스크롤로 검토했고 Android 터치 swipe는 실기기 인수에 남긴다.
- 320px에서도 사진 안 작은 배지, 화살표/아래 조작 행 없음, 광고 식별 상단 한 줄과 본문 레이아웃 확인. 검토용 상태 선택 버튼은 앱 UI가 아니라 로컬 harness 전용이다.
- 이 UI 정리로 실제 분양 광고 법률 준수/공개 승인을 판정하지 않는다. 상품별 필수 표시사항은 공개 전 별도 검토. 참고 [중요한 표시·광고사항 고시](https://www.law.go.kr/admRulInfoP.do?admRulSeq=2100000267710).
- UI 수정 독립 리뷰(1fff8ff..428b6e1): Critical/Important/Minor 없음, focused18/18. 리뷰어의 추가 `presaleFeedQuery.test.mjs` 로컬 HTTP 검사3실패/2취소는 독립 loopback probe에서도 확인된 sandbox EACCES. 구현자의 전체214건은 localhost 허용 권한으로 실행하여 통과. 제품 결함으로 분류하지 않음.
- 네이티브 터치/중첩 스크롤·접근성, 기존 외부 브라우저 실기기 동작, 광고 상품별 법적 필수 표시 검토는 별도 공개 전 게이트로 유지. 그 전에는 기기별 오류·필수 표시 누락 가능성을 승인된 것으로 보지 않음.
- 증빙: 자료 폴더 `tmp/fe042-ui-evidence/presale-swipe-390.png`. UI 검토 상태 선택 harness 없이 실제 광고 카드→분양 상세로 진입한 화면. 기존 상세 안내/광고주 박스 제거 확인.

실제 광고 source·승인된 공개 DTO·공식 링크 게시/공개 승인, Android Mapbox·기기 back·접근성·외부 브라우저는 별도 인수. 운영 광고·실제 공식 사이트 이동·문의·과금 미실행. FE-022 전체 인수는 미완료이며 미정 정책은 팀 합의 필요 유지.
