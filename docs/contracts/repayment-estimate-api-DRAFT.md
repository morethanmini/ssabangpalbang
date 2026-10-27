# 월 상환액 계산 API 계약 (DRAFT)

> **상태: DRAFT — 확정 계약이 아닙니다.** FE-002(25)·FE-003(28) 담당(박효정)과 합의하기 전이라 **서버에서 기본 비활성**입니다(`loan.repayment-api.enabled=true`일 때만 경로가 생깁니다). `docs/API.md`는 바꾸지 않았습니다.
> 작성: 윤다인(S15P31F104-26, BE-007 2단계), 2026-10-27. 근거: Jira BE-007 본문 "검증된 LTV·DSR 등 규칙과 입력이 모두 있으면 참고 한도를 산출한다. 없으면 희망 대출금 기준 상환액만 제공한다."

## 1. 범위

- 제공: 원리금균등·원금균등 **월 상환액·총이자·총상환액**(서버 계산, `RepaymentCalculator`).
- **제공하지 않음: 한도(LTV·DSR).** 공식 규칙값을 확인하지 못했습니다(`policy-loan-rules-and-rate-snapshot-DRAFT.md` §0). 응답이 `limit.available=false`, `reason=LIMIT_RULES_NOT_VERIFIED`로 이 사실을 알립니다.
- 금리·규칙·상품 조회는 BE-006(24)·BE-008(27)의 몫이며 이 API와 무관합니다.

## 2. 요청

`POST /api/v1/loan/repayment-estimates` — 앱 로그인 회원(`Authorization: Bearer`), 미인증 401. 입력은 저장·로그에 남기지 않습니다.

| 필드 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| `method` | `EQUAL_PAYMENT` \| `EQUAL_PRINCIPAL` | Y | 원리금균등 / 원금균등 |
| `principalWon` | Long | Y | 대출 원금(원). 1 ~ 10,000,000,000,000 |
| `annualRatePercent` | Number | Y | 연이율(%). 0 ~ 100, 소수 4자리까지 |
| `months` | Integer | Y | 상환 개월 수. 1 ~ 600 |
| `includeSchedule` | Boolean | N | true이면 회차별 상환표 포함(기본 false) |

상한은 **계산 자원을 보호하는 기술 안전 한계**이며 공식 정책값(대출 상품별 한도·기간)이 아닙니다. 범위 밖·형식 오류·알 수 없는 `method`는 `400 COMMON_INVALID_REQUEST`.

## 3. 응답 `data`

```json
{
  "method": "EQUAL_PAYMENT",
  "principalWon": 100000000,
  "annualRatePercent": 4,
  "months": 360,
  "firstPaymentWon": 477415,
  "lastPaymentWon": 477620,
  "totalPaymentWon": 171869605,
  "totalInterestWon": 71869605,
  "schedule": [],
  "limit": { "available": false, "reason": "LIMIT_RULES_NOT_VERIFIED" },
  "notices": { "approvalNotGuaranteed": true, "feesAndInsuranceIncluded": false,
               "rounding": "원 단위 HALF_UP, 마지막 회차에서 잔액 정리" }
}
```

- 금액은 원 단위 정수. 원금균등은 첫·마지막 회차 상환액이 다릅니다(`firstPaymentWon`≠`lastPaymentWon`).
- `schedule[]`(요청 시): `number`, `paymentWon`, `principalWon`, `interestWon`, `remainingBalanceWon`. 합계는 원금·`totalInterestWon`·`totalPaymentWon`과 일치합니다.
- `notices`: 승인·한도를 보장하지 않고 수수료·보험료를 포함하지 않는다는 안내입니다. 화면은 이 안내를 함께 보여 줘야 합니다(Jira: 승인 보장 문구 금지).
- 이자 0%·최소 1개월·원금균등 첫/마지막 회차를 처리합니다. 월 이자는 `잔액 × 연이율 / 1200`의 **정확한 몫**을 원 단위 HALF_UP으로 반올림합니다(월 이율을 먼저 잘라 곱하지 않음).

## 4. 검증한 독립 계산

Python 유리수(Fraction)로 따로 구한 값과 일치합니다: 1억·4%·360개월 원리금균등 월 477,415원(마지막 477,620원, 총이자 71,869,605원), 1.2억·3.6%·12개월 원금균등 첫 10,360,000원·마지막 10,030,000원·총이자 2,340,000원, 87,654,321원·3.875%·240개월 첫 525,412원·마지막 525,502원·총이자 38,444,649원.

## 5. 미정 (합의 필요)

1. 경로·필드 이름과 응답 모양이 FE-002·003 화면에 충분한지
2. 기간·금액 상한을 상품별로 다르게 둘지(현재는 기술 안전 한계 하나)
3. 호출 제한(로그인 회원 대상 남용 방지 정책)
4. 수수료·보험료 포함 표시 방식
5. 한도(LTV·DSR) 응답의 모양 — 공식 규칙이 확인된 뒤 별도 합의

활성화는 위 합의 뒤에 설정으로 켭니다. 그 전에는 운영에 노출되지 않습니다.
