# FE-023 분양 상담 신청 연결

## 범위와 현재 상태
S15P31F104-179, 박재명, 기존 5SP. FE-022/BE-040/BE-041 Done 확인 후 승인된 개발. 최신 develop a24b1af 기준, 착수 883f324 푸시 후 In Progress와 현재 S03 자동 이동 확인. 기존 RN 분양 상세·공식 안내·공통 문의 원장과 동의/자격 검증을 재사용하며, 없는 앱 신청 흐름만 연결한다. 운영 접수/제3자 전달/실광고/과금/배포는 활성화하지 않는다.

## 접근 방식 (구현자 선택)
1. 공개 상세에 업체 ID를 추가해 기존 terms 사용: 공개 DTO/피드·fixture 변경이 커지며 수신자 ID 의존이 늘어난다.
2. 클라이언트가 광고주 이름으로 업체 ID를 추정: 잘못된 수신자 동의 위험 때문에 제외.
3. **선택:** 공통 문의 API에 캠페인 전용 terms 조회를 추가하고 서버가 캠페인 소유 업체를 결정한다. 기존 terms/POST와 실제 공개 게이트를 재사용, 외부 전송이나 새 정책은 추가하지 않는다.

## API
GET `/api/v1/advertising/inquiries/presale/{campaignId}/terms` (앱 JWT, no-store). 서버가 현재 캠페인의 business_id를 얻고 기존 `terms(PRESALE,id,business)`의 정책 준비·사업자 잠금·현재 공개 자격을 검증한다. 기존 terms의 version/notice/recipientBusinessId/recipientName/purpose/fields/unprocessedMaxDays/evidenceRetentionDays에 kind=PRESALE, resourceId를 추가한다. POST는 기존 계약 그대로 사용하고 접수 직전 자격·버전을 재검증한다. 기존 public detail/feed 및 다른 종류 terms API 응답은 변경하지 않는다. 신규 schema/migration 없음.

## 앱과 UX
기존 상세/갤러리/공식 안내 버튼을 유지하고 그 아래 같은 색·라운드·48px 이상 터치 크기의 보조 ‘분양 상담 신청’을 추가한다. 신청은 화면 내 전용 modal sheet이며 서버 동의 내용, 실제 수신 업체·항목·목적·기간과 이름/휴대전화 입력, 서로 독립된 연락처 확인·제3자 제공 동의를 보여준다. 기본 미체크·자동 동의 없음. 서버 미승인 설정/종료/중지/오류면 접수 불가와 정상적인 재시도/닫기 UI를 제공하고 필수 문구를 클라이언트에서 꾸미지 않는다.

## 상태·개인정보·멱등
`createPresaleInquirySession`은 화면 수명주기의 메모리만 사용한다. 연락처는 Query cache/스토어/URL/분석/로그/AsyncStorage에 넣지 않는다. blur/background/logout/계정 전환/닫기/성공에서 입력과 보관한 요청을 지우고 I/O를 취소하며 늦은 응답을 무시한다.

terms는 여는 순간과 제출 직전에 조회하고 전체 동의 내용/수신자 변경 시 동의를 해제해 새 확인을 요구한다. 불확실 POST 결과(네트워크·5xx·잘못된 응답)는 임의 성공이나 새 UUID로 재접수하지 않는다. 입력/수신자/동의를 동결한 같은 UUID·같은 본문으로만 사용자가 명시적으로 재확인한다. 전송 중 중복 탭은 요청 1개로 합친다. 닫기/세션 종료 뒤에는 연락처를 남기지 않으며 다시 열면 새 요청이 될 수 있다는 한계는 안내한다.

리뷰 보강: 상세 폴링 오류·신선도 만료는 사용자 이탈이 아니므로 신청 세션을 폐기하지 않는다. sheet는 실제 route의 안정된 sibling 위치에서 유지하며 실제 캠페인 부적격 확인 때만 입력을 폐기한다. 제출 결과가 불명확했다면 개인정보 없는 안내를 남기고 자동 새 신청서 생성/동의 재사용을 막는다.

성공은 ‘상담 신청 접수’이며 전달/상담 완료를 추정하지 않는다. 서버 InquiryView의 실제 deliveryStatus만 표시한다. 앱에서 INQUIRY_RECEIVED/COMPLETED를 보내지 않고 기존 서버 사실 수집을 사용한다. 공식 링크 확인 후 실제 연결 시도만 AD_CLICK으로 기록하며 외부 상담 성과로 승격하지 않는다. 미동의 지표 수집은 기존 telemetry가 차단한다.

## 검증
서버 소유자 해석·미승인/종료·잘못된 업체/동의 버전·이중 POST의 실제 PG/HTTP 경계를 검증한다. 앱은 실제 transport와 로컬 HTTP 서버를 통해 동의/입력 검증, 대기·성공·실패·명시 재확인 동일 UUID, 수신자 변경, stale callback, abort/계정 전환을 검증한다. 실제 RN 컴포넌트의 action wiring과 시각/키보드/오류 상태를 로컬 렌더러로 확인하고 가능하면 에뮬레이터도 사용한다. 테스트 환경과 미검증 네이티브 항목은 구분 기록한다.
