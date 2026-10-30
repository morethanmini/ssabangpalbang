# FE-046 앱 선택 동의·행동 연결 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. 직접 실행, 중간 재승인 생략 승인 유지.

**Goal:** 선택 동의·철회와 실제 앱/광고 행동을 서버 지표에 연결.
**Architecture:** 서버 승인 설정/문구·현재 동의를 조회하는 GET을 추가하고 세션별 메모리 계측기를 앱 생명주기에 묶는다. 라이브 광고만 계측한다.
**Tech Stack:** React Native/Expo/TypeScript, Java17/JDBC, 기존 인증 fetch.
**Spec:** docs/superpowers/specs/2026-10-30-bm-live-connections-design.md, FE-046/275.

## Global Constraints

- 서버 승인 문구/기간/수집 설정이 없으면 선택 동의/전송 비활성. 미정 기본값 생성 없음.
- 광고 개인화·사용자 지역 설정은 복원하지 않음. 메모리 외 행동 저장/원문 수집 없음.
- 현재 세션·현재 동의·포그라운드·LIVE 출처를 모두 만족할 때만 광고 전송.

## Review Focus

- 계정 전환/로그아웃/백그라운드의 늦은 응답은 동의와 전송을 되살리지 않음.
- 철회 실패 중에도 로컬 전송은 중지하고 철회 재시도 가능.
- UUID 재시도는 같은 body이며 원문/광고 제목/위치가 본문에 섞이지 않음.
- 개발 fixture는 실수로 지표에 들어가지 않음. 가시성은 화면 내 면적/체류 시간을 사용.
- 임계값·미구현 정책은 클라이언트가 확정하지 않음.

### Task 1: 서버 상태 조회·메모리 계측기·실제 화면 연결

**Files:** metrics/MetricsConsentQuery.java·ServiceMetricsController.java, metrics HTTP/PG tests; frontend/src/features/metrics/{telemetry.ts,telemetry.test.mjs,TelemetryObserver.tsx,MetricsConsentSetting.tsx,useAdMetrics.ts}; app/_layout.tsx·settings.tsx·실제 report/광고 화면과 LIVE parser·package.json.
**Interfaces:** GET metrics/consent → available,consented,hasStoredConsent,version,notice,retentionDays,advertisingEnabled. `createTelemetrySession({request,id,isCurrent,now})` → refresh,setConsent,setForeground,general,ad,dispose,subscribe,getSnapshot. `useAdMetrics`는 ref·click을 제공. preview 출처는 제외.

- [x] RED: 미동의/비활성 호출0, stale refresh 무효, 철회 중지, 재전송 같은UUID, payload 최소화, 소스/가시성 분류 테스트.
- [x] 상태 조회/현재 회원·동의 검증 및 계측기·기존 화면/설정 연결.
- [x] Node/타입/eslint·FE 전체 테스트, backend 대상/PG 및 최종 전체 회귀.
- [x] 문서·잔여 조건·실제 UI 확인 후 로컬 커밋. 원격 완료 코드 push/MR 없음.
