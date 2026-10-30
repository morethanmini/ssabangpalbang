# BE-041 광고·제휴 성과 리포트 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. 사용자 승인으로 직접 순차 실행.

**Goal:** 앱 관찰 노출/클릭과 문의 사실을 분리하고 사업자별 권한이 제한된 성과 API 제공.

**Architecture:** 서버가 현재 승인 자료에서 사업자 ID를 해석한다. 회원 잠금·UUID·유효 노출 귀속으로 중복을 제거하고 원장 기반 KST 집계를 제공한다. 사업자 열람은 관리자가 계약 상대의 기존 회원에 명시적으로 부여한 조회 전용 grant이며 관리자 API 권한을 주지 않는다.

**Tech Stack:** Java17 / Spring Boot / PostgreSQL / 신규 V90. 선행 BE-018(V88)→BE-040(V89) 병합 뒤 적용.

**Spec:** Jira S15P31F104-173, docs/requirements/BE-018.md·BE-040.md, privacy 인벤토리.

## Global Constraints

- 문구·보존 기간·노출 측정/귀속 임계값 미정은 운영 차단. 합성 테스트 수치는 정책이 아님.
- 클릭은 상담/계약/입금 아님. 업체 수락·유효 상담·과금 소스는 미구현/미정으로 표시.
- API는 원문/전화/GPS/질문을 저장·반환하지 않음. 자가·테스트/알려진 자동화·중복 제외. 미탐지 봇을 완전히 판별한다고 주장하지 않음.
- 외부 광고 공개·수집 활성·운영 grant·배포 없음. 적용 이력 migration 수정 없음.

## Review Focus

- 앱이 business ID·quality·제외 판정을 임의로 주입하지 못함.
- 다른 사업자 조회/권한 회수/탈퇴 후 접근 차단.
- 동일 UUID 변경과 늦게 온 이벤트의 중복/재집계.
- CTR은 기간 내 유효 노출 코호트 귀속 클릭 기준으로 100%를 넘지 않음(기간 경계 포함).
- 개인정보 삭제/기간 만료 시 집계도 재반영, 신규 정리는 기본 off.

### Task 1: 광고 성과 원장·조회 권한·집계

**Files:** businessmetrics/*, V90, MemberDataPurgeRepository·보존 점검·API/ERD/요구사항.

**Interfaces:** record(member,AdPerformanceRequest), reportForAdmin(business?,from,to), reportForBusiness(member,business,from,to), grant/revokeViewer, expire().

- [ ] RED: 현재 품질 기준 미설정 차단, 2노출/1귀속클릭=50%, 재시도/변경 UUID·자가 클릭·교차 업체 권한·KST 경계 테스트.
- [ ] 승인 소스 해석·정리/철회·원장·권한 API 구현.
- [ ] 대상 단위/HTTP/PG + 원래 수신자 실제 통합 테스트 GREEN.
- [ ] 문서·독립 리뷰 후 로컬 커밋, 전체 test는 최종 통합 실행.
