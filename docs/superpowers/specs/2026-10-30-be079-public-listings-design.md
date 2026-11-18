# BE-079 단지 상세용 공개 매물 조회

## 목적·제약

FE-026의 단지 상세 매물 연결을 위해 기존 비노출 앱 API에 공개 읽기 경로를 추가한다. 관리자 등록/검수·아파트 매칭 지문·사업자/중개사 검증은 기존 BE-050/BE-049를 재사용한다. 사용자 요청대로 단계별 진행 질문 없이 기존 기술로 직접 구현한다. 운영 활성화/배포/문의/과금은 범위 밖이다.

## 접근 방식

관리자 DTO 재사용은 연락처·원본 근거 노출 위험으로 제외한다. 새 테이블/복제 인덱스는 현재 자격과 불일치할 수 있어 제외한다. 작성자 판단으로 기존 scalar projection을 매 조회의 새 읽기 트랜잭션에서 재검증하고 allow-list 공개 DTO로 변환한다. 사진 스토리지 I/O는 트랜잭션 밖에서 수행하며 앞뒤 독립 스냅샷을 비교한다. 기존 분양 공개 경계 패턴을 따르고 공통 모듈 재설계는 하지 않는다.

## 읽기 계약

- 서버 전용 `ssabangpalbang.advertising.listing.delivery-enabled` 기본false. false면 기존 DISABLED/상세404 보존. 요청으로 전환 불가.
- DETAIL+실재 서울 단지에만 LIVE. MAP/LIST/FAVORITES는 gate=true여도 DISABLED.
- 목록은 ID 내림차순 keyset, 요청 size 기본20/최대100. 후보를 먼저 페이지로 자른 뒤 자격/필터 검사, 마지막 스캔 ID를 커서로 써 빈 페이지에서도 진행한다. 기존 정밀 가격·면적 필터 계약 유지. 광고 개수/빈도 policy는 null로 유지해 정책을 확정하지 않는다.
- 매 요청마다 ACTIVE/미삭제 사업자, VERIFIED/유효 중개사, 현재 사업자/사무소 버전, 서울 단지 지문, ACTIVE·현재 revision 매물 승인과 완전한 내용 검증. 실패는 목록 제외/상세404.
- 공개 DTO: 매물/단지 ID·단지명·제목·사무소명, ASKING/거래 유형·정수 원화 문자열·면적 문자열·층·입주, 내부 기준일, 재검증 버전/유효 시각. 연락처/사업자·사무소 ID/개인명/원본/증빙/감사/저장키 제외.
- 사진 manifest는 managed 모드에서 현재 검수 사본·순서·대표·사용권 근거를 확인한다. legacy 참조는 외부 URL로 풀지 않고 빈 사진으로 반환. manifest가 managed인데 손상되면 매물 전체 비노출.
- 사진 경로는 `/api/v1/advertising/listings/{id}/photos/{uuid}/content`만. JWT 필수, no-store, nosniff, 안전한 MIME/크기/hash 검증. I/O 중 중지·재검수·재매칭·사진 revision 변경이면404, 변조 bytes는 unavailable.

## 검증·완료

실제 관리자 HTTP로 등록→검수→앱 JWT 조회를 테스트하고 PostgreSQL에서 변경/사진/스냅샷 경계를 검증한다. 기존 gate=false HTTP 회귀를 유지한다. 새 공개 서버 계약까지만 이번 Task이며 FE-026 앱 LIVE 연결은 후속. 가격·최대 확인일/광고 노출/보존·법정 표시 정책은 미정 유지, 운영 공개 전 별도 검토.
