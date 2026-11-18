# BE-050 관리자 아파트 매물 관리

Jira S15P31F104-187 / 박재명 / 8SP / S03 유지. 선행 BE-049·BE-071 Done, develop7d4ae41 기반. 기존 직접 구현·마지막 독립 리뷰 방식으로 진행하며 새로운 정책 승인을 대신하지 않는다.

## 의도와 접근 방식

계약 공인중개사가 제공한 매물을 관리자가 입력·단지 연결·검수한다. 호가와 실거래는 별도 모델이다. 기존 사업자 필드에 매물을 합치면 1:N 매물·단지·검수 버전이 결합된다. 모든 필드를 관계형으로 정규화하면 미정 광고 상세 항목까지 조기 고정된다. 선택한 구현자 안은 별도 property_listing + 불변 감사 스냅샷이며, office/apartment/reference/status/version은 관계형, 상세는 JSONB로 둔다. 외부 매물 수집·셀프 등록·관리자 FE·공개 피드·실제 문의·청구는 추가하지 않는다.

## 계약

- 실제 BE-071 관리자 BM 쿠키/ACTIVE 계정/현재 BM 권한과 쓰기 CSRF 재사용. 기존 앱 JWT·다른 역할·권한 회수는 거부한다.
- Base `/api/v1/admin/bm/listings`. CRUD, PATCH `/{id}/status`, POST `/{id}/reviews`, GET `/{id}/audits`, GET `/{id}/revisions/{revision}`. 삭제된 상세404, 감사/과거 버전은 관리자에게 보존.
- Create `{clientRequestId:UUID,officeId,sourceReference,details}`. officeId/sourceReference는 불변이다. 같은 사무소·원본 매물번호는 논리 삭제 후에도 UNIQUE. 다른 사무소/번호의 동일 실물 여부는 단정하지 않는다. UUID는 관리자별 멱등, 최초201/정확한 재시도200/본문 변경409. 삭제 재시도로 복원하지 않는다.
- Details `{apartmentId,content}`. 현재 DB에 존재하는 서울25개 구의 주소가 있는 단지를 직접 연결한다. 아파트를 생성·자동 매칭·병합하지 않는다. 단지명/주소/코드/구 코드로 식별 fingerprint를 만들며 배치가 단지 식별정보를 바꾸면 재검수 필요.
- Content: title(150), tradeType(SALE/JEONSE/MONTHLY_RENT), exclusiveArea(최대10자리·소수2자리, 양수 ㎡), floorDescription(50), price, moveInDescription(200), confirmedOn, publicContact(30), photos(최대20), sourceEvidence(500), advertisingInformation(2000). 초안은 apartmentId/title 외 항목 미완성 가능하나 제공된 잘못된 값은 거부한다. 수정은 details 전체 교체다. 구체 호수·개인 소유자 연락처는 수집하지 않는다.
- Price `{saleWon,depositWon,monthlyRentWon}`: 원화 정수, 최대18자리. SALE은 saleWon>0만, JEONSE는 depositWon>0만, MONTHLY_RENT는 depositWon>=0/monthlyRentWon>0만 허용. 서로 다른 거래유형의 가격을 혼용하지 않는다. 항상 ASKING이며 실거래·확정 계약 가격으로 표시하지 않는다. 미입력은 null, 0원 생성하지 않는다.
- 제출/승인에는 거래유형·면적·층/입주시점·가격·미래가 아닌 확인일·별도 공개 문의처·사진1개 이상과 각 사용권·원본 근거·광고 정보가 필요하다. floor/moveIn/광고 정보는 제공받은 문구로 보존한다. 법정 광고정보 충족 여부·증빙 진위는 운영자 검수 책임이며 법률 적합성 자동 인증을 주장하지 않는다.
- 상태 DRAFT/PENDING_REVIEW/ACTIVE/NEEDS_CORRECTION/REJECTED/SUSPENDED. 직접 ACTIVE 금지. 검토 대기에서 승인/보완/반려. 수정은 DRAFT/승인 해제 및 detailsRevision 증가(같은 내용 저장도 증가). 대기/활성에서 SUSPENDED 가능, 재개는 검토 재제출. 거래완료·자동 만료·복구·재확인 주기는 BE-052/정책 후속 범위다.
- Review `{version,businessVersion,officeVersion,apartmentFingerprint,decision,checks,evidenceReferences,reason}`. checks는 source/apartmentMapping/rights/pricing/requiredInformation/publicContact 모두 true여야 승인. 근거1~20개·사유500자 필수. 현재 매물·사업자·사무소 버전과 단지 fingerprint가 다르면409. 승인 시 현재 단지 스냅샷/사업자·사무소 버전/detailsRevision을 보존한다.
- CREATE/UPDATE/STATUS/REVIEW/DELETE마다 실제 관리자·사유·상태·row version·detailsRevision·상세/단지/승인/검수 스냅샷 보존. CREATE/UPDATE 스냅샷은 불변 상세 버전 조회에 사용한다. 감사 저장 실패는 변경 전체를 롤백한다.
- 잠금 순서 admin→BM grant→business→office→listing. 버전 충돌/다른 관리자 동시 같은 sourceReference 등록을 직렬화하고 DB UNIQUE로 보완한다. 읽기/준비 판정은 scalar DB projection으로 기존 JPA 캐시를 우회한다.
- 내부 candidateEligible은 승인/미삭제, 현재 활성 관리 사업자, VERIFIED·미삭제·확인기한 내 사무소, 확인된 사업자 버전/승인 당시 사무소·사업자 버전/단지 식별정보 일치가 모두 필요하다. 담당 사무소의 서울 취급지역에도 일치해야 한다. 게시 승인과 별개로 externalDisplayEnabled/inquiryEnabled=false 고정. 입력 자료 미확인·변경은 숨기지 않고 blockers로 표시한다.
- 관리자 목록은 officeId/apartmentId/tradeType/status 필터, id DESC, page>=0/size1~100. ID 페이지 후 제한된 scalar row를 일괄 로딩해 N+1과 컬렉션 페이징을 피한다.
- 최종 리뷰 보완: 목록은 REPEATABLE_READ 한 스냅샷에서 ID/count/scalar 상세를 일치시킨다. BM 권한 잠금은 유지하고 낮은 격리수준의 기존 트랜잭션 합류는 거부한다. 다른 페이지 요청 사이의 변경까지 고정하지는 않는다.
- 신규 V60만 추가(최초 로컬 V59는 미공개 상태에서만 이동, develop MR53이59 사용). 적용된51/52/57/58 및 다른 팀59와 기존 Flyway SQL/이력은 변경하지 않는다. 운영 접근·repair·배포·원본 파일 다운로드 없음. 기본 테스트 JVM은 임시2GB 사용, 운영 설정은 유지.

## 미정과 경계

PM-018 단가/실적/이의제기, 문의·개인정보 제공, 법정 검수 책임, 재확인/만료 주기, 여러 사무소의 실물 중복·비공개 상세 주소, 공개 승인·소재 보관/비식별화/파기 등은 팀 합의/후속이다. sourceReference 유일성은 실물 매물 유일성이나 상업적 중복 문의 판정이 아니다. 현재 DB 판정은 조회 시점 준비 여부이며 실제 게시·중개 계약 허가가 아니다.
