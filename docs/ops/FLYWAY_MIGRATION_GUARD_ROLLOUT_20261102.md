# F104 Flyway 가드 적용·검증 기록 — 2026-11-02

Jira: [S15P31F104-280](https://ssafy.atlassian.net/browse/S15P31F104-280), 실행 증거 댓글 297217.

## 적용 결과

- 최종 실행 코드: `bcfaa4b7f5864ece8833f2262cc9352689b97506`. host/Jenkins의 root 소유 755/644 경로에 설치, 로컬 파일과 설치본 해시 일치 확인.
- 별도 `F104-flyway-guard`: 매분, 동시 1건, 4분 제한. 실제 Timer 실행 확인. 기존 `F104-backend-ci`·앱·DB·CD 컨트롤러·배포 queue/ready 경로는 변경하지 않음.
- 검토 해시 공개 export: 30초 주기, 90초 만료, root 보호. 기존 `/etc/f104-reviewed-migrations.sha256`는 그대로 유지.
- 프로젝트 한정 Developer api 토큰: Jenkins 비밀 저장소에만 보관, 2026-12-02 만료. 토큰/웹훅 비밀값은 문서·작업 파일·로그에 기록하지 않음.
- F104 `Pipelines must succeed` 활성화, skipped=false, 기존 merge 방식 유지. 기존 열린 MR3개의 병합 차단 영향까지 사용자 명시 승인 후 적용. 다른 프로젝트 설정 변경 없음.

## 검증

- 최종 격리 Linux 전체 **223 passed / skip0 / 109.28s**. 가드·실제 CD 정책 계약·기존 배포 시뮬레이션·백업/복구 안전장치 포함. 로컬 CLI도 최신 develop `346d53a` 기준 PASS.
- 독립 리뷰 Important4건을 RED→GREEN으로 수정: CR 줄바꿈, 공개 상태 캐시 신뢰/pipeline 결합, 개별 MR 오류로 전체 중단, 현행 CD보다 넓은 SQL 허용. 같은 CD 계약 수정에 복잡한 따옴표 식별자도 포함. Critical/Minor/미해결 리뷰 지적 없음.
- [MR !203](https://lab.ssafy.com/s15-final/S15P31F104/-/merge_requests/203): 정상 PASS. 새 소스 `2fd0b46`에 pipeline260653/status786585 성공. 여러 Timer 재실행에도 성공 상태 ID가 중복 생성되지 않음.
- [MR !204](https://lab.ssafy.com/s15-final/S15P31F104/-/merge_requests/204): `REVIEW_REQUIRED` 실패, pipeline260597. API `ci_must_pass` 및 UI `Merge blocked / Pipeline must succeed` 확인. 병합 API 호출 없음.
- Jenkins #1 읽기 전용, #2 실제 PASS/FAIL, #3 테스트 MR203에만 오래된 별도 스냅샷을 넣어 `STALE_REVIEW_EXPORT` 실패 확인 후 정상 입력 복구. 최종 릴리즈 고정 및 #16/#17 Timer 실행 확인.
- 테스트 MR203/204는 모두 closed/unmerged. 커밋과 증거는 보존. 원래 업무 Jira의 담당/SP/스프린트/상태는 변경하지 않음. 설치용 임시 사본과 만료 테스트 파일만 정리.

## 남은 인계·경계

- 기존 MR !200/!193/!183은 최신 develop의 migration이 소스에 없어서 실패 중. 작성자가 최신 develop을 반영하고 재검사해야 함. 이를 실제 migration 삭제라고 단정하지 않음.
- 최초 적용 검증 시 코드와 문서는 로컬 커밋 상태였으며, 이후 사용자 승인에 따라 작업 브랜치를 푸시하고 develop 대상 MR로 공유한다. Jira 완료 여부는 실제 MR 병합과 완료 기준 확인에 따른다. 가드 설치를 운영 앱/DB 배포나 MR 병합으로 간주하지 않음.
- 로컬 CLI와 선택형 pre-push hook을 제공. 다른 브랜치에 아직 코드가 없으므로 기존 hook/global hooksPath는 덮어쓰지 않음. 팀 hook 연결은 코드 MR 반영 후 안내 절차 사용.
- polling 사이 target 변경·승인 철회 경합, 관리자 우회, 외부 서비스 장애를 원자적으로 제거했다고 주장하지 않음. 기존 CD 검토·백업·격리 복원·Flyway 검증 유지.

## 실행 중 판단한 사항과 비용

1. 깨끗한 기존 worktree 재사용, BE-045 착수 브랜치 보존. 비용: 동시 변경이 생기면 다시 격리 필요.
2. 사용자 선호대로 직접 구현+마지막 독립 리뷰 유지, 절차 승인 반복 생략. 비용: 다른 실행 단위를 원하면 조정 필요.
3. 다인 담당 OPS-CICD-003/278의 전체 MR 빌드를 중복하지 않고 migration 전용 잡만 추가. 비용: 두 CI 경계의 운영 조율 필요.
4. 옛 SQL과 완전히 같은 바이트를 새 번호로 복제해도 차단. 비용: 의도적인 중복 no-op도 별도 정당한 migration 설계 필요.
5. `/etc` mount/host SSH 권한 대신 root 공개 해시 publisher+90초 TTL 사용. 비용: publisher 장애 시 의도적으로 검사 실패.
6. 기존 테스트와 이름이 충돌해 신규 운영자 테스트를 `test_migration_operator_review.py`로 구분. 비용: 테스트 경로 안내만 변경.
7. Linux 시뮬레이션에 exec 가능한 격리 `/tmp`와 V74/V76/V77 전용 자료 사용. 비용: 과거 테스트 자료 범위는 해당 버전으로 한정; 운영 코드는 변경하지 않음.
8. 실제 활성화 전에 독립 코드 리뷰 수행. 비용: 이후 보완도 같은 리뷰 항목과 전체 회귀로 확인 필요.
9. 최신 develop 전체 migration과 소스 snapshot 비교 유지. 비용: 무관한 오래된 MR도 develop 반영이 추가로 필요할 수 있음. 사용자가 기존 MR3개 영향까지 승인.
10. 리뷰가 판단하지 않은 실제 CI·장애·권한은 별도 rollout 검사로 증명. 비용: 실제 통합 실패가 있으면 코드 테스트만으로 완료하지 않음.
11. 현행 CD가 거부하는 복잡한/금지 키워드 따옴표 식별자를 보수적으로 차단. 비용: 일부 유효한 특수 식별자도 별도 지원 설계 필요.

유보한 Minor 리뷰 지적 없음.
