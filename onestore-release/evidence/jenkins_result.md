# Jenkins deployment evidence — v1.0.1

- Overall status: **PASS IN JIRA RELEASE RECORD**
- Jenkins Build number: `#268`
- Release commit: `265e6d9379fe56776f8090ae5e8c7b59288fd163`
- Pipeline result: `SUCCESS`
- Production smoke: `PASS`
- Source: [S15P11A701-386](https://ssafy.atlassian.net/browse/S15P11A701-386)

## Evidence boundary

Jira의 Release 실행 기록에서 위 결과를 확인했다. Jenkins 원본 Console Output URL,
각 stage의 개별 시각, 배포 이미지 digest와 `last-success.env` 원본은 현재 패키지에
복사하지 않았다. Secret 값, 환경파일 내용과 Authorization header는 기록하지 않는다.

| Item | Value | Status |
|---|---|---|
| Build number | `#268` | VERIFIED IN JIRA |
| Release SHA | `265e6d9379fe56776f8090ae5e8c7b59288fd163` | VERIFIED IN JIRA |
| Final result | `SUCCESS` | VERIFIED IN JIRA |
| Production smoke | PASS | VERIFIED IN JIRA |
| Masked Jenkins build URL | 패키지에 미기록 | NOT CAPTURED |
| Backend image ID/digest | 패키지에 미기록 | NOT CAPTURED |
| Stage-by-stage sanitized log | 패키지에 미기록 | NOT CAPTURED |
