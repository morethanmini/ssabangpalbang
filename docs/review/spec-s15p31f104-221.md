---
title: '관리자 웹 정적 배포 기반(A)과 거주 증빙 비공개 저장·열람 기록·파기 기반(B) (INF-007)'
type: 'feature'
created: '2026-10-30'
status: 'approved'
baseline_commit: '77f740e'
jira: 'S15P31F104-221'
context:
  - 'docs/requirements/PM-010.md (증빙 원본 30일 #3, 5분 서명 URL 39행, 접근 기록 1년 #6, REVIEW 중 지정자 #7, 백업엔 메타데이터만 #10, 처리방침 갱신 #11)'
  - 'docs/privacy/DATA_RETENTION_INVENTORY.md (5-4 221 계약 249~254행, 6절 체크리스트 256~268행)'
  - 'docs/contracts/admin-session-be071.md (관리자 세션 쿠키·CSRF 19~21행)'
  - 'contracts/bm-ad-image-storage-v1.md (게이트웨이 새 purpose 선례)'
  - 'docs/ops/F104_CD_RECOVERY_STATUS.md (운영 nginx 사이트 파일 8-3·8-4절, 140·142행)'
  - 'docs/INF-006_DEPLOYMENT_RUNBOOK.md (nginx 백업·복원 절차, app-link 원자 교체)'
  - 'admin/README.md 378~398행 (배포 절)'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 관리자 웹(admin/)은 Jenkins #6에서 빌드·테스트까지 통과했지만 운영 nginx에 `/admin/` 경로가 없다. 운영 사이트 파일은 모든 경로를 Spring으로 넘긴다(F104_CD_RECOVERY_STATUS.md:140). 그래서 정적 배포, 이전 릴리즈로의 롤백, 빌드 산출물의 비밀값 점검, 같은 출처 세션·CSRF 확인 절차가 없다. 거주 증빙(218)이 올라탈 비공개 저장소도 없다. 열람 만료, 지정 관리자만 열람, 열람 기록, 30일 보존 뒤 파기 기반도 없다. 기존 미디어 경로(`FileUsage`, `/api/v1/media`)에 증빙 용도를 끼우면 회원이 업로드·재열람할 수 있게 된다. AI 컨테이너도 같은 게이트웨이 토큰을 가지고 있어서 공개·분석 경로와 분리되지 않는다.

**Approach:** 독립 MR 두 개로 나눈다. **A(관리자 웹 정적 배포 기반)**: 운영 사이트 파일에 include 한 줄로 붙는 nginx 스니펫을 만든다. 릴리즈 디렉터리를 원자적으로 교체·롤백하는 설치 스크립트와 산출물 점검(비밀값·소스맵·허용 `VITE_*` 외 금지)도 만든다. 컨테이너 리허설 테스트, smoke 스크립트, Dani 인수 문서까지 만들고, 운영 반영은 사람이 승인한 뒤 실행한다. **B(증빙 기반)**: `file_meta`·`FileUsage`와 분리한 `residence_evidence_file` 테이블을 둔다. 전용 게이트웨이 purpose `RESIDENCE_EVIDENCE`와 전용 토큰을 쓰는 어댑터, 지정 관리자만 받는 5분 이하 서명 URL 발급 API(`admin_audit_log` 기록), 보존 만료·취소·탈퇴 파기 스케줄러도 둔다. 기능 스위치는 기본 꺼짐이고, 운영에서는 켜지 않는다. 218의 제출·심사 상태기계는 만들지 않는다.

## Boundaries & Constraints

**Always:**
- A와 B는 서로 의존하지 않는 별도 MR로 낸다. 완료 기록은 "admin 정적 배포 기반 확보(A)"와 "증빙 저장·파기 기반(B, 운영 비활성)"을 나눠 Jira #221에 남긴다(Dani 요구). "운영 공개"와 "테스트 완료"도 구분한다.
- 확정 정책값은 인용만 하고 설정으로 뺀다. 서명 URL 최대 5분(PM-010:39), 증빙 원본은 승인·반려 확정 후 30일(PM-010 #3), 관리자 접근 기록 1년(PM-010 #6), 열람은 `REVIEW` 중 지정자만(PM-010 #7), DB 백업엔 메타데이터만(PM-010 #10), 탈퇴 유예 14일 뒤 회원 파기 작업에서 함께 파기(PM-010:39)를 따른다.
- 관리자 세션 계약을 바꾸지 않는다. `SSBP_ADMIN_SESSION`은 Secure·HttpOnly·SameSite=Strict·Path=/api/v1/admin이고(AdminAuthController.java:41·105~110), `XSRF-TOKEN`은 JS가 읽을 수 있고 Secure·Strict다(AdminSecurityConfiguration.java:54~55). 관리자 웹은 API와 같은 출처에서 상대경로 `/api/v1/admin`(admin/src/api/client.ts:11·70)으로 호출한다.
- nginx 변경은 기존 경로를 바꾸지 않는다. 대상은 `/api/`, `/ws`, `/apartment-images/`, `/actuator/health`, `/.well-known/assetlinks.json`, `/share/*`, `/account/delete`, `/oauth/*`이고, 추가는 `/admin` 계열 location만 한다. 운영 반영 전후로 `/ws` 업그레이드 응답 코드와 `/actuator/health` 200을 비교한다.
- 정적 릴리즈는 `releases/<id>`를 완성한 뒤 `current` 심볼릭 링크를 `mv -T`로 교체한다. `install-app-link-assets.sh:102~148`과 같은 방식이고, 이전 릴리즈는 `previous`로 남긴다.
- 증빙 원본 바이트는 백엔드가 읽지도 저장하지도 않는다(BM 사진과 다름). 백엔드는 키·메타데이터만 다룬다.
- 증빙 기능 스위치 `ssabangpalbang.residence-evidence.enabled`의 기본값은 false다. `docker-compose.prod.yml`에는 키를 추가하지 않고 코드 기본값으로 꺼 둔다. Compose를 바꾸면 CD `deploy`가 설정 drift로 멈춘다(F104_CD_RECOVERY_STATUS.md:141).
- 로컬·테스트 증빙은 코드로 만든 합성 바이트·합성 회원만 쓴다.
- Flyway는 `V88`이다. 2026-10-30 기준 `origin/develop`(77f740e, 원격 최신 ba9d76b도 같음) 최고 버전은 V87이고 V85는 없다. 병합 직전에 다시 확인한다. 데이터 변경 SQL(INSERT/UPDATE/DELETE)은 쓰지 않는다.
- 6절 체크리스트(DATA_RETENTION_INVENTORY.md:256~268)를 B MR 안에서 처리한다. 인벤토리 행, 탈퇴 파기 경로, 정리 스케줄러와 끄는 플래그, `retentioncheck` 건수, 로그 규칙, 5절 계약 행이 대상이다.

**Ask First:** (추천안은 Design Notes D1~D11)
- Q1 관리자 웹 공개 주소: `https://ssabangpalbang.kr/admin/`(같은 출처, 추천)와 별도 서브도메인 중 무엇으로 할지. 같은 server 블록이 받는 `k15f104.p.ssafy.io/admin/`을 처리하는 방식도 정한다.
- Q2 운영 반영 수단·실행자·승인자: runbook 수동 명령(추천)과 `Invoke-F104Ops` 새 단계 중 무엇으로 할지, 그리고 실행·승인할 사람(EC2 키 보유자, Dani).
- Q3 운영 nginx의 관리자 API 프록시 헤더 보강(`X-Real-IP` 덮어쓰기)을 A에 포함할지. 감사 로그 IP·로그인 잠금 신뢰성 문제다.
- Q4 증빙 저장소: 기존 게이트웨이 재사용(새 purpose + 전용 prefix + 전용 토큰, 추천)과 별도 버킷 중 무엇으로 할지. 함께 정할 것은 S3 서버측 암호화 키(SSE-KMS 전용 키 추천), 버전 관리·복제 여부, 게이트웨이 담당자다.
- Q5 서명 URL 만료: PM-010 확정 5분을 상한으로 쓴다. 남은 질문은 게이트웨이가 5분 이하로 발급할 수 있는지뿐이다.
- Q6 열람 로그 저장: `admin_audit_log`를 재사용하고 V88에서 CHECK 제약을 교체할지(V82와 같은 `DROP CONSTRAINT`, 추천). 대안은 별도 테이블이다. 1년 정리 작업은 Deferred로 두는 데 동의하는지도 함께 묻는다.
- Q7 "지정 심사 관리자" 표현 방식: 설정 allowlist(추천)와 새 권한 코드 중 무엇으로 할지.
- Q8 `REVIEW` 권한이 없는 관리자의 거부: 경로 규칙상 필터에서 403이 나서 감사 기록이 남지 않는다. 이 상태를 허용할지 정한다(추천: 허용).
- Q9 증빙 허용 형식·크기(추천: JPEG/PNG, 10MiB 이하). 218 담당 이상민과 합의가 필요하다.
- Q10 박효정(212)과의 회귀 확인 범위·일정(추천 체크리스트는 D10).
- Q11 운영 반영 시점: A를 11/17 전에 운영에 적용할지, 리허설만 하고 끝낼지.
- 구현 중 운영 사이트 파일 구조가 fixture(`infra/cd/ops/tests/domain_site.conf`)와 다르다고 드러나면(예: 443 블록에 `location /`이 없음, 전역 이름 충돌) 멈추고 묻는다.


**확정 결정 (2026-10-30, 담당자 mandy9766 승인):**
- **MR은 하나로 낸다.** 한 브랜치에서 A(관리자 웹 정적 배포 기반) 커밋을 먼저, B(증빙 저장·파기 기반) 커밋을 뒤에 둔다. Jira #221 완료 기록에서는 "admin 정적 배포 기반 확보(A)"와 "증빙 저장·파기 기반(B, 운영 비활성)"을 계속 구분한다. 위 Always 첫 항목의 "별도 MR"은 이 결정으로 대체한다.
- Q1 → `https://ssabangpalbang.kr/admin/`(같은 출처). 같은 server 블록의 다른 호스트(`k15f104.p.ssafy.io`)로 온 `/admin` 요청은 308으로 `ssabangpalbang.kr`에 넘긴다. 정적 경로 기본값은 212 README 배포 절(`/admin/`, `= /admin` → `/admin/`, SPA fallback)을 따르되, 디렉터리는 원자 교체용 `releases/<id>` + `current` 구조(Contracts A-1)를 쓴다.
- Q2 → runbook 수동 명령, 실행·승인은 Dani(EC2 키 보유자)와 담당자. `Invoke-F104Ops` 단계화는 Deferred.
- Q3 → 포함. 스니펫에 `/api/v1/admin/` 프록시를 두고 `X-Real-IP`·`X-Forwarded-For`를 `$remote_addr`로 덮어쓴다.
- Q4 → 기존 게이트웨이 재사용 + 새 purpose `RESIDENCE_EVIDENCE` + `residence-evidence/` prefix + 전용 토큰 + 전용 SSE-KMS 키. 게이트웨이(Lambda) 쪽 구현·설정은 저장소 밖(Dani)이라 계약 문서(B-4)로 요청만 하고, 이번 작업은 가짜 게이트웨이로 검증한다.
- Q5 → 5분(PM-010:39) 상한. 게이트웨이 응답 만료가 5분을 넘으면 503으로 거부.
- Q6 → **별도 테이블로 변경.** `admin_audit_log`의 CHECK를 바꾸지 않는다(`DROP CONSTRAINT` 없음). V88은 `residence_evidence_file`과 열람 기록 테이블 `residence_evidence_access_log`(id, admin_account_id, login_id, action `EVIDENCE_VIEWED`|`EVIDENCE_VIEW_DENIED`, evidence_file_id, ip_address, created_at, CHECK·인덱스)를 `CREATE`만 한다. CD 게이트 분류가 ADDITIVE여야 한다. 1년 정리 작업은 Deferred(2027-10 전 지울 행 없음).
- Q7 → 설정 allowlist `reviewer-admin-ids`. 비어 있으면 아무도 열람 불가.
- Q8 → 허용(REVIEW 권한 없는 관리자는 경로 필터 403, 열람 기록 없음).
- Q9 → JPEG/PNG, 10MiB 이하(잠정, 218 이상민과 합의 시 설정값만 변경).
- Q10 → Design Notes D10 체크리스트.
- Q11 → 이번 작업은 컨테이너 리허설까지. 운영 적용(A7)은 Dani 일정에 맞춰 사람이 실행.

**Never:**
- 운영 서버·운영 DB·운영 nginx·운영 env를 이 작업에서 직접 바꾸지 않는다. Claude는 운영 SSH를 쓰지 않는다. Jenkins 자체 구축(Dani), 218 제출·심사·배지, 212 화면 기능은 만들지 않는다.
- `FileUsage` enum, `MediaFilePolicy`, `/api/v1/media/**`에 증빙 용도를 추가하지 않는다. 회원이 증빙을 다시 내려받는 경로를 만들지 않는다(PM-010:28 "제출 뒤 원본 재열람 없음").
- 증빙에 기존 `MEDIA_GATEWAY_INTERNAL_TOKEN`을 쓰지 않는다. AI 컨테이너에도 있는 토큰이다(docker-compose.prod.yml:401~402).
- 서명 URL, 업로드 URL, 요청 헤더 값, 객체 키, 토큰을 로그·예외 메시지·응답 오류 detail·테스트 픽스처 출력·Jira·문서에 남기지 않는다. 로그에는 fileId·상태·오류 코드·예외 클래스명·건수만 남긴다.
- 실제 사람의 증빙 이미지, 실명, 주소를 테스트·리허설·스크린샷에 쓰지 않는다.
- 관리자 웹 빌드에 `VITE_*` 허용 목록 밖의 값을 주입하지 않는다. 소스맵·`.env*`를 배포 산출물에 넣지 않는다.
- 기존 릴리즈 디렉터리를 덮어쓰지 않는다. `current`가 가리키는 릴리즈와 `previous`를 삭제하지 않는다.
- 게이트웨이 응답이 계약과 다르면 대체 동작(fallback)으로 성공 처리하지 않는다. purpose 불일치, 만료 5분 초과, HTTPS 아님, 허용 호스트 밖이면 503으로 거부한다.
- 법적·정책 숫자를 새로 정하지 않는다. 미정이면 `미정(Q#)`으로 둔다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| A-1 끝 슬래시 없음 | `GET /admin?x=1` | `301 Location: /admin/?x=1` | — |
| A-2 SPA 진입 | `GET /admin/` | 200 `text/html`(index.html, `noindex` 포함), `Cache-Control: no-cache` | — |
| A-3 직접 주소·새로고침 | `GET /admin/apartments/12` (파일 없음) | 200 index.html(SPA fallback) | — |
| A-4 해시 자산 | `GET /admin/assets/index-<hash>.js` | 200, `Cache-Control: public, max-age=31536000, immutable` | 없는 자산은 **404**(index.html로 대체하지 않음) |
| A-5 쓰기 메서드 | `POST /admin/` | 403 | `limit_except GET HEAD` |
| A-6 관리자 API | `GET /api/v1/admin/auth/me` 세션 없음 | 기존과 같이 Spring 401 | 정적 location이 가로채지 않음 |
| A-7 기존 경로 | `/ws` 업그레이드, `/actuator/health`, `/apartment-images/…`, `/.well-known/assetlinks.json` | 적용 전과 같은 상태 코드 | 다르면 apply 실패로 보고 사이트 파일 복원 |
| A-8 릴리즈 설치 | `install --dist <dir> --revision <sha40>` | 점검 통과 시 `releases/<UTC>-<sha12>/admin/` 생성, `previous`←기존 current, `current`←새 릴리즈. 최근 5개 외 정리 | 점검 실패·잠금 경합 시 `current` 그대로, 비0 종료 |
| A-9 롤백 | `rollback` | `current`↔`previous` 교체(nginx reload 불필요) | `previous` 없으면 비0 종료, 변경 없음 |
| A-10 산출물 점검 실패 | dist에 `*.map`, `.env*`, `sourceMappingURL`, 비밀 패턴, 허용 밖 `VITE_*` 이름, `/admin/assets/` 밖 script src, `noindex` 없음 | `ADMIN_WEB_CHECK_FAILED: <규칙 이름>` 출력(값은 출력하지 않음), 비0 종료 | 설치하지 않음 |
| A-11 XSRF 쿠키 경로 | `GET /api/v1/admin/auth/me`(로그인 상태) | `Set-Cookie: XSRF-TOKEN=…; Path=/; Secure; SameSite=Strict`(HttpOnly 아님) → `/admin/` 페이지 JS가 읽을 수 있음 | 다르면 멈추고 묻는다 |
| B-1 기능 꺼짐 | `enabled=false`(기본) | view-url API 503 `RESIDENCE_EVIDENCE_UNAVAILABLE`, 218용 서비스 메서드도 같은 예외. 스케줄러 bean 없음 | 감사 기록 없음 |
| B-2 비로그인 | 세션 쿠키 없음 → `POST …/view-url` | 401 | 필터 단계 |
| B-3 앱 회원 토큰 | `Authorization: Bearer <앱 JWT>` | 401 | 관리자 체인은 앱 토큰 불인정 |
| B-4 REVIEW 없는 관리자 | COMMUNITY만 가진 관리자 | 403 `FORBIDDEN` | 필터 단계라 감사 기록 없음(Q8) |
| B-5 CSRF 누락 | REVIEW 관리자, `X-XSRF-TOKEN` 없음 | 403 | — |
| B-6 지정되지 않은 REVIEW 관리자 | REVIEW 보유, allowlist 밖 | 403 `RESIDENCE_EVIDENCE_REVIEWER_REQUIRED`, `admin_audit_log`에 `EVIDENCE_VIEW_DENIED`·`RESIDENCE_EVIDENCE_FILE`·fileId·IP 1행 | 감사 행은 별도 트랜잭션으로 커밋 |
| B-7 지정 관리자 정상 | allowlist 안, 파일 `STORED`, `destroy_after`가 없거나 미래 | 200 `{fileId, viewUrl, expiresAt}`, `Cache-Control: no-store`, 감사 `EVIDENCE_VIEWED` 1행 | 감사 저장 실패 시 500, URL 반환 안 함 |
| B-8 열람 불가 상태 | 없음 / `PENDING` / `DESTROYED` / `destroy_after <= now`(아직 미삭제 포함) | 404 `RESIDENCE_EVIDENCE_NOT_FOUND` | 게이트웨이 호출 안 함 |
| B-9 게이트웨이 응답 위반 | purpose ≠ `RESIDENCE_EVIDENCE`, s3Key 불일치, `http://`, 허용 호스트 밖, `expiresAt <= now`, `expiresAt > now + 5m` | 503 `RESIDENCE_EVIDENCE_UNAVAILABLE` | `EVIDENCE_VIEWED` 기록 안 함. 로그는 fileId·위반 규칙명만 |
| B-10 만료 URL | 발급 5분 뒤 서명 URL GET | 저장소가 403(S3 서명 만료) | 백엔드 개입 없음. 실저장소 E2E에서만 검증(운영 공개 조건) |
| B-11 업로드 예약(218 호출) | `reserveUpload(memberId, "image/png", 200000)` | `PENDING` 행, `destroy_after = upload_expires_at + 24h`(사유 `UPLOAD_ABANDONED`), 서명 PUT 반환 | 형식·크기 위반 400 `RESIDENCE_EVIDENCE_FILE_INVALID`. 게이트웨이 위반 503 |
| B-12 업로드 확인 | `confirmUpload(memberId, fileId)` | verify 결과 최종 키(≠ uploadKey, `residence-evidence/` 접두)로 `STORED`, `destroy_after = NULL`. 두 번 불러도 같은 결과 | 소유자 아님 404. 만료된 예약 409 `RESIDENCE_EVIDENCE_UPLOAD_EXPIRED` |
| B-13 심사 확정 | `scheduleRetention(fileId, decidedAt)` | `destroy_after = min(기존, decidedAt + 30d)`, 사유 `RETENTION_EXPIRED` | `DESTROYED`면 변화 없음 |
| B-14 신청 취소 | `destroySoon(fileId, CANCELED)` | `destroy_after = min(기존, now)` | — |
| B-15 탈퇴 파기 | `MemberDataPurgeRepository.deletePersonalData(memberId, now)` | 그 회원의 미파기 증빙 `destroy_after = min(기존, now)`, 사유 없으면 `MEMBER_PURGED` | 다른 회원 행 불변 |
| B-16 파기 작업 | `destroy_after <= now AND destroyed_at IS NULL` 최대 100행 | 행마다 업로드 키, 최종 키 순으로 게이트웨이 delete(404는 없음으로 처리) → `DESTROYED`, `destroyed_at` | 실패 행은 그대로 두고 다음 주기에 재시도. 로그는 fileId·예외 클래스만 |
| B-17 시작 검증 | `enabled=true`인데 토큰 없음 / 토큰이 미디어 토큰과 같음 / storage-hosts 비어 있음 / `destruction.enabled=false` | 애플리케이션 기동 실패(설정 키 이름만 메시지에) | 값은 출력하지 않음 |
| B-18 회원 미디어 API 격리 | `POST /api/v1/media/presigned-urls` `{fileUsage:"RESIDENCE_EVIDENCE"}` | 400(enum 바인딩 실패, 기존 동작) | — |

</frozen-after-approval>

## Code Map

**공통 근거(읽기만)**
- `docs/ops/F104_CD_RECOVERY_STATUS.md:140,142,231` -- 운영 nginx는 모든 경로를 Spring으로 보낸다. #221은 CD 복구 범위 밖이다. INF-003 스크립트는 기존 사이트 파일 443 블록의 첫 `location /` 앞에 블록을 끼운다.
- `infra/cd/ops/domainapply.sh:30` -- 운영 사이트 파일은 `/etc/nginx/sites-available/ssabangpalbang-f104`다. 저장소 `infra/nginx/ssabangpalbang.conf`는 운영에 설치되지 않은 참조 설정이다.
- `infra/cd/ops/tests/domain_site.conf:1~35` -- 운영 사이트 파일 구조 fixture(`location /` → `127.0.0.1:8080`, `/ws`, `/apartment-images/`)다. `location /`은 `Host`만 넘기고 `X-Real-IP`는 넘기지 않는다.
- `infra/cd/sim/fake_host.py:257` -- 호스트 `f104-cd-services-worker`가 `<sha>.admin.preview.success`를 남긴다. Dani 쪽에 관리자 웹 preview 빌드 단계가 이미 있을 수 있다는 정황이다(산출물 위치는 Dani 확인).
- `docs/legacy-ci/Jenkinsfile` -- 저장소에는 옛 Jenkinsfile만 있고 관리자 웹 단계는 없다. 현행 Jenkins 파이프라인은 저장소 밖(Dani)이다.

**A. 관리자 웹 정적 배포**
- `infra/nginx/snippets/ssabangpalbang-admin-web.conf` (신규) -- `/admin`, `/admin/assets/`, `/admin/` location 3개(Contracts A-2). Q3이 승인되면 `/api/v1/admin/` 프록시 블록도 넣는다.
- `infra/nginx/ssabangpalbang.conf:139` 앞 -- 443 server에 `include /etc/nginx/snippets/ssabangpalbang-admin-web.conf;` 한 줄을 넣는다(참조 설정 일치용, 운영 설치 아님). `:227~229` `location / { return 404; }`는 그대로 둔다.
- `infra/nginx/install-admin-web.sh` (신규) -- `check|install|rollback|status`. `install-app-link-assets.sh:96~152` 구조(루트 경로 가드, flock, staging→release→`mv -Tf`)를 따른다.
- `infra/nginx/tests/install-admin-web.test.sh` (신규) -- Linux 컨테이너에서 가짜 dist로 설치·롤백·점검 실패를 확인한다(`infra/backup/f104-backup-retention.test.sh` 방식).
- `infra/nginx/tests/admin-web-nginx.test.sh` (신규), `infra/nginx/tests/fixtures/live-site.conf` (신규) -- `nginx:stable` 컨테이너에서 운영 구조 fixture + include + 스텁 upstream으로 A-1~A-7을 curl로 확인한다.
- `infra/scripts/admin-web-smoke.sh` (신규) -- 배포된 base URL에 읽기 전용 확인(A-1~A-7, `/api/v1/admin/auth/me` 401)을 한다. 기존 `infra/scripts/prod-smoke-test.sh`는 건드리지 않는다.
- `backend/src/test/java/com/ssafy/ssabangpalbang/admin/config/AdminSecurityPolicyTest.java` -- XSRF 쿠키 속성 테스트 1개를 추가한다(운영 코드 변경 없음).
- `docs/ops/ADMIN_WEB_RELEASE.md` (신규) -- Dani 인수 계약, 운영 적용·롤백 명령, 검증 URL·기록 양식, 212 회귀 체크리스트.
- `docs/INF-007_OPERATIONS.md:311~323` -- "Repository has no Nginx config file" 문구가 낡았으므로 고치고 위 문서 링크를 넣는다.
- `admin/README.md:378~398` -- 읽기만 한다. `alias`+`try_files` 예시(392~393행)는 `ADMIN_WEB_RELEASE.md`와 다르다. 수정은 Deferred로 둔다(사용자 미커밋 작업과 충돌하지 않게).
- 참고(변경 없음): `admin/vite.config.ts:40`(base `/admin/`), `admin/index.html:6`(noindex), `admin/src/api/auth.ts:38`(mock은 DEV에서만), `admin/src/routes.tsx:116,129`(DEV 전용 경로), `admin/src/components/apartment/kakao/kakaoMapsLoader.ts:26~28`(`VITE_KAKAO_MAP_APP_KEY`, 공개 JS 키).

**B. 거주 증빙 기반** (패키지 `com.ssafy.ssabangpalbang.residenceevidence` 신규)
- `backend/src/main/resources/db/migration/V88__create_residence_evidence_file.sql` (신규) -- Contracts B-3.
- `residenceevidence/config/ResidenceEvidenceProperties.java` (신규) -- `ssabangpalbang.residence-evidence.*` 레코드와 compact 생성자 검증(B-17).
- `residenceevidence/config/ResidenceEvidenceConfiguration.java` (신규) -- `@ConditionalOnProperty(enabled=true)` 전용 `RestClient`(`residenceEvidenceGatewayRestClient`, 전용 토큰)와 미디어 토큰 동일 여부 검사. `media/config/MediaGatewayConfiguration.java:17~36` 패턴을 따르되 bean을 분리한다.
- `residenceevidence/gateway/ResidenceEvidenceStorage.java`, `GatewayResidenceEvidenceStorage.java` (신규) -- prepare/verify/viewUrl/delete. `bmphoto/gateway/GatewayBmPhotoStorage.java:19~75`의 purpose·키 접두·응답 검증 방식을 따른다. 바이트 read/store는 없다.
- `residenceevidence/domain/ResidenceEvidenceFile.java`, `ResidenceEvidenceStatus.java`, `DestroyReason.java` (신규).
- `residenceevidence/repository/ResidenceEvidenceFileRepository.java` (신규) -- 파기 대상 `FOR UPDATE SKIP LOCKED` 조회.
- `residenceevidence/service/ResidenceEvidenceFileService.java` (신규) -- 218용 공개 메서드(Contracts B-5).
- `residenceevidence/service/ResidenceEvidenceViewService.java`, `ResidenceEvidenceAuditRecorder.java` (신규) -- 열람 URL 발급과 감사 기록. 거부 기록은 `REQUIRES_NEW`로 남긴다.
- `residenceevidence/service/ResidenceEvidenceDestructionService.java`, `ResidenceEvidenceDestructionScheduler.java` (신규) -- `bmphoto/service/BmPhotoCleanupScheduler.java:10~17`, `fieldvisit/stt/service/SttAudioExpiryScheduler.java:21~60` 패턴을 따른다.
- `residenceevidence/controller/AdminResidenceEvidenceController.java` (신규) -- `POST /api/v1/admin/review/residence-evidence-files/{fileId}/view-url`. principal·IP 받는 방식은 `moderation/controller/AdminModerationController.java:95~102`와 같다.
- `residenceevidence/code/ResidenceEvidenceSuccessCode.java` (신규) -- `admin/code/AdminAuthSuccessCode.java` 형식.
- `global/error/ErrorCode.java` -- `RESIDENCE_EVIDENCE_*` 5개를 추가한다(BM_PHOTO 1605~1609행 근처).
- `admin/domain/AdminAuditAction.java:9` 뒤 -- `EVIDENCE_VIEWED`, `EVIDENCE_VIEW_DENIED`를 추가한다.
- `admin/domain/AdminAuditLog.java:70` -- `ofTarget` 재사용(변경 없음). 컬럼 길이 30 안에 들어간다.
- `member/repository/MemberDataPurgeRepository.java:32` `deletePersonalData` 끝 -- 증빙 파기 예약 UPDATE 1문을 추가한다(`:140` `markFilesForErasure` 옆).
- `backend/src/main/resources/application.yaml` `ssabangpalbang:` 아래 -- `residence-evidence` 블록(env 이름, 기본 false)을 추가한다. `application-prod.yaml`·`docker-compose.prod.yml`은 변경하지 않는다.
- `contracts/residence-evidence-storage-v1.md` (신규) -- 게이트웨이 계약. `contracts/bm-ad-image-storage-v1.md` 형식을 따른다.
- `docs/API.md:36159` "관리자 로그아웃" 절 뒤 -- 새 관리자 API 절을 추가한다.
- `docs/privacy/DATA_RETENTION_INVENTORY.md` -- 2절 행, 5절 표 208행, 5-4(249~254행) 구현 근거, 4-2 백업 행.
- `docs/INF-007_OPERATIONS.md:387~422` "After restoring a database dump" -- 증빙 재파기 단계를 추가한다.
- `infra/cd/ops/retentioncheck.sh:121` 뒤, `infra/cd/ops/tests/stub_test.sh:628~658` -- 증빙 건수, 플래그 표시, 테스트 케이스.
- 테스트(신규): `backend/src/test/java/com/ssafy/ssabangpalbang/residenceevidence/` 아래 `ResidenceEvidencePropertiesTest`, `GatewayResidenceEvidenceStorageTest`, `AdminResidenceEvidenceHttpTest`, `ResidenceEvidencePostgresTest`. 기존 `member/service/MemberWithdrawalPostgresTest.java`에는 케이스를 추가한다.

## Contracts

### A-1. 관리자 웹 산출물 인수 계약 (Jenkins/Dani → 설치 스크립트)

- 빌드: `cd admin && npm ci && npm run build`(typecheck 포함, `admin/package.json` scripts). CI 작업공간에 `admin/.env.local`·`admin/.env.production`이 없어야 한다.
- 빌드 env 허용 목록(브라우저 공개 값만): `VITE_KAKAO_MAP_APP_KEY`(카카오 JS 키, 콘솔 도메인 제한, 비워도 동작), `VITE_FIELD_VISIT_OVERVIEW`(운영 기본 미설정). 그 밖의 `VITE_*`는 주입하지 않는다. API base URL은 빌드 값이 없다(상대경로 `/api/v1/admin`).
- 전달물: `admin/dist/` 디렉터리 그대로와 빌드 커밋 SHA 40자. 설치는 `sudo sh infra/nginx/install-admin-web.sh install --dist <dir> --revision <sha40>`로 한다. Jenkins 빌드 단계에서는 같은 스크립트를 `check --dist admin/dist`로 돌린다(쓰기 없음).
- 점검 규칙(A-10): `index.html` 있음, `<meta name="robots" content="noindex` 포함, 모든 `<script src>`·`<link href>` 내부 경로가 `/admin/`로 시작, `*.map`·`.env*`·dotfile 없음, `sourceMappingURL` 없음, 금지 패턴 없음, 번들의 `VITE_[A-Z0-9_]+` 이름이 모두 허용 목록 안. 금지 패턴은 `-----BEGIN [A-Z ]*PRIVATE KEY-----`, `AKIA[0-9A-Z]{16}`, `MEDIA_GATEWAY_INTERNAL_TOKEN`, `RESIDENCE_EVIDENCE_GATEWAY_TOKEN`, `JWT_SECRET`, `POSTGRES_PASSWORD`, `SSABANGPALBANG_ADMIN_BOOTSTRAP`, `VITE_DEV_API_TARGET`, `localhost:8080`이다. 출력은 규칙 이름·파일 상대경로만 하고 일치한 값은 출력하지 않는다.
- 설치 레이아웃(`ADMIN_WEB_ROOT` 기본 `/var/www/ssabangpalbang/admin-web`, 끝이 `/admin-web`이 아니면 거부):
  ```
  admin-web/releases/<UTC yyyymmddThhmmssZ>-<sha12>/admin/{index.html,assets/,*.png}
  admin-web/releases/<id>/RELEASE        # revision=<sha40>, installed_at, sha256 목록 (/admin/ 밖이라 서빙 안 됨)
  admin-web/current  -> releases/<id>
  admin-web/previous -> releases/<id 이전>
  admin-web/.install.lock
  ```
  root 소유, 디렉터리 0755, 파일 0644. 최근 5개 릴리즈를 남기고, `current`·`previous`는 항상 남긴다.
- 명령 출력은 `ADMIN_WEB_RESULT=PASS|FAIL`, `ADMIN_WEB_CURRENT=<id>`, `ADMIN_WEB_PREVIOUS=<id>`, `ADMIN_WEB_REVISION=<sha12>` 형식이다(ops 스크립트처럼 grep 가능).

### A-2. nginx 스니펫 (운영 443 server 블록 안, 첫 `location /` 앞에 include)

```nginx
location = /admin {
    return 301 /admin/$is_args$args;
}
location ^~ /admin/assets/ {
    root /var/www/ssabangpalbang/admin-web/current;
    try_files $uri =404;
    access_log off;
    add_header Cache-Control "public, max-age=31536000, immutable" always;
    add_header X-Content-Type-Options "nosniff" always;
    limit_except GET HEAD { deny all; }
}
location ^~ /admin/ {
    root /var/www/ssabangpalbang/admin-web/current;
    try_files $uri /admin/index.html;
    add_header Cache-Control "no-cache" always;
    add_header X-Content-Type-Options "nosniff" always;
    add_header X-Frame-Options "DENY" always;
    add_header Referrer-Policy "same-origin" always;
    add_header X-Robots-Tag "noindex, nofollow, noarchive" always;
    add_header Content-Security-Policy "frame-ancestors 'none'; base-uri 'self'; object-src 'none'; form-action 'self'" always;
    limit_except GET HEAD { deny all; }
}
```
- `alias` 대신 `root` + 릴리즈 안 `admin/` 하위 디렉터리를 쓴다. `alias`와 `try_files`를 함께 쓰면 nginx의 알려진 경로 문제가 생기기 때문이다(README 392~393행 예시와 다름).
- `upstream`·`map`·`log_format` 같은 전역 이름을 정의하지 않는다. 운영 사이트 파일과 충돌하면 안 된다(F104_CD_RECOVERY_STATUS.md:218).
- Q3 승인 시 추가: `location ^~ /api/v1/admin/ { proxy_pass http://127.0.0.1:8080; proxy_http_version 1.1; proxy_set_header Host $host; proxy_set_header X-Real-IP $remote_addr; proxy_set_header X-Forwarded-For $remote_addr; proxy_set_header X-Forwarded-Proto https; proxy_read_timeout 90s; }`
- Q1이 "ssabangpalbang.kr만"으로 결정되면 `/admin` 계열 location 맨 앞에 `if ($host != ssabangpalbang.kr) { return 308 https://ssabangpalbang.kr$request_uri; }`를 넣는다.

### B-1. REST (관리자, 신규)

`POST /api/v1/admin/review/residence-evidence-files/{fileId}/view-url`
- 인증: `SSBP_ADMIN_SESSION` 쿠키 + `X-XSRF-TOKEN` 헤더. 경로 규칙상 `REVIEW` 권한(AdminPermission.java:13·22, AdminSecurityConfiguration.java:78~82)이 필요하고, 서비스가 지정 관리자 allowlist를 다시 검사한다.
- 경로 변수 `fileId`: long ≥ 1(아니면 400 `INVALID_INPUT` 기존 처리). 요청 본문 없음.
- 200 응답(`Cache-Control: no-store` 헤더):
  ```json
  { "success": true, "code": "RESIDENCE_EVIDENCE_VIEW_URL_ISSUED", "message": "증빙 열람 주소를 발급했습니다.",
    "data": { "fileId": 12, "viewUrl": "https://<허용 저장소 호스트>/...", "expiresAt": "2026-11-03T05:10:00Z" } }
  ```
  `fileId` long, `viewUrl` string(HTTPS, non-null), `expiresAt` ISO-8601 instant(non-null, `now < expiresAt <= now+5m`).
- 오류:

| HTTP | code | 조건 | 감사 기록 |
|---|---|---|---|
| 401 | 기존 진입점 코드(`JwtAuthenticationEntryPoint.java:30`, 기본 `UNAUTHORIZED`=`AUTH_ACCESS_TOKEN_INVALID`), 변경 없음 | 세션 없음·만료·로그아웃·정지 | 없음 |
| 403 | `FORBIDDEN`(기존) | REVIEW 없음, CSRF 누락·불일치 | 없음 |
| 403 | `RESIDENCE_EVIDENCE_REVIEWER_REQUIRED` | REVIEW 있음, allowlist 밖 | `EVIDENCE_VIEW_DENIED` |
| 404 | `RESIDENCE_EVIDENCE_NOT_FOUND` | 없음·PENDING·DESTROYED·`destroy_after <= now` | 없음 |
| 503 | `RESIDENCE_EVIDENCE_UNAVAILABLE` | 기능 꺼짐, 게이트웨이 장애·계약 위반 | 없음 |

- 처리 순서: 기능 스위치 → allowlist(거부 시 감사 후 403) → 행 상태 → 게이트웨이 → 응답 검증 → `EVIDENCE_VIEWED` 저장(커밋) → 응답.

### B-2. 설정 (`application.yaml`, 기본값)

```yaml
ssabangpalbang:
  residence-evidence:
    enabled: ${SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED:false}
    gateway:
      base-url: ${RESIDENCE_EVIDENCE_GATEWAY_BASE_URL:}
      token: ${RESIDENCE_EVIDENCE_GATEWAY_TOKEN:}
      connect-timeout: 3s
      read-timeout: 10s
    storage-hosts: ${RESIDENCE_EVIDENCE_STORAGE_HOSTS:}          # 쉼표 구분 HTTPS 호스트
    reviewer-admin-ids: ${SSABANGPALBANG_RESIDENCE_EVIDENCE_REVIEWER_ADMIN_IDS:}  # 쉼표 구분 admin_account.id (Q7)
    view-url-max-ttl: 5m           # PM-010:39
    upload-url-max-ttl: 15m
    abandoned-upload-grace: 24h
    retention-after-decision: 30d  # PM-010 #3
    allowed-content-types: image/jpeg,image/png   # Q9
    max-size-bytes: 10485760                      # Q9
    destruction:
      enabled: ${SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED:false}
      poll-interval: 10m
      batch-size: 100
```
- 검증(B-17): `enabled=true`이면 base-url·token·storage-hosts 비어 있지 않음, token ≠ `ssabangpalbang.media.gateway.internal-token`, `destruction.enabled=true`, `0 < view-url-max-ttl <= 5m`, `retention-after-decision > 0`. 기간 값은 바꿀 수 있지만 `view-url-max-ttl`은 5분을 넘길 수 없다(PM-010 확정 상한).

### B-3. DB — `V88__create_residence_evidence_file.sql`

```sql
CREATE TABLE residence_evidence_file (
    id                BIGSERIAL    PRIMARY KEY,
    member_id         BIGINT       NOT NULL REFERENCES member(id),
    status            VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    upload_key        VARCHAR(500) NOT NULL,
    object_key        VARCHAR(500),
    content_type      VARCHAR(100) NOT NULL,
    size_bytes        BIGINT       NOT NULL,
    content_etag      VARCHAR(200),
    upload_expires_at TIMESTAMPTZ  NOT NULL,
    destroy_after     TIMESTAMPTZ,
    destroy_reason    VARCHAR(30),
    destroyed_at      TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_residence_evidence_file_upload_key UNIQUE (upload_key),
    CONSTRAINT uq_residence_evidence_file_object_key UNIQUE (object_key),
    CONSTRAINT ck_residence_evidence_file_status CHECK (status IN ('PENDING', 'STORED', 'DESTROYED')),
    CONSTRAINT ck_residence_evidence_file_size CHECK (size_bytes > 0),
    CONSTRAINT ck_residence_evidence_file_stored_key CHECK (status <> 'STORED' OR object_key IS NOT NULL),
    CONSTRAINT ck_residence_evidence_file_destroyed CHECK ((status = 'DESTROYED') = (destroyed_at IS NOT NULL)),
    CONSTRAINT ck_residence_evidence_file_reason CHECK (destroy_reason IS NULL OR destroy_reason IN
        ('UPLOAD_ABANDONED', 'RETENTION_EXPIRED', 'CANCELED', 'MEMBER_PURGED'))
);
CREATE INDEX idx_residence_evidence_file_destroy_due
    ON residence_evidence_file (destroy_after) WHERE destroyed_at IS NULL;
CREATE INDEX idx_residence_evidence_file_member ON residence_evidence_file (member_id);
COMMENT ON TABLE residence_evidence_file IS '거주 증빙 원본의 저장소 메타데이터(INF-007/221). 원본 바이트는 저장소에만 있고 DB 백업엔 이 메타데이터만 남는다(PM-010 #10)';
-- (컬럼 COMMENT 생략 가능)

ALTER TABLE admin_audit_log DROP CONSTRAINT ck_admin_audit_log_action;
ALTER TABLE admin_audit_log ADD CONSTRAINT ck_admin_audit_log_action CHECK (
    action IN ('LOGIN_SUCCEEDED', 'LOGIN_FAILED', 'LOGIN_LOCKED', 'LOGOUT', 'REPORT_TARGET_VIEWED',
               'EVIDENCE_VIEWED', 'EVIDENCE_VIEW_DENIED')
);
COMMENT ON COLUMN admin_audit_log.target_type IS '열람한 대상 유형(content_report.target_type 값 또는 RESIDENCE_EVIDENCE_FILE). 로그인 기록은 NULL';
```
- 기존 행 처리: 새 테이블이라 기존 행이 없다. `admin_audit_log` 기존 행은 모두 새 CHECK를 만족한다(값 집합만 넓어짐).
- CD 게이트: 저장소 `infra/cd/flyway_history_gate.py:47~49`는 `DROP`을 막고, V82도 같은 이유로 걸린다(로컬 `classify` 결과 `ALTER TABLE admin_audit_log DROP CONSTRAINT …`). 그래도 V82는 운영 자동 부트스트랩으로 적용됐다(BE-031.md:106). 그래서 같은 형태가 통과하는지 Q6에서 Dani에게 확인한다.
- `admin_audit_log` 사용 값: `action='EVIDENCE_VIEWED'|'EVIDENCE_VIEW_DENIED'`, `target_type='RESIDENCE_EVIDENCE_FILE'`(23자), `target_id=residence_evidence_file.id`, `login_id`·`admin_account_id`·`ip_address`는 기존과 같다.

### B-4. 게이트웨이 계약 (`contracts/residence-evidence-storage-v1.md`, 저장소 밖 Lambda 담당에게 요청)

- 기존 4개 엔드포인트(`/media/upload-url`, `/media/upload/verify`, `/media/download-url`, `/media/delete`)를 `fileUsage=RESIDENCE_EVIDENCE`로 재사용한다(MediaGatewayClient.java:37~85와 같은 본문 모양). 인증은 **전용 Bearer 토큰**이다. `MEDIA_GATEWAY_INTERNAL_TOKEN`으로 이 purpose를 요청하면 403이어야 한다.
- 객체 키는 `residence-evidence/`로 시작한다. 공개 ACL, CDN, 리다이렉트는 없고 다른 purpose로 접근할 수 없다. 모르는 purpose는 실패해야 한다(member/study 미디어로 fallback 금지).
- upload-url: PUT, `expiresAt <= now + 15m`, requiredHeaders는 `Content-Type`, `Content-MD5`, `x-amz-checksum-*`, `x-amz-server-side-encryption*`만 허용한다.
- verify: 같은 uploadKey면 멱등이고, uploadKey와 다른 불변 최종 키, `verified=true`, 같은 type/size, 비어 있지 않은 etag를 돌려준다.
- download-url: `expiresAt <= now + 300s`, HTTPS, 허용 호스트, `ResponseContentDisposition=inline`, `Cache-Control: no-store` 응답 헤더 지정을 권장한다.
- delete: 이름이 지정된 객체만 지운다. 멱등이고 404는 없음으로 본다. **버전 관리 버킷이면 이전 버전까지 지우거나, 해당 prefix에 NoncurrentVersionExpiration 수명주기를 둔다**(Q4).
- 서버측 암호화: SSE-KMS 전용 키(추천) 또는 SSE-S3(Q4). 게이트웨이·S3 접근 로그에 서명 URL 쿼리를 남기지 않는다.

### B-5. 218용 내부 Java API (`ResidenceEvidenceFileService`, 218 담당 이상민)

```java
UploadGrant reserveUpload(long memberId, String contentType, long sizeBytes);   // B-11
long confirmUpload(long memberId, long fileId);                                 // B-12, 멱등
void scheduleRetention(long fileId, Instant decidedAt);                         // B-13
void destroySoon(long fileId, DestroyReason reason);                            // B-14 (CANCELED)
record UploadGrant(long fileId, String uploadUrl, String method, Map<String,String> requiredHeaders, Instant expiresAt) { toString() 값 가림 }
```
- 기능이 꺼져 있으면 모두 `RESIDENCE_EVIDENCE_UNAVAILABLE`(503)이다. 218이 앱 REST·상태기계·동의·알림을 만들고, 그 테이블이 `residence_evidence_file(id)`를 참조한다.

### 레이어별 맞출 곳
- backend-dev: B 전부, A의 `AdminSecurityPolicyTest` 1건.
- frontend-dev(admin): 이번 작업은 **변경 없음**. 212(박효정)는 `/admin/` 운영 경로로 회귀 확인만 한다(D10). 증빙 열람 화면은 218/FE-039 범위다.
- ai-dev: 변경 없음. AI는 증빙 purpose를 쓰지 않는다. 전용 토큰은 AI 컨테이너에 주입하지 않는다.
- infra: A 스크립트·스니펫·테스트, B `retentioncheck`.
- Dani(#228): A-1 계약에 맞춘 Jenkins 산출물 전달과 운영 적용 실행·승인.

## Tasks & Acceptance

**Execution — MR-A `feature/S15P31F104-221-admin-web-static` (먼저, 약 2~3일)**
- [ ] A1 [infra] `infra/nginx/snippets/ssabangpalbang-admin-web.conf`(신규), `infra/nginx/ssabangpalbang.conf` -- Contracts A-2 스니펫과 참조 설정 include 한 줄. Q1·Q3 결정을 반영한다.
  - Acceptance: `docker run --rm nginx:stable nginx -t`(스니펫을 include한 fixture)가 성공한다. 스니펫에 `upstream|map |log_format|ssl_session_cache` 정의가 0건이다.
  - 검증: A3의 `admin-web-nginx.test.sh`.
- [ ] A2 [infra] `infra/nginx/install-admin-web.sh`(신규) -- `check|install|rollback|status`, 점검 규칙, 레이아웃, 출력 키(Contracts A-1).
  - Acceptance: (1) 정상 dist 설치 후 `current`가 새 릴리즈, `previous`가 이전 릴리즈다. (2) `rollback`을 하면 둘이 바뀐다. (3) `previous`가 없을 때 rollback하면 exit≠0이고 링크가 그대로다. (4) `*.map`·`.env`·허용 밖 `VITE_FOO`·`localhost:8080`·`noindex` 누락 dist는 각각 해당 규칙 이름으로 FAIL하고 `current`가 바뀌지 않는다. (5) 잠금이 잡혀 있으면 FAIL한다. (6) `ADMIN_WEB_ROOT=/`이나 `/tmp/x`면 거부한다. (7) 7번 설치 뒤 릴리즈는 5개 + current/previous가 보장된다. (8) 2026-10-30 develop 기준 실제 `npm run build` 산출물이 `check`를 통과한다.
  - 검증: `docker run --rm -v "$PWD/infra/nginx:/work:ro" alpine:3 sh /work/tests/install-admin-web.test.sh` → 모든 줄 `PASS`.
- [ ] A3 [infra] `infra/nginx/tests/admin-web-nginx.test.sh`, `infra/nginx/tests/fixtures/live-site.conf`(신규) -- 운영 구조 fixture(domain_site.conf + INF-003 앱 링크 블록 + include). 같은 컨테이너 안의 스텁 upstream(8080)이 `/api/*`·`/ws`에 표식 응답을 준다.
  - Acceptance: I/O A-1~A-7이 기대값과 일치한다. 특히 `/admin/assets/missing.js` 404, `/api/v1/admin/auth/me`는 스텁 표식, `/apartment-images/x.png` 200, `POST /admin/` 403. install→rollback 뒤 같은 URL이 이전 릴리즈 index.html을 돌려준다(reload 없이).
  - 검증: `docker run --rm -v "$PWD:/repo:ro" nginx:stable sh /repo/infra/nginx/tests/admin-web-nginx.test.sh` → `ADMIN_WEB_NGINX_TEST=PASS`.
- [ ] A4 [infra] `infra/scripts/admin-web-smoke.sh`(신규) -- `BASE_URL` 인자로 읽기 전용 확인을 하고 `KEY=VALUE`를 출력한다(쿠키·토큰 미출력).
  - Acceptance: A3 컨테이너에 대해 실행하면 `ADMIN_WEB_SMOKE=PASS`이고, `/admin/` 경로를 지운 fixture에서는 `FAIL reason=ADMIN_INDEX_STATUS`다.
  - 검증: A3 테스트 안에서 함께 실행한다.
- [ ] A5 [backend] `AdminSecurityPolicyTest` -- 테스트 `XSRF_쿠키는_관리자_웹_경로에서_읽히도록_Path가_루트이고_Secure_Strict다` 추가.
  - Acceptance: `GET /api/v1/admin/auth/me`(로그인) 응답의 `XSRF-TOKEN` Set-Cookie에 `Path=/`, `Secure`, `SameSite=Strict`가 있고 `HttpOnly`는 없다. 실패하면 멈추고 묻는다(쿠키 경로를 바꿀지).
  - 검증: `cd backend && ./gradlew test --tests '*AdminSecurityPolicyTest'`.
- [ ] A6 [docs] `docs/ops/ADMIN_WEB_RELEASE.md`(신규), `docs/INF-007_OPERATIONS.md:311~323` -- (a) A-1 인수 계약(Dani용) (b) 운영 적용 절차: `/etc/nginx` 백업 → 스니펫 root 소유 설치 → 사이트 파일 443 블록 첫 `location /` 앞에 include 한 줄 → `nginx -t` → reload → smoke. 실패 시 원래 사이트 파일 복원·reload(INF-006 runbook 185~219행 방식) (c) 정적 롤백 명령, nginx 롤백 명령 (d) 적용 전후 비교 항목(`/ws` 코드, health, `/apartment-images`) (e) 같은 출처 세션 확인 결과 표(쿠키 속성, CORS 미설정이라 같은 출처 필수, CSRF) (f) #221·#228 기록 양식(구성 파일 경로, 명령, 테스트 URL, 결과, "정적 배포 기반 확보"와 "운영 공개" 구분) (g) 212 회귀 체크리스트(D10).
  - Acceptance: 문서의 모든 명령이 A2~A4 스크립트 이름·인자와 일치하고 비밀값·실제 쿠키 예시가 없다.
  - 검증: 수동 검토 + `grep -nE "Bearer |SSBP_ADMIN_SESSION=[A-Za-z0-9]" docs/ops/ADMIN_WEB_RELEASE.md` 0건.
- [ ] A7 [사람·운영, 범위 밖 실행] Q2·Q11 승인 시 Dani/EC2 키 보유자가 A6 절차로 적용하고 smoke 결과를 #221·#228에 기록한다. 이 스펙의 구현 완료 조건이 아니다.

**Execution — MR-B `feature/S15P31F104-221-residence-evidence-base` (A와 독립, 약 4~5일)**
- [ ] B1 [backend] `V88__create_residence_evidence_file.sql`(신규) -- Contracts B-3. 병합 직전에 `git ls-tree origin/develop`으로 최고 번호를 다시 확인한다.
  - Acceptance: 빈 DB(V1~V88)와 V87 상태 DB 둘 다에서 Flyway가 성공한다. 기존 `admin_audit_log` 행이 보존되고, `EVIDENCE_VIEWED` insert는 성공하며 `UNKNOWN` insert는 CHECK 위반이다. 상태·사유 CHECK 위반 케이스도 각각 실패한다.
  - 검증: `ResidenceEvidencePostgresTest#V88은_V87_DB에_적용되고_감사_행동값을_넓힌다`, `…#상태_제약을_지킨다`.
- [ ] B2 [backend] 설정·게이트웨이 어댑터(`ResidenceEvidenceProperties`, `ResidenceEvidenceConfiguration`, `ResidenceEvidenceStorage`, `GatewayResidenceEvidenceStorage`).
  - Acceptance: B-17 검증 4종이 기동 실패하고 메시지에 값이 없다. 기본값은 꺼짐이고 bean이 없다. 요청 본문 `fileUsage`는 `RESIDENCE_EVIDENCE`이고 Authorization은 전용 토큰이다(미디어 토큰 아님). I/O B-9 위반 6종은 각각 `RESIDENCE_EVIDENCE_UNAVAILABLE`이다. verify 결과 키가 uploadKey와 같거나 `residence-evidence/` 접두가 아니면 UNAVAILABLE이다. delete 404는 정상(없음)이다. `UploadGrant`·`ViewUrl`의 `toString()`에 URL·키가 없다.
  - 검증: `./gradlew test --tests '*ResidenceEvidencePropertiesTest' --tests '*GatewayResidenceEvidenceStorageTest'`(MockRestServiceServer).
- [ ] B3 [backend] 도메인·저장소·`ResidenceEvidenceFileService`(218 API, Contracts B-5).
  - Acceptance: I/O B-11~B-14. `scheduleRetention`을 두 번 부르면 더 이른 값이 남는다. `DESTROYED` 행은 변하지 않는다. 다른 회원의 `confirmUpload`는 404다. 예약 만료 뒤 confirm은 409다.
  - 검증: `ResidenceEvidencePostgresTest#업로드_예약_확인_보존_취소`.
- [ ] B4 [backend] 열람 API(`AdminResidenceEvidenceController`, `ResidenceEvidenceViewService`, `ResidenceEvidenceAuditRecorder`, `ResidenceEvidenceSuccessCode`, `ErrorCode` 5개, `AdminAuditAction` 2개).
  - Acceptance: I/O B-1~B-9가 상태 코드·code·감사 행 수까지 일치한다. 정상이면 `Cache-Control: no-store`이고 `admin_audit_log`에 (`EVIDENCE_VIEWED`, `RESIDENCE_EVIDENCE_FILE`, fileId, adminId, loginId, IP) 1행이 생긴다. 거부(B-6)는 403이어도 감사 1행이 커밋된다. 게이트웨이 실패 시 `EVIDENCE_VIEWED`는 0행이다.
  - 검증: `./gradlew test --tests '*AdminResidenceEvidenceHttpTest'`(AdminSecurityPolicyTest와 같은 보안 체인 구성), `./gradlew postgresTest --tests '*ResidenceEvidencePostgresTest'`(감사 커밋 확인).
- [ ] B5 [backend] 파기 작업(`ResidenceEvidenceDestructionService`, `ResidenceEvidenceDestructionScheduler`, `@ConditionalOnProperty(destruction.enabled=true)`), 탈퇴 연결(`MemberDataPurgeRepository.deletePersonalData`).
  - Acceptance: I/O B-15·B-16. 기한 도래 행 3개 중 게이트웨이 delete가 1개 실패하면 2개는 `DESTROYED`, 1개는 그대로이고 다음 실행에서 `DESTROYED`가 된다. 버려진 PENDING은 `UPLOAD_ABANDONED`로 정리된다. 두 워커가 같은 행을 동시에 처리하지 않는다(SKIP LOCKED). 실패 로그에 `https://`·`residence-evidence/`가 없다. 탈퇴 파기 뒤 그 회원 행의 `destroy_after <= now`이고 다른 회원 행은 그대로다.
  - 검증: `ResidenceEvidencePostgresTest#파기_작업은_실패_행만_남기고_재시도한다`, `MemberWithdrawalPostgresTest#탈퇴_파기는_거주_증빙_파기를_예약한다`.
- [ ] B6 [backend] 회원 미디어 격리 회귀.
  - Acceptance: I/O B-18. `FileUsage` 값이 4개 그대로다(`FIELD_PHOTO, STT_AUDIO, CHAT_IMAGE, POST_ATTACHMENT`).
  - 검증: `AdminResidenceEvidenceHttpTest#회원_미디어_API는_증빙_용도를_받지_않는다` 또는 기존 MediaController 테스트에 케이스 추가.
- [ ] B7 [infra] `infra/cd/ops/retentioncheck.sh`, `infra/cd/ops/tests/stub_test.sh` -- `RESIDENCE_EVIDENCE_ENABLED`(true/false/ABSENT만 출력), `RESIDENCE_EVIDENCE_STORED`, `RESIDENCE_EVIDENCE_DESTROY_OVERDUE`(`destroy_after <= now() AND destroyed_at IS NULL`), `EVIDENCE_VIEWS_LAST_31D`(월 1회 점검용 건수)를 추가한다. 모두 `count(*)`이고, 테이블이 없으면 `to_regclass` 가드로 `TABLE_ABSENT`를 출력한다.
  - Acceptance: stub 테스트에서 테이블 있음·없음 두 경우 모두 `F104_OPS_RESULT=PASS`이고 값은 정수 또는 `TABLE_ABSENT`다.
  - 검증: `bash infra/cd/ops/tests/stub_test.sh`(기존 실행 방식) 해당 check PASS.
- [ ] B8 [docs] `contracts/residence-evidence-storage-v1.md`(신규, B-4), `docs/API.md`(B-1 절), `docs/privacy/DATA_RETENTION_INVENTORY.md`(2절 행, 5절 208행 "221 구현" → 실제 경로·플래그, 5-4 근거, 4-2 백업 행), `docs/INF-007_OPERATIONS.md` 복원 절 단계 추가(D9).
  - Acceptance: 인벤토리 새 행에 `file:line` 근거, 단계 `후속`, 활성 `off`, 파기 트리거 4종, 처리 주체가 있다. 복원 절에 "덤프 이후 파기된 행은 복원 DB에서 `destroyed_at` NULL로 돌아온다 → 파기 작업이 delete 404를 없음으로 처리하며 다시 `DESTROYED`로 만든다"가 있다.
  - 검증: 수동 검토.

**Acceptance Criteria (통합)**
- Given 운영 구조 fixture에 스니펫이 include된 nginx, when A-1~A-7 요청, then 표의 기대 응답이고 `/ws`·`/apartment-images/`·`/actuator/health` 응답이 include 전과 같다.
- Given 릴리즈 R1 설치 뒤 R2 설치, when `rollback`, then `GET /admin/`이 R1의 index.html(R1 해시 자산 참조)을 돌려주고 nginx reload 기록이 없다.
- Given `VITE_DEV_API_TARGET`이 박힌 dist, when `check`, then `ADMIN_WEB_CHECK_FAILED: forbidden-pattern` 출력, exit≠0, 값 미출력.
- Given `enabled=true`, allowlist=[7], admin 8(REVIEW), when admin 8이 view-url 요청, then 403 `RESIDENCE_EVIDENCE_REVIEWER_REQUIRED`이고 `admin_audit_log`에 `EVIDENCE_VIEW_DENIED` 1행.
- Given admin 7, STORED 파일, 게이트웨이가 `expiresAt=now+301s`를 반환, when 요청, then 503이고 `EVIDENCE_VIEWED` 0행.
- Given admin 7, STORED 파일, 게이트웨이가 `expiresAt=now+300s`를 반환, when 요청, then 200, `Cache-Control: no-store`, `EVIDENCE_VIEWED` 1행.
- Given `scheduleRetention(f, 2026-11-01T00:00Z)`, when 2026-12-01T00:00Z 이후 파기 작업 실행, then f는 `DESTROYED`이고 게이트웨이 delete가 업로드 키·최종 키에 각 1회 호출된다.
- Given 기본 설정(운영과 같음), when 앱 기동, then 증빙 bean·스케줄러가 없고 view-url은 503이다.

## Spec Change Log

- 2026-10-30 초안(spec-planner). baseline `77f740e`. 원격 `origin/develop`은 `ba9d76b`(S15P31F104-188 병합)로 앞서 있으나 migration 최고 V87, infra·admin·media·admin 패키지 변경 없음을 확인했다(`git diff --name-only 77f740e ba9d76b`).

- 2026-10-30 승인. Ask First Q1~Q11 결정 기록. MR 하나로 통합, Q6은 `admin_audit_log` CHECK 교체 대신 별도 열람 기록 테이블(V88 순수 추가)로 변경.

- 2026-10-30 구현 후 리뷰(m8): Contracts B-3의 `admin_audit_log` CHECK 교체와 B-1·AC의 `admin_audit_log` 감사 기록은 확정 결정 Q6에 따라 `residence_evidence_access_log`(V88 CREATE)로 대체됐다. 본문은 승인 당시 그대로 둔다.

## Design Notes

**D0. 조사에서 나온 핵심 사실·위험**
1. **운영 nginx는 저장소 설정이 아니다.** 운영은 `/etc/nginx/sites-available/ssabangpalbang-f104`이고(domainapply.sh:30), INF-003 스크립트가 고쳐 쓴다. 저장소 `ssabangpalbang.conf`는 설치되지 않았고 전역 이름(`upstream ssabangpalbang_backend` 등)이 운영과 충돌할 수 있다(F104_CD_RECOVERY_STATUS.md:218). 그래서 A는 전역 정의 없는 스니펫 + include 한 줄로 설계했다. 운영 `location /`이 모든 경로를 Spring으로 보내므로(같은 문서 :140) `^~ /admin/`이 더 구체적인 접두로 우선한다. `/api/v1/admin/…`은 `/api/`로 시작해서 `/admin/`과 겹치지 않는다. 앱 링크 `pathPrefix`는 `/open/report/`뿐이다(frontend/app.config.ts:274).
2. **같은 출처가 사실상 필수다.** 백엔드에는 CORS 설정이 없다(`cors` grep 0건). `XSRF-TOKEN`은 host-only 쿠키라 다른 서브도메인의 JS가 읽지 못한다. 세션 쿠키 Path=/api/v1/admin은 같은 출처 `/admin/` 페이지의 fetch에 그대로 실린다. 서브도메인을 고르면 CORS·쿠키 Domain·CSRF·인증서 작업이 새로 생긴다(Q1).
3. **증빙을 `FileUsage`에 넣으면 회원 경로가 열린다.** `MediaPrepareRequest.java:10`이 `FileUsage` enum을 바인딩하고, `MediaController.java:40` 업로드와 `:130` `GET /api/v1/media/{fileId}`(소유자에게 다운로드 URL, MediaService.java:47·61)가 있다. 그래서 BM 사진 선례(`GatewayBmPhotoStorage.java:19` purpose 문자열, `:75` 키 접두, 별도 테이블·플래그)처럼 분리했다.
4. **AI 컨테이너가 같은 게이트웨이 토큰을 가진다**(docker-compose.prod.yml:401~402, ai/app/providers/photo_store.py:116~121). purpose만 나누면 AI 프로세스도 증빙 다운로드 URL을 요청할 수 있다. 그래서 전용 토큰을 쓰고, 게이트웨이가 토큰별로 purpose를 허용하도록 계약에 넣었다(B-4).
5. **서명 URL 만료는 게이트웨이가 정한다.** `/media/download-url` 요청에 TTL 인자가 없다(MediaGatewayClient.java:68~77). 백엔드는 `expiresAt`이 5분 이하인지 검사해서 넘으면 거부하는 것만 할 수 있다. 만료 URL 실제 거부(B-10)는 실저장소 E2E에서만 증명된다. 이것은 운영 공개 조건이고 이 MR의 완료 조건이 아니다.
6. **V88의 `DROP CONSTRAINT`는 저장소 게이트에서 걸린다**(flyway_history_gate.py:47~49, V82도 같은 결과). V82는 운영 자동 부트스트랩으로 적용됐으므로(BE-031.md:106) 호스트 컨트롤러 정책은 허용하는 것으로 보인다. 그래도 Dani 확인이 필요하다(Q6).
7. **운영 `location /`은 `X-Real-IP`를 설정하지 않는다**(fixture 근거, 운영 확인 필요). `PublicEndpointRateLimitFilter.clientIp`(:76~81)는 `X-Real-IP`가 없으면 remoteAddr(프록시 IP)를 쓴다. 클라이언트가 보낸 `X-Real-IP`는 그대로 믿는다. 그래서 감사 로그 IP가 위조되거나 모두 프록시 IP가 될 수 있고, 로그인 잠금도 영향을 받는다(Q3).
8. **번들은 `import.meta.env`를 객체째 넘긴다**(kakaoMapsLoader.ts:37·95). 현재는 Rollup이 안 쓰는 속성을 지워서 `VITE_KAKAO_MAP_APP_KEY`만 남는다. 하지만 CI env에 다른 `VITE_*`가 있으면 들어갈 수 있다. 그래서 허용 목록 점검(A-1)을 둔다. 카카오 JS 키는 설계상 공개 키(도메인 제한)라 허용한다.
9. 저장소에는 관리자 웹용 Jenkinsfile이 없다(Dani 소유). 호스트 sim에는 `admin.preview.success` 표식이 있다(fake_host.py:257). 산출물 위치·형식은 A-1 계약으로 맞춘다.
10. 원격 develop이 `ba9d76b`로 앞서 있다. 착수 전에 rebase하고 V 번호를 다시 확인한다.

**D1(Q1) 공개 주소 — 추천: `https://ssabangpalbang.kr/admin/`.** README:7·vite.config.ts:32~33의 기존 의도와 맞는다. D0-2 이유로 백엔드 변경이 0이다. 카카오 콘솔 Web 도메인도 `https://ssabangpalbang.kr`로 안내돼 있다(README:231). 같은 server 블록이 `k15f104.p.ssafy.io`도 받으므로 그 호스트의 `/admin*`은 `308 https://ssabangpalbang.kr$request_uri`로 보낼 것을 추천한다. 세션·카카오 키 도메인을 하나로 유지하려는 것이다. 단, ssabangpalbang.kr 인증서·DNS가 실제로 적용됐는지(INF-003 `domainapply apply` 결과) 먼저 확인해야 한다.

**D2(Q2) 운영 반영 수단 — 추천: runbook 수동 명령(A6) + Dani 실행, 승인은 Dani와 담당자(최태선).** ops 단계(`Invoke-F104Ops -Step adminweb`)는 `domainapply` 수준의 검증·테스트가 필요해서 11/17 일정에 비해 크다. 그래서 Deferred로 둔다. Jenkins 연동은 #228에서 Dani가 A-1 계약대로 한다.

**D3(Q3) — 추천: 포함.** 스니펫에 `/api/v1/admin/` 프록시 블록을 넣어 `X-Real-IP`를 `$remote_addr`로 덮어쓴다. 운영 사이트 파일이 이미 같은 헤더를 설정한다면 생략한다(A6 절차의 적용 전 확인 항목: `sudo nginx -T | grep -n "X-Real-IP"`). 앱 `/api/` 전체 보강은 범위 밖(Deferred)이다.

**D4(Q4) 저장소 — 추천: 기존 게이트웨이 + 새 purpose + `residence-evidence/` prefix + 전용 토큰 + SSE-KMS 전용 키, 해당 prefix 버전 관리 이전 버전 1일 내 만료.** 별도 버킷이 격리는 더 강하지만 게이트웨이 담당자 작업이 더 크다. 게이트웨이 소스는 저장소 밖이고(deferred-work.md:36~39), 담당자도 문서에 "게이트웨이 담당"으로만 나온다. 담당자와 11/17 전 가능 여부를 먼저 확인한다. 불가능하면 B는 mock 계약 테스트까지만 하고 운영에서는 비활성으로 두며, 완료 기록에 "실저장소 미검증"을 적는다(BM INF-008 선례).

**D5(Q5) 서명 URL — PM-010:39 확정 5분.** 설정 상한도 5분으로 막는다. 묻는 것은 게이트웨이가 300초 이하로 발급할 수 있는지뿐이다.

**D6(Q6) 열람 로그 — 추천: `admin_audit_log` 재사용.** PM-010:44·48~49가 같은 "관리자 접근 기록"으로 묶고 1년·월 1회 점검을 적용한다. 대안인 별도 테이블은 게이트 문제가 없지만 보존·점검 대상이 둘로 나뉜다. 1년 정리 작업은 Deferred다. 현재 가장 오래된 행이 2026-10월이라 2027-10 전에는 지울 대상이 없다. PM-010:46도 1년을 "보관 하한"으로 적고 있다. 월 1회 점검은 B7 `EVIDENCE_VIEWS_LAST_31D` 건수와 A6/B8 문서의 읽기 전용 SQL(관리자별 건수)로 지원한다.

**D7(Q7) 지정 관리자 — 추천: 설정 allowlist `reviewer-admin-ids`.** 마이그레이션·관리자 웹 권한 목록(admin/src/auth/types.ts:5, V48 CHECK) 변경이 없다. 비어 있으면 아무도 열람하지 못한다(fail-closed). 단점은 지정 변경에 재기동이 필요하고 변경 이력이 배포 기록에만 남는다는 점이다. 218이 화면에서 지정을 관리해야 하면 그때 권한·테이블로 옮긴다.

**D8(Q8) — 추천: 허용.** 경로 규칙(AdminSecurityConfiguration.java:30~33 주석) "권한은 경로로 정한다"를 유지한다. REVIEW가 없는 관리자는 증빙 메타데이터에도 닿지 못한다. PM-010:99 "열람 권한 없는 관리자"는 REVIEW 보유·미지정 관리자로 해석해서 B-6에서 기록한다.

**D9 백업·복구·삭제 검증.** DB 덤프에는 `residence_evidence_file` 메타데이터만 있다. 원본은 저장소 수명주기를 따른다(PM-010 #10). 복원 뒤에는 (1) `retentioncheck`의 `RESIDENCE_EVIDENCE_DESTROY_OVERDUE`를 기록하고 (2) 파기 작업 한 주기가 지나면 0인지 확인하며 (3) 덤프 이후 파기된 행은 delete 404를 없음으로 처리해 다시 `DESTROYED`가 된다. 덤프 이후 생긴 증빙 행은 복원 DB에 없어서 저장소 고아 객체가 될 수 있으므로, 게이트웨이 담당이 prefix 목록과 DB 키를 대조하는 절차를 둔다(운영 공개 조건, Deferred). 유출 방지: 원본은 공개 백업·CDN·nginx를 거치지 않고, nginx 접근 로그에는 쿼리가 남지 않는다(`ssabang_safe`는 `$uri`만, ssabangpalbang.conf:6~9). 운영 사이트 로그 형식은 확인이 필요하다.

**D10(Q10) 212 회귀 체크리스트(박효정과 함께, 운영 또는 리허설 주소).** `/admin` 슬래시 리다이렉트, 로그인 → 홈, 권한별 메뉴·403 화면, 깊은 경로 새로고침, 뒤로가기(bfcache), 세션 만료(idle 30분 대신 테스트 계정·짧은 env 설정 검토) 뒤 401 처리, 로그아웃 뒤 캐시 비움, 직접 URL로 권한 밖 화면 진입, 카카오 지도 등록 화면(키 있으면), 이미지(로고·favicon) 경로를 확인한다. 결과는 #221에 표로 남긴다(스크린샷에 실명·실데이터 금지).

**D11(Q9) 형식·크기 — 추천: JPEG/PNG, 10MiB 이하.** PDF는 미리보기·악성 콘텐츠 처리 부담이 있다. 218 합의 전까지는 설정값으로 둔다.

## Verification

**Commands:**
- `docker run --rm -v "$PWD/infra/nginx:/work:ro" alpine:3 sh /work/tests/install-admin-web.test.sh` -- 모든 줄 `PASS`, 마지막 `INSTALL_ADMIN_WEB_TEST=PASS`.
- `docker run --rm -v "$PWD:/repo:ro" nginx:stable sh /repo/infra/nginx/tests/admin-web-nginx.test.sh` -- `ADMIN_WEB_NGINX_TEST=PASS`, `ADMIN_WEB_SMOKE=PASS`.
- `cd admin && npm ci && npm run build && sh ../infra/nginx/install-admin-web.sh check --dist dist` (Linux 컨테이너 안) -- `ADMIN_WEB_RESULT=PASS`. 사용자 미커밋 admin/ 변경이 섞이지 않게 깨끗한 worktree에서 실행한다.
- `cd backend && ./gradlew test --tests '*AdminSecurityPolicyTest' --tests '*ResidenceEvidence*' --tests '*AdminResidenceEvidenceHttpTest'` -- 모두 성공.
- `cd backend && ./gradlew postgresTest --tests '*ResidenceEvidencePostgresTest' --tests '*MemberWithdrawalPostgresTest'` -- 모두 성공(로컬 Docker 필요).
- `python -I infra/cd/flyway_history_gate.py --history <V87까지 이력 TSV> --migrations backend/src/main/resources/db/migration` -- 결과를 기록한다. `DROP CONSTRAINT` 줄이 V82와 같은 방식으로 표시되는 것이 예상 결과이며, Q6 답에 따라 판단한다.
- `bash infra/cd/ops/tests/stub_test.sh` -- 새 retentioncheck 케이스 PASS.
- `cd backend && ./gradlew test` -- 기존 전체 테스트 회귀 없음.

**Manual checks (if no CLI):**
- 리허설: Dani가 비공개 경로(또는 로컬 컨테이너)에서 A6 절차를 그대로 실행하고 `admin-web-smoke.sh` 결과를 #221에 붙인다.
- 같은 출처 세션: 리허설 주소에서 로그인 → DevTools Application 탭에서 `SSBP_ADMIN_SESSION`(HttpOnly, Secure, Strict, Path=/api/v1/admin), `XSRF-TOKEN`(Path=/)을 확인하고, 변경 요청 1건(로그아웃)이 200인지 본다. 쿠키 값은 기록하지 않는다.
- 증빙(B): 운영에서는 켜지 않는다. 실저장소 E2E(B-10 포함)는 Q4 결정 뒤 비운영 버킷과 합성 PNG로만 하고, 결과는 "운영 공개 조건"으로 따로 기록한다.

## Deferred

- `Invoke-F104Ops -Step adminweb`(plan/apply/rollback, CD lock, 자동 복원) ops 단계 -- D2.
- `admin/README.md:378~398` 배포 절을 `docs/ops/ADMIN_WEB_RELEASE.md` 링크로 바꾸고 `alias` 예시를 제거한다(사용자 admin/ 미커밋 작업 정리 뒤).
- 관리자 웹 CSP 강화(`script-src`/`img-src`/`connect-src` 허용 목록: fonts.googleapis.com·fonts.gstatic.com, dapi.kakao.com·*.daumcdn.net·*.kakaocdn.net, tile.openstreetmap.org, 218 이후 증빙 저장소 호스트). 212 회귀 뒤 Report-Only로 시작한다.
- HSTS 헤더, 운영 `/api/` 전체의 `X-Real-IP` 덮어쓰기(D3은 관리자 API만).
- `admin_audit_log` 1년 정리 작업(PM-010 #6, 인벤토리 G9) -- 2027-10 전 구현.
- 덤프 이후 생긴 증빙의 저장소 고아 객체 대조 절차(게이트웨이 prefix 목록 ↔ DB) -- D9.
- 증빙 원본의 EXIF·메타데이터 제거, 서버 자동 가림(OCR) -- PM-010:92 범위 밖.
- 218: 제출·심사 상태기계, 앱 REST, 동의·알림, 증빙 열람 관리자 화면(FE-039), 지정 관리자 화면 관리 -- D7.
- 원격 develop `ba9d76b` rebase 뒤 V 번호 재확인 -- B1에서 처리.
