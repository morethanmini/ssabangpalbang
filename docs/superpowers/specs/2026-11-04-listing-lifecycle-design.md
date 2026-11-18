# BE-052 관리자 매물 운영 생명주기

## 의도와 범위
S15P31F104-191 / 박재명 / 5SP. 선행 BE-050·043·071 Done. 기존 격리 트리에서 develop da452f8 기반 브랜치 codex/S15P31F104-191-listing-lifecycle, 착수 e758f3c 푸시 후 In Progress 확인. 기존 자율 실행/직접 구현+마지막 독립 리뷰 합의에 따라 구현한다. 운영 공개·자동 과금·주기/가격 정책 확정·관리자 FE는 추가하지 않는다.

## 접근
기존 검수 enum에 운영 상태를 합치면 이미 적용한 CHECK 제약 교체와 기존 클라이언트 상태 해석 변경이 필요하다. 내용 JSON에 섞으면 상세 버전/승인 근거가 운영 조치만으로 뒤섞인다. 선택한 구현자 안은 별도 typed lifecycle JSONB(가산 컬럼)이며 기존 검수 status와 조합해 effectiveState/노출 적격성을 판정한다. 기존 migration은 수정하지 않고 V100 신규만 사용(11/4 develop 최대99, 열려 있는 MR4건에 migration 추가 없음 확인; 외부 게시 전 재확인).

## 모델과 정책 경계
`ListingLifecycle(state,confirmationDueAt,expiresAt,lastConfirmedAt,evidenceReference,lastAction,confirmationPending)`. state=AVAILABLE/NEEDS_CONFIRMATION/COMPLETED/EXPIRED, 레거시 `{}`/null은 AVAILABLE·기한 없음으로 정규화. 명시적 확인 요청은 confirmationPending=true로 별도 보존하며 삭제/거래완료/만료/복구로 해제하지 않는다. state=NEEDS_CONFIRMATION인 과거 JSON도 pending=true로 정규화한다. 기존 confirmedOn은 제공 자료의 확인일, lastConfirmedAt은 재확인 처리 서버 시각이다. 기한은 UTC Instant, 확인일은 KST LocalDate. 며칠/몇 주의 주기를 자동 계산하거나 기존 매물의 기한을 임의 생성하지 않는다.

기한이 있으면 now>=expiresAt 또는 now>=confirmationDueAt 경계부터 비노출. 명시적인 확인 요청은 안전하게 즉시 비노출하며 확인 전 재검수 제출을 금지한다. 실제 자동 주기·유예기간·단가·이의제기 기간은 미정 유지. 기한을 안 준 레거시 자료를 임의 만료시키지 않는다.

## API와 상태
BM 쿠키/현재 ACTIVE 계정·BM 권한/쓰기 CSRF를 그대로 사용한다. 앱 JWT와 다른 관리자 권한은 거절한다. `POST /api/v1/admin/bm/listings/{id}/lifecycle`:
`{version,action,confirmationDueAt?,expiresAt?,confirmedOn?,evidenceReference?,reason}`.

- SET_DEADLINES: 미래 기한을 적어도 하나 명시, 생략한 기존 기한 보존. 승인 해제/DRAFT. 자동 연장 없음.
- REQUEST_CONFIRMATION: 미래 confirmationDueAt 필수. NEEDS_CONFIRMATION·DRAFT/승인 해제·즉시 비노출.
- RECONFIRM: 미래가 아니고 기존 자료 확인일보다 이전이 아닌 confirmedOn과 증빙 참조 필수(같은 날 재확인 허용). 오래된 자료로 재확인한 것처럼 처리하지 않는다. 서버 lastConfirmedAt 기록, 상세 확인일 갱신/detailsRevision 증가/DRAFT/승인 해제. 새 confirmationDueAt이 없으면 처리 완료한 확인 요청을 해제하며 새 주기를 추정하지 않는다. expiresAt 생략 시 기존 값 보존, 이미 지난 만료일이면 미래 expiresAt을 명시해야 한다. 명시적 COMPLETED/EXPIRED는 RESTORE 먼저 필요.
- COMPLETE/EXPIRE: 거래완료는 증빙 참조 필수, 만료는 사유 필수. 각각 lifecycle terminal state + 기존 SUSPENDED. 내용 수정·직접 검수로 terminal state를 우회하지 못한다.
- SUSPEND: 기존 SUSPENDED와 같은 차단, 사유/버전 기록. 중복 상태 조치는409.
- RESTORE: 논리 삭제/중지/명시적 거래완료·만료만 허용, 증빙 참조 필수. 동일 id/원본 번호·과거 이력 보존, 삭제 표지만 해제, 미완료 확인 요청이 있으면 NEEDS_CONFIRMATION(없으면 AVAILABLE)/DRAFT/승인 해제. confirmationPending은 RECONFIRM만 해제한다. 기존 기한은 보존하므로 지난 기한을 고치지 않으면 여전히 비노출. parent가 삭제/부적격이면 복구 거절, 단순 비활성은 초안 복구만 가능하고 제출/승인은 기존 적격성 검증 적용.

행위별로 쓰이지 않는 기한/확인일/증빙 입력은 거절한다. 사유1~500자·증빙1~100자 opaque token, 버전 충돌409. 완료/중지/삭제 상태에서 SET_DEADLINES만으로 복구하지 못한다.

관리자 목록 `includeDeleted=false` 기본, BM 관리자 명시 true에서만 삭제 자료를 보며 기존 필터/페이징 snapshot 보존. 응답에 lifecycle/effectiveState/deletedAt 추가. 공개 응답에는 내부 증빙/운영 메타데이터를 넣지 않고 validUntil만 사무소/매물/확인 기한의 최솟값으로 축소한다. 지도·목록·찜에는 매물을 새로 노출하지 않는다.

## 정합성과 감사
잠금 순서 admin→BM grant→business→office→listing 유지. 외부 I/O를 잠금 트랜잭션 안에 넣지 않는다. 감사 저장 실패는 조치 전체 rollback. 감사의 기존 action CHECK/상태 CHECK는 변경하지 않는다. 운영 명령은 기존 STATUS, RECONFIRM은 기존 UPDATE로 기록하고 snapshot.lifecycle.lastAction으로 정확한 명령을 식별한다. RECONFIRM은 상세 버전이 증가하므로 기존 UPDATE 유일 인덱스/버전 조회를 그대로 사용한다. 기존 문의/성과/원장/원본 매물번호는 삭제하거나 재작성하지 않는다. 모든 앱 상세/단지별 목록/사진·새 문의는 공통 readiness를 사용하고 사진 I/O 후 새 snapshot 검증을 유지한다. no-store와 서버 재조회 유지, 클라이언트가 이미 표시한 화면의 강제 회수까지 보장하지 않는다. 롤백/혼합 버전 배포 시 이전 reader가 새 시간 기한을 모르므로 노출 gate를 꺼야 한다.

## 완료 검증
순수 경계·명령 검증 RED→GREEN, 실제 PG/Flyway/BM 로그인·CSRF HTTP 정상/권한/기한 정각·거래완료·중지·재확인·복구/삭제/동시 버전·감사 실패·과거 문의 보존/사진 I/O 중 변경을 검증한다. 기존 매물/신고/문의 회귀와 전체 backend test/bootJar, Flyway 가드, 마지막 독립 리뷰를 수행한다. API/ERD/요구사항/QA 기록 갱신. 추가 정책 값과 실광고 활성화는 개발 완료와 구분한다.
