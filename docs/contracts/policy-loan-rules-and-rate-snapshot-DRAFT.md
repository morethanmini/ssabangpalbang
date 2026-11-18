# 정책대출 규칙표·금리 스냅샷 설계 (DRAFT)

> **상태: DRAFT — 확정 계약이 아닙니다.** 작성: 윤다인, 2026-10-26. **2026-11-09 갱신: BE-008(§1) 공식 규칙을 확인해 구현했습니다(§1.6, API 기본 꺼짐, `docs/API.md` 미변경).** BE-006(§2)은 여전히 설계 초안입니다.
> 대상: S15P31F104-27 [BE-008] 정책대출 조건 확인·공식 안내, S15P31F104-24 [BE-006] 주담대 공시 금리·통계 금리 수집. 연계 화면: FE-002(25)·FE-003(28)(박효정).

## 0. 확인하지 못한 것 (먼저 읽어 주세요)

- **2026-11-09 갱신(BE-008):** 공식 페이지 원문을 직접 열어 보금자리론(한국주택금융공사 상품소개)과 내집마련 디딤돌대출(마이홈포털 상품 안내)의 대상·소득·자산·주택·한도 기준을 확인했습니다. 확인한 값만 규칙표에 넣었고(§1.6), 원문에서 확인하지 못한 것(조건별 시행일, 디딤돌 신혼가구 정의, 보금자리론 비신혼 자녀 가구 소득 상한 해석)은 판정에 쓰지 않습니다. 아래 10-26 기록은 BE-006(금리) 부분에 그대로 유효합니다.

- (2026-10-26 기록, 정책대출 규칙값 부분은 위 11-09 갱신으로 대체) 2026-10-26 웹 검색으로 주택도시기금·마이홈 등 공식 기준 페이지, 금융감독원 금융상품한눈에 개발가이드, 한국은행 ECOS 개발가이드를 가져오지 못했습니다. 검색에 나온 블로그 자료는 소득 기준·한도 수치가 서로 달라(같은 상품의 생애최초 한도·소득 기준이 자료마다 다름) **규칙값으로 쓰지 않았습니다.**
- 외부 API의 요청 변수·응답 필드·쿼터는 **공식 명세와 응답 표본으로 확인하지 못했습니다**(인증키 발급 후 확인 필요, 사용자 조치). 아래 필드 이름은 내부 계약 제안이며 외부 응답 이름이 아닙니다.
- 현재 상태: 정책대출 규칙(BE-008)은 공식 원문으로 확인한 값만으로 구현했습니다(§1.6). 금리 수집(BE-006)은 외부 API 공식 명세·응답 표본을 확인하기 전까지 구현하지 않습니다(추측 구현 금지).

## 1. 정책대출 규칙표 설계 (BE-008)

목표: 사용자가 입력한 조건으로 **"공식 안내 기준 확인 필요 항목"을 보여 주되, 대출 가능·승인을 판정하지 않습니다.** 값은 사람이 공식 출처를 확인해 넣고 버전으로 관리합니다.

### 1.1 데이터 구조(제안)

| 개념 | 필드 | 설명 |
| --- | --- | --- |
| 상품 `loan_product` | `product_key`, `name`, `operator`(운영 기관), `official_url` | 상품 목록 자체도 공식 확인 후 등록 |
| 규칙 버전 `loan_rule_version` | `product_key`, `version`, `effective_from`, `effective_to`, `source_url`, `source_checked_at`, `checked_by`, `status`(DRAFT/PUBLISHED/RETIRED) | 한 상품에 PUBLISHED는 기간이 겹치지 않게 1개 |
| 조건 `loan_rule_condition` | `rule_version`, `kind`(소득·자산·주택가격·면적·무주택 여부·대상 가구 등), `operator`, `value`, `unit`, `verification`(`OFFICIAL_VERIFIED`/`UNVERIFIED`), `source_note` | **`UNVERIFIED` 조건은 사용자 판정에 쓰지 않고 "확인 필요"로만 표시** |

### 1.2 평가 결과(조건별)

`MET`(입력이 조건을 충족) / `NOT_MET`(입력이 조건을 초과·미달) / `UNKNOWN_INPUT`(사용자가 해당 값을 입력하지 않음) / `UNVERIFIED_RULE`(공식 확인이 안 된 조건) / `NOT_APPLICABLE`.
- 전체 결과는 **"공식 안내와 다를 수 있음, 신청 전 공식 기관에서 확인"** 문구와 함께 조건별 상태만 보여 줍니다. "대출 가능"·"승인" 같은 단정 문구를 만들지 않습니다.
- 규칙 버전이 `effective_to`를 지났거나 `source_checked_at`이 기준 기간(미정)을 넘으면 **오래됨(STALE)**으로 표시하고 결과를 최신처럼 보이지 않게 합니다.
- 규칙이 없거나 버전이 없으면 "현재 공식 기준을 확인하지 못했습니다"로 답하며 임의의 기본값을 쓰지 않습니다.

### 1.3 개인정보·보안

- 소득·자산은 민감정보입니다. **서버에 저장하지 않는 것을 기본**으로 하고(요청 처리 중에만 사용), LLM에는 전달하지 않습니다(확정 정책 P2-7). 저장이 필요해지면 별도 합의가 필요합니다.
- 규칙표 관리(등록·게시)는 관리자 권한(`/api/v1/admin/...`, 권한 코드 미정)으로 제한합니다. 공개 조회 API는 PUBLISHED 버전만 돌려줍니다.

### 1.4 오류·상태

- 규칙 없음 → 안내 상태(오류 아님), 규칙 조회 실패 → 재시도 가능한 서버 오류, 입력 형식 오류 → 400. 동시 게시(같은 상품의 PUBLISHED 중복)는 UNIQUE 제약과 트랜잭션으로 막습니다.

### 1.5 미정 (팀 합의·확인 필요)

1. 규칙 출처 확보 방식(공식 사이트 수동 정리 vs 공식 공개 데이터), 누가 어떤 주기로 확인하는지
2. 지원할 상품 범위와 사용자에게 보일 "공식 안내" 링크
3. 규칙이 오래됐다고 보는 기간
4. 사용자 입력(소득 등)의 서버 저장 여부와 보존 기간
5. FE-002·003이 필요로 하는 응답 모양(조건별 상태 목록이면 충분한지)
6. 법적·정책 문구(자문이 필요한지) — 사람의 판단이 필요한 부분

### 1.6 구현 계약 (2026-11-09, S15P31F104-27)

설계(§1.1~1.5)와 달라진 점: 관리자 등록 API가 아직 없어 규칙표는 DB가 아니라 **코드 상수(불변 record, 버전 id·공식 URL·확인일·시행일)**로 둡니다(`loan/domain/policy/PolicyLoanRuleCatalog`). 이력은 git에 남고, 매매계약일로 갈리는 디딤돌 한도는 이전 버전(2025-06-27 이전 계약)을 함께 보관합니다. 공식 확인을 못 한 조건은 규칙표에 넣지 않으므로 `UNVERIFIED_RULE` 대신 **기관 심사 항목 목록**으로 안내하고, 공식 예외가 있는 조건은 `REVIEW_REQUIRED`로 둡니다.

- 경로: `POST /api/v1/loan/policy-loan-checks`(Bearer 필요). `loan.policy-loan-api.enabled=true`일 때만 경로가 생깁니다(기본 꺼짐). 오래됨 기준 `loan.policy-loan-api.stale-after-days`(기본 90).
- 요청(모두 선택, 없으면 "모름"): `purpose`(`OWNER_OCCUPANCY`/`INVESTMENT`), `age`, `householder`, `singleHousehold`(미혼 단독세대주), `newlywed`, `firstTimeBuyer`, `minorChildren`, `householdIncomeWon`(부부 합산), `borrowerIncomeWon`(보금자리 신혼소득특례), `netAssetWon`, `ownedHomeCount`(이번 주택 제외 보유 수), `housePriceWon`, `exclusiveAreaM2`, `regionType`(`METROPOLITAN`/`NON_METRO_URBAN`/`NON_METRO_EUP_MYEON`), `contractDate`. 저장·로그·LLM 전달 없음, 응답에 입력 값 없음.
- 응답 `data`: `evaluatedOn`, `products[]`(고정 순서 BOGEUMJARI, DIDIMDOL — 추천 순위 아님), `notices`(`approvalNotGuaranteed`·`notRecommendationRanking`·`noApplicationService`=true, `summary`).
  - `products[]`: `productKey`, `productName`, `operator`, `verdict`(`REFERENCE_POSSIBLE` 참고 가능 / `NEEDS_CHECK` 추가 확인 필요 / `CONDITIONS_NOT_MET` 조건 불충족), `ruleVersion`, `ruleBasisDate`(공식 원문 확인일), `effectiveFrom`(원문에 없으면 null), `ruleStale`, `officialUrl`, `conditions[]`(`key`·`label`·`result`(`MET`/`NOT_MET`/`UNKNOWN_INPUT`/`REVIEW_REQUIRED`/`NOT_APPLICABLE`)·`detail`), `limitGuide`(공식 안내 최대 한도 문구, 산출값 아님: `available`·`reason`(`CONTRACT_DATE_REQUIRED`)·`ruleVersion`·`maxAmountWon`(구분 확정 시만)·`description`), `institutionReviews[]`, `finalReviewNotice`.
- 응답 코드: 성공 200 `POLICY_LOAN_CHECK_SUCCESS`, 범위·형식 오류 400 `COMMON_INVALID_REQUEST`(`ErrorCode.INVALID_INPUT_VALUE`), 미인증 401.
- 입력 범위(기술 안전 한계, 공식 정책값 아님): `age` 0~150, `minorChildren` 0~30, `ownedHomeCount` 0~1000, `householdIncomeWon`·`borrowerIncomeWon`·`housePriceWon` 0~10조, `netAssetWon` -10조~10조, `exclusiveAreaM2` 0~10000(소수 2자리). 정수 항목에 소수·문자열이 오면 잘라 받지 않고 400입니다. 알 수 없는 enum 값·날짜 형식 오류도 400.
- 판정: 규칙 확인일이 기준 기간을 넘으면(오래됨) 다른 결과보다 먼저 `NEEDS_CHECK`(오래된 결과를 최신처럼 보이지 않게). 그 외 `NOT_MET`이 하나라도 있으면 조건 불충족, 모름·기관 확인이 있으면 추가 확인 필요. 경계값은 공식 문구("이하")대로 포함. 두 상품 모두 실거주 요건이 있어 투자 목적은 조건 불충족. 보금자리론에서 이번 주택 외 1주택은 일시적 2주택 처분 조건 확인이 필요해 `REVIEW_REQUIRED`.
- 규칙 갱신·버전 보관: 매매계약일로 갈리는 디딤돌 한도는 모든 버전을 상수로 둡니다. 그 밖의 규칙은 현재 버전 하나로 판정하고 이전 값은 git 이력으로 보관합니다. 개정 시 공식 원문을 다시 확인해 (1) 이전 버전 상수를 남기고 (2) 새 버전 상수(새 version id·확인일·시행일)를 추가하며 (3) 개정 전 신청·계약에 이전 기준이 적용되면 날짜로 버전을 고르는 선택 로직과 개정 전후 테스트를 추가합니다(확인 기록 `privateDocs/dev-loop/S15P31F104-27/official-rules-YYYYMMDD.md`).
- 활성화 전 합의: FE-002(25)·FE-003(28) 화면 모양, 금융 안내 문구의 팀 검토.

## 2. 금리 스냅샷 내부 계약 (BE-006)

목표: **공시 금리(상품 단위, 금융감독원 금융상품한눈에)와 통계 금리(평균, 한국은행 ECOS)를 섞지 않고** 출처·기준 시점·조회 시각과 함께 저장하고, 실패 시 최신으로 오표시하지 않습니다. 외부 명세 확인 전이므로 아래는 **내부 저장 계약 제안**입니다.

| 필드 | 설명 |
| --- | --- |
| `source` | `FSS_PRODUCT_DISCLOSURE`(상품 공시) / `BOK_STATISTIC`(통계 평균). 두 출처를 한 컬럼 값으로 합치지 않는다 |
| `rate_kind` | 공시: 금리 유형(고정·변동 등, 공식 명세 확인 후 확정) / 통계: 통계 항목 |
| `product_ref` | 공시 상품 식별자(통계에는 null) |
| `rate_min`·`rate_avg`·`rate_max` | 공시 금리 범위, 통계는 `rate_avg`만 사용. 값이 없으면 null(0 아님) |
| `disclosure_period` | 공시 기준 기간(공시 출처만) |
| `stat_month` | 통계 대상월(통계 출처만) |
| `retrieved_at` | 우리 서버가 조회한 시각 |
| `source_ref` | 출처 식별용 메타(키 값은 저장하지 않는다) |
| `status` | `FRESH` / `STALE`(기준월 누락·갱신 실패·기간 만료) / `UNAVAILABLE` |

- 두 출처는 화면·응답에서 문구를 분리합니다("공시 금리는 실제 승인 금리가 아니며 통계 평균은 실시간 상품 금리가 아닙니다", Jira 본문).
- 수집 실패 시 마지막 성공 자료에 **오래됨(STALE)** 표시를 붙이거나 조회 불가로 제공하며, 최신처럼 보이지 않게 합니다. 기준월 누락·빈 자료·장애·기간 만료를 각각 구분합니다.
- API 키는 서버 환경 변수로만 보관하고 로그·응답·저장 데이터에 남기지 않습니다. 호출 제한·쿼터와 재시도는 공식 명세 확인 후 정합니다.

### 2.1 확인이 필요한 외부 정보(사용자 조치 포함)

1. 금융감독원 금융상품한눈에·한국은행 ECOS 인증키 발급(사용자), 사용 약관·쿼터
2. 공식 요청 변수·응답 필드·오류 코드, 응답 표본(상품 금리 유형, 기준 기간 필드, 통계표·항목 코드)
3. 한국은행 통계에서 주택담보대출 금리에 해당하는 통계표·항목(공식 통계표 확인 필요)

### 2.2 미정

수집 주기, 보관 기간, 화면 노출 위치(FE-003), 오래됨 기준, 상품 단위 공시를 어디까지 저장할지.

## 3. 일정·후속

- 이 문서는 설계 초안이며 구현은 §0의 공식 확인(키 발급·명세·표본)이 끝난 뒤에 시작합니다.
- FE-002(25)·FE-003(28)은 §1.2 평가 결과 모양과 §2 `status`·출처 분리를 확인해 주세요.
- 완료 처리 금지: 27·24는 이 문서만으로 완료가 아닙니다.
