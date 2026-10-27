---
title: '매칭 기준 값 비교 표시(초록/빨강) + 아파트 목록·상세의 연결 실거래 표시'
type: 'feature'
created: '2026-10-27'
status: 'done'            # 사용자 지시로 승인 게이트 생략 → 이 스펙대로 구현 진행
baseline_commit: 'a4755f4ab386885105316bb23c2f7cc504617316'
jira: 'S15P31F104-227 (225·224 후속 포함)'
context:
  - 'backend/src/main/java/com/ssafy/ssabangpalbang/batch/matching/ApartmentMatcher.java (match-v2, 단계·키 형식)'
  - 'docs/review/spec-admin-transaction-link-review-web.md (227, done — 이 스펙이 "키 3행 강조" 방식만 대체)'
  - 'docs/review/spec-admin-transaction-gap-web.md (225, done — 같은 범위만 대체)'
  - 'docs/API.md "관리자 아파트 목록 조회"(36446행~), "관리자 아파트 상세 조회"(36511행~), "미매칭 실거래 묶음 조회"(37647행~), "실거래 연결 검수 목록 조회"(38484행~)'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 227 연결 상세와 225 작업 화면은 원문과 아파트의 원래 값(예: "서울특별시 강남구 선릉로 221" ↔ "선릉로 221")을 나란히 보여 줄 뿐이라, 매처가 실제로
비교한 정제 값(도로명 키·법정동·정제 단지명)이 같은지 다른지, 그래서 왜 연결됐는지/왜 미매칭인지를 관리자가 읽어 낼 수 없다. 또 224 아파트 목록·상세에서는
그 아파트에 어떤 aptSeq 실거래가 붙어 있는지 전혀 보이지 않는다.

**Approach:** 백엔드가 매처와 같은 함수(`RoadAddressKey`, `ApartmentNameKey`, 스냅샷 키 형식)로 원문 쪽·아파트 쪽 정제 값(비교 키 + 표시 값 + 원래 값)을
계산해 기존 응답에 필드로 추가하고, 미매칭 묶음에는 매처 스냅샷 기준 "같은 값의 아파트"와 대표 원문의 현재 판정을 붙인다. 화면은 키 문자열이 같으면 초록,
다르면 빨강으로 값 글자색만 바꾸고(원래 값은 툴팁) 결과 한 줄을 보여 준다. 224 목록에는 연결 aptSeq·거래 수 열을, 상세에는 "연결된 실거래" 구역(227 연결 목록
API `apartmentId` 필터)을 추가한다.

## Boundaries & Constraints

**Always:**
- 정제는 백엔드만 한다. 키 계산은 매처가 쓰는 함수·형식을 그대로 쓴다: 도로명 키 `{시군구5}|{도로명(공백 제거)}|{본번 int}|{부번 int}`(= `ApartmentMatchSnapshot.roadKey(lawd, RoadAddressKey.fromParts/fromFullAddress(..))`),
  법정동 키 = 원문 `sggCd+umdCd`(10자리) / 아파트 `trim(legal_dong_code)`, 단지명 키 = `ApartmentNameKey.of(name, 동이름)`. 같은 원문이면 원문 쪽 키는
  결손 `triedKeys`의 `road=`·`name=` 값과 정확히 같아야 한다(`name=` 값 = `legalDong.key + "|" + name.key`).
- 원문 `sggCd`·`umdCd`가 5자리 숫자가 아니면 원문 쪽 세 키 모두 null(매처가 `INVALID_FIELD`로 끝나 어떤 키도 시도하지 않는 것과 같게).
- 화면 색 규칙(프론트, 정제 로직 없음): 도로명은 `same = sourceKey !== null && (apartmentKey === sourceKey || 흡수 별칭(ABSORBED) 중 하나의 도로명 키 === sourceKey)`. 법정동·단지명은 매처처럼 한 쌍으로 본다 — 아파트 행 또는 같은 흡수 별칭 행 하나가 두 키를 모두 맞출 때만 둘 다 same, 그런 행이 없으면 각 칸을 아파트 행과만 비교(2026-10-27 검토 m1 반영).
  same → 값 글자 `BRAND.primary`, 아니면 `BRAND.error`. 양쪽 값 모두 같은 색. 아이콘·배지·추가 칸 없음. 보이는 글자는 `display`(키가 null이면 `raw`, 그것도 없으면 "—"), 툴팁에 원래 값.
- 키 3행(단지명·도로명 주소·법정동)은 글자색으로만 표시하고 행 배경 강조(`differs`)를 하지 않는다. 건축연도 행의 `BUILD_YEAR_GAP` 배경 강조와 `ServerWarningList` 경고 표시는 그대로 둔다.
- 모든 REST 변경은 필드·쿼리 파라미터 추가만이다(기존 필드 이름·의미·정렬·필터 불변). 프론트 타입은 새 필드를 optional로 두고, 없으면 지금 화면(색 없음)으로 그린다.
- 미매칭 "같은 값의 아파트"·현재 판정은 매처 스냅샷(`ApartmentMatchSnapshotLoader.load()`, 아파트 + 흡수 별칭 + 수동 규칙)으로 계산한다. 요청당 스냅샷 1회.
- 아파트 목록 연결 집계는 페이지 아파트 id에 대한 grouped 쿼리 1회(N+1 금지). 목록 정렬·필터·count 쿼리 불변.
- 색은 `admin/src/brand.ts` 토큰만 쓴다. 관리자 웹은 admin/ README 규칙, 새 테스트 도구 도입 없음(vitest, JUnit 기존 것).
- 224 아파트 상세 화면에는 초록/빨강 비교를 넣지 않는다(비교는 227 연결 상세·225 작업 화면에만).

**Ask First:** (사용자 질문 없음 — 승인 게이트 생략 지시.) 단, 구현 중 다음이 필요해지면 멈추고 보고한다: 매처·스냅샷의 매칭 결과나 `MATCHER_VERSION`을 바꿔야 할 때,
Flyway 마이그레이션이 필요해질 때, 이 스펙의 응답 필드 이름·형식을 바꿔야 할 때.

**Never:**
- 프론트에서 도로명·단지명·법정동 정제(시도 제거, 0 제거, "아파트"·"단지" 제거 등)를 재구현하지 않는다. 원래 값끼리 비교해 색을 정하지 않는다.
- 매처(`ApartmentMatcher`)·스냅샷 인덱스 생성 로직의 동작을 바꾸지 않는다(공개 조회 메서드 추가만 허용).
- 비교 결과를 "오매칭" 확정으로 표현하지 않는다(227·225 기존 규칙 유지).
- 아파트 목록 행마다 연결 API를 부르지 않는다(목록 API 응답 필드만 쓴다).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 227 이름 일치 연결 | aptSeq 11680-380, 원문 `aptNm=한양3, umdNm=압구정동, sggCd=11680, umdCd=11000, roadNm=압구정로, roadNmBonbun=00321, roadNmBubun=00000` ↔ #159 압구정한양3단지 · 서울특별시 강남구 압구정로 401 · 압구정동 · 1168011000 · `matchMethods=[NAME]` | 도로명 주소 행: "강남구 압구정로 321" ↔ "강남구 압구정로 401" 빨강. 법정동 "압구정동" ↔ "압구정동" 초록. 단지명 "한양3" ↔ "한양3" 초록. 결과 줄 "도로명 주소는 다르지만 법정동·단지명이 같아서 연결". 툴팁 원문 "압구정로 00321-00000", 아파트 "서울특별시 강남구 압구정로 401" | — |
| 227 도로명 일치 | `matchMethods=[ROAD_ADDRESS]`, 키 같음 | 도로명 주소 초록, 결과 줄 "도로명 주소가 같아서 연결" | 지금 키가 다르면 "도로명 주소가 같아서 연결됐지만 지금 값은 달라요" |
| 227 수동 규칙 | `matchMethods=[MANUAL_RULE]`, `activeRuleId=12`, 키 셋 다 다름 | 세 행 모두 빨강(정직하게), 결과 줄 "수동 규칙 #12로 연결 — 기준 값이 달라도 규칙이 우선해요" | `activeRuleId=null` → "수동 규칙으로 연결됐지만 지금 살아 있는 규칙이 없어요" |
| 227 원문 없음 | `sourceSample=null` | 지금과 같음(원문 칸 "원문 없음…", 색·결과 줄 없음) | — |
| 227 현재 아파트 상세 실패 | `GET apartments/{id}` 오류 | `link.apartment` 값으로 지금처럼 색 없이 표시, 결과 줄은 방식 문구만(“지금 값” 판단 생략) | 페이지 오류로 만들지 않음 |
| 227 같은 주소 후보 카드 | `roadCandidateIds=[501,502]` | 후보 카드마다 키 3행 색 + 카드 결과 줄(예: "도로명 주소가 같아요") | 상세 404 카드는 지금과 같음 |
| 225 미매칭(같은 값 없음) | `keys=[rule=11680-499\|, road=11680\|언주로\|320\|0, name=1168010100\|상지리츠빌]` 결손만 있는 묶음, 후보·저장 연결 없음 | `matchKeyCompare.source.roadAddress.key="11680\|언주로\|320\|0"`, `legalDong.key="1168010100"`, `name.key="상지리츠빌"`, `sameRoadApartmentIds=[]`, `sameNameApartmentIds=[]`, `verdict.reasonCode=APARTMENT_NOT_FOUND`. 화면: 결과 줄 "도로명 주소가 같은 아파트도, 법정동·단지명이 같은 아파트도 없어 미매칭" + 원문 기준 값 카드(원문 값 빨강, 오른쪽 각 행 "같은 값의 아파트 없음") | — |
| 225 같은 값 아파트 생김 | 결손 뒤 같은 도로명 아파트 #4001 등록 | `sameRoadApartmentIds=[4001]`, `verdict.matched=true, matchMethod=ROAD_ADDRESS, apartmentId=4001`. 화면: "같은 값 아파트" 출처 카드 #4001(도로명 초록), 결과 줄 "지금 기준으로는 도로명 주소가 같은 #4001에 연결돼요. 재처리하면 연결돼요" | — |
| 225 여러 개 | 같은 도로명 2개, 정제 단지명 같은 것 0 또는 2개 | `verdict.reasonCode=AMBIGUOUS_MATCH, candidateApartmentIds=[..]`, 결과 줄 "같은 값의 아파트가 여러 개라 하나로 정하지 못해 미매칭" | — |
| 225 지운 규칙 차단 | 같은 키 아파트가 지운 수동 규칙의 아파트 | `verdict.reasonCode=APARTMENT_NOT_FOUND`, same 목록 비어 있지 않음 → "같은 값의 아파트가 지운 수동 규칙의 아파트라 자동 연결하지 않아 미매칭" | — |
| 225 부분일치 보류 | `REVIEW_REQUIRED` | "단지명 일부만 같은 아파트가 있어 확인 대기" | — |
| 225 원문 값 여러 가지 | 묶음 결손들의 키 조합이 2가지 | 가장 많은 조합을 대표로 비교, `sourceVariantCount=2`, 화면 "원문 기준 값이 2가지예요. 가장 많은 값으로 비교했어요." | 동수면 가장 최근(id 큰) 결손이 속한 조합 |
| 225 원문 못 읽음 | 묶음의 모든 payload 파싱 실패 | `matchKeyCompare=null`, 결과 줄 "원문을 읽지 못해 기준 값을 비교할 수 없어요", 카드 색 없음 | — |
| 225 원문 코드 오류 | `sggCd="1168"` | 세 키 null, `verdict.reasonCode=INVALID_FIELD`, "원문 시군구·법정동 코드가 잘못돼 기준 값을 만들 수 없어 미매칭" | — |
| 아파트 주소가 도로명 형식 아님 | apartment.address="서울특별시 강남구 대치동 316" | 아파트 `roadAddress.key=null, display=null, raw=주소` → 화면은 raw를 빨강, 툴팁에 "정제 값을 만들 수 없어 비교하지 못해요" | — |
| 병합 흡수 별칭으로 같음 | 아파트 행 도로명 키 ≠ 원문, ABSORBED 별칭 A13581102의 키 = 원문 | 초록, 아파트 칸에는 별칭의 display, 툴팁 "병합으로 흡수한 단지코드 A13581102의 값과 같아요" | — |
| 224 목록 연결 열 | #159에 11680-380 4건, 11680-211 1건 | `linkedAptSeqs=["11680-380","11680-211"]`, `linkedAptSeqCount=2`, `linkedTransactionCount=5` → "11680-380, 11680-211 · 거래 5건" | 거래 0건 → "없음"(muted) |
| 224 목록 aptSeq 많음 | 7개 aptSeq, 40건 | `linkedAptSeqs` 5개(거래 수↓, aptSeq↑), count 7 → "aptSeq1, aptSeq2, aptSeq3 외 4 · 거래 40건" | — |
| 224 상세 연결 구역 | `/apartments/159#linked-transactions` | "연결된 실거래" 카드: `GET transaction-links?apartmentId=159&page=0&size=20` 행마다 aptSeq·연결 동·원문 단지명·거래 수·매칭 방식·"연결 상세" 링크(227). 해시가 있으면 데이터 로드 뒤 그 구역으로 스크롤 | 0건 "연결된 실거래가 없어요", API 오류는 구역 안 `QueryErrorResult`(페이지 전체 오류 아님) |
| transaction-links apartmentId 오류 | `apartmentId=0` 또는 `abc` | 400 `COMMON_INVALID_REQUEST`(field `apartmentId`) | — |

</frozen-after-approval>

## Code Map

백엔드 (`backend/src/main/java/com/ssafy/ssabangpalbang/` = `B/`)
- `B/batch/matching/ApartmentMatchKeys.java` (신규) -- 매처와 같은 조합으로 거래·아파트의 세 키 계산(순수 static). 키 형식의 단일 출처
- `B/batch/matching/ApartmentMatchSnapshot.java` -- 공개 조회 `nameCandidateIds(legalDongCode, normalizedName)` 추가(기존 `roadCandidateIds`와 대칭). 인덱스 생성·기존 메서드 불변
- `B/apartment/admin/matchkey/MatchKeySet.java` (신규) -- 응답 DTO `MatchKeySet(roadAddress, legalDong, name)` + 중첩 `MatchKeyValue(key, display, raw)`
- `B/apartment/admin/matchkey/MatchKeyCompare.java` (신규) -- 묶음용 DTO(source, sourceVariantCount, sameRoadApartmentIds, sameNameApartmentIds, verdict) + 중첩 `Verdict`
- `B/apartment/admin/matchkey/MatchKeySets.java` (신규) -- `ofTrade(AptTradeItem)`, `ofApartment(name, address, dongName, legalDongCode, districtCode)`, `tradeInput(AptTradeItem)`(→`TradeMatchInput`, `TransactionSyncProcessor`와 같은 매핑), 표시 값·원래 값 생성
- `B/apartment/admin/dto/response/AdminApartmentDetailResponse.java` -- 파생 필드 `matchKeys`(`@JsonProperty("matchKeys")` 메서드, 자기 필드로 계산. 생성자·`with*` 불변)
- `B/apartment/admin/dto/response/KaptAliasItem.java` -- 컴포넌트 `MatchKeySet matchKeys` 추가(ABSORBED만 값, PRIMARY는 null)
- `B/apartment/admin/AdminApartmentRepository.java` -- `findKaptAliases`: `legal_dong_code`, `dong_name`, 대표 아파트 `district_code`(JOIN) 읽어 별칭 matchKeys 계산. `search`: 페이지 id 연결 집계 grouped 쿼리 1회 + 항목 조립
- `B/apartment/admin/dto/response/AdminApartmentListItem.java` -- `linkedTransactionCount`, `linkedAptSeqCount`, `linkedAptSeqs` 추가
- `B/apartment/admin/relink/dto/response/TransactionLinkItem.java` -- `SourceSample`에 `MatchKeySet matchKeys` 추가
- `B/apartment/admin/relink/TransactionReviewQueryService.java` -- 표본 matchKeys 계산, `getLinks`에 `apartmentId` 인자
- `B/apartment/admin/relink/TransactionLinkController.java` -- `GET` 목록에 `@RequestParam(required=false) Long apartmentId`
- `B/apartment/admin/relink/RelinkQueryParameters.java` -- `apartmentId(Long)` 검증(null 허용, 1 미만 400 field `apartmentId`)
- `B/apartment/admin/relink/TransactionLinkRepository.java` -- `LinkFilter`에 `Long apartmentId`, `link` CTE에 `AND t.apartment_id = ?`
- `B/apartment/admin/transaction/dto/response/TransactionGapGroupItem.java` -- 마지막 컴포넌트 `MatchKeyCompare matchKeyCompare` 추가
- `B/apartment/admin/transaction/AdminTransactionGapQueryService.java` -- 묶음 대표 원문 선택·키·같은 값 아파트·현재 판정 계산, 스냅샷 1회를 `CandidateWarnings`와 공유
- `docs/API.md` -- 위 4개 절 갱신

관리자 웹 (`admin/src/`)
- `api/apartments.ts` -- `MatchKeyValue`, `MatchKeySet` 타입, `AdminApartmentDetail.matchKeys?`, `KaptAlias.matchKeys?`, `AdminApartmentListItem.linked*?`
- `api/transactionLinks.ts` -- `TransactionLinkSourceSample.matchKeys?`, `TransactionLinkFilter.apartmentId?`(쿼리 전달)
- `api/transactionGaps.ts` -- `MatchKeyCompare` 타입, `TransactionGapGroup.matchKeyCompare?`
- `pages/transactions/matchKeyCompare.ts`, `matchKeyCompare.test.ts` (신규) -- 색 판정·표시 텍스트·툴팁·결과 줄 순수 함수(227·225 공용)
- `components/MatchKeyText.tsx` (신규) -- 색 글자 + antd `Tooltip`
- `pages/transactions/matches/linkReview.ts`, `linkReview.test.ts` -- `compareRowsForCurrent(link, currentDetail?)`, `compareRowsForCandidate(link, detail)`에 키 행(tone·tooltip) 반영, 주소·법정동 `differs` 제거
- `pages/transactions/matches/LinkComparePanel.tsx` -- 현재 아파트 상세 항상 조회, 키 행 렌더, 결과 줄, 후보 카드 결과 줄
- `pages/transactions/unmatched/groupSummary.ts`, `groupSummary.test.ts`, `testFixtures.ts` -- `SAME_KEY` 출처, `candidateCompareRows` 키 행
- `pages/transactions/unmatched/labels.ts` -- `CandidateOrigin`에 `SAME_KEY`("같은 값 아파트")
- `pages/transactions/unmatched/copy.ts` -- 결과 줄·안내 문구
- `pages/transactions/unmatched/CandidateComparePanel.tsx` -- 판정 결과 줄·캡션·변형 안내, 후보 없을 때 원문 기준 값 카드, 카드 결과 줄
- `pages/apartments/LinkedTransactionsSection.tsx` (신규) -- 상세의 "연결된 실거래" 구역
- `pages/apartments/ApartmentDetailPage.tsx` -- 구역 배치(`id="linked-transactions"`, 해시 스크롤)
- `pages/apartments/ApartmentListPage.tsx` -- "연결 실거래" 열
- `pages/apartments/linkedTransactions.ts`, `linkedTransactions.test.ts` (신규) -- 목록 열 문구 순수 함수

## Contracts

### 공통 형식 `MatchKeySet` (응답 JSON)

```json
{
  "roadAddress": { "key": "11680|압구정로|321|0", "display": "강남구 압구정로 321", "raw": "압구정로 00321-00000" },
  "legalDong":   { "key": "1168011000",          "display": "압구정동",          "raw": "압구정동 (1168011000)" },
  "name":        { "key": "한양3",               "display": "한양3",             "raw": "한양3" }
}
```

- 세 필드 객체는 항상 있다(non-null). 각 `key`·`display`·`raw`는 String|null.
- `key`: 비교용. 계산 불가면 null(그때 `display`도 null).
  - 원문: `sggCd`·`umdCd`(trim)가 둘 다 5자리 숫자가 아니면 세 key 모두 null. 아니면
    `roadAddress.key = sggCd + "|" + RoadAddressKey.fromParts(roadNm, roadNmBonbun, roadNmBubun)`(roadPart가 ""이면 null),
    `legalDong.key = sggCd + umdCd`, `name.key = ApartmentNameKey.of(aptNm, umdNm)`(""이면 null).
  - 아파트(행·흡수 별칭): `roadAddress.key = trim(district_code) + "|" + RoadAddressKey.fromFullAddress(address)`(시군구 ""·roadPart ""이면 null; 별칭은 대표 아파트의 district_code),
    `legalDong.key = trim(legal_dong_code)`(""이면 null), `name.key = ApartmentNameKey.of(name, dong_name)`(""이면 null).
- `display`: 사람이 읽는 정제 값.
  - roadAddress: key `lawd|road|main|sub`에서 `"{구 이름} {road} {main}"` + (sub≠0이면 `"-{sub}"`). 구 이름 = `SeoulDistrict.findByCode(lawd)`의 이름, 없으면 lawd 그대로. 예 "강남구 도곡로18길 34".
  - legalDong: 원문 trim(umdNm), 아파트 trim(dong_name). 비어 있으면 key.
  - name: key와 같다.
- `raw`: 툴팁용 원래 값. 없으면 null.
  - roadAddress: 원문 `"{roadNm} {roadNmBonbun}-{roadNmBubun}"`(각 trim, 비어 있는 조각과 그 구분자 생략, roadNm이 비면 null), 아파트 trim(address).
  - legalDong: `"{이름} ({코드})"`, 이름이 없으면 코드만, 둘 다 없으면 null. 원문 코드는 trim(sggCd)+trim(umdCd).
  - name: 원문 trim(aptNm), 아파트 trim(name).

### REST 변경 (모두 필드·파라미터 추가)

1. `GET /api/v1/admin/apartment/apartments` (목록) -- `content[]`에 추가:
   | 필드 | 타입 | 설명 |
   |---|---|---|
   | `linkedTransactionCount` | Long | `apartment_transaction.apartment_id = id` 행 수(취소 거래 포함, apt_seq 없는 옛 행 포함). 없으면 0 |
   | `linkedAptSeqCount` | Integer | 그 거래의 서로 다른 non-null `apt_seq` 수. 없으면 0 |
   | `linkedAptSeqs` | Array(String) | aptSeq 최대 **5개**, 거래 수 내림차순 → aptSeq 오름차순. 없으면 `[]` |
   구현: 페이지 id로 `SELECT apartment_id, apt_seq, COUNT(*) FROM apartment_transaction WHERE apartment_id = ANY(?) GROUP BY apartment_id, apt_seq` 1회 후 Java에서 조립(인덱스 `apartment_transaction(apartment_id, deal_date)` 사용). 페이지가 비면 쿼리 생략.
2. `GET /api/v1/admin/apartment/apartments/{apartmentId}` (상세) -- 추가:
   - `matchKeys`: `MatchKeySet`(아파트 행 기준). 상세를 돌려주는 등록·수정·전환 응답에도 같은 값이 붙는다(파생 필드).
   - `kaptAliases[].matchKeys`: `MatchKeySet|null`. `role=ABSORBED`만 값, `PRIMARY`는 null.
3. `GET /api/v1/admin/apartment/transaction-links` (227 목록) --
   - 쿼리 `apartmentId`(Long, 선택, 1 이상. 아니면 400 `COMMON_INVALID_REQUEST`, field `apartmentId`): 그 아파트에 붙은 연결만. 다른 필터와 AND.
   - `content[].sourceSample.matchKeys`: `MatchKeySet`(원문 표본 기준). `sourceSample`이 null이면 당연히 없음.
   - `content[].apartment.matchKeys`: `MatchKeySet`(연결 아파트 행 기준, 2026-10-27 추가). 224 상세 `matchKeys`와 같은 `MatchKeySets.ofApartment(name, address, dongName, legalDongCode, districtCode)`. 목록 쿼리가 이미 읽는 apartment 행 값(+`dong_name`)으로 계산, 추가 조회 없음. 항상 있음.
4. `GET /api/v1/admin/apartment/transaction-gaps/groups` (225 묶음) -- `content[].matchKeyCompare`: Object|null
   ```json
   "matchKeyCompare": {
     "source": { "roadAddress": {..}, "legalDong": {..}, "name": {..} },
     "sourceVariantCount": 1,
     "sameRoadApartmentIds": [],
     "sameNameApartmentIds": [],
     "verdict": { "matched": false, "matchMethod": null, "apartmentId": null,
                  "reasonCode": "APARTMENT_NOT_FOUND", "candidateApartmentIds": [] }
   }
   ```
   | 필드 | 타입 | 설명 |
   |---|---|---|
   | `source` | MatchKeySet | 대표 원문의 키. 대표 = 묶음(필터 적용 후) 결손 중 payload를 읽을 수 있는 것을 `(roadAddress.key, legalDong.key, name.key)` 조합으로 묶어 가장 많은 조합, 동수면 가장 큰 결손 id가 속한 조합. 그 조합의 가장 큰 id 결손 payload로 display·raw를 만든다 |
   | `sourceVariantCount` | Integer | 서로 다른 조합 수(≥1) |
   | `sameRoadApartmentIds` | Array(Long) | 스냅샷 `roadCandidateIds(sggCd, roadNm, bonbun, bubun)`(도로명 키 일치, 흡수 별칭 포함, id 오름차순·중복 없음). 원문 도로명 key가 null이면 `[]` |
   | `sameNameApartmentIds` | Array(Long) | 스냅샷 `nameCandidateIds(legalDong.key, name.key)`(법정동+단지명 키 일치, 같은 규칙). 둘 중 하나라도 null이면 `[]` |
   | `verdict.matched` | Boolean | 대표 결손 payload를 지금 스냅샷으로 `new ApartmentMatcher(snapshot).match(MatchKeySets.tradeInput(item))` 한 결과가 Matched면 true |
   | `verdict.matchMethod` | String\|null | Matched일 때 `MANUAL_RULE`·`ROAD_ADDRESS`·`NAME` |
   | `verdict.apartmentId` | Long\|null | Matched일 때 |
   | `verdict.reasonCode` | String\|null | Unmatched일 때 `APARTMENT_NOT_FOUND`·`AMBIGUOUS_MATCH`·`REVIEW_REQUIRED`·`INVALID_FIELD` |
   | `verdict.candidateApartmentIds` | Array(Long) | Unmatched의 후보 id(최대 5, 매처 그대로). Matched면 `[]` |
   - 묶음에 읽을 수 있는 payload가 하나도 없으면 `matchKeyCompare = null`.
   - 스냅샷은 응답 페이지에 `matchKeyCompare`를 계산할 묶음이 하나라도 있으면 요청당 1회 로드하고 `CandidateWarnings`와 공유한다.
- 에러 코드 추가 없음. 성공 코드 불변. DB 변경 없음(마이그레이션 없음, 현재 최고 V77).

### 프론트 타입(`admin/src/api/*.ts`)

```ts
export interface MatchKeyValue { key: string | null; display: string | null; raw: string | null }
export interface MatchKeySet { roadAddress: MatchKeyValue; legalDong: MatchKeyValue; name: MatchKeyValue }
// apartments.ts
AdminApartmentDetail.matchKeys?: MatchKeySet | null
KaptAlias.matchKeys?: MatchKeySet | null
AdminApartmentListItem.linkedTransactionCount?: number
AdminApartmentListItem.linkedAptSeqCount?: number
AdminApartmentListItem.linkedAptSeqs?: string[]
// transactionLinks.ts
TransactionLinkSourceSample.matchKeys?: MatchKeySet | null
TransactionLinkApartment.matchKeys?: MatchKeySet | null   // 2026-10-27 추가
TransactionLinkFilter.apartmentId?: number
// transactionGaps.ts
export interface MatchVerdict { matched: boolean; matchMethod: string | null; apartmentId: number | null;
  reasonCode: string | null; candidateApartmentIds: number[] }
export interface MatchKeyCompare { source: MatchKeySet; sourceVariantCount: number;
  sameRoadApartmentIds: number[]; sameNameApartmentIds: number[]; verdict: MatchVerdict }
TransactionGapGroup.matchKeyCompare?: MatchKeyCompare | null
```

### 화면 문구(정확히 이 문자열, `copy.ts`·`matchKeyCompare.ts`)

- 키 행 라벨: `단지명`, `도로명 주소`, `법정동`(기존 "도로명/주소" → "도로명 주소").
- 툴팁: `원래 값: {raw}` / raw 없으면 `원래 값 없음`. key가 null인 쪽은 둘째 줄 `정제 값을 만들 수 없어 비교하지 못해요`. 별칭으로 같으면 둘째 줄 `병합으로 흡수한 단지코드 {kaptCode}의 값과 같아요`(아파트 칸에는 그 별칭의 display).
- 227 결과 줄(매칭 방식마다 한 줄, `MATCH_METHODS` 순서): 
  - MANUAL_RULE: `수동 규칙 #{activeRuleId}로 연결 — 기준 값이 달라도 규칙이 우선해요` / activeRuleId null: `수동 규칙으로 연결됐지만 지금 살아 있는 규칙이 없어요`
  - ROAD_ADDRESS: 도로명 same 또는 비교 불가 `도로명 주소가 같아서 연결` / different `도로명 주소가 같아서 연결됐지만 지금 값은 달라요`
  - NAME: 법정동·단지명 모두 same이고 도로명 different `도로명 주소는 다르지만 법정동·단지명이 같아서 연결` / 셋 다 same 또는 비교 불가 `법정동·단지명이 같아서 연결` / 법정동·단지명 중 하나라도 different `법정동·단지명이 같아서 연결됐지만 지금 값은 달라요`
  - NAME_PARTIAL: `단지명 일부가 같아서 연결(옛 부분일치)`; 그 밖: `매칭 방식 {code}로 연결`
  - "비교 불가" = 원문 matchKeys 또는 현재 아파트 matchKeys가 없음.
- 후보 카드 결과 줄(227 후보·225 모든 후보, 비교 불가면 줄 없음): 셋 다 same `도로명 주소·법정동·단지명이 모두 같아요` / 도로명 same `도로명 주소가 같아요` / 법정동·단지명 same `법정동·단지명이 같아요` / 그 밖 `도로명 주소도, 법정동·단지명도 달라요`.
- 225 판정 줄(`CandidateComparePanel` 맨 위):
  - `matchKeyCompare` null: `원문을 읽지 못해 기준 값을 비교할 수 없어요`
  - matched MANUAL_RULE / ROAD_ADDRESS / NAME: `지금 기준으로는 수동 규칙으로 #{id}에 연결돼요. 재처리하면 연결돼요` / `지금 기준으로는 도로명 주소가 같은 #{id}에 연결돼요. 재처리하면 연결돼요` / `지금 기준으로는 법정동·단지명이 같은 #{id}에 연결돼요. 재처리하면 연결돼요`
  - APARTMENT_NOT_FOUND + same 목록 둘 다 빈: `도로명 주소가 같은 아파트도, 법정동·단지명이 같은 아파트도 없어 미매칭`
  - APARTMENT_NOT_FOUND + same 목록 하나라도 있음: `같은 값의 아파트가 지운 수동 규칙의 아파트라 자동 연결하지 않아 미매칭`
  - AMBIGUOUS_MATCH: `같은 값의 아파트가 여러 개라 하나로 정하지 못해 미매칭`
  - REVIEW_REQUIRED: `단지명 일부만 같은 아파트가 있어 확인 대기`
  - INVALID_FIELD: `원문 시군구·법정동 코드가 잘못돼 기준 값을 만들 수 없어 미매칭`
  - 그 밖: `미매칭({reasonCode})`
  - 캡션(muted): `대표 원문을 지금 아파트·수동 규칙으로 다시 판정한 결과예요`
  - `sourceVariantCount > 1`: `원문 기준 값이 {n}가지예요. 가장 많은 값으로 비교했어요.`
  - 후보 카드가 하나도 없을 때 카드: 제목 없음, leftTitle `원문 기준 값`, rightTitle `같은 값의 아파트`, 키 3행 왼쪽 원문 display(빨강), 오른쪽 `같은 값의 아파트 없음`(muted).
- 224 목록 열 제목 `연결 실거래`: `linkedTransactionCount === 0` → `없음`(muted). 아니면 `linkedAptSeqs` 앞 3개를 `, `로 + (`linkedAptSeqCount > 3`이면 ` 외 {linkedAptSeqCount-3}`) + ` · 거래 {formatNumber(linkedTransactionCount)}건`. aptSeq가 0개인데 거래가 있으면(옛 행만) `거래 {n}건`. 필드가 없으면(옛 백엔드) `—`. 셀 전체가 `/apartments/{id}#linked-transactions` 링크.
- 224 상세 구역 제목 `연결된 실거래`, 빈 상태 `연결된 실거래가 없어요`, 안내(muted) `aptSeq가 있는 저장 거래만 연결 단위로 보여요`.

### 레이어별 맞출 곳
- backend-dev: 위 REST 1~4, `docs/API.md` 4개 절(예시 JSON·필드 표·`apartmentId` 쿼리 행).
- frontend-dev: 위 타입(전부 optional, 없으면 지금 화면), 문구, 색 규칙. 백엔드 완료 전에도 타입·순수 함수·테스트는 픽스처로 병렬 구현 가능.
- ai-dev: 해당 없음.

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `B/batch/matching/ApartmentMatchKeys.java` (신규) -- `record Keys(String roadKey, String legalDongCode, String nameKey)`(계산 불가 null). `static Keys trade(TradeMatchInput)`: 매처 `match()`와 같은 trim·5자리 검사·`RoadAddressKey.fromParts`·`ApartmentMatchSnapshot.roadKey`·`ApartmentNameKey.of(aptNm, umdNm)`. `static Keys apartment(String name, String address, String dongName, String legalDongCode, String districtCode)`: 스냅샷 `index()`와 같은 조합(`fromFullAddress`, trim)
- [ ] [backend] `B/batch/matching/ApartmentMatchSnapshot.java` -- `public List<Long> nameCandidateIds(String legalDongCode, String normalizedName)`: 둘 중 하나라도 trim 후 비면 `[]`, 아니면 `byNameKey(nameKey(..))` id distinct(오름차순 유지)
- [ ] [backend] `B/apartment/admin/matchkey/MatchKeySet.java`, `MatchKeyCompare.java`, `MatchKeySets.java` (신규) -- Contracts의 key·display·raw 규칙. `SeoulDistrict.findByCode`로 구 이름. `tradeInput(AptTradeItem)`은 `TransactionSyncProcessor`와 같은 필드 매핑
- [ ] [backend] `B/apartment/admin/dto/response/AdminApartmentDetailResponse.java` -- `@JsonProperty("matchKeys") public MatchKeySet matchKeys()` = `MatchKeySets.ofApartment(name, address, dongName, legalDongCode, districtCode)`(기존 생성자·`with*` 변경 없음)
- [ ] [backend] `B/apartment/admin/dto/response/KaptAliasItem.java`, `AdminApartmentRepository.findKaptAliases` -- `SELECT k.kapt_code, k.role, k.name, k.address, k.legal_dong_code, k.dong_name, a.district_code FROM apartment_kapt_alias k JOIN apartment a ON a.id = k.apartment_id WHERE k.apartment_id = ?`(정렬 불변), ABSORBED만 matchKeys
- [ ] [backend] `B/apartment/admin/dto/response/AdminApartmentListItem.java`, `AdminApartmentRepository.search` -- 연결 필드 3개, grouped 쿼리 1회, 상위 5 aptSeq(거래 수↓, aptSeq↑), apt_seq null 그룹은 총 거래 수에만 더함
- [ ] [backend] `B/apartment/admin/relink/TransactionLinkController.java`, `RelinkQueryParameters.java`, `TransactionLinkRepository.java`, `TransactionReviewQueryService.java` -- `apartmentId` 필터(경고 필터 경로 포함), `SourceSample.matchKeys = MatchKeySets.ofTrade(source)`
- [ ] [backend] `B/apartment/admin/transaction/dto/response/TransactionGapGroupItem.java`, `AdminTransactionGapQueryService.java` -- 대표 선택·`matchKeyCompare` 계산(Contracts 4), 스냅샷 memoize 공유
- [ ] [backend] 테스트 -- `batch/matching/ApartmentMatchKeysTest`(신규: 빈 스냅샷 매처의 `reason_detail` `keys=[..]`의 `road=`·`name=`와 `trade()` 결과 일치, 예 `언주로/00320/00000, sggCd 11680, umdCd 10100, 상지리츠빌` → `11680|언주로|320|0`, `1168010100`, `상지리츠빌`; `sggCd="1168"` → 전부 null; 아파트 "서울특별시 강남구 압구정로 401"+11680 → `11680|압구정로|401|0`, "압구정한양3단지"+"압구정동" → `한양3`), `apartment/admin/matchkey/MatchKeySetsTest`(신규: display "강남구 압구정로 321", "강남구 도곡로18길 34", 부번 표기 "-2", raw "압구정로 00321-00000", 구 코드 미등록 시 코드 그대로), `TransactionReviewQueryPostgresTest`(matchKeys·apartmentId 필터·apartmentId=0 400은 `TransactionLinkControllerTest`), `AdminTransactionGapQueryPostgresTest`(대표 선택·동수 규칙·same 목록·verdict 4종 중 NOT_FOUND·ROAD_ADDRESS matched·AMBIGUOUS), `AdminApartmentServicePostgresTest`(목록 3필드·상위 5 정렬·0건, 상세 matchKeys·별칭 matchKeys), 컨트롤러 테스트의 레코드 생성자 갱신
- [ ] [docs] `docs/API.md` -- 목록·상세·묶음·연결 목록 4개 절에 필드/쿼리 추가(예시 JSON 포함, "정제 값은 매처와 같은 키" 설명)
- [ ] [frontend] `admin/src/api/apartments.ts`, `transactionLinks.ts`, `transactionGaps.ts` -- Contracts 타입(optional), `getTransactionLinks`에 `apartmentId` 쿼리
- [ ] [frontend] `admin/src/pages/transactions/matchKeyCompare.ts`, `.test.ts` (신규) -- `type KeyField = 'roadAddress'|'legalDong'|'name'`; `compareKey(source: MatchKeySet|null|undefined, apartment: MatchKeySet|null|undefined, aliases?: KaptAlias[], field)` → `null`(비교 불가) 또는 `{ tone: 'same'|'different', leftText, rightText, leftTooltip, rightTooltip }`; `linkResultLines(link, apartmentKeys, aliases)`, `candidateResultLine(...)`, `verdictLine(matchKeyCompare)`; Contracts 문구 그대로. 테스트는 I/O 매트릭스 227·225 행 값으로
- [ ] [frontend] `admin/src/components/MatchKeyText.tsx` (신규) -- `tone`→`BRAND.primary`/`BRAND.error` 글자색 span + `Tooltip`(툴팁 줄바꿈), 다른 장식 없음
- [ ] [frontend] `admin/src/pages/transactions/matches/linkReview.ts`, `linkReview.test.ts` -- `CompareRowData`에 `keyTone?`, `leftTooltip?`, `rightTooltip?`; 키 3행은 `compareKey` 결과로 텍스트·톤, `differs`는 건축연도 행만(BUILD_YEAR_GAP). 기존 "주소·법정동 행 강조" 테스트를 새 규칙으로 바꿈
- [ ] [frontend] `admin/src/pages/transactions/matches/LinkComparePanel.tsx` -- 현재 아파트 `getApartment` 항상 조회(`enabled` 조건 제거), 키 행을 `MatchKeyText`로, 현재 비교 카드 아래 결과 줄, 후보 카드마다 결과 줄. `CompareCard`가 문자열 대신 ReactNode를 받도록 행 매핑
- [ ] [frontend] `admin/src/pages/transactions/unmatched/labels.ts`, `groupSummary.ts`, `groupSummary.test.ts`, `testFixtures.ts` -- `SAME_KEY` 출처(순서 MATCHER → SAME_KEY(sameRoad 다음 sameName) → STORED → DUPLICATE → SEARCH → REGISTERED), `candidateCompareRows(group, entry, detail)` 키 3행(원문 = `matchKeyCompare.source`, 아파트 = `detail.matchKeys` + `detail.kaptAliases`), 키 행 `differs` 제거
- [ ] [frontend] `admin/src/pages/transactions/unmatched/copy.ts`, `CandidateComparePanel.tsx` -- 판정 줄·캡션·변형 안내, 후보 0개일 때 원문 기준 값 카드, 카드별 결과 줄
- [ ] [frontend] `admin/src/pages/apartments/LinkedTransactionsSection.tsx` (신규), `ApartmentDetailPage.tsx` -- `useQuery(transactionLinkKeys.list({ apartmentId, page, size: 20 }))`, `Table` 열: aptSeq / 연결 동(`scopeLabel`) / 원문 단지명(`sourceSample?.aptNm ?? '—'`) / 거래 수 / 매칭 방식(`MatchMethodTags`) / "연결 상세"(`buildLinkDetailUrl(toLinkRef(item))`). 페이지네이션은 서버 `totalElements`. 카드 `id="linked-transactions"`, `location.hash === '#linked-transactions'`이면 로드 뒤 `scrollIntoView`. 비교 색 없음
- [ ] [frontend] `admin/src/pages/apartments/linkedTransactions.ts`, `.test.ts` (신규), `ApartmentListPage.tsx` -- `linkedTransactionsText(item)`(Contracts 문구), "세대수" 뒤에 "연결 실거래" 열, 셀 링크 `/apartments/{id}#linked-transactions`

**Acceptance Criteria:**
- Given 원문 `sggCd=11680, umdCd=10100, umdNm=역삼동, aptNm=상지리츠빌, roadNm=언주로, roadNmBonbun=00320, roadNmBubun=00000`, when 빈 스냅샷 매처로 match, then detail의 `road=11680|언주로|320|0`, `name=1168010100|상지리츠빌`이 `MatchKeySets.ofTrade`의 `roadAddress.key`, `legalDong.key + "|" + name.key`와 같다.
- Given aptSeq 11680-380 연결(#159, NAME), when `GET transaction-links?aptSeq=11680-380`, then `sourceSample.matchKeys.roadAddress = {key:"11680|압구정로|321|0", display:"강남구 압구정로 321", raw:"압구정로 00321-00000"}`, `name.key="한양3"`; `GET apartments/159`의 `matchKeys.roadAddress.key="11680|압구정로|401|0"`, `name.key="한양3"`, `legalDong.key="1168011000"`.
- Given 위 데이터, when 227 상세를 열면, then 도로명 주소 두 값은 `BRAND.error`, 법정동·단지명 값은 `BRAND.primary` 글자색이고 키 행 배경 강조가 없으며 결과 줄이 "도로명 주소는 다르지만 법정동·단지명이 같아서 연결"이다(`matchKeyCompare.test.ts`, `linkReview.test.ts`).
- Given 링크 `matchMethods=["MANUAL_RULE"]`, `activeRuleId=12`, 세 키 모두 다름, then 결과 줄 "수동 규칙 #12로 연결 — 기준 값이 달라도 규칙이 우선해요", 세 행 모두 빨강.
- Given 같은 값 아파트가 없는 APARTMENT_NOT_FOUND 묶음, when `GET transaction-gaps/groups?aptSeq=..`, then `matchKeyCompare.sameRoadApartmentIds=[]`, `sameNameApartmentIds=[]`, `verdict={matched:false, reasonCode:"APARTMENT_NOT_FOUND", ...}`이고 화면 판정 줄 "도로명 주소가 같은 아파트도, 법정동·단지명이 같은 아파트도 없어 미매칭"과 오른쪽 "같은 값의 아파트 없음" 카드가 보인다.
- Given 결손 뒤 같은 도로명 키 아파트 1개(#X) 추가, then `sameRoadApartmentIds=[X]`, `verdict.matched=true`, `matchMethod="ROAD_ADDRESS"`, `apartmentId=X`; 화면에 "같은 값 아파트" 태그 카드 #X(도로명 초록).
- Given 묶음 결손 3건 중 조합 A 2건(id 1,2), 조합 B 1건(id 3), then `source`는 A, `sourceVariantCount=2`. A 1건(id 1)·B 1건(id 2)이면 B.
- Given payload `sggCd="1168"`, then `source`의 세 key가 null, `verdict.reasonCode="INVALID_FIELD"`.
- Given 아파트 #159에 거래 aptSeq 11680-380 4건·11680-211 1건, when `GET apartments?keyword=압구정한양`, then 그 항목 `linkedTransactionCount=5`, `linkedAptSeqCount=2`, `linkedAptSeqs=["11680-380","11680-211"]`; 목록 열 "11680-380, 11680-211 · 거래 5건". 거래 0건 아파트는 `0, 0, []` → "없음". aptSeq 7개면 `linkedAptSeqs` 길이 5, 열 "a, b, c 외 4 · 거래 n건". 목록 SQL 실행 수는 페이지 조회 1 + count 1 + 연결 집계 1.
- Given `GET transaction-links?apartmentId=159`, then 모든 `content[].apartment.id == 159`; `apartmentId=0` → 400 `COMMON_INVALID_REQUEST`(field `apartmentId`).
- Given `/apartments/159#linked-transactions`, then "연결된 실거래" 표가 그 구역으로 스크롤된 채 aptSeq·연결 동·원문 단지명·거래 수·매칭 방식·연결 상세 링크(`/transactions/matches/links/11680-380?aptDong=&apartmentId=159`)를 보이고, 초록/빨강 색 글자는 없다.
- Given 백엔드가 새 필드를 주지 않는 응답(옛 픽스처), then 227·225·224 화면은 지금과 같게 그려지고 타입 오류·런타임 오류가 없다.

## Spec Change Log

- 2026-10-27 구현 완료. 검토 m1 반영(별칭 비교를 법정동+단지명 쌍으로), 227 목록 도로명 열을 정제 표시값·색으로 통일(연결 아파트 matchKeys 추가). colorNote·otherMatched 문구 유지.

- 2026-10-27 승인(사용자: "스펙 쓰고 쭉 구현까지", Ask First 없음). 범위: 매칭 키 초록/빨강 비교(227·225), 224 목록 연결 실거래 열(aptSeq 최대 5·거래 수), 224 상세 연결된 실거래 구역.

- 2026-10-27 작성 중 범위 추가(사용자): 224 상세 "연결된 실거래" 구역, 224 목록 "연결 실거래" 열(aptSeq 값 + 거래 수). transaction-links에 `apartmentId` 필터가 없어 백엔드 최소 추가.

- 2026-10-27 227 목록 연결 아파트 matchKeys 추가 — 목록 열을 정제 도로명으로 통일·색 표시(`content[].apartment.matchKeys`, 필드 추가만).

## Design Notes

- **아파트 쪽 키를 상세 API(`matchKeys`)에 두는 이유:** 225 후보 카드는 매처 후보·저장 연결·중복 확인·검색·방금 등록 등 출처가 다양하고, 227·225 모두 카드마다 이미 `GET apartments/{id}`를 부른다. 상세에 두면 모든 출처가 같은 방식으로 색을 얻고 묶음·연결 응답에 아파트별 목록을 따로 싣지 않아도 된다. 227 현재 연결 카드도 상세를 항상 불러(요청 1회 추가) 같은 경로를 쓴다.
- **흡수 별칭:** 매처 스냅샷은 ABSORBED 별칭도 대표 아파트의 후보로 넣는다. 아파트 행 키만 비교하면 별칭으로 매칭된 연결이 빨강으로 보이므로 `kaptAliases[].matchKeys`를 주고 화면이 "행 키 또는 별칭 키와 문자열이 같은가"만 본다(정제는 여전히 서버). 로컬 데이터는 별칭 0건.
- **225 판정을 서버가 매처로 다시 돌리는 이유:** "왜 미매칭인지"를 같은 값 아파트 수만으로 화면이 추론하면 정제 단지명으로 좁히기·지운 규칙 차단·부분일치 보류를 프론트가 재구현해야 한다. 스냅샷이 이미 로드되므로 묶음당 매처 1회(메모리)만 추가된다. 저장된 결손 사유(`countsByReason`, GroupFindings)는 "그때" 판정이고 이 줄은 "지금" 판정이라 캡션으로 구분한다.
- **스냅샷 로드 비용:** 아파트·별칭·규칙 전체 조회 3회. 227 목록은 이미 요청마다 같은 비용을 낸다. 수집 대상이 서울(로컬 아파트 233건)이라 허용하고, 묶음 목록(size 20)도 같은 1회로 처리한다. 시군구 범위 로더는 Deferred.
- **문구 선택:** 요청 예시 "세 항목 모두 같은 아파트가 없어 미매칭"은 도로명 키 하나만 같아도 매칭되는 실제 규칙과 어긋나 "도로명 주소가 같은 아파트도, 법정동·단지명이 같은 아파트도 없어 미매칭"으로 썼다.
- **법정동 표시와 색:** 색은 10자리 코드로 정하고 글자는 동 이름이다. 이름은 같고 코드가 다르면 빨강 "대치동" ↔ "대치동"이 될 수 있어 툴팁에 코드를 넣는다.
- **목록 연결 수와 상세 구역의 차이:** 목록 `linkedTransactionCount`는 apt_seq 없는 옛 행까지 센다. 상세 구역(227 연결 API)은 apt_seq 있는 거래만 연결 단위로 보여 줘 합계가 다를 수 있어 안내 문구를 둔다.

## Verification

**Commands:**
- `cd backend && ./gradlew test --tests "*ApartmentMatchKeysTest" --tests "*MatchKeySetsTest" --tests "*ApartmentMatcher*" --tests "*TransactionReviewQueryPostgresTest" --tests "*TransactionLinkControllerTest" --tests "*AdminTransactionGapQueryPostgresTest" --tests "*AdminTransactionGapControllerTest" --tests "*AdminApartmentServicePostgresTest" --tests "*AdminApartmentControllerTest"` -- 모두 통과(기존 매처 테스트 불변)
- `cd backend && ./gradlew test` -- 전체 통과
- `cd admin && npm run typecheck && npm test` -- 통과

**Manual checks (if no CLI):**
- 로컬(백엔드 8080, 관리자 웹 5174) 227: `matchMethod=NAME` 연결 11680-380(#159)·11680-351(#234) 상세에서 도로명 빨강·법정동/단지명 초록·결과 줄, 툴팁 원래 값 확인. ROAD_ADDRESS 연결 1개에서 세 행 초록.
- 225: APARTMENT_NOT_FOUND 묶음(예 11680-499)에서 판정 줄·"같은 값의 아파트 없음" 카드, REVIEW_REQUIRED 묶음에서 판정 줄·후보 카드 색.
- 224: 목록 "연결 실거래" 열, 클릭 → 상세 "연결된 실거래" 구역 스크롤·연결 상세 이동.

## Deferred

- 묶음 조회 스냅샷을 시군구 범위로만 읽는 로더(전국 확대 시 성능).
- 225 결손 목록(`TransactionGapItem`, GapTable) 행별 키 비교·색(이번엔 묶음 대표 원문만).
- 227 검수 목록 행에 키 일치 요약 열.
- 매처·스냅샷이 `ApartmentMatchKeys`를 직접 쓰도록 리팩터링(지금은 같은 원시 함수 조합 + 일치 테스트로 보장).
