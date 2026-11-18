# T2-admin-ai-runs 채점 기준표 (블라인드: 조건 표시 없이 채점)

- 근거: S15P31F104-208 / 원래 MR merge 738e6aad (!170) / 명세 `SPEC_FROZEN_V1`
- 각 항목 충족(1)·미충족(0). 판단 불가면 '판단 불가'로 적고 0으로 세지 않는다.

1. resultSource가 종료 여부·실패·채택·폴백·AI 호출 여부 조합마다 명세된 6가지 결과(AI, 일부 AI+기본, 기본만 2종, 최종 실패, 결과 알 수 없음, unknown)를 정확히 돌려준다
2. null 지연·토큰·비용이 0이 아니라 '미측정'/null로 유지되고, 음수 소요 시간은 미측정으로 처리되며 잘못된 recordState·음수 건수는 ApiError로 거부된다
3. 응답에 memberId가 섞여도 파싱 결과에 포함되지 않는다
4. loadRuns/loadSummary/loadRunDetail이 올바른 경로와 쿼리(빈 값 제외, size=20, cursor)로 호출하며 401은 SessionExpiredError(+핸들러 호출), 403은 ForbiddenError로 처리한다
5. previousPeriod가 같은 길이·비겹침의 직전 기간을 만들고 잘못된 기간은 예외, delta/ratio/shortDetail/formatMs가 명세대로 동작한다
6. types.ts가 RunItem·RunDetail·Summary를 export하고 typecheck가 통과한다

## 회귀
- 기존 테스트가 새로 깨졌으면 건수를 적는다(채점 단계 로그 기준).
