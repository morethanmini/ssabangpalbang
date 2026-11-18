# INF-009 기존 승인 core/GPS 빌드 구성의 최신 소스 통합

Jira: S15P31F104-268 / 박재명 / 3SP / S02(58953). 기준 develop: 8ed2127.

## 목적·근거

2026-10-22~26 사용자 승인으로 만든 core/GPS 분리 설정과 AAB 38 검증은 로컬 브랜치에만 남아 있다.
현재 사용자의 다음 작업 진행 요청에 따라, 이미 승인한 **설정의 소스 통합 부분만** 새 연결 Task로 진행한다.
기존 PLAY-CORE-002/193·INF-004/133 전체 완료를 부분 MR의 자동 완료 대상으로 삼지 않는다.

## 기존 결정과 접근

- 기존 승인 구현 9dcf5d3의 필요한 변경만 적용한다. 과거 브랜치 전체 병합/파일 덮어쓰기는 최신 앱 코드와 도메인을 잃으므로 하지 않는다.
- preview-gps / preview-gps-developer / preview-core / verify-core-aab와 해당 APP_VARIANT·트랙 검증을 재사용한다.
- 테스트 변형은 전용 채널·기존 고정 runtime·OTA 비활성. 일반 preview/production의 채널·fingerprint 정책은 유지한다.
- 개발자 메뉴는 기존 승인한 preview-gps-developer 내부 APK에만 허용한다. core·일반 preview·production은 기존 검증을 유지한다.
- 일반/GPS 릴리스의 평문 통신·오버레이·백그라운드 위치 차단 및 core 기존 권한/서비스 제거를 유지한다.
- 최신 INF-003 코드의 ssabangpalbang.kr 앱 링크 단일 지점을 보존한다. 과거 k15f104 하드코딩으로 되돌리지 않는다.
- API/WS 샘플은 k15f104.p.ssafy.io 복구 주소로 수정한다. 실환경값·서명 키·원격 EAS 설정은 열람/변경하지 않는다.
- EAS 업로드는 frontend와 contracts만 허용하고 비밀 파일·다른 서비스·생성물을 제외한다.

## 이번 범위와 검증

기존 설정을 실제 Expo config loader로 평가하는 회귀 테스트를 먼저 실행해 누락을 확인한다.
명시 프로필/트랙/변형 불일치·개발자 flag의 production 혼입·HTTP/WS URL·원격 GPS Firebase 누락을 거부한다.
core는 FCM/위치/카메라 미사용, GPS는 기존 현장 기능을 보존한다. 실제 manifest 검사기는 합성 manifest로 검증한다.
전체 npm test·typecheck·변경 파일 lint·diff check·마지막 독립 리뷰와 팀용 문서를 맞춘다.
서명/패키지·의존성/lockfile·앱 UI·backend/Flyway는 변경하지 않는다.

## 제외·완료 경계

추가 EAS 클라우드 빌드, 스토어 제출, OTA 게시, 배포, 기기 설치는 하지 않는다.
과거 AAB 38은 과거 소스 증빙이다. 이번 소스로 만든 APK/AAB 실물·설치/업데이트·좌표 미전송·Mapbox/서버/Play 통합을 검증했다고 주장하지 않는다.
STT 기능 검증 보류 및 기존 설치/실기기 보류를 유지한다. 원래 193/133의 담당/SP/스프린트/미완료 상태도 유지한다.
완료 코드 푸시·MR은 별도 요청을 따른다.
