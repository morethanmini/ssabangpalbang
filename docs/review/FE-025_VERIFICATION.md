# FE-025 검증 기록

대상 S15P31F104-183, 시작 develop `b1b123d4`, 작업 브랜치 `codex/S15P31F104-183-partner-inquiry-flow`. 시작 커밋 `11cc1bf1` 푸시 뒤 Jira In Progress 확인. 완료 코드 원격 푸시/MR/병합/운영 배포는 아직 하지 않았다.

## 범위 및 검증 환경

- 실제 Spring MockMvc + PostgreSQL16 컨테이너, Java17. 기존 일반 회원/관리자 세션 경계와 문의/청구·사업 성과 회귀.
- Node22.23.1, 실제 상태 머신과 TSX 이벤트 실행. 네이티브 렌더링 대체 테스트를 실제 기기 검증으로 부르지 않는다.
- localhost HTTP fixture는 sandbox에서 timeout이 났고, 같은 명령을 localhost 허용 환경에서 재실행해 advertising170/170·listing30/30 통과. 제품/타임아웃을 바꾸지 않았다.
- 새 서버 계약10건은 미구현 terms404/상세·지역·필터 미검사 등 예상 원인으로 RED, 구현 후 관련5개 PG 클래스48/48 통과. 선택 상세의 암호문 저장/복호화와 철회 후 파기, 기존 본문 멱등·PII 비노출 검증.
- 새 프론트 계약21건, 실제 TSX3건 RED→GREEN. 즉시 연속 철회 탭의 대상 덮어쓰기 회귀도 RED 확인 후 동기 상태 잠금으로 수정.
- 전체 frontend `npm test`:465/465 통과, skip0. `npm run typecheck`:exit0. `npm run lint`:error0, 기존 community.tsx withSequence/home.tsx hasUnread의 unused 경고2건만 유지.

## 최종 검증 상태

일반 백엔드 전체/확장 PostgreSQL·마이그레이션 가드·네이티브 화면 및 최종 독립 리뷰 결과는 검증 완료 후 아래에 기록한다. 시도한 것을 완료 증거로 쓰지 않는다.

## 운영과 개발 완료의 구분

- 운영 광고/제휴 피드·문의 gate를 켜거나 실제 고객/업체에 전송하지 않았다. 실금액·실계약·실DB 변경 없음.
- 합성 데이터로 한 UI 검증은 실서버·실계정 상담 전달 E2E가 아니다. 해당 운영 승인을 개발 구현의 자동 승인으로 보지 않는다.
- 정책 미정인 가격/보관 증빙 기간/이의제기 기간은 기존 승인 설정 또는 팀 합의 필요 상태 유지. 기존 기본 보관 안내를 새 법적 의무라고 주장하지 않는다.
- 롤백은 코드 revert이며 Flyway repair/이력 수정/초기화가 필요하지 않다.
