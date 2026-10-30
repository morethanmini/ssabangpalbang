# BE-079 검증 기록

기준 develop68f777d → 시작f5df947(원격 push/Jira In Progress 확인) → 공개 조회db87015 → 검수 사진66c8bfc.
Jira273/박재명/5SP/활성S02. 별도 public-read Task이며 FE-026 전체 완료 대상이 아니다.

## 구현·TDD

- 기존 HTTP/DTO 기준 회귀는 변경 전 통과. 실제 관리자 등록/검수→앱 JWT DETAIL LIVE/상세/정밀 금액 3건을 DISABLED/404에서 RED 확인 후 구현.
- 공개 조회/기존 비노출/권한·query 회귀: 50/50 pass(14+14+22),0fail/error/skip. 이 중 LIVE 클래스는 기존 관리자 계약8건도 상속해 함께 실행한다.
- 실제 PostgreSQL 사진/조회12건 중 8건이 사진 미구현/managed 비노출 누락으로 RED. 컴파일 이름 충돌은 기능 RED로 계산하지 않고 고친 뒤 재실행했다.
- 수정 뒤 실제 PostgreSQL 공개 조회/사진12건 + 기존 관리자 매물18건 =30/30 pass,0fail/error/skip. 관리 사진·권리 누락·현재 사본 삭제·다른 매물 UUID·I/O 중 매물 중지/중개사 EXPIRED/사진 revision 변경·동일 길이 변조 bytes 포함.
- 첫 GREEN의 사진 성공 1건500은 standalone MockMvc가 JSON 변환기만 등록해 byte[] 변환기를 빠뜨린 테스트 구성 오류였다. 실제 기본 변환기를 추가해 재실행한 30건을 최종 증거로 사용한다. 제품 코드를 우회하거나 테스트 단언을 약화하지 않았다.

환경: Windows/Java17/Docker29.8.0/PostgreSQL Testcontainers. Docker는 설치된 로컬 앱을 실행해 엔진 준비 후 검증했으며 운영 DB를 쓰지 않았다. PostgreSQL cleanup은 해당 테스트 전용 컨테이너의 photo collection만 TRUNCATE CASCADE하며 운영/로컬 서비스 DB에는 실행하지 않는다.

로그(자료 workspace tmp): be079-baseline.log, be079-task1-red/green.log, be079-task2-red/green.log. 실행 원장 `.superpowers/sdd/2026-10-30-be079-public-listings/`.

## 최종 게이트 현황

백엔드 전체 기본 회귀와 브랜치 독립 리뷰 진행 중. 아직 전체 통과·리뷰 완료·Jira Done·완료 코드 push/MR 생성으로 기록하지 않는다.

## 판단·경계

- 기존 scalar projection을 새 snapshot에서 검증하는 접근은 작성자 선택이다. 관리자 DTO 재사용/공개 복제 schema보다 노출·정합 위험이 적지만 후보당 사진 조회 비용이 있다.
- null 광고 노출 정책·확인일 최대 기간 미정, 기존 중개사 검증 만료 기준만 적용. 운영 활성화 전 정책/공개·개인정보·법정 표시 검토가 남는다.
- 운영 gate 기본false·실광고/실데이터·배포/청구·Flyway/ERD·의존성 변경 없음. 현재 FE-026 앱은 LIVE를 소비하지 않으므로 연결 전 gate를 활성화하지 않는다.
- FE-021/022는 2026-10-30 사용자의 명시적 앱 실행 인수 생략 요청으로 Done 전환했다. 앱/실서버 검증 통과로 재분류하지 않았고 Jira 설명·댓글에 승인 범위를 남겼다.
