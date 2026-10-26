# BE-046 관리자 이사·인테리어 제휴 업체 관리

Jira S15P31F104-181, 5SP/S02/박재명 유지. 최신 develop 0b33a60 기준. 기존 직접 구현 승인에 따라 내부 API를 구현하고 마지막 독립 리뷰를 수행한다.

## 의도와 범위

BE-039의 계약 사업자(MOVING_PARTNER/INTERIOR_PARTNER)에 1:1 제휴 프로필을 연결한다. 운영자가 서비스명·소개·공개 문의처·서울 취급지역·작업 사례/사용권·가격 안내/계약 근거를 관리한다. BE-071 관리자 쿠키/현재 활성 BM 권한/CSRF를 그대로 사용한다.

셀프서비스, 신규 역할/계정, 관리자 화면, 실제 앱 노출/추천 순위/문의 전달/실청구/운영 배포는 제외한다. 공개 연락처는 사업자 내부 연락처를 자동 복사하지 않는다. 가격 안내는 소비자 서비스 참고 금액으로, PM-018 광고/리드 과금 정책과 별개다.

## 접근 방식

- 공통 사업자 필드에 모두 추가하면 다른 업종까지 가격·작업 사례 데이터에 결합된다. JSON에만 업종/지역을 넣으면 관리 필터가 DB 전용 JSON 연산에 의존한다.
- 선택한 구현: 별도 프로필/지역/감사 테이블. 업종·지역은 검색 가능한 관계형 컬럼, 소개·사례·가격/계약 자료는 JSONB. 기존 사업자·인증 코드는 재사용하고 기존 BM API를 재구조화하지 않는다. 구현자 판단이며 별도 정책 합의가 아니다.

## 계약

- `PartnerDetails(serviceType,serviceRegionCodes,content)`; serviceType은 MOVING_PARTNER/INTERIOR_PARTNER만 허용. 현재 사업자 업종과 일치해야 한다. 한 사업자의 복수 프로필/복수 업종은 미정으로 차단한다.
- 서울 전체 `11` 또는 25개 구 코드만 허용. 관리 목록의 업종 필터는 프로필 업종 기준. 구 필터는 해당 구 또는 서울 전체를 취급하는 프로필을 포함한다. `regionCode=11`은 서울 전체 목록이다.
- content: displayName(150), introduction(2000), publicContact(30), workCases(최대20), priceGuidance, contract. 소개/사례 설명에는 줄바꿈 허용, 나머지 제어문자 거부. 각 사례는 title(150), description(1000), materialReference/rightsEvidence(각500) 필수. 미디어를 다운로드/공개 URL로 변환하지 않는다.
- 가격은 UNKNOWN/FROM/RANGE. 미입력은 UNKNOWN, 금액·평균·리뷰를 조작하지 않는다. FROM은 minWon, RANGE는 min/maxWon 필요. 원화 정수≥0, 최대18자리, min≤max. 금액을 안내하면 기준·기준일·출처 필요. 기준일 미래 불가. 항상 quoteGuaranteed=false.
- 후기 연동이 없는 현재는 reviewSummary={status:NONE,count:0,averageRating:null}. 허위 0점·가짜 후기 입력 API를 만들지 않는다.
- 계약 reference/version/startsAt/endsAt를 관리. 초안은 계약 미완성 가능, 검토 제출/승인은 모두 필수이고 endsAt>현재. startsAt≤현재<endsAt에서만 내부 후보 적격. 미래 시작 계약은 미노출 준비 가능하며 임의 만료 주기는 도입하지 않는다.
- DRAFT/NEEDS_CORRECTION/REJECTED/SUSPENDED/EXPIRED/ACTIVE→PENDING_REVIEW, PENDING_REVIEW/ACTIVE→SUSPENDED/EXPIRED. ACTIVE 직접 전환 금지. 검토 대기에서 APPROVE/NEEDS_CORRECTION/REJECT. 승인 시 계약·사용권·공개 연락처·가격 안내 checks와 근거 참조 필수.
- 사무소와 동일한 version/현재 사업자 version 보호. 수정은 확인 해제/DRAFT, 무변경 저장도 details_revision 증가. 검토 대상 사업자 정보가 바뀌면 내부 후보에서 즉시 제외한다.
- 관리자→사업자→제휴 프로필 잠금, UUID 멱등성, 사업자당 UNIQUE, 변경과 감사 원자 저장. 감사는 이전/이후 상태·변경 후 전체 프로필·검수 근거·실제 관리자·버전·시각·사유 보존. 논리 삭제만 제공하고 삭제 요청 UUID로 복원하지 않는다.
- 후보 가드는 스칼라 DB projection으로 매번 현재 사업자/계약 상태를 조회해 기존 JPA 캐시로 중지를 숨기지 않는다. 미승인/중지/만료/삭제/사업자 업종 변경·비활성/확인 후 사업자 변경/계약 기간 밖은 candidateEligible=false. externalDisplayEnabled=false, inquiryEnabled=false 고정.
- 관리 목록/감사 page≥0,size1~100, offset 정수 범위. 컬렉션 fetch join에 pagination을 적용하지 않고 ID 페이지 후 한 번에 상세/지역을 조회한다.
- V58만 추가. 최초 미공개 V57은 최신 develop 신고 V57 유입에 따라 내용 변경 없이 V58로 이동한다. 기존 Flyway 내용·이력/운영 DB는 변경하지 않는다. 배포 전 번호 충돌/백업/스테이징/롤백 확인 필요.

공식 검수 책임·공개 정책·소재 저장소/보관·파기·다중 프로필·복원·가격/실적/이의제기·문의 동의 정책은 팀 합의 필요로 유지한다. 승인/내부 적격성이 실제 광고 공개 허가는 아니다.
