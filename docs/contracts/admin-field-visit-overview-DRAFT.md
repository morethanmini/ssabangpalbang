# 관리자 당일 임장 현황 API 계약 (DRAFT)

> **상태: DRAFT — 확정 계약이 아닙니다.** 관리자 웹(FE-035, S15P31F104-212)·지도 UI(MENTOR-12, S15P31F104-255)와 합의하기 전입니다. `docs/API.md`는 바꾸지 않았습니다.
> **서버에서 기본 비활성**: `admin.field-visit-overview.enabled=true`일 때만 경로가 생깁니다(합의 후 설정으로 켭니다).
> 작성: 윤다인(S15P31F104-254, MENTOR-11), 2026-10-27. 조회 전용이며 DB·Flyway 변경이 없습니다.

## 1. 범위

- 제공: KST 하루의 임장 **예정·진행·종료·취소 건수**, 스터디별 상태 목록, 단지 기준 마커(공개 중심 좌표).
- 제공하지 않음: 회원 식별자·닉네임·연락처, 참여자 개인 GPS·동선(Jira가 요구하지 않음). 참여 중 **인원 수**만 준다.
- 근거 데이터: `schedule`(예정), `field_session`/`field_participant`(진행·종료), `study`, `apartment`(좌표). 새 테이블·모델 없음.

## 2. 요청

`GET /api/v1/admin/apartment/field-visits/overview?date=YYYY-MM-DD`

- 관리자 세션 쿠키 필수. 권한은 기존 `ADMIN_APARTMENT`(경로 `/api/v1/admin/apartment/**` 규칙). 세션 없음 401, 권한 없음 403.
- `date` 생략 시 오늘(KST). 오늘 기준 ±366일을 벗어나거나 형식이 틀리면 400 `COMMON_INVALID_REQUEST`.

## 3. 응답 `data`

```json
{
  "date": "2026-10-27",
  "generatedAt": "2026-10-27T05:00:00Z",
  "counts": { "scheduled": 3, "inProgress": 2, "ended": 1, "canceled": 1 },
  "items": [
    { "studyId": 11, "studyTitle": "옥수 임장", "state": "IN_PROGRESS",
      "scheduledStartAt": "2026-10-27T00:00:00Z", "sessionStartedAt": "2026-10-27T00:10:00Z",
      "sessionEndedAt": null, "apartmentId": 5, "apartmentName": "옥수 파크힐스",
      "districtName": "성동구", "activeParticipantCount": 2, "startOverdue": false }
  ],
  "markers": [
    { "apartmentId": 5, "apartmentName": "옥수 파크힐스", "coordinateAvailable": true,
      "latitude": 37.54, "longitude": 127.02,
      "counts": { "scheduled": 0, "inProgress": 1, "ended": 0, "canceled": 0 } }
  ]
}
```

## 4. 규칙

- **하루**: KST `[00:00, 다음 날 00:00)`. 시각은 UTC로 내려가므로 화면에서 KST로 표시한다.
- **포함**: 삭제되지 않은 스터디 중 일정 시작이 그날이거나, 임장 세션 시작이 그날이거나, 조회일이 오늘이고 세션이 진행 중(자정을 넘긴 임장).
- **상태 우선순위**: 세션 진행 중 → `IN_PROGRESS`, 세션이 끝남 → `ENDED`, 일정·스터디 취소 → `CANCELED`, 일정 완료 → `ENDED`, 그 밖에는 `SCHEDULED`.
- `startOverdue=true`: 예정인데 시작 시각이 지났고 세션이 아직 없음. **지연된 시작을 진행 중으로 추정하지 않는다.**
- `activeParticipantCount`: 진행 중 상태에서만 값이 있고 그 외는 0.
- `markers`: 같은 단지의 여러 스터디를 한 마커로 합친다. 좌표가 범위 밖·(0,0)이면 `coordinateAvailable=false`, 위·경도는 null이다.
- 응답은 요청 시점의 스냅샷이다(`generatedAt`). 지속 폴링·푸시는 UI 개발 시 정한다.

## 5. 미정 (합의 필요)

1. 전용 관리자 권한(`FIELD_OPS` 등) 신설 여부 — 이번에는 인증 영역을 바꾸지 않으려고 기존 `APARTMENT` 경로에 두었습니다. 신설하면 보안 설정·관리자 웹 권한 목록·계정 권한 데이터가 함께 바뀝니다.
2. 제공 지역 밖 단지의 처리, 위치·동의 정책(Jira 인수 조건 4) — 기획 결정 전이라 필터링하지 않습니다.
3. 조회 감사 로그(스터디 제목 노출). 현재 관리자 읽기 API에는 없습니다.
4. 지연 시작 기준 시간(예: 30분 이상 지연 표시)과 폴링 주기.
5. 화면에 필요한 추가 필드(참여자 수 합계, 지역 필터 등).
