# INF-006 운영 계정·비밀키·업로드 키 소유권과 복구 (S15P31F104-138)

- 작성: 2026-11-06, 기준 develop `c57474d9`. 갱신: 2026-11-09(운영 서버 읽기 전용 확인·EAS·V5·V9·V10 반영, 6절)
- 담당: 최태선(mandy9766). 연결: [131](https://ssafy.atlassian.net/browse/S15P31F104-131) Play 계정·운영 명의,
  [194](https://ssafy.atlassian.net/browse/S15P31F104-194) 사업자등록, [133](https://ssafy.atlassian.net/browse/S15P31F104-133) 빌드·서명,
  [137](https://ssafy.atlassian.net/browse/S15P31F104-137) SSAFY 자원 지원 범위
- 목적: 계정·키가 한 사람에게만 묶여 앱 업데이트나 운영이 멈추는 일을 막는다.

> 이름 주의: `docs/INF-006_DEPLOYMENT_RUNBOOK.md`는 예전 요구사항 번호 INF-006(Nginx HTTPS)의 문서다.
> 현재 Jira의 INF-006은 이 문서(계정·키 관리)다.

## 0. 이 문서의 규칙

- **비밀값 원문은 어디에도 적지 않는다.** 이 문서, Git, Jira, 엑셀, 매뉴얼, 메신저 모두 해당한다.
  여기에는 이름(환경변수·Credential ID)과 보관 위치만 적는다.
- `확인 필요` 칸은 코드·문서로 알 수 없어 **콘솔에 직접 로그인해야 채울 수 있는 칸**이다. 추측으로 채우지 않는다.
- 사람 이름은 Jira·문서에 근거가 있는 것만 적고 근거를 같이 단다. 근거 없는 칸은 비워 둔다.
- 운영 명의(누가 법적으로 소유하는가)는 131/194에서 확정한다. 그 전까지 명의 칸은 `131 확정 대기`다.

## 1. 계정 책임 표 — 인수 조건 1

열 설명: **소유자** = 계정을 삭제·이전할 수 있는 최상위 권한. **부관리자** = 소유자가 없을 때 같은 일을 할 수 있는
두 번째 사람(최소 1명). **2FA·복구** = 2단계 인증 여부와 복구 수단(백업 코드·복구 메일)이 어디 있는지.

| # | 계정 | 이 계정으로 하는 일 | 소유자 | 부관리자 | 2FA·복구 | 만료·갱신 | 근거·상태 |
|---|---|---|---|---|---|---|---|
| A1 | Google Play Console 개발자 계정 | 앱 등록, 테스트 트랙, 프로덕션 출시, Play App Signing, 개발자 연락처 | 131 확정 대기 | 확인 필요 | 확인 필요 | 연락처·신원 인증 유지 | **미생성**(131, 10-29 "재개 시점 미정") |
| A2 | Expo/EAS 계정 `p6ix-ssafy` (프로젝트 `ssabangpalbang`) | 앱 빌드, **앱 서명 keystore 보관**, EAS 환경변수(preview/production), `GOOGLE_SERVICES_JSON` 파일 비밀값 | Expo 사용자 `p6ix`가 `p6ix-ssafy`의 Owner(2026-11-09 `eas whoami`, 개발 PC 한 대 기준). `p6ix`의 실제 사용자 확인 필요 | 확인 필요(Owner 외 멤버는 웹 콘솔에서만 보임) | 확인 필요 | 무료 한도 Android 15회/월 | 133(빌드 담당 박재명), `frontend/app.config.ts` projectId |
| A3 | Firebase 프로젝트 | FCM 푸시, `google-services.json`, 서버용 서비스 계정 JSON | 확인 필요 | 확인 필요 | 확인 필요 | 서비스 계정 키 교체 주기 | 130(서버 설정 적용 완료) |
| A4 | Kakao Developers 앱 | 카카오 로그인(네이티브 앱 키·REST 키·Client Secret), 관리자 웹 지도(JavaScript 키), 다음 검색 API, 키 해시·Redirect URI 등록 | 확인 필요 | 확인 필요 | 확인 필요 | 없음(키 교체 시 앱 재배포) | 130(10-28 Client Secret 교체) |
| A5 | Naver Developers 앱 | 네이버 로그인(Client ID·Secret), Callback URL 등록 | 확인 필요 | 확인 필요 | 확인 필요 | 없음 | 130 |
| A6 | Mapbox 계정 | 지도 공개 토큰(`pk.`), 토큰 URL·앱 제한 | 확인 필요 | 확인 필요 | 확인 필요 | 결제·사용량 한도 | `frontend/.env.example` |
| A7 | SSAFY GMS | LLM 호출 키 `GMS_KEY`(체크리스트·리포트·챗봇) | 확인 필요(발급받은 교육생) | — | — | **교육 종료 후 유효 여부 확인 필요** | 137(SSAFY 지원 종료일 미확인) |
| A8 | OpenAI 계정 | 음성 받아쓰기 `STT_OPENAI_API_KEY` | 확인 필요 | 확인 필요 | 확인 필요 | 결제 수단·한도 | `infra/.env.prod.example` |
| A9 | 공공데이터포털 / 기상청 API | `PUBLIC_DATA_SERVICE_KEY`(K-apt·실거래), `KMA_WEATHER_ALERT_SERVICE_KEY`(운영 미연결, 2-2) | 확인 필요 | — | 확인 필요 | **활용 기간 만료일 확인 필요** | `infra/.env.prod.example`, `infra/.env.example` |
| A10 | AWS 계정 | Media Gateway(API Gateway·Lambda·S3), 사진·음성 저장, 아파트 이미지 공개 주소, `MEDIA_AWS_*` 액세스 키 | 확인 필요 | 확인 필요 | 확인 필요 | 액세스 키 교체 주기 | 239(Media Gateway, 박진우 진행 중) |
| A11 | SMTP 메일 계정 | 서버 메일 발송 `MAIL_*`(비밀번호 재설정 코드, BE-002) | **운영 미설정**(2026-11-09 app 컨테이너 `MAIL_*` 빈 값, `.env.prod`에 키 없음) → 계정 자체가 없음 | — | — | — | `application-prod.yaml`, R9 |
| A12 | 도메인 `ssabangpalbang.kr` 등록처 | 공식 도메인, 앱 링크, 계정 삭제 페이지, 관리자 웹 | 확인 필요(네임서버가 가비아 `ns.gabia.co.kr` 등이라 등록처는 가비아로 보임, RDAP 등록대행자 칸은 비어 있음) | 확인 필요 | 확인 필요 | 등록 2026-10-15, **만료 2027-10-15 KST**(RDAP). 인증서 Let's Encrypt `ssabangpalbang.kr` 만료 2027-01-25, `k15f104.p.ssafy.io` 2027-01-20, `certbot.timer` 활성, 갱신 dry-run PASS(V9) | 130(10-28 적용), `infra/nginx/ssabangpalbang.conf`, 6절 |
| A13 | SSAFY 제공 자원 | EC2 `k15f104.p.ssafy.io`(도메인 포함), GitLab `lab.ssafy.com`, Jira `ssafy.atlassian.net` | SSAFY | — | — | **지원 종료일 미확인** | 137 |
| A14 | 운영 EC2 OS 계정 | 배포·복구·백업. 로그인 계정 4개(2026-11-09): `ubuntu`(공용 키 `K15F104T.pem`, sudo NOPASSWD), `sangmin-f104`(개인 키, sudo NOPASSWD), `hyojeong`(개인 키, sudo NOPASSWD), `jinwoo-f104`(개인 키, sudo 없음·`docker` 그룹) | 가동 주 담당 Dani(98 Runbook ①) | sudo 가능한 개인 계정 `sangmin-f104`·`hyojeong`. 계정별 실제 사용자 확인 필요. 공용 키 보유자 목록 확인 필요 | 키 파일(계정마다 `authorized_keys` 1개) | 공용 키는 개인별 회수 불가 | `F104_CD_RECOVERY_STATUS.md` 3절, 130, 6절 |
| A15 | Jenkins(EC2 내부, 컨테이너 `f104-jenkins-v2`) | CI, GitLab 토큰 등 Credential 보관 | 확인 필요 | 확인 필요 | 확인 필요 | — | `infra/cd/ops/lib.sh` |
| A16 | 장애 알림 채널(웹훅) | `f104-health-alert`가 보내는 채널: 팀 MM 비공개 채널 `F104 운영알림`(98 댓글 #307227) | 확인 필요(채널 소유자·웹훅 만든 사람) | — | — | — | `infra/monitoring/README.md` |
| A17 | Notion 워크스페이스 | **개인정보처리방침·이용약관 공개 URL**(`*.notion.site`) | 확인 필요 | 확인 필요 | 확인 필요 | 페이지 소유자 탈퇴 시 URL 소멸 | `frontend/src/constants/legal.ts` |
| A18 | 고객지원 메일 | 앱 문의, 계정 삭제 페이지, Play 개발자 연락처 | 윤다인 개인 Gmail | 없음 | 확인 필요 | — | `legal.ts` `SUPPORT_EMAIL`, compose 기본값 |
| A19 | ONE store 개발자 계정 | 원스토어 출시(현재 Play 범위에서 분리, 145) | 확인 필요 | — | — | — | `onestore-release/README.md` |
| A20 | **싸방팔방 관리자 웹 계정** | 회원·신고 관리, **위치정보 원장 열람**, **거주 증빙 심사** | 부트스트랩 관리자(아래 2-3) | 확인 필요 | 서비스 자체 로그인 | — | `AdminBootstrapRunner.java`, `application.yaml` `location-ledger`·`residence-evidence` |
| A21 | GPU 서버 계정 | 비식별(가림) 워커 실행. EC2 밖에서 백엔드를 폴링 | 확인 필요 | 확인 필요 | 확인 필요 | 교육 자원이면 종료일 확인 | `docs/DEIDENTIFICATION_WORKER_API.md` |
| A22 | 스토어 심사용 테스트 계정 | Play·원스토어 심사관이 로그인하는 앱 계정 | 확인 필요 | — | 비밀번호는 보관소(D2)에만 | **심사 기간 동안 유효 유지**. 바꾸면 스토어 심사 정보도 갱신 | `onestore-release/README.md` |

## 2. 비밀값 보관 위치 표 — 인수 조건 1

**운영 서버 보관 위치 식별자** (`infra/cd/ops/lib.sh`, `envcheck.sh` 기준):

| 식별자 | 경로 | 비고 |
|---|---|---|
| `.env.prod` | `/home/ubuntu/apps/S15P31F104/infra/.env.prod` | 대부분의 서버 비밀값 |
| 호스트 override | `/home/ubuntu/.config/ssabangpalbang-f104/*.override.yml` | `oauth.override.yml`(카카오·네이버 키, 계정 삭제 설정 등 **리터럴 값**, `.env.prod`보다 우선), `firebase.override.yml`(FCM 서비스 계정 파일 연결), `free-stt-core`·`stt-paused`·`image-url`(비밀값 없음, STT·이미지 주소 설정) |
| Firebase 서비스 계정 파일 | `/home/ubuntu/.config/ssabangpalbang-f104/firebase-adminsdk.json` | `firebase.override.yml`이 compose secret으로 연결 → 컨테이너 `/run/secrets/firebase-service-account.json` |
| 이미지 핀 | `/home/ubuntu/.config/ssabangpalbang-f104/cd/f104-image-pins.compose.yml` | 비밀값 없음. 이미지만 지정 |
| Compose 실행기 | `/home/ubuntu/.local/bin/f104-compose` | 위 파일을 모두 합쳐 실행한다. **재생성은 반드시 이것으로** |

### 2-1. 앱 서명 키

| 항목 | 보관 위치 | 공개 지문 | 이 키에 묶인 등록 | 잃어버리면 |
|---|---|---|---|---|
| Android 앱 서명 키 | EAS 원격 credentials `sbpb-credentials`(A2, Android production 기본) | SHA-256 `DD:25:…:DF:77`(133의 APK 39·AAB 40, 원스토어 산출물 `onestore-release/AAB_UPLOAD_CHECKLIST.md`에서 같은 지문) | 카카오 키 해시(A4), `assetlinks.json`(A12), Firebase 앱 지문(필요 시) | **Play 등록 전에는 같은 패키지로 업데이트 불가. 원스토어도 같은 키라 업데이트 불가**(원스토어에는 Play 업로드 키 재설정 같은 복구 수단이 없음) |
| Play 업로드 키 | 아직 없음(A1 미생성) | — | — | Play App Signing을 쓰면 Play Console에서 업로드 키 재설정을 요청할 수 있다 |

### 2-2. 외부 서비스에서 발급받은 값

| 이름(코드·설정) | 쓰는 곳 | 보관 위치 | 같이 바꿔야 하는 곳 | 계정 |
|---|---|---|---|---|
| `EXPO_PUBLIC_KAKAO_APP_KEY` | 앱 번들 | EAS 환경변수 | — | A4 |
| `EXPO_PUBLIC_KAKAO_REST_API_KEY` / `KAKAO_REST_API_KEY` / `WEB_SEARCH_API_KEY` | 앱 번들, 백엔드, AI 웹 검색 | EAS 환경변수, 백엔드는 **`oauth.override.yml`**(`.env.prod`에도 사본 있음, 적용 안 됨), AI는 `.env.prod` `WEB_SEARCH_API_KEY` | **세 곳 같은 값**(`ai/.env.example` 주석). 교체 시 EAS·override·`.env.prod`의 `WEB_SEARCH_API_KEY` | A4 |
| `KAKAO_CLIENT_SECRET` | 백엔드 토큰 교환 | **`oauth.override.yml`**(리터럴, 2026-11-09 확인). `.env.prod`에도 같은 이름이 있지만 override가 우선이라 적용되지 않는다 | 콘솔 값과 일치해야 함(10-28 KOE010 사례). **override를 고쳐야 반영된다** | A4 |
| `VITE_KAKAO_MAP_APP_KEY` | 관리자 웹 지도 | 관리자 웹 빌드 환경 | 콘솔 Web 도메인 등록 | A4 |
| `EXPO_PUBLIC_NAVER_CLIENT_ID` / `NAVER_CLIENT_ID`, `NAVER_CLIENT_SECRET` | 앱 번들, 백엔드 | EAS 환경변수, 백엔드는 **`oauth.override.yml`**(리터럴, `.env.prod` 사본은 적용 안 됨) | 앱·서버 ID 같은 값. override를 고쳐야 반영된다 | A5 |
| `EXPO_PUBLIC_MAPBOX_TOKEN` | 앱 번들(공개 토큰) | EAS 환경변수 | 콘솔 URL·앱 제한 | A6 |
| `GOOGLE_SERVICES_JSON`(파일) | 앱 빌드 | EAS 파일 비밀값 | Firebase 앱 패키지 `com.ssafy.ssabangpalbang` | A3 |
| Firebase 서비스 계정 JSON(컨테이너 안 `/run/secrets/firebase-service-account.json`) | 백엔드 FCM 발송 | **호스트 파일** `/home/ubuntu/.config/ssabangpalbang-f104/firebase-adminsdk.json`(`firebase.override.yml`이 secret `file:`로 연결, 2026-11-09 확인). legacy CI는 Jenkins Credential `ssabangpalbang-firebase-service-account-json` | 교체 시 이 호스트 파일을 바꾸고 app 재생성(Jenkins만 바꾸면 반영 안 됨) | A3 |
| `GMS_KEY`(`AI_API_KEY`, `PHOTO_SUGGESTION_AI_API_KEY`가 참조) | AI 서버(체크리스트·리포트·챗봇·사진 항목 추천) | `.env.prod` | CD 보호 환경변수(3-4 참고), CD가 `GMS_KEY_MISMATCH`도 검사 | A7 |
| `CHATBOT_AI_API_KEY` | AI 챗봇(비우면 `AI_API_KEY`) | `.env.prod` | — | A7 또는 별도 |
| `STT_OPENAI_API_KEY` | AI 음성 받아쓰기 | `.env.prod` | — | A8 |
| `PUBLIC_DATA_SERVICE_KEY` | 백엔드 적재 배치 | `.env.prod` | — | A9 |
| `KMA_WEATHER_ALERT_SERVICE_KEY` | 백엔드 기상 특보 | **운영 compose에 연결돼 있지 않음**(로컬 `infra/.env.example`에만 있음). `.env.prod`에 넣어도 컨테이너에 전달되지 않는다 | — | A9 |
| `MEDIA_AWS_ACCESS_KEY_ID`, `MEDIA_AWS_SECRET_ACCESS_KEY` | compose `media-gateway` 컨테이너(profile `media`)의 S3 접근(컨테이너 안 이름 `AWS_*`) | `.env.prod` | **현행은 컨테이너 경로**(2026-11-09: app·ai `MEDIA_GATEWAY_BASE_URL=http://media-gateway`, `ssabangpalbang-prod-media-gateway-1` 실행 중). 교체 뒤 `media-gateway`를 `--profile media`로 재생성 | A10 |
| `MAIL_HOST`/`PORT`/`USERNAME`/`PASSWORD` | 백엔드 메일 발송 | **운영 미설정**(`.env.prod`에 키 없음, 컨테이너 빈 값) | 설정하면 app 재생성 | A11 |
| 장애 알림 웹훅 URL | `f104-health-alert` | 호스트 `/etc/f104-health-alert/webhook.url`(root 600) | — | A16 |

### 2-3. 팀이 직접 만든 내부 비밀값

외부 콘솔이 없으므로 **새 값을 만들어 넣으면 교체가 끝난다.** 대신 짝이 맞아야 하는 곳을 동시에 바꿔야 한다.

| 이름 | 짝이 맞아야 하는 곳 | 보관 위치 | 교체 시 영향 |
|---|---|---|---|
| `JWT_SECRET` | 백엔드 단독 | `.env.prod` | 발급된 토큰 전부 무효 → 전 사용자 재로그인 |
| `REPORT_INTERNAL_TOKEN` | 백엔드 + AI | `.env.prod` | 한쪽만 바꾸면 리포트 생성 실패 |
| `MEDIA_GATEWAY_INTERNAL_TOKEN` | 백엔드 + AI + Media Gateway(Lambda 환경변수 또는 `media-gateway` 컨테이너) | `.env.prod`, Lambda 설정(legacy CI는 Jenkins Credential `ssabangpalbang-media-gateway-internal-token`) | 사진·음성 업로드·다운로드 실패 |
| `BATCH_INTERNAL_TOKEN` | 백엔드 + 배치 호출자 | `.env.prod` | 내부 배치 API 401 |
| `DEIDENTIFICATION_INTERNAL_TOKEN` | 백엔드 + **GPU 서버의 비식별 워커**(A21) | `.env.prod`, GPU 서버 워커 설정 | EC2 쪽만 바꾸면 워커 401 → 비식별 중단 |
| `RESIDENCE_EVIDENCE_GATEWAY_TOKEN` | 백엔드 + 거주 증빙 게이트웨이 | 운영 compose에 아직 없음(기능 켤 때 `.env.prod`) | **`MEDIA_GATEWAY_INTERNAL_TOKEN`과 달라야 기동**(`application.yaml`) |
| `SSABANGPALBANG_ADMIN_BOOTSTRAP_LOGIN_ID`/`PASSWORD` | 백엔드(첫 관리자 생성) | **운영 compose 미연결**(`.env.prod`에 넣어도 컨테이너에 전달되지 않음). 실제 첫 관리자를 어떻게 만들었는지 확인 필요 | 첫 관리자 생성용. 생성 뒤에는 관리자 웹에서 비밀번호를 바꾼다 |
| `SSABANGPALBANG_LOCATION_LEDGER_VIEWER_ADMIN_IDS` | 백엔드 | `.env.prod`(compose 연결됨) | 비밀은 아니지만 **위치정보 원장 열람 권한 목록**이다. 탈퇴자 ID를 반드시 뺀다 |
| `SSABANGPALBANG_RESIDENCE_EVIDENCE_REVIEWER_ADMIN_IDS` | 백엔드 | **운영 compose 미연결**(거주 증빙 기능도 꺼져 있음) | 기능을 켤 때 compose에 연결하고 이 목록도 관리 대상에 넣는다 |
| `POSTGRES_PASSWORD` | DB 역할 + 백엔드 | `.env.prod` | `ALTER ROLE` 후 앱 재생성 |
| `AI_REPORT_DB_*`, `RAG_DB_*`, `RAG_INDEX_DB_*` | DB 역할 + AI | `.env.prod` | 같은 방식 |
| `REDIS_PASSWORD` | Redis + 백엔드 + AI | `.env.prod` | Redis는 compose `command`(`--requirepass`)로 받으므로 **재시작이 아니라 재생성**해야 반영된다. 세 서비스 동시 재생성 |
| GitLab 토큰: Credential `f104-gitlab-readonly`, `f104-gitlab-migration-status`, `f104-gitlab-status-token`(GitLab 쪽 이름 `f104-mr-verify-status`) | Jenkins | Jenkins Credential | **만료일 지정 토큰.** 만료되면 MR 검증 상태 기록·migration guard 실패 → MR 병합 흐름이 막힌다(`F104_MR_VERIFY.md`) |

## 3. 절차

### 3-1. 계정 기본 원칙 (최소권한·부관리자)

1. **소유자는 운영 명의 계정 하나**로 통일한다(131/194 확정 후). 개인 Gmail을 소유자로 두지 않는다.
2. 모든 계정에 **부관리자를 최소 1명** 둔다. 부관리자는 소유자와 다른 사람이어야 한다.
3. 나머지 팀원은 맡은 일에 필요한 권한만 받는다. 예: 빌드 담당은 EAS 빌드 권한만, Play는 출시 관리 권한만 받는다.
4. 공용 로그인(한 계정을 여럿이 비밀번호로 공유)은 쓰지 않는다. 서비스가 팀원 초대를 지원하면 초대로 준다.
   EC2도 공용 `K15F104T.pem` 대신 `sangmin-f104`처럼 개인 OS 계정과 개인 키를 쓴다(개인별로 회수할 수 있음).

### 3-2. 2FA·복구 수단

1. 소유자·부관리자 계정 모두 2FA를 켠다(인증 앱 권장).
2. 백업 코드와 복구 메일·전화는 **운영 명의 쪽**으로 둔다. 개인 번호만 등록하면 그 사람이 나가면 복구가 막힌다.
3. 백업 코드는 팀 비밀 보관소에만 둔다. 어떤 보관소를 쓸지는 아래 결정 D2에서 정한다.
4. 분기마다 복구 수단이 아직 유효한지 확인한다(검증 V8).

### 3-3. 만료·갱신 달력

1절 `만료·갱신` 열에 날짜가 있는 항목은 팀 캘린더에 만료 30일 전 알림을 건다. 현재 날짜를 모르는 항목은 다음과 같다.

- 도메인 `ssabangpalbang.kr` 만료일·자동 갱신 여부(A12)
- Let's Encrypt 인증서: 90일. certbot 자동 갱신이 실제로 도는지 `certbot renew --dry-run`으로 확인(V9)
- 공공데이터포털·기상청 API 활용 기간(A9)
- SSAFY 자원, GMS 키, GPU 서버의 종료일(A7, A13, A21, 137)
- AWS 액세스 키, Firebase 서비스 계정 키 발급일(교체 주기 판단용)
- GitLab 토큰 3개의 만료일(2-3 마지막 줄)

### 3-4. 키 교체 절차

**주의: 운영 비밀값을 범용으로 교체하는 검증된 ops 단계는 아직 없다.** `envapply`(F104_CD_RECOVERY_STATUS.md 8-2)는
계정 삭제 문의 메일과 공개 주소 두 키만 다루고 app만 재생성하므로 다른 키에는 쓸 수 없다. 범용 단계는 별도 MR이 필요하다
(`docs/deferred-work.md`). 그 전까지는 아래 순서를 사람이 직접 따른다.

1. 새 값을 발급하거나 생성한다. 외부 키는 가능하면 **구 키를 바로 지우지 않고** 새 키와 같이 둔다.
2. **CD를 멈춘다.** `sudo systemctl stop f104-auto-deploy.timer` 후 배포 프로세스가 없는지 확인한다:
   `pgrep -af 'f104-(auto-deploy|deploy-app)'`가 빈 결과여야 한다. ops `deploy`의 재시도는
   `f104-auto-deploy-retry-<시각>.service`라는 별도 유닛이라 타이머를 멈춰도 막히지 않는다.
   ops 스크립트의 정식 방식은 release lock(`/run/lock/f104-unified-autodeploy.lock`)이다. 범용 단계가 생기면 그 방식을 쓴다.
   배포 중에 설정이 바뀌면 컨트롤러의 설정 불변 검사가 실패한다.
3. 바꿀 파일(`.env.prod` 또는 해당 override)을 같은 디렉터리에 백업한다(권한 유지).
   재생성할 컨테이너의 **현재 이미지를 기록**한다: `docker inspect -f '{{.Config.Image}} {{.Image}}' <컨테이너>`.
4. 짝이 맞아야 하는 곳(2-2·2-3 표)을 **전부** 같은 작업에서 바꾼다.
5. 재생성은 `f104-compose`로만 하고, **3에서 기록한 이미지를 지정**한다(`envapply.sh`와 같은 방식).

   ```sh
   BACKEND_IMAGE=<app 기록값> AI_IMAGE=<ai 기록값> HOME=/home/ubuntu \
     /home/ubuntu/.local/bin/f104-compose up -d --no-deps --no-build <서비스...>
   ```

   이미지를 지정하지 않으면 compose 기본값(`ssabangpalbang-backend:prod` 등)이나 핀 기본값으로 다른 버전이 뜰 수 있다.
   저장소의 `docker compose -f infra/docker-compose.prod.yml`을 직접 쓰면 호스트 override(OAuth·Firebase)와 이미지 핀이 빠져
   로그인·푸시가 깨진다. 재생성 뒤 이미지 ID가 3의 기록과 같은지 확인한다.
6. 영향받는 기능을 확인한다. 리포트, 사진 업로드, 로그인, 푸시 중 바꾼 키에 해당하는 것을 본다.
   실패하면 3의 백업을 되돌리고 같은 명령으로 재생성한다.
7. 타이머를 다시 켠다: `sudo systemctl start f104-auto-deploy.timer`.
8. **CD 보호 환경변수**(`infra/cd/ops/lib.sh`의 `PROTECTED_ENV`: `GMS_KEY`, `MEDIA_GATEWAY_ENABLED`,
   `SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL`, `SSABANGPALBANG_MEMBER_PURGE_ENABLED`, `SPRING_PROFILES_ACTIVE`)를 바꿨다면,
   다음 `watch`는 `PROTECTED_SETTINGS_CHANGED`로 FAIL한다. 정상이다. 교체 기록(5절)을 남기고 다음 ops 검증 배포로 기준을 갱신한다.
9. 확인이 끝나면 구 값을 폐기한다. 외부 콘솔이면 삭제하거나 비활성화한다.
10. 교체 기록을 남긴다. 기록 위치는 5절 양식이며 **값은 적지 않는다.**

**앱 번들에 들어간 값**(`EXPO_PUBLIC_*`)은 서버만 바꿔서는 끝나지 않는다. 새 앱을 빌드해 배포해야 하고,
구버전 앱 사용자는 업데이트 전까지 구 키를 쓴다. 따라서 구 키는 **강제 업데이트나 충분한 유예 뒤에** 폐기한다.

### 3-5. 앱 서명·업로드 키 (Play 계정 생성 시 처리)

현재 앱 서명 키는 EAS 계정 안에만 있다(2-1). Play 계정을 만들 때 다음 순서로 처리한다.

1. **EAS keystore 백업**: EAS 소유자가 `eas credentials`로 keystore를 내려받아 팀 비밀 보관소(D2)에 넣는다.
   비밀번호도 같은 곳에 넣는다. Play 등록 전과 원스토어에는 이 백업이 유일한 복구 수단이다.
2. **Play App Signing 등록**: 어떤 키를 앱 서명 키로 쓸지 결정 D1에서 정한다.
3. 등록 뒤 Play Console의 **앱 서명 키 인증서** 지문을 다음 세 곳에 넣는다. 형식이 서로 다르므로 주의한다.
   Google이 새 키를 만든 경우(D1-b) 지문이 지금과 달라지므로 꼭 필요하다.
   - 카카오 콘솔 키 해시(A4): **인증서 SHA-1의 Base64 값**. 빠지면 Play로 설치한 앱에서 카카오 로그인이 실패한다
   - `assetlinks.json`(`infra/nginx/install-app-link-assets.sh`): **SHA-256**(콜론 구분 hex). 빠지면 앱 링크가 동작하지 않는다
   - Firebase 앱 지문(해당 기능을 쓰는 경우): SHA-1·SHA-256
4. 업로드 키를 잃어버리거나 유출되면 Play Console에서 **업로드 키 재설정**을 요청한다(소유자·관리자 권한 필요).
   승인 전까지는 업로드할 수 없으므로 EAS 백업(1)을 유지한다.

### 3-6. 팀원 탈퇴·역할 변경 시 권한 회수

아래 순서로 처리하고 5절 양식에 기록한다.

1. 그 사람이 소유자인 계정이 있으면 **먼저 소유권을 이전**한다. 소유자를 지우면 계정 자체를 잃을 수 있다.
2. 각 콘솔에서 멤버를 제거한다: A1~A6, A8, A10, A12, A15, A17, A19, A21, GitLab·Jira(SSAFY 관리자 요청).
3. **싸방팔방 관리자 웹(A20)**: 그 사람의 관리자 계정을 비활성화하고, `SSABANGPALBANG_LOCATION_LEDGER_VIEWER_ADMIN_IDS`에서
   그 ID를 뺀다(3-4 순서로 `.env.prod` 변경, app 재생성). 빼지 않으면 회원 위치 원장을 계속 열람할 수 있다.
   거주 증빙 심사 목록은 기능을 켠 뒤부터 같은 방식으로 관리한다.
4. EC2에서 개인 OS 계정과 `authorized_keys`를 삭제한다. 공용 `K15F104T.pem`을 가졌던 사람이면 공용 키 교체를 검토한다
   (SSAFY 발급 키라 교체 가능 여부 확인 필요).
5. 그 사람이 **`.env.prod`·override·Jenkins Credential을 볼 수 있었으면** 2-3의 내부 비밀값과
   2-2 중 서버 보관 값을 교체 대상에 올린다. 우선순위는 `JWT_SECRET`, DB 비밀번호, 외부 유료 키(GMS·OpenAI·AWS) 순이다.
6. 2FA 복구 수단에 그 사람의 번호나 메일이 있으면 교체한다.
7. 심사용 테스트 계정(A22) 비밀번호를 알던 사람이면 비밀번호를 바꾸고 스토어 심사 정보도 갱신한다.

### 3-7. 핵심 관리자 부재 시

소유자가 연락되지 않을 때 누가 무엇을 할 수 있어야 하는지 정한다. 이름은 1절 부관리자 칸이 채워지면 확정된다.

| 상황 | 필요한 권한 | 대체 수행자 |
|---|---|---|
| 긴급 서버 장애 복구·롤백 | EC2 OS 계정 + NOPASSWD sudo | A14 부관리자. 2026-11-09 기준 조건을 갖춘 개인 계정은 `sangmin-f104`·`hyojeong`. 다만 ops 단계(`Invoke-F104Ops`)는 상태 폴더 `ops-228`(ubuntu 700) 쓰기가 필요해 V7 준비(4절)가 먼저다 |
| 긴급 앱 수정 배포 | EAS 빌드 권한 + Play 출시 권한 | A2·A1 부관리자 |
| 로그인 장애(키·Redirect URI) | 카카오·네이버 콘솔 편집 권한 | A4·A5 부관리자 |
| 푸시 장애 | Firebase 편집 권한 | A3 부관리자 |
| 도메인·인증서 만료 | 등록처 결제·DNS 권한, EC2 sudo | A12·A14 부관리자 |
| MR 병합 막힘(GitLab 토큰 만료) | Jenkins 관리자 + GitLab Maintainer | A15 부관리자 |

## 4. 검증 체크리스트 — 인수 조건 2

**모두 콘솔·서버에서 사람이 실행하는 항목이다.** 실행하면 5절 양식에 결과를 적는다. 운영에 영향이 있는 항목은
별도 승인 후 진행한다.

| ID | 상황 | 방법 | 통과 기준 | 운영 영향 |
|---|---|---|---|---|
| V1 | 소유자 부재 시 앱 빌드 | 부관리자 계정만으로 EAS `verify-core-aab` 빌드 | 빌드 성공, 서명 지문이 2-1과 같음 | 없음(EAS 무료 한도 1회 사용) |
| V2 | 소유자 부재 시 Play 업로드 | 부관리자가 내부 테스트 트랙에 AAB 업로드 | 업로드·검토 제출 화면까지 진행 | 없음(A1 생성 후) |
| V3 | 콘솔 편집 권한 | 부관리자가 A3~A6 설정 화면에 들어가 편집 버튼 활성 확인(저장하지 않음) | 4개 콘솔 모두 편집 가능 | 없음 |
| V4 | 업로드 키 분실 대비 | Play App Signing 등록 상태, 업로드 키 재설정 메뉴 접근 권한, EAS keystore 백업 존재 확인(실제 재설정 안 함) | 세 가지 모두 확인 | 없음 |
| V5 | 내부 토큰 교체 리허설 | **로컬·비운영 환경**에서 `REPORT_INTERNAL_TOKEN`을 새 값으로 바꿔 백엔드·AI 재생성 후 리포트 1건 생성 | 리포트 생성 성공, 한쪽만 바꾸면 실패하는 것도 확인 | 없음 |
| V6 | 팀원 탈퇴 시뮬레이션 | 테스트용 계정을 EAS·Kakao·Firebase·관리자 웹에 추가 → 3-6대로 회수 | 회수 뒤 로그인해도 접근 불가, 관리자 웹 원장 열람 거부 | 관리자 웹 ID 목록 변경은 app 재생성 |
| V7 | 소유자 부재 시 서버 복구 | 두 번째 EC2 계정 보유자가 단독으로 `Invoke-F104Ops.ps1 -Step snapshot -Target <계정>@k15f104.p.ssafy.io -KeyPath <개인 키>` 실행(읽기 전용) | 접근 사전 확인 통과 후 PASS. 사전 확인은 ① 상태 폴더 `/home/ubuntu/.config/ssabangpalbang-f104/cd/ops-228` 쓰기(sudo 없이) ② NOPASSWD `sudo -n` ③ Docker API 순서다. **두 번째 계정에 ①·②가 없으면 `OPS_STATE_NOT_WRITABLE` 또는 `SUDO_NONINTERACTIVE_UNAVAILABLE`로 FAIL**하므로 먼저 권한을 준다 | 없음(읽기 전용) |
| V8 | 2FA 복구 수단 | 각 계정의 백업 코드가 보관소에 있고, 복구 메일·전화가 운영 명의인지 확인(코드 사용 안 함) | 1절 2FA·복구 칸 전부 채워짐 | 없음 |
| V9 | 인증서 자동 갱신 | 운영 호스트 `sudo certbot renew --dry-run` | 두 도메인 모두 성공 | 없음 |
| V10 | 도메인·토큰 만료 | 등록처 도메인 만료일, Jenkins GitLab 토큰 3개 만료일 확인 | 만료일이 3-3 달력에 등록됨 | 없음 |

## 5. 기록 양식

교체·회수·검증 결과는 아래 형식으로 이 문서 6절에 추가한다. **값·토큰·비밀번호는 적지 않는다.**

```text
- 날짜(KST) / 수행자 / 확인자
- 종류: 교체 | 권한 회수 | 검증 V#
- 대상: (1절 A# 또는 2절 이름)
- 바꾼 곳: (보관 위치 식별자만)
- 확인 결과: PASS | FAIL + 확인 방법 한 줄
- 남은 일:
```

## 6. 기록

```text
- 2026-11-09 10:30~12:00 KST / Claude(사용자 승인, 운영 서버 읽기 전용) / 확인자: (미정)
- 종류: 현황 확인
- 대상: A11, A12, A14, A16, 2절 보관 위치
- 바꾼 곳: 없음(읽기만. 값은 보지 않고 키 이름·빈 값 여부·파일 경로·권한만 확인)
- 확인 결과:
  - 카카오·네이버 키 4개와 계정 삭제 문의 메일은 oauth.override.yml에 리터럴로 있고 .env.prod에도 같은 이름이 있음 → override 적용(R11)
  - Firebase 서비스 계정은 호스트 파일 firebase-adminsdk.json → 컨테이너 /run/secrets
  - Media Gateway는 compose media-gateway 컨테이너 경로(MEDIA_GATEWAY_BASE_URL=http://media-gateway)
  - MAIL_* 운영 미설정(R9), KMA_WEATHER_ALERT_SERVICE_KEY 컨테이너 미전달
  - EC2 로그인 계정 4개, NOPASSWD sudo 3개(ubuntu·sangmin-f104·hyojeong), jinwoo-f104는 docker 그룹(R10), ops-228 상태 폴더 ubuntu 700(R12)
- 남은 일: .env.prod와 override 값 일치 여부, Jenkins Credential 목록은 이번 세션 권한 정책상 확인하지 못함(H5·H6)

- 2026-11-09 11:40 KST / Claude(사용자 승인) / 확인자: (미정)
- 종류: 검증 V9
- 대상: A12 인증서
- 바꾼 곳: 없음
- 확인 결과: PASS. `sudo certbot renew --dry-run` → "all simulated renewals succeeded"(k15f104.p.ssafy.io, ssabangpalbang.kr). authenticator·installer nginx, pre/post hook 없음, certbot.timer 활성. 만료 2027-01-20 / 2027-01-25
- 남은 일: 없음

- 2026-11-09 11:45 KST / Claude / 확인자: (미정)
- 종류: 검증 V10(일부)
- 대상: A12 도메인
- 바꾼 곳: 없음
- 확인 결과: 도메인 만료 2027-10-15 KST(공개 RDAP rdap.nic.or.kr, 상태 client transfer prohibited, 네임서버 가비아). 인증서 만료일은 V9
- 남은 일: Jenkins GitLab 토큰 3개 만료일(H5), 3-3 달력 등록

- 2026-11-09 12:10 KST / Claude / 확인자: (미정)
- 종류: 검증 V5
- 대상: 2-3 REPORT_INTERNAL_TOKEN
- 바꾼 곳: 없음(로컬 격리 환경만. compose 프로젝트 inf007-report-backend-e2e-*, 운영과 이름·포트·볼륨 분리)
- 확인 결과: PASS. `RUN_REPORT_BACKEND_E2E=1 pytest tests/test_report_backend_e2e.py`(현재 작업 트리로 bootJar 다시 빌드, 백엔드+PG+Redis+Kafka 컨테이너)
  - 백엔드와 AI 워커가 같은 토큰 → 리포트 COMPLETED(e2e1)
  - 워커만 다른 토큰 → BACKEND_AUTH_ERROR로 파티션 차단, DLT로 보내지 않고 오프셋 커밋 안 함 → 같은 토큰으로 재시작하면 재처리 성공(e2e5·e2e6)
  - 첫 실행 7건 중 6 PASS, e2e1은 리포트 COMPLETED 뒤 Kafka 그룹 코디네이터 준비 전(GroupCoordinatorNotAvailable)이라 오프셋 확인만 실패 → 단독 재실행 PASS. 실행 뒤 E2E 컨테이너·볼륨 남지 않음
- 남은 일: 없음. 실제 운영 교체는 3-4 절차(수동)
```

## 7. 결정이 필요한 것

| ID | 내용 | 선택지 | 권장 | 결정 주체 |
|---|---|---|---|---|
| D1 | Play App Signing의 앱 서명 키 | (a) 지금 EAS 키를 Play에 올려 앱 서명 키로 사용 (b) Google이 새 키 생성, EAS 키는 업로드 키 | (a). 이미 배포한 테스트 APK·원스토어 산출물(같은 지문 확인됨)과 서명이 이어지고, 카카오 키 해시·`assetlinks.json`을 다시 등록하지 않아도 된다 | 131·133 담당 + 운영 명의자 |
| D2 | 팀 비밀 보관소 | 팀 비밀번호 관리자(조직 공유 금고) 또는 운영 명의 계정의 암호화 저장소 | 접근 기록과 멤버별 회수가 되는 비밀번호 관리자 | 팀 |
| D3 | 고객지원 메일 | 개인 Gmail 유지 또는 운영 명의 공용 메일로 교체 | 운영 명의 공용 메일. 바꾸면 `legal.ts`, `SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL`, Play 연락처를 같이 바꾼다 | 131 |
| D4 | 정책·약관 호스팅 | Notion 유지(운영 명의 워크스페이스로 이전) 또는 `ssabangpalbang.kr` 정적 페이지 | 운영 명의 소유로 옮긴다. URL이 바뀌면 앱·Play 등록 정보도 같이 바꾼다 | 팀 |
| D5 | 공용 EC2 키 | 계속 공유하거나 개인 OS 계정으로 전환 | 개인 계정 전환(`sangmin-f104` 방식) | 운영 담당(Dani) |

## 8. 현재 확인된 위험

| ID | 위험 | 근거 | 대응 |
|---|---|---|---|
| R1 | 앱 서명 키가 EAS 계정 안에만 있고 Play 미등록. 원스토어도 같은 키 → EAS 계정 접근을 잃으면 **두 스토어 모두** 같은 앱으로 업데이트 불가 | 2-1, 131 | 3-5의 1(keystore 백업) 먼저, A2 부관리자 지정 |
| R2 | 고객지원 메일이 개인 Gmail 하나 | `legal.ts` | D3 |
| R3 | 개인정보처리방침·약관 URL이 Notion 개인 워크스페이스로 보임 → 소유자 이탈 시 Play 정책 위반 | `legal.ts` | D4 |
| R4 | GMS 키·EC2·도메인 `k15f104.p.ssafy.io`·GPU 서버가 SSAFY 자원 → 교육 종료 후 유효성 미확인 | 137 | 137 후속(대체 호스팅·키 이전 계획) |
| R5 | 카카오 REST 키가 앱 번들·서버·웹 검색에 같은 값으로 쓰여 교체 비용이 큼 | 2-2 | 교체 시 3-4의 앱 번들 규칙 적용 |
| R6 | 공용 EC2 키는 개인별로 회수할 수 없음 | A14 | D5 |
| R7 | 1절 소유자·부관리자·2FA 칸이 대부분 비어 있음 | 이 문서 | 각 콘솔 확인 후 채움(9절 담당자별 요청) |
| R8 | 서버 비밀값을 범용으로 교체하는 검증된 ops 단계가 없음 | 3-4 | 수동 절차로 운영, 범용 단계는 별도 MR(`deferred-work.md`) |
| R9 | 운영 SMTP 미설정 → 비밀번호 재설정 코드 메일이 발송되지 않음(`NoOpEmailSender`) | A11, 2026-11-09 컨테이너 확인 | 제공자·발신 계정 결정 후 `.env.prod` `MAIL_*` 설정(`deferred-work.md`) |
| R10 | `jinwoo-f104`가 `docker` 그룹이라 sudo 없이도 사실상 root와 같은 권한(컨테이너로 호스트 파일·비밀값 접근 가능) | A14 | 3-6 회수 대상에 docker 그룹 포함. 필요 권한인지 Dani 확인 |
| R11 | 카카오·네이버 키가 `.env.prod`와 `oauth.override.yml` 두 곳에 있고 override가 적용됨 → `.env.prod`만 고치면 반영 안 됨 | 2-2, 2026-11-09 확인 | 교체는 override 기준. `.env.prod` 사본 정리(`deferred-work.md`) |
| R12 | 두 번째 EC2 계정으로는 ops 단계 실행 불가(상태 폴더 `ops-228`가 ubuntu 700) → 소유자 부재 시 검증된 복구 경로가 공용 키뿐 | V7 사전 조건, 2026-11-09 확인 | Dani가 개인 계정에 상태 폴더 쓰기 권한(그룹 등)을 주고 V7 실행 |

## 9. 사람이 해야 남은 일 (2026-11-09 기준)

저장소·운영 서버 읽기·로컬 검증으로 할 수 있는 것은 6절에 기록했다. 아래는 콘솔 로그인, 권한 부여, 팀 결정이 필요해서 남은 것이다.

| # | 할 일 | 대상 | 누가 |
|---|---|---|---|
| H1 | 팀 결정 D1~D5(7절). **D2(비밀 보관소)가 먼저**: 정해져야 keystore 백업(R1)·2FA 백업 코드 보관(V8)을 시작할 수 있다 | 7절 | 팀, Dani |
| H2 | EAS keystore 백업(3-5의 1, R1 대응). `p6ix-ssafy` Owner가 `eas credentials`로 내려받아 D2 보관소에 넣는다 | A2 | EAS Owner(`p6ix`) |
| H3 | 각 콘솔에서 소유자·멤버·2FA·복구 수단 확인 후 1절 칸 채우기 | A2~A6, A8~A10, A12, A15, A17, A19, A21, A7(GMS 유효 기간) | 각 계정 소유자 |
| H4 | 부관리자 초대(계정마다 소유자와 다른 사람 1명 이상)와 2FA 켜기 | 1절 전체 | 각 계정 소유자 |
| H5 | Jenkins의 GitLab 토큰 3개 만료일 확인 → 3-3 달력 등록(V10 남은 부분) | A15, 2-3 | Jenkins 관리자 |
| H6 | 공용 키 `K15F104T.pem` 보유자 목록, EC2 개인 계정별 실제 사용자 확인. `jinwoo-f104`의 docker 그룹이 필요한지 판단(R10) | A14 | Dani |
| H7 | V7 준비: 개인 EC2 계정(`sangmin-f104` 또는 `hyojeong`)에 ops 상태 폴더 쓰기 권한을 준 뒤 그 계정 보유자가 V7 실행(R12) | A14, V7 | Dani + 계정 보유자 |
| H8 | V1·V3·V6·V8: 부관리자가 정해진 뒤 실행 | 4절 | 부관리자 |
| H9 | Play 개발자 계정 생성 → A1·V2·V4·D1 진행 | A1, 131 | 131 담당 |
| H10 | 운영 SMTP 제공자·발신 계정 결정(R9) | A11 | 팀 |
