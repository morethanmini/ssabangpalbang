# 싸방팔방 외부 서비스 정보

> 작성 기준: 2026-11-17 · `origin/develop` commit `f4f34f69`

프로젝트가 쓰는 외부 서비스의 용도, 가입·발급 방법, 넣어야 하는 설정 키를 정리한다. 실제 키 값은 적지 않는다. 값은 운영 서버의 `infra/.env.prod`와 EAS 환경변수에 있다(`README.md` 6.2절).

## 1. 한눈에 보기

| 서비스 | 용도 | 필수 여부 | 키를 넣는 곳 |
|---|---|---|---|
| Kakao Developers | 카카오 로그인, 주소→좌표, 주변 시설, 도보 경로 | 로그인·지오코딩에 필수 | Backend, 앱, 관리자 웹 |
| Naver Developers | 네이버 로그인 | 네이버 로그인에 필수 | Backend, 앱 |
| Mapbox | 앱 지도, 임장 도보 경로 | 필수 | 앱 |
| Firebase Cloud Messaging | Android 푸시 알림 | 푸시에 필수 | 앱, Backend |
| 공공데이터포털 | 아파트 단지·실거래가 적재, 기상특보 | 데이터 적재에 필수 | Backend |
| Open-Meteo | 홈 화면 날씨·미세먼지 | 키 없음 | — |
| SSAFY GMS | LLM(체크리스트, 리포트, 챗봇, 사진 항목 추천) | AI 기능에 필수 | AI 서버 |
| Hugging Face Hub | 임베딩·음성 인식 모델 내려받기 | 키 없음 | — |
| OpenAI API | 음성 인식(대체 경로) | 선택 | AI 서버 |
| AWS S3 | 사진·음성 파일 저장 | 사진·음성에 필수 | Media Gateway |
| GPU 서버(워커) | 사진 가리기, 사진 관찰(VLM), 음성 처리 | 사진 AI 분석에 필수 | Backend(토큰) |
| SMTP | 비밀번호 재설정 메일 | 선택 | Backend |
| Expo EAS | APK·AAB 빌드와 서명 | 앱 빌드에 필수 | 개발자 계정 |
| GitLab·Jenkins | 소스, CI/CD | 배포 자동화에 필수 | 서버 |
| Let's Encrypt | HTTPS 인증서 | 필수 | 서버 |
| 도메인 `ssabangpalbang.kr` | 공유 링크, 관리자 웹, 랜딩 | 선택 | DNS |
| Mattermost | 장애 알림 | 선택 | 서버 |

Android 앱을 등록할 때 공통으로 쓰는 값: 패키지명 `com.ssafy.ssabangpalbang`, 딥링크 scheme `ssabangpalbang`.

## 2. 인증·지도·알림

### 2.1 Kakao Developers

- 가입: <https://developers.kakao.com> → 내 애플리케이션 → 애플리케이션 추가
- 쓰는 기능과 호출 위치

  | 기능 | API | 코드 |
  |---|---|---|
  | 카카오 로그인 | `kauth.kakao.com/oauth/authorize`, `/oauth/token`, `kapi.kakao.com/v2/user/me` | 앱 `frontend/src/features/auth/oauth.ts`, Backend `auth/oauth/KakaoOAuthClient.java` |
  | 주소 → 좌표(적재, 관리자 등록, 미매칭 실거래 거리 추천) | `dapi.kakao.com/v2/local/search/address.json` | `apartment/dataload/client/KakaoGeocodingClient.java` |
  | 주변 시설(임장 경유지) | `dapi.kakao.com/v2/local/search/category.json` | `fieldvisit/client/KakaoLocalPoiClient.java` |
  | 도보 경로 | `dapi.kakao.com/v2/routing/walk` | `fieldvisit/client/KakaoWalkingRouteClient.java` |
  | 좌표 → 자치구(홈 날씨) | `dapi.kakao.com/v2/local/geo/coord2regioncode.json` | `home/weather/KakaoRegionClient.java` |
  | 관리자 웹 지도 | Kakao Maps JavaScript SDK | `admin/src/components/apartment/kakao/` |
  | 챗봇 웹 검색(운영에서는 꺼 둠) | `dapi.kakao.com/v2/search/{web,blog}` | `ai/app/providers/web_search_provider.py` |

- 콘솔 설정
  1. 앱 키에서 **네이티브 앱 키**, **REST API 키**, **JavaScript 키**를 확인한다.
  2. 플랫폼 → Android: 패키지명 `com.ssafy.ssabangpalbang`과 서명 인증서의 키 해시를 등록한다(개발용·배포용 각각).
  3. 플랫폼 → Web: 관리자 웹 도메인을 등록한다(JavaScript 키 사용).
  4. 카카오 로그인을 켜고 Redirect URI를 등록한다.
     - `https://<API 도메인>/oauth/kakao/callback` (앱 로그인. 운영은 `https://k15f104.p.ssafy.io/oauth/kakao/callback`)
     - `https://<공식 도메인>/account/delete/oauth/kakao/callback` (웹 계정 삭제 본인 확인. 운영은 `https://ssabangpalbang.kr/…`)
  5. 동의 항목에서 닉네임·이메일 등 필요한 항목을 설정한다.
  6. 보안에서 Client Secret을 쓰면 값을 Backend에 넣는다.
- 설정 키

  | 키 | 넣는 곳 | 값 |
  |---|---|---|
  | `KAKAO_REST_API_KEY` | Backend | REST API 키 |
  | `KAKAO_CLIENT_SECRET` | Backend | Client Secret(쓸 때만) |
  | `EXPO_PUBLIC_KAKAO_APP_KEY` | 앱 | 네이티브 앱 키 |
  | `EXPO_PUBLIC_KAKAO_REST_API_KEY` | 앱 | REST API 키 |
  | `VITE_KAKAO_MAP_APP_KEY` | 관리자 웹 | JavaScript 키. 비우면 OpenStreetMap 지도로 동작 |
  | `WEB_SEARCH_PROVIDER`, `WEB_SEARCH_API_KEY` | AI 서버 | 챗봇 웹 검색을 켤 때만. 콘솔에서 "다음 검색"도 켜야 한다 |

- 키가 없을 때: Backend는 뜨고, 카카오 로그인·지오코딩·경로만 실패한다. 앱 배포 빌드는 키가 없으면 빌드가 멈춘다.

### 2.2 Naver Developers

- 가입: <https://developers.naver.com> → Application → 애플리케이션 등록 → 사용 API "네이버 로그인"
- 호출: `nid.naver.com/oauth2.0/authorize`, `/token`, `openapi.naver.com/v1/nid/me` (Backend `auth/oauth/NaverOAuthClient.java`)
- 콘솔 설정: 서비스 환경에 Android(패키지명 `com.ssafy.ssabangpalbang`)와 Web을 추가하고 Callback URL을 등록한다.
  - `https://<API 도메인>/oauth/naver/callback`
  - `https://<공식 도메인>/account/delete/oauth/naver/callback`
- 설정 키: Backend `NAVER_CLIENT_ID`, `NAVER_CLIENT_SECRET` / 앱 `EXPO_PUBLIC_NAVER_CLIENT_ID`

### 2.3 Mapbox

- 가입: <https://account.mapbox.com> → Tokens에서 공개 토큰(`pk.`로 시작)을 만든다.
- 용도: 앱 지도 표시(`@rnmapbox/maps` 10.3.5), 임장 도보 경로(Directions API `api.mapbox.com/directions/v5/mapbox/walking/`)
- 설정 키: 앱 `EXPO_PUBLIC_MAPBOX_TOKEN`
- 비밀 다운로드 토큰(`sk.`)은 쓰지 않는다. 공개 토큰은 앱에 들어가므로 콘솔에서 사용 범위를 제한한다.

### 2.4 Firebase Cloud Messaging

- 가입: <https://console.firebase.google.com> → 프로젝트 만들기 → Android 앱 추가(패키지명 `com.ssafy.ssabangpalbang`)
- 필요한 파일 두 가지

  | 파일 | 받는 곳 | 쓰는 곳 |
  |---|---|---|
  | `google-services.json` | 프로젝트 설정 → 내 앱 | 앱 빌드. 로컬은 `frontend/app/google-services.json`, EAS는 파일 비밀로 등록하고 `GOOGLE_SERVICES_JSON`에 경로를 넣는다 |
  | 서비스 계정 키 JSON | 프로젝트 설정 → 서비스 계정 → 새 비공개 키 생성 | Backend. 운영 서버 `/home/ubuntu/.config/ssabangpalbang-f104/firebase-adminsdk.json`을 Compose secret으로 컨테이너의 `/run/secrets/firebase-service-account.json`에 연결한다 |

- 설정 키: Backend `FCM_ENABLED=true`, `FCM_SERVICE_ACCOUNT_PATH`
- 두 파일은 같은 Firebase 프로젝트의 것이어야 한다.
- 꺼져 있을 때: 푸시만 보내지 않고 앱 안 알림 목록은 정상 동작한다.

### 2.5 SMTP(메일)

- 용도: 비밀번호 재설정 인증 코드 메일(Backend `auth/email/SmtpEmailSender.java`)
- 아무 SMTP 서비스나 쓸 수 있다(STARTTLS, 포트 587).
- 설정 키: `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`
- 운영은 현재 설정하지 않았다. `MAIL_HOST`가 비면 메일을 보내지 않고 경고 로그만 남긴다.

## 3. 데이터·AI·저장소

### 3.1 공공데이터포털

- 가입: <https://www.data.go.kr> → 회원가입 → 아래 API마다 "활용신청" → 마이페이지에서 일반 인증키 확인
- 신청할 API

  | API | 용도 | 기본 주소 |
  |---|---|---|
  | 국토교통부 아파트 매매 실거래가 상세 자료 | 실거래 적재 | `apis.data.go.kr/1613000/RTMSDataSvcAptTradeDev/getRTMSDataSvcAptTradeDev` |
  | 국토교통부 공동주택 단지 목록(K-apt) | 아파트 목록 동기화 | `apis.data.go.kr/1613000/AptListService4/getSigunguAptList4` |
  | 국토교통부 공동주택 기본 정보(K-apt) | 단지 기본·상세 정보 | `apis.data.go.kr/1613000/AptBasisInfoServiceV5/getAphusBassInfoV5`, `getAphusDtlInfoV5` |
  | 기상청 기상특보 조회 | 홈 화면 특보 | `apis.data.go.kr/1360000/WthrWrnInfoService` |

- 설정 키: Backend `PUBLIC_DATA_SERVICE_KEY`(실거래·K-apt 공용), `KMA_WEATHER_ALERT_SERVICE_KEY`(기상특보)
- 주의
  - 개발 계정은 API별 하루 호출 한도가 있다. 서울 전체를 처음 적재하면 한도를 넘을 수 있어 운영 계정 전환을 신청한다.
  - K-apt는 호출 간격이 짧으면 거절한다. 기본 2초 간격(`DATALOAD_KAPT_REQUEST_DELAY_MS`)이며 서울 전체 동기화에 3~4시간 걸린다.
  - 공급자가 API 버전을 바꾸면 `DATALOAD_*_URL`로 주소만 바꿀 수 있다.
  - 기상특보 키는 현재 운영 Compose에 전달하지 않아 운영에서는 특보가 표시되지 않는다.
- 적재 절차: `docs/BATCH_INGEST.md`

### 3.2 Open-Meteo

- 용도: 홈 화면 기온·날씨·미세먼지 (`api.open-meteo.com/v1/forecast`, `air-quality-api.open-meteo.com/v1/air-quality`)
- 가입과 키가 필요 없다. 서버에서 외부로 나가는 통신만 열려 있으면 된다.

### 3.3 SSAFY GMS(LLM)

- 발급: SSAFY GMS 포털에서 프로젝트용 키를 받는다.
- 용도와 모델(운영 기준)

  | 기능 | 모델 | 주소 |
  |---|---|---|
  | 체크리스트 생성·항목 선택, AI 리포트, 챗봇, 사진 항목 추천 | `gemini-3.5-flash` | `https://gms.ssafy.io/gmsapi/generativelanguage.googleapis.com` |
  | 모델 비교 평가(서비스 동작과 무관) | Gemini, GPT, Claude | GMS의 각 제공사 경로 |

- 설정 키: AI 서버 `GMS_KEY`(Compose가 `AI_API_KEY`로 넘긴다), `AI_PROVIDER=gms-gemini`, `AI_API_BASE_URL`, `AI_MODEL`
- 챗봇이나 사진 추천만 다른 모델로 바꾸려면 `CHATBOT_AI_*`, `PHOTO_SUGGESTION_AI_*`를 넣는다. OpenAI 호환 주소(`https://gms.ssafy.io/gmsapi/api.openai.com/v1`)도 쓸 수 있다.
- 키가 없을 때: 체크리스트는 기본 양식으로 제공되고, 리포트·챗봇은 실패한다.
- 리포트 본문 생성이 25초 넘게 걸릴 때가 있어 운영은 `AI_READ_TIMEOUT=45`로 늘렸다.

### 3.4 AWS S3와 Media Gateway

- 용도: 임장 사진, 음성 녹음, 커뮤니티 사진 저장. 앱은 Media Gateway가 발급한 서명 주소로 S3에 직접 올리고 받는다.
- 준비
  1. AWS 콘솔에서 S3 버킷을 만든다(리전 `ap-northeast-2`, 퍼블릭 액세스 차단).
  2. IAM 사용자를 만들고 그 버킷에만 `s3:GetObject`, `s3:PutObject`, `s3:DeleteObject`, `s3:ListBucket`을 허용한다(Media Gateway가 객체 조회·복사·삭제와 서명 주소 발급을 한다). 액세스 키를 발급한다.
- 설정 키

  | 키 | 넣는 곳 |
  |---|---|
  | `MEDIA_S3_BUCKET`, `MEDIA_AWS_REGION`, `MEDIA_AWS_ACCESS_KEY_ID`, `MEDIA_AWS_SECRET_ACCESS_KEY` | `infra/.env.prod` → Media Gateway 컨테이너 |
  | `MEDIA_GATEWAY_INTERNAL_TOKEN`(32자 이상 임의 값) | Media Gateway, Backend, AI 서버가 같은 값 사용 |
  | `MEDIA_GATEWAY_ENABLED=true`, `MEDIA_GATEWAY_BASE_URL=http://media-gateway:8090` | Backend, AI 서버 |

- Media Gateway는 이 저장소의 `media-gateway/`이며 Compose `media` 프로필로 띄운다.
- 로컬에서 AWS 없이 시험하려면 MinIO 같은 S3 호환 저장소를 `MEDIA_S3_ENDPOINT_URL`로 연결한다.

### 3.5 GPU 서버(워커)

- 용도
  - 공개용 사진의 얼굴·차량 번호판 가리기
  - 사진 관찰: 시각 언어 모델(VLM)로 사진에 보이는 내용을 문장으로 만든다. 앱의 "사진 한 장으로 여러 항목 기록"이 이 결과를 쓴다
  - 음성 인식·음성 합성 보조
- 방식: 워커가 Backend의 `/internal/v1/deidentification/**`를 주기적으로 조회해 일감을 가져가고 결과를 돌려준다. Backend가 GPU 서버를 호출하지 않으므로 GPU 서버에 인바운드 포트를 열 필요가 없다. Nginx가 `/internal/**`를 막고 있어 워커는 터널로 접속한다.
- 워커 코드와 모델은 이 저장소에 없고 GPU 서버에서 따로 관리한다. 주고받는 형식은 `docs/DEIDENTIFICATION_WORKER_API.md`, `docs/contracts/ai-015-gpu-stt-worker.md`, `docs/contracts/ai-019-gpu-tts-worker.md`에 있다.
- 설정 키: Backend `DEIDENTIFICATION_ENABLED=true`, `DEIDENTIFICATION_INTERNAL_TOKEN`(워커와 같은 값, 32자 이상), `PHOTO_DRAFT_ANALYSIS_ENABLED=true`, `STT_GPU_WORKER_ENABLED`, `TTS_GPU_WORKER_ENABLED`
- 워커가 없을 때: 사진 AI 분석과 공개용 사진 가리기가 끝나지 않는다. 사진 저장·메모·리포트 등 나머지는 동작한다.

### 3.6 Hugging Face Hub(모델 내려받기)

- AI 서버가 처음 뜰 때 다음 모델을 내려받아 볼륨에 저장한다. 계정과 키는 필요 없다.

  | 모델 | 용도 |
  |---|---|
  | `dragonkue/multilingual-e5-small-ko-v2` | 임베딩(챗봇 검색, 음성 메모를 체크리스트 항목에 나누기) |
  | faster-whisper `large-v3-turbo` | 음성 인식 |

### 3.7 OpenAI API(선택)

- 용도: 음성 인식을 OpenAI Whisper API로 처리하는 대체 경로. 운영은 현재 컨테이너 안의 faster-whisper를 쓰므로 필요 없다.
- 쓰려면: <https://platform.openai.com>에서 키를 발급하고 `STT_PROVIDER=openai`, `STT_MODEL=whisper-1`, `STT_OPENAI_API_KEY`, `STT_OPENAI_BASE_URL=https://api.openai.com/v1`을 넣는다. 사용량만큼 요금이 나온다.

## 4. 빌드·배포·운영

### 4.1 Expo EAS

- 가입: <https://expo.dev> → 계정 생성 → `npx eas-cli login`
- 용도: Android APK·AAB 빌드, 서명 키 보관, 빌드용 환경변수와 파일 비밀 관리
- 프로젝트 연결 정보는 `frontend/app.config.ts`에 있다. 다른 계정으로 옮기면 `npx eas-cli init`으로 프로젝트를 새로 연결한다.
- EAS에 등록할 값: `EXPO_PUBLIC_API_BASE_URL`, `EXPO_PUBLIC_WS_URL`, `EXPO_PUBLIC_MAPBOX_TOKEN`, `EXPO_PUBLIC_KAKAO_APP_KEY`, `EXPO_PUBLIC_KAKAO_REST_API_KEY`, `EXPO_PUBLIC_NAVER_CLIENT_ID`, 파일 비밀 `GOOGLE_SERVICES_JSON`
- 서명 키를 바꾸면 카카오 콘솔의 키 해시와 앱 링크 파일(`assetlinks.json`)의 SHA-256도 바꿔야 한다.

### 4.2 GitLab

- 저장소: `https://lab.ssafy.com/s15-final/S15P31F104`
- Jenkins가 저장소를 읽고 MR 상태를 쓰기 위한 액세스 토큰이 필요하다. Jenkins Credential ID는 `f104-gitlab-readonly`, `f104-gitlab-status-token`, `f104-gitlab-migration-status`다.

### 4.3 Jenkins

- 운영 서버에서 Docker 컨테이너(`f104-jenkins-v2`)로 돈다. 외부에 열지 않고 SSH 터널로 접속한다.
- 잡: `F104-backend-ci`(develop 빌드), `F104-mr-verify`(MR 검증), `F104-flyway-guard`(마이그레이션 검사)
- 흐름은 `README.md` 4.6절에 있다.

### 4.4 Let's Encrypt

- Certbot으로 인증서를 발급하고 `certbot.timer`가 자동 갱신한다. 발급 절차는 `README.md` 4.2절에 있다.
- 도메인의 DNS가 서버를 가리키고 80 포트가 열려 있어야 한다.

### 4.5 도메인

- `k15f104.p.ssafy.io`: SSAFY가 제공한 서버 주소. 앱의 API 주소로 쓴다.
- `ssabangpalbang.kr`: 팀이 등록한 도메인. 공유 링크, 앱 링크, 계정 삭제 페이지, 관리자 웹(`/admin/`), 랜딩 페이지에 쓴다. DNS A 레코드를 서버 IP로 둔다.

### 4.6 Mattermost(장애 알림)

- 채널에 수신 웹훅을 만들고 주소를 서버의 `/etc/f104-health-alert/webhook.url`에 저장한다.
- `infra/monitoring/f104-health-alert`가 Health 실패, 디스크 부족, 백업 지연을 알린다.

### 4.7 스토어

- ONE store 출시용 APK는 `scripts/prepare-onestore-apk.ps1`로 준비한다(`onestore-release/`). 스토어 개발자 계정이 필요하다.

## 5. 키 없이 쓰는 외부 자원

| 자원 | 용도 |
|---|---|
| OpenStreetMap 타일 | 관리자 웹 지도(카카오 JavaScript 키가 없을 때) |
| Docker Hub 이미지 | `pgvector/pgvector`, `redis`, `apache/kafka`, `eclipse-temurin`, `python` |
| Notion 공개 페이지 | 개인정보처리방침·이용약관 링크(`frontend/src/constants/legal.ts`) |

## 6. 새 환경으로 옮길 때 다시 등록할 것

1. 카카오·네이버 콘솔: Redirect URI(API 도메인, 공식 도메인 두 가지), Android 키 해시, Web 도메인
2. Mapbox: 토큰 사용 범위
3. Firebase: 프로젝트를 새로 만들었다면 `google-services.json`과 서비스 계정 키 둘 다 교체
4. 공공데이터포털: 계정이 바뀌면 API 4종 활용신청
5. AWS: 버킷, IAM 키
6. GMS: 키
7. EAS: 프로젝트 연결, 환경변수, 서명 키
8. DNS와 TLS 인증서
