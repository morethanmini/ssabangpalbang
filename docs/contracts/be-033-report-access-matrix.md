# BE-033 리포트 열람 권한표

- Jira: S15P31F104-146 [BE-033] 기존 리포트 공개 정책·권한 API 정합성 (담당 이상민)
- 정책: S15P31F104-33 [PM-001] 권한표·D1~D7 (2026-10-22 승인)
- 선행: [BE-013 기존 리포트·자동 게시물 공개 연동](./be-013-existing-report-publication.md), BE-011 공개본, BE-012 철회, BE-027 운영자 숨김
- 기준 코드: develop `c8a11096` + 이 브랜치 (2026-11-06)

## 1. 원칙 (PM-001)

- 완료 리포트의 요약·분석은 **활성 로그인 회원 누구나** 본다. 무료이고 찜·직접 ID 조회가 따로 열람권을 주지 않는다.
- 원본 근거(메모·STT·현장 사진·녹음)는 **그 리포트 임장의 실제 참여자**만 본다. 스터디 가입만으로는 열리지 않는다.
- 신규 공개본(`report_publication`)은 `PUBLISHED`이고 운영자 숨김(`hidden_at`)이 없을 때만 공개 경로에 나온다.
- 스터디가 삭제(`deleted_at`)·취소(`status=CANCELED`)된 리포트는 모든 경로에서 빠진다.
- 공개본 철회·숨김은 공개본만 막는다. 기존 요약·자동 게시글·RAG는 그대로다(D4, BE-013 §4).

## 2. 권한표

역할: 미로그인, 탈퇴 회원, 다른 회원(스터디와 무관한 활성 회원), 가입만(스터디 `ACTIVE` 멤버지만 임장 미참여), 참여자(임장 `field_participant`).

| 경로 | 미로그인 | 탈퇴 회원 | 다른 회원·가입만 | 참여자 | 스터디 취소·삭제 |
|---|---|---|---|---|---|
| `GET /apartments/{id}/reports` 목록·건수 | 401 | 403 | 보임 | 보임 | 빠짐 |
| `GET /reports/{id}` 상세 | 401 | 403 | 200, `viewer.canViewEvidenceList=false` | 200, 근거 권한 true | 403 `REPORT_ACCESS_DENIED` |
| 목록 `publicationId`·상세 `publication` | - | - | 살아 있는 공개본만, 철회·숨김이면 null | 같음 | - |
| `GET /reports/{id}/evidences` 원본 근거 | 401 | 403 | 403 `REPORT_EVIDENCE_ACCESS_DENIED` (찜해도 같음) | 200 | 404 `REPORT_NOT_FOUND` |
| `GET /media/{fileId}` 현장 원본(`FIELD_PHOTO`·`STT_AUDIO`) | 401 | 403 | 403 `MEDIA_FORBIDDEN` | 200 (스터디장도 200) | 스터디 삭제면 404 |
| `GET /members/{id}?section=REPORTS` 프로필 | 401 | 403 | 보임 | 보임 | 빠짐 |
| `GET /members/me/reports`·`/members/me` 건수 | 401 | 403 | 내 스터디 리포트만 | 같음 | 빠짐 |
| `PUT /reports/{id}/favorite` / 찜 목록 | 401 | 403 | 찜 가능 / 보임 | 같음 | 403 `REPORT_FAVORITE_ACCESS_DENIED` / 빠짐 |
| `GET /report-publications/{id}` 공개본 | 401 | 403 | 200, 철회·숨김이면 404 | 같음 | 404 `REPORT_NOT_FOUND` |
| `GET /apartments/{id}/reports/cumulative` 누적 | 401 | 403 | 포함 | 포함 | 빠짐 |
| 챗봇 출처·공개 사진 | 401 | 403 | 상세와 같은 기준, 사진은 살아 있는 공개본만 | 같음 | 빠짐 |
| 커뮤니티 자동 게시글 | 401 | 403 | 보임(공개본 철회와 무관) | 같음 | 빠짐 |
| `GET /report/{id}` 공유 안내 페이지 | 본문 없는 안내만 | 같음 | 같음 | 같음 | 같음 |

- 탈퇴 회원은 인증 필터(`WithdrawnMemberAccessFilter`)가 `403 AUTH_MEMBER_WITHDRAWN`으로 먼저 막는다.
- 단지 상세·지도·찜 단지의 리포트 건수는 단지 목록과 같은 쿼리(`countByApartmentId`)다. 홈 API에는 리포트 데이터가 없고, 리포트 응답 캐시는 없다.

## 3. 칸별 테스트

| 확인 내용 | 테스트 |
|---|---|
| 미로그인 401, 탈퇴 회원 403 (위 표의 조회 경로 전부 + 찜) | `Be033ReportAccessMatrixPostgresTest` |
| 단지 목록에 보이는 리포트 = 직접 ID로 열리는 리포트 = 누적 리포트 출처, 취소·삭제 403 | 같음 |
| 공개본 살아 있음·철회·숨김·취소별 목록 `publicationId`, 상세 `publication`, 공개본 조회 | 같음 |
| 요약은 누구나, 근거는 참여자만, 찜해도 근거 403, 취소 스터디 근거 404 | 같음 |
| 현장 원본 파일은 참여자·스터디장만, 가입만 한 멤버 403, 채팅 이미지는 그대로 | 같음 |
| 프로필·내 리포트·내 건수·찜 목록에서 취소·삭제 스터디 리포트 제외, 찜 등록 403 | 같음 |
| 챗봇 출처 = 상세 열람 기준 | `ChatbotSourceReportAccessPostgresTest` |
| 챗봇 공개 사진은 살아 있는 공개본만, 철회·숨김이면 빠짐 | `ReportPublicationPostgresTest` |
| 자동 게시글은 스터디 취소·삭제 때 목록·상세·댓글에서 빠짐 | `AutoReportPostVisibilityPostgresTest` |
| 공개본 생성·철회·재공개 뒤에도 자동 게시글·RAG 그대로 (D4) | `ReportPublicationPostgresTest` |
| 공유 안내 페이지는 미로그인도 열리고 본문이 없음 | `ReportShareLandingControllerTest` |
| 현장 기록 원본(`/studies/{id}/field-visit/records`) 역할표 | `Be033AuthorizationRestAssuredTest` |

`Be033ReportAccessMatrixPostgresTest`는 실제 HTTP·인증 필터·PostgreSQL로 부른다(`sh gradlew postgresTest`).

## 4. 이번에 고친 것

- `GET /members/me/reports`와 `GET /members/me`의 `summary.reportCount`가 취소된 스터디 리포트를 포함했다. 목록에 나오는데 눌러 보면 403이었다. 취소 스터디를 뺐다.
- `GET /media/{fileId}`가 스터디 `ACTIVE` 멤버면 임장에 안 간 사람에게도 현장 사진·녹음 원본 URL을 줬다. 현장 기록 조회(`FieldVisitAccessService.readRecordStatus`)와 같은 기준으로 맞췄다. 앱은 이 GET을 쓰지 않고 현장 기록·근거 API가 URL을 따로 준다.

## 5. 알고 두는 차이 (이번에 안 바꿈)

- `study.canceled_at`만 보는 곳과 `status`만 보는 곳이 섞여 있다. 취소는 항상 둘을 같이 바꿔서(`Study.cancel`) 지금 결과는 같다.
- `GET /reports/{id}/status`는 스터디가 취소·삭제된 DONE 리포트에도 상태·시각을 준다. 본문은 없다.
- `DELETE /reports/{id}/favorite`는 볼 수 없는 리포트에도 찜 수를 돌려준다.
- 현장 기록 원본은 임장에 안 간 스터디장도 본다(기존 설계, `Be033AuthorizationRestAssuredTest`가 허용으로 확인). 리포트 근거 API는 참여자만이라 스터디장이어도 미참여면 403이다. 바꾸려면 따로 정한다.
- 상세는 원본 스터디가 무효면 403, 근거는 404로 코드가 다르다.
- AI RAG 검색 SQL은 문자열 단언 테스트만 있다. 백엔드가 인용 출처를 상세와 같은 기준으로 한 번 더 거른다.
- 차단한 회원의 프로필 리포트 탭은 정책이 없어 그대로 보인다.
