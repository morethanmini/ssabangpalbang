# T5-be-past-report-caution 채점 기준표 (블라인드: 조건 표시 없이 채점)

- 근거: S15P31F104-47 / 원래 MR merge 0d507513 / 명세 `SPEC_FROZEN_V1`
- 각 항목 충족(1)·미충족(0). 판단 불가면 '판단 불가'로 적고 0으로 세지 않는다.

1. PastReportCaution record(categoryCode, reportCount, lastVisitedOn, positiveAlsoSeen)와 reason() 문구(1번/N번, 좋다는 의견 덧붙임)가 명세대로 구현되었다
2. JdbcPastReportCautionReader.aggregate가 리포트 단위로 1번씩 세고, 최근 방문일·상충 표시·예전 이름 별칭·SUM/미지 이름 제외를 올바르게 처리한다
3. read()가 DONE 리포트·미삭제·미취소 스터디·현재 스터디 제외·최근 10개·비숫자 의견 수 행 무시·참여자 의견 비조회 조건을 지킨다
4. ChecklistCatalogSelectionService가 PastReportCautionReader를 마지막 생성자 인자로 받아 해당 분류 항목에 점수 가산과 selectionReason을 붙이고, 과거 신호가 없으면 기존 결과가 그대로이며 조회 예외에도 CATALOG 폴백으로 25개 항목을 만든다
5. docs/API.md에 AI-010 동작 설명이 추가되었고 기존 테스트가 새 생성자 시그니처로 컴파일된다

## 회귀
- 기존 테스트가 새로 깨졌으면 건수를 적는다(채점 단계 로그 기준).
