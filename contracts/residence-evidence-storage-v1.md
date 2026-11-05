# RESIDENCE_EVIDENCE storage contract v1 (미배포·미검증, S15P31F104-221)

거주 증빙 원본(218 제출)을 저장하는 비공개 저장소 계약이다. 기존 미디어 게이트웨이(Lambda, 저장소 밖)의 인증된 HTTP
엔드포인트 4개를 **fileUsage=`RESIDENCE_EVIDENCE`** 와 **전용 Bearer 토큰** 으로 재사용한다(스펙 Q4). 게이트웨이 쪽 구현·설정은
이 저장소 밖이라 담당자(Dani)에게 아래 "요청 항목"으로 요청하고, 백엔드는 가짜 게이트웨이로만 검증했다.

- 백엔드 어댑터: `backend/src/main/java/com/ssafy/ssabangpalbang/residenceevidence/gateway/GatewayResidenceEvidenceStorage.java`
- 설정: `backend/src/main/resources/application.yaml`의 `ssabangpalbang.residence-evidence.*`(기능 스위치 기본 false)
- 선례: [bm-ad-image-storage-v1.md](bm-ad-image-storage-v1.md)(BM_AD_IMAGE)
- 보존·파기 정본: [DATA_RETENTION_INVENTORY.md](../docs/privacy/DATA_RETENTION_INVENTORY.md) 5-4절

## 격리 원칙

- 이 purpose는 회원 업로드 API(`/api/v1/media/**`, `FileUsage`)로 열리지 않는다. 회원이 증빙을 다시 내려받는 경로는 없다
  (PM-010 "제출 뒤 원본 재열람 없음"). 백엔드는 키·메타데이터만 다루고 원본 바이트를 읽거나 저장하지 않는다.
- 객체 키는 `residence-evidence/`로 시작한다. 공개 ACL·CDN·리다이렉트 없음. 다른 purpose로 이 키에 접근할 수 없어야 한다.
- 모르는 purpose는 실패해야 한다(회원·스터디 미디어로 fallback 금지).
- 전용 토큰만 이 purpose를 쓸 수 있다. `MEDIA_GATEWAY_INTERNAL_TOKEN`(AI 컨테이너에도 있음)으로 이 purpose를 요청하면 **403**이어야
  한다. 전용 토큰은 AI 컨테이너에 주입하지 않는다.

## 엔드포인트 (요청·응답은 백엔드 어댑터 기준)

| 엔드포인트 | 요청 본문 | 응답에서 백엔드가 요구하는 것 |
| --- | --- | --- |
| `POST /media/upload-url` | `fileUsage`, `contentType`, `sizeBytes` | `fileUsage=RESIDENCE_EVIDENCE`, `uploadKey`(또는 `s3Key`, `residence-evidence/` 접두, 500자 이하, `..`·제어문자 없음), HTTPS `uploadUrl`(허용 호스트, 443), `method=PUT`, `expectedSizeBytes`=요청 크기, `requiredHeaders`(아래 허용 이름만, `Content-Type` 필수이고 요청 형식과 같음, 8개 이하), `now < expiresAt <= now + 15분` |
| `POST /media/upload/verify` | `fileUsage`, `uploadKey`, `s3Key`(=uploadKey), `expectedContentType`, `expectedSizeBytes` | `fileUsage` 일치, `verified=true`, 같은 `contentType`·`sizeBytes`, 비어 있지 않은 `etag`(200자 이하), **uploadKey와 다른 불변 최종 키** `s3Key`(`residence-evidence/` 접두). 같은 uploadKey는 멱등(같은 최종 키) |
| `POST /media/download-url` | `fileUsage`, `s3Key` | `fileUsage` 일치, 같은 `s3Key`, HTTPS `downloadUrl`(허용 호스트), `now < expiresAt <= now + 300초` |
| `POST /media/delete` | `fileUsage`, `s3Key` | `fileUsage` 일치, 같은 `s3Key`, `deleted=true`. 멱등. **404는 "없음"으로 보고 성공 처리**(덤프 복원 뒤 재파기 포함) |

응답 필드 요약(백엔드가 읽고 검증하는 것만, 그 밖의 필드는 무시):

```
upload-url    { fileUsage, uploadKey | s3Key, uploadUrl, method = "PUT", requiredHeaders, expectedSizeBytes, expiresAt }
upload/verify { verified = true, fileUsage, s3Key (≠ uploadKey), contentType, sizeBytes, etag (1~200자) }
download-url  { fileUsage, s3Key, downloadUrl, expiresAt }
delete        { fileUsage, s3Key, deleted = true }  또는 HTTP 404(없음)
```

업로드 키와 최종 키 모두 `residence-evidence/`로 시작해야 한다. 서명 URL은 HTTPS, 포트 없음 또는 443, 사용자 정보·fragment 없음,
IP 리터럴이 아닌 `RESIDENCE_EVIDENCE_STORAGE_HOSTS` 안의 호스트여야 한다.

- `requiredHeaders` 허용 이름: `Content-Type`, `Content-MD5`, `x-amz-checksum-*`, `x-amz-server-side-encryption*`. 그 밖의 이름,
  중복 이름, 줄바꿈이 든 값은 거부한다.
- 위 조건 중 하나라도 어기면 백엔드는 대체 동작 없이 `RESIDENCE_EVIDENCE_UNAVAILABLE`(503)로 거부한다. 로그에는 위반 규칙 이름
  (`purpose-mismatch`, `key-invalid`, `storage-url`, `expires-too-long`, `final-key-equals-upload-key` 등)과 HTTP 상태만 남긴다.
- 형식·크기: JPEG/PNG, 10MiB 이하(잠정 Q9, 218 이상민과 합의하면 설정값만 바꾼다).

## 파기와 버전

- 파기 작업(`ResidenceEvidenceDestructionService`)은 기한이 지난 행마다 업로드 키, 최종 키 순으로 delete를 부른다. 실패한 행은 다음
  주기(10분)에 다시 한다.
- delete는 이름이 지정된 객체만 지운다. **버전 관리 버킷이면 이전 버전까지 지우거나, `residence-evidence/` prefix에
  NoncurrentVersionExpiration 수명주기(1일 추천)를 둔다.** 복제 버킷이 있으면 복제본에도 같은 규칙을 둔다.
- 업로드만 하고 확인하지 않은 임시 객체도 같은 경로로 지운다(예약 만료 +24시간, `UPLOAD_ABANDONED`).
- 알려진 제약 1(고아 객체): `confirmUpload` 중 verify가 성공해 최종 객체가 생겼는데 DB에 최종 키를 쓰기 전에 앱이 죽으면, 그 행은
  `PENDING`으로 남아 업로드 방치로 파기되지만 파기 작업은 **업로드 키만** 지운다(최종 키를 모름). 최종 객체는 저장소에 고아로
  남는다. 덤프 복원 뒤 생기는 고아와 같이 prefix 목록 ↔ DB 키 대조로 정리한다(요청 항목 11, Deferred, 운영 공개 조건).
- 알려진 제약 2(끄면 파기도 멈춤): 파기 스케줄러는 `enabled`와 `destruction.enabled`가 **둘 다** true일 때만 생기고, 어댑터도
  `enabled=false`면 모든 호출을 503으로 막는다. 기능을 켰다가 끄면 `destruction.enabled`를 true로 둬도 파기가 멈춘다. 끄는 절차는
  [INF-007_OPERATIONS.md](../docs/INF-007_OPERATIONS.md) "Residence evidence" 절.
- 알려진 제약 3(확인·파기 경합 고아): `confirmUpload`의 verify와 파기 작업이 겹쳐 행이 먼저 `DESTROYED`가 되면, 백엔드는 방금 생긴
  최종 객체를 바로 지운다(`ResidenceEvidenceFileService.deleteQuietly`). 이 delete가 실패하면(게이트웨이 장애 등) 최종 키는 DB 어디에도
  없으므로 다시 시도되지 않고 저장소에 고아로 남는다. 로그에는 fileId와 예외 클래스만 남는다. 제약 1과 같은 prefix 대조로 정리한다.

## 218이 지킬 호출 순서 (`ResidenceEvidenceFileService`, 스펙 Contracts B-5)

- `reserveUpload` → 앱이 서명 PUT → `confirmUpload`(멱등) → 심사 확정 때 `scheduleRetention(fileId, decidedAt)`.
- **보존 확정(`scheduleRetention`)은 업로드 확인(`STORED`) 뒤에만 부른다.** `PENDING` 행에 부르면 `IllegalStateException`으로
  트랜잭션이 롤백된다(REST 경로가 아니라 218 코드의 호출 순서 규칙). `DESTROYED` 행은 변화 없음, 없는 ID는 404
  `RESIDENCE_EVIDENCE_NOT_FOUND`.
- 취소는 `destroySoon(fileId, CANCELED)`. 파기 시각은 앞당기기만 하고, 시각을 더 이르게 만든 트리거로 사유를 바꾼다.
- 기능이 꺼져 있으면 모든 메서드가 `RESIDENCE_EVIDENCE_UNAVAILABLE`(503).

## 게이트웨이 담당(Dani)에게 요청할 항목

| # | 항목 | 요청 값 | 상태 |
| --- | --- | --- | --- |
| 1 | 전용 purpose | `RESIDENCE_EVIDENCE`. 모르는 purpose는 실패 | 미확인 |
| 2 | 전용 prefix | `residence-evidence/`. 다른 purpose에서 접근 불가 | 미확인 |
| 3 | 전용 토큰 | 이 purpose 전용 Bearer 토큰 1개. 토큰별 허용 purpose를 두고, 미디어 토큰으로는 403. 값은 운영 env `RESIDENCE_EVIDENCE_GATEWAY_TOKEN`으로만 전달(문서·Jira·채팅 금지) | 미확인 |
| 4 | 서버측 암호화 | SSE-KMS 전용 키(추천). 불가하면 SSE-S3와 이유 기록 | 미확인 |
| 5 | 열람 URL 만료 | download URL `expiresAt <= now + 300초`(PM-010 5분). `ResponseContentDisposition=inline`, 응답 `Cache-Control: no-store` 권장 | 미확인 |
| 6 | 업로드 URL 만료 | upload URL `expiresAt <= now + 15분` | 미확인 |
| 7 | 버전·복제 | 버전 관리·복제 여부 회신. 버전 관리면 이전 버전 만료 규칙(위 "파기와 버전") | 미확인 |
| 8 | verify 멱등·불변 최종 키 | 같은 uploadKey 재검증 시 같은 최종 키, 원래 PUT URL로 최종 객체를 덮어쓸 수 없음 | 미확인 |
| 9 | 저장소 호스트 | 서명 URL 호스트 목록(`RESIDENCE_EVIDENCE_STORAGE_HOSTS`, 쉼표 구분) | 미확인 |
| 10 | 로그 | 게이트웨이·S3 접근 로그에 서명 URL 쿼리를 남기지 않음 | 미확인 |
| 11 | 고아 객체 대조 | prefix 목록 ↔ DB 키 대조 방법. 대상: 덤프 복원 뒤 생긴 객체, 알려진 제약 1·3의 최종 객체(운영 공개 조건, Deferred) | 미확인 |

관리자 웹이 증빙을 `<img>`로 표시하면 CORS가 필요 없다. `fetch`로 읽게 되면 218/FE-039에서 허용 출처(`https://ssabangpalbang.kr`)를
따로 요청한다.

## 설정 (값 없음, env 이름만)

```yaml
ssabangpalbang:
  residence-evidence:
    enabled: ${SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED:false}
    gateway:
      base-url: ${RESIDENCE_EVIDENCE_GATEWAY_BASE_URL:}
      token: ${RESIDENCE_EVIDENCE_GATEWAY_TOKEN:}
    storage-hosts: ${RESIDENCE_EVIDENCE_STORAGE_HOSTS:}
    reviewer-admin-ids: ${SSABANGPALBANG_RESIDENCE_EVIDENCE_REVIEWER_ADMIN_IDS:}
    view-url-max-ttl: 5m            # PM-010:39, 5분 초과 설정은 기동 실패
    destruction:
      enabled: ${SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED:false}
```

- `enabled=true`인데 base-url·token·storage-hosts가 비었거나, 토큰이 미디어 토큰과 같거나, `destruction.enabled=false`면 앱이
  기동하지 않는다(메시지에 값 없음).
- 운영 `docker-compose.prod.yml`에는 키를 넣지 않는다(코드 기본값 false). Compose를 바꾸면 CD `deploy`가 설정 drift로 멈춘다.
  운영 상태는 `Invoke-F104Ops -Step retentioncheck`의 `RESIDENCE_EVIDENCE_ENABLED`(true/false/ABSENT)로 확인한다.

## 현재 근거와 운영 공개 조건

- 근거: 백엔드 단위·HTTP 테스트(MockRestServiceServer 가짜 게이트웨이)와 로컬 PostgreSQL 테스트뿐이다. 실제 게이트웨이·S3, 만료된
  서명 URL의 403(스펙 I/O B-10), SSE-KMS, 버전 만료는 검증하지 않았다. F104 운영에 켜지 않았다.
- 운영 공개 조건(이 문서 범위 밖, 218과 함께): 위 요청 항목 1~10 회신, 비운영 버킷과 합성 PNG로 실저장소 E2E(업로드·확인·열람 URL
  5분 만료 403·파기 404), 개인정보처리방침·증빙 동의 화면(124·219·220) 반영, 지정 관리자(`reviewer-admin-ids`) 결정.
- 서명 URL·업로드 URL·요청 헤더 값·객체 키·토큰은 로그·Jira·문서에 남기지 않는다.
