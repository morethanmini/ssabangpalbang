# BE-040 상담·견적 문의 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. 사용자 승인에 따라 중간 재승인 없이 순차 실행.

**Goal:** 선택 업체 1곳에 대한 동의·연락 가능 확인·수동 전달·취소/철회를 영속적으로 처리한다.

**Architecture:** 회원→업체→문의 잠금과 UUID 멱등 원장, AES-GCM 암호화 원본, 관리자 BM 세션. 수락·상업 중복·가격은 미정이며 과금은 항상 차단한다. 신규 V89는 선행 V88 이후에 적용한다.

**Tech Stack:** Java17, Spring Boot JDBC, PostgreSQL, AES-GCM/HMAC-SHA256.

**Spec:** docs/requirements/BM-INQUIRY-FOUNDATION.md, docs/privacy/DATA_RETENTION_INVENTORY.md 5-3, Jira S15P31F104-172.

## Global Constraints

- 미처리 최대 30일, 목적 달성/취소/철회 시 연락처 원본 삭제. 업체 사본 삭제 요청과 실제 확인 구분.
- 동의 문구·증빙 보존 기간·운영 공개는 미정. 설정 전 intake와 delivery 차단. 실제 외부 발송 없음.
- 사업자 자체 로그인·문자 본인확인·자동 과금·전체 주소/GPS/사진 수집 제외. 기존 migration 불변.

## Review Focus

- 미동의/연락처 미확인·잘못된 수신업체는 전달 금지.
- 동시 전송·취소·재시도 시 중복 전달 이력 금지.
- UUID 본문 변경, 다른 회원 조회/취소, 앱 JWT의 관리자 API 접근 차단.
- 30일 경계와 목적 달성/철회 파기·업체 삭제 후속.
- 암호화 AAD 바꾸기·변조 ciphertext 거부 및 로그 개인정보 금지.

### Task 1: 영속 문의와 권한·파기 계약

**Files:** inquiry/workflow/*, V89, 기존 capabilities·탈퇴 파기, API·ERD·개인정보 인벤토리.

**Interfaces:** create(member,request), get(member,id), end(member,id,action), adminAction(id,action), expire().

- [x] 암호문 변조·다른 AAD·미동의·멱등·수신자 불일치·철회 삭제 실패 테스트 작성 및 RED 확인.
- [x] 원본 암호화/상태·감사 저장과 관리자/앱 API 구현.
- [x] 실제 PG 동시성·API 권한·기존 문의 기반 테스트 GREEN.
- [x] 문서·검증 증거·독립 리뷰 후 로컬 커밋, 전체 회귀는 최종 스택 검증.
