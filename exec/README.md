# 싸방팔방 포팅 매뉴얼

> 작성 기준: 2026-11-17 · `origin/develop` commit `f4f34f693ea91add403e818d19bb9498667cef3d`(운영 서버에 배포된 버전)
> 프로젝트: 싸방팔방 — 아파트 임장 스터디·현장 기록·AI 리포트 Android 앱

이 문서는 GitLab에서 저장소를 clone한 뒤 로컬에서 빌드·실행하거나 Ubuntu 서버에 배포하는 절차를 정리한다. 비밀번호, 토큰, 인증서 개인키, Firebase 서비스 계정 JSON 같은 실제 비밀값은 이 폴더와 Git에 넣지 않는다. 문서에는 키 이름과 발급 방법만 적는다.

## 0. 제출 파일 구성

```text
exec/
├─ README.md                 # 포팅 매뉴얼(이 문서): 빌드·배포, 버전, 환경변수, 설정 파일 목록
├─ EXTERNAL_SERVICES.md      # 외부 서비스 가입·키 발급·설정 정보
├─ DEMO_SCENARIO.md          # 시연 시나리오(화면별·클릭별)
└─ database/
   ├─ README.md              # DB 덤프 설명과 복원 방법
   ├─ ssabangpalbang_prod_20261117.sql.gz         # 운영 DB 전체 덤프(Flyway V118)
   └─ ssabangpalbang_prod_20261117.sql.gz.sha256
```

| 요구 항목 | 위치 |
|---|---|
| 1. 빌드·배포 문서(버전, 환경변수, 배포 특이사항, 계정·프로퍼티 파일 목록) | 이 문서 1~7절 |
| 2. 외부 서비스 정보 | [`EXTERNAL_SERVICES.md`](EXTERNAL_SERVICES.md) |
| 3. DB 덤프 최신본 | [`database/`](database/README.md) |
| 4. 시연 시나리오 | [`DEMO_SCENARIO.md`](DEMO_SCENARIO.md) |

설계 산출물은 저장소 루트에 있다: `Architecture.png`(시스템 구성도), `ERD/`(도메인별 ERD 이미지 5장), `docs/ERD.md`, `docs/API.md`.

## 1. 시스템 구성과 버전

### 1.1 구성

```text
Android 앱 ──HTTPS /api/*, WSS /ws──┐
관리자 웹(브라우저) ──HTTPS /admin/──┤
                                     ▼
                     Nginx (80/443, TLS, 정적 파일)
                                     │ 127.0.0.1:8080
                                     ▼
                           Spring Boot (app)
        ┌──────────────┬────────────┼────────────┬───────────────┐
        ▼              ▼            ▼            ▼               ▼
  PostgreSQL 17     Redis 7      Kafka 4     FastAPI AI     Media Gateway
  (pgvector,                                  (ai, 8000)     (8090) ──► AWS S3
   PostGIS)                                       │
                                                  ▼
                                    SSAFY GMS(LLM), 로컬 STT·임베딩 모델

  GPU 워커(별도 GPU 서버) ──폴링──► Spring Boot /internal/v1/deidentification/**
   사진 가리기·사진 관찰(VLM)·음성 처리
```

- 외부에 여는 포트는 80과 443뿐이다. Spring Boot는 호스트 `127.0.0.1:8080`에만 묶이고, AI·Media Gateway·PostgreSQL·Redis·Kafka는 Docker 내부 네트워크에서만 접근한다.
- Nginx는 `/internal/**`를 프록시하지 않는다. GPU 워커는 별도 터널로 백엔드를 폴링한다.
- 저장소는 모노레포다: `frontend/`(Android 앱), `backend/`(Spring Boot), `ai/`(FastAPI), `media-gateway/`(FastAPI), `admin/`(관리자 웹), `infra/`(Compose·Nginx·CI/CD·백업).

### 1.2 제품과 버전

| 영역 | 제품·버전 | 근거 |
|---|---|---|
| JVM | Java 17 (빌드 `eclipse-temurin:17-jdk-jammy`, 실행 `eclipse-temurin:17-jre-jammy`) | `backend/build.gradle`, `backend/Dockerfile` |
| Backend | Spring Boot 3.5.16, Gradle Wrapper 8.14.3 | `backend/build.gradle`, `backend/gradle/wrapper/gradle-wrapper.properties` |
| Backend 주요 라이브러리 | Spring Data JPA, QueryDSL 5.1.0, Flyway, Spring Batch, Spring Kafka, WebSocket(STOMP), springdoc 2.8.17, firebase-admin 9.4.3, jjwt 0.13.0 | `backend/build.gradle` |
| WAS | Spring Boot 내장 Tomcat, 포트 8080. 별도 외장 WAS 없음 | `application.yaml` |
| 웹서버 | Nginx 1.24.0 (Ubuntu 패키지), Certbot 2.9.0 (Let's Encrypt) | 운영 서버 |
| AI 서버 | Python 3.12, FastAPI 0.115 이상, Uvicorn 0.32 이상, sentence-transformers 3.3 이상, faster-whisper 1.1 이상, aiokafka 0.12 이상 | `ai/Dockerfile`, `ai/requirements.txt` |
| Media Gateway | Python 3.12, FastAPI 0.115 이상, boto3 1.35 이상, 포트 8090 | `media-gateway/Dockerfile`, `requirements.txt` |
| Android 앱 | Node.js 22.13.0 이상, Expo SDK 57(`~57.0.32`), React Native 0.86.3, React 19.2.3, TypeScript 6.0.3, expo-router 57, `@rnmapbox/maps` 10.3.5 | `frontend/package.json` |
| Android SDK | compileSdk 36, targetSdk 36, minSdk 24, Build-Tools 36.0.0, NDK 27.1.12297006, AGP 8.12.0, Kotlin 2.1.20 | React Native 0.86 버전 카탈로그, `frontend/app.config.ts` |
| 관리자 웹 | Vite 7, React 19.2.3, Ant Design 6, TypeScript 6.0.3 | `admin/package.json` |
| DB | PostgreSQL 17.10 + pgvector 0.8.5 + PostGIS 3.6 (이미지 `pgvector/pgvector:0.8.5-pg17-trixie` + `postgresql-17-postgis-3`) | `infra/postgres/Dockerfile` |
| 캐시 | Redis 7.4.9 (`redis:7.4.9-alpine`) | Compose |
| 메시지 브로커 | Apache Kafka 4.3.1, KRaft 단일 노드 | Compose |
| 컨테이너 | Docker Engine 29.9, Docker Compose v5.6 | 운영 서버 |
| 서버 OS | Ubuntu 24.04 LTS (AWS EC2, 4 vCPU, 메모리 16GB, 디스크 310GB) | 운영 서버 |
| CI/CD | GitLab(lab.ssafy.com) + Jenkins(Docker 컨테이너) + 서버 systemd 타이머 | 4.6절 |
| 공통 | UTF-8, LF, 시간대 `Asia/Seoul` | Compose, 애플리케이션 설정 |

### 1.3 개발 도구(IDE)

| 도구 | 버전 | 용도 |
|---|---|---|
| Visual Studio Code | 1.146.0 | Frontend·Backend·AI·Infra 전체 편집 |
| Android Studio | 2026.1.2 (빌드 AI-261.25134.95) | Android SDK·에뮬레이터 관리, 네이티브 빌드 확인 |

Android 식별자: application ID `com.ssafy.ssabangpalbang`, 딥링크 scheme `ssabangpalbang`, 앱 버전 1.0.1.

## 2. 저장소 clone 후 로컬 실행

### 2.1 사전 준비

- Git
- JDK 17
- Node.js 22.13.0 이상
- Docker Engine(또는 Docker Desktop)과 Docker Compose v2 이상
- Android SDK Platform 36, Build-Tools 36.0.0, Platform-Tools, Emulator
- Android 에뮬레이터 또는 USB 디버깅을 켠 실제 기기

```bash
git --version
java -version
node -v
docker version
docker compose version
adb devices
```

### 2.2 clone

```bash
git clone https://lab.ssafy.com/s15-final/S15P31F104.git
cd S15P31F104
git switch develop
```

### 2.3 로컬 환경변수

```bash
cp infra/.env.example infra/.env.local          # Linux/macOS
```

```powershell
Copy-Item infra\.env.example infra\.env.local   # Windows PowerShell
```

최소 기동에 필요한 값:

| 변수 | 설명 | 로컬 값 |
|---|---|---|
| `POSTGRES_HOST`, `POSTGRES_PORT` | PostgreSQL 주소 | `localhost`, `5432` |
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | DB 이름·계정 | 예시 파일 값 사용 가능 |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | Redis | `localhost`, `6379`, 임의 비밀번호 |
| `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_PORT`, `KAFKA_CLUSTER_ID` | Kafka | `localhost:9092`, `9092`, 예시 파일 값 |
| `JWT_SECRET` | JWT 서명키. **필수**(없으면 Backend가 기동하지 않는다) | 아래 명령으로 만든 값 |

```bash
openssl rand -base64 32
```

AI 기능(체크리스트 생성, 리포트, 챗봇)까지 쓰려면 `GMS_KEY`를, 지오코딩·경로를 쓰려면 `KAKAO_REST_API_KEY`를 추가로 넣는다. 넣지 않아도 앱은 뜨고, 체크리스트는 기본 양식으로 제공된다. 전체 변수는 5절에 있다.

### 2.4 PostgreSQL·Redis·Kafka·AI 실행

저장소 루트에서 실행한다.

```bash
docker compose --env-file infra/.env.local -f infra/docker-compose.local.yml up -d --build
docker compose --env-file infra/.env.local -f infra/docker-compose.local.yml ps
```

- `postgres`, `redis`, `kafka`, `ai`가 `healthy`가 되어야 한다. AI는 처음에 모델을 내려받느라 몇 분 걸릴 수 있다.
- `kafka-report-topic-init`은 토픽을 만들고 끝나는 서비스라 `Exited (0)`이 정상이다.
- Media Gateway(사진·음성 저장)는 `--profile media`를 붙였을 때만 뜬다. S3 버킷과 자격증명이 필요하다(`EXTERNAL_SERVICES.md` 3.4절).
- 운영 데이터를 넣고 시작하려면 **Backend를 띄우기 전에** `database/README.md` 2.1절대로 덤프를 복원한다.

종료는 `down`이다. `down -v`는 DB·모델 캐시 볼륨까지 지운다.

### 2.5 Backend 실행

```bash
cd backend
SPRING_PROFILES_ACTIVE=local ./gradlew bootRun        # Linux/macOS
```

```powershell
cd backend
$env:SPRING_PROFILES_ACTIVE = 'local'
.\gradlew.bat bootRun                                  # Windows
```

- `local` 프로필은 `../infra/.env.local`을 자동으로 읽는다. 그래서 반드시 `backend/` 폴더에서 실행한다.
- 시작할 때 Flyway가 `V1`부터 `V118`까지 적용한다. Hibernate `ddl-auto`는 `none`이다.

확인 주소:

```text
Health       http://localhost:8080/actuator/health
Swagger UI   http://localhost:8080/swagger-ui/index.html
AI Health    http://localhost:8000/health
```

### 2.6 Android 앱 실행

```bash
cd frontend
npm ci
cp .env.example .env.local
```

`frontend/.env.local`:

```dotenv
EXPO_PUBLIC_API_BASE_URL=http://10.0.2.2:8080
EXPO_PUBLIC_WS_URL=ws://10.0.2.2:8080/ws
EXPO_PUBLIC_MAPBOX_TOKEN=pk.<Mapbox 공개 토큰>
EXPO_PUBLIC_KAKAO_APP_KEY=<카카오 네이티브 앱 키>
EXPO_PUBLIC_KAKAO_REST_API_KEY=<카카오 REST API 키>
EXPO_PUBLIC_NAVER_CLIENT_ID=<네이버 Client ID>
EXPO_PUBLIC_DEMO_MODE_ENABLED=false
```

- `10.0.2.2`는 에뮬레이터에서 개발 PC를 가리키는 주소다. 실제 기기는 개발 PC의 같은 네트워크 IP를 쓴다.
- `EXPO_PUBLIC_*` 값은 앱 안에 그대로 들어가므로 서버 비밀값을 넣으면 안 된다.
- 푸시 알림을 쓸 때만 `GOOGLE_SERVICES_JSON=./app/google-services.json`을 추가하고 Firebase에서 받은 파일을 그 경로에 둔다.

이 앱은 Mapbox·카카오 로그인 같은 네이티브 모듈을 쓰므로 Expo Go로는 실행되지 않는다. 개발 빌드를 만든다.

```bash
npm run prebuild          # android/ 폴더 생성
npx expo run:android      # 빌드 후 에뮬레이터·기기에 설치
```

네이티브 설정을 바꾸지 않았다면 이후에는 `npm start`만으로 된다.

### 2.7 관리자 웹 실행(선택)

```bash
cd admin
npm install
cp .env.example .env.local
npm run dev               # http://localhost:5174/admin/
```

`/api` 요청은 `VITE_DEV_API_TARGET`(기본 `http://localhost:8080`)으로 프록시된다.

## 3. 빌드

### 3.1 Backend

```bash
cd backend
./gradlew clean test bootJar
```

결과물은 `backend/build/libs/`의 JAR이다. 실제 PostgreSQL을 쓰는 테스트는 Docker가 켜진 상태에서 `./gradlew postgresTest`로 따로 돌린다. 운영 이미지는 다음으로 만든다.

```bash
docker build -t ssabangpalbang-backend:prod backend
```

### 3.2 AI·Media Gateway

```bash
docker build -t ssabangpalbang-ai:prod ai
docker build -t ssabangpalbang-media-gateway:prod media-gateway
```

AI를 컨테이너 없이 돌릴 때:

```bash
cd ai
python -m venv .venv && source .venv/bin/activate
pip install --extra-index-url https://download.pytorch.org/whl/cpu -r requirements.txt
python -m pytest -q
uvicorn app.main:app --port 8000
```

### 3.3 Android 앱

검사:

```bash
cd frontend
npm ci
npm run lint
npm run typecheck
npm test
```

APK·AAB는 Expo EAS로 만든다(`npx eas-cli login` 후).

```bash
npx eas-cli build --platform android --profile <프로필>
```

| 프로필(`frontend/eas.json`) | 결과물 | 용도 |
|---|---|---|
| `development` | 개발용 APK | 개발 빌드 |
| `preview`, `preview-gps` | 내부 배포 APK | 운영 서버에 붙는 내부 테스트 |
| `preview-gps-developer` | 내부 배포 APK | **시연용.** 가상 GPS(`EXPO_PUBLIC_DEMO_MODE_ENABLED=true`)가 켜진 유일한 프로필 |
| `preview-core`, `verify-core-aab` | APK / AAB | 위치 기능을 뺀 `core` 트랙 |
| `production` | 스토어용 AAB | 출시 |
| `demo` | 내부 APK | 이전 시연용 |

빌드할 때 `frontend/app.config.ts`가 값을 검사한다. 개발 빌드가 아닌 프로필은 API 주소가 `https`, WebSocket 주소가 `wss`여야 하고, Mapbox 토큰(`pk.` 형식)·카카오 키·네이버 Client ID가 있어야 하며, `EXPO_PUBLIC_DEMO_MODE_ENABLED`는 `false`여야 한다(`preview-gps-developer`만 `true` 허용). 하나라도 어긋나면 빌드가 멈춘다. `google-services.json`은 EAS 파일 비밀로 등록하고, `core` 트랙에서는 필요 없다.

### 3.4 관리자 웹

```bash
cd admin
npm install
npm run build             # 결과물 admin/dist/
```

## 4. 운영 배포

### 4.1 운영 환경

| 항목 | 값 |
|---|---|
| 서버 | AWS EC2, Ubuntu 24.04 LTS |
| 주소 | `k15f104.p.ssafy.io`(SSAFY 제공), `ssabangpalbang.kr`(자체 도메인). 같은 Nginx 서버 블록이 두 이름을 모두 받는다 |
| 앱이 쓰는 API 주소 | `https://k15f104.p.ssafy.io`, WebSocket `wss://k15f104.p.ssafy.io/ws` |
| 공유 링크·계정 삭제 페이지·관리자 웹 | `https://ssabangpalbang.kr`, 관리자 웹은 `/admin/` |
| 저장소 위치 | `/home/ubuntu/apps/S15P31F104` |
| 운영 환경파일 | `/home/ubuntu/apps/S15P31F104/infra/.env.prod` |
| 추가 설정 | `/home/ubuntu/.config/ssabangpalbang-f104/` (Compose override, Firebase 키, CD 상태) |
| Compose 프로젝트 | `ssabangpalbang-prod` |

실행 중인 컨테이너: `ssabangpalbang-prod-postgres-1`, `-redis-1`, `-kafka-1`, `-app-1`, `-ai-1`, `-media-gateway-1`, 그리고 `f104-jenkins-v2`.

새 서버에 필요한 것:

- Docker Engine, Docker Compose, Nginx, Certbot
- 도메인의 DNS A 레코드가 서버 공인 IP를 가리킴
- 방화벽 인바운드 80·443 허용, SSH 22는 허용된 IP만

### 4.2 Nginx와 HTTPS

```bash
sudo apt-get update && sudo apt-get install -y nginx
sudo snap install --classic certbot

# 1) 인증서 발급 전용 임시 설정
sudo install -d -m 0755 /var/www/certbot
sudo install -m 0644 infra/nginx/ssabangpalbang-bootstrap.conf /etc/nginx/conf.d/ssabangpalbang.conf
sudo nginx -t && sudo systemctl reload nginx

# 2) 인증서 발급
sudo certbot certonly --webroot -w /var/www/certbot -d <도메인>

# 3) 최종 설정으로 교체
sudo install -m 0644 infra/nginx/ssabangpalbang.conf /etc/nginx/conf.d/ssabangpalbang.conf
sudo install -d /etc/nginx/snippets
sudo install -m 0644 infra/nginx/snippets/*.conf /etc/nginx/snippets/
sudo nginx -t && sudo systemctl reload nginx
```

`infra/nginx/ssabangpalbang.conf`의 요점:

| 항목 | 내용 |
|---|---|
| 80 | HTTPS로 308 전환(인증서 갱신 경로 `/.well-known/acme-challenge/` 제외) |
| 443 | TLS 1.2·1.3, 인증서 `/etc/letsencrypt/live/<도메인>/` |
| upstream | `127.0.0.1:8080`(Spring Boot), keepalive 32 |
| 프록시 경로 | `/api/`, `/ws`(WebSocket, 읽기·쓰기 3600초), `/oauth/(kakao\|naver)/callback`, `/account/delete`, `/community-rules`, `/actuator/health` |
| 정적 파일 | `/.well-known/assetlinks.json`(앱 링크), `/share/*`, `/report/{id}`, `/apartment-images/`, `/admin/`, `/`(랜딩) |
| 그 외 경로 | 404. `/internal/**`는 밖에서 접근할 수 없다 |
| 업로드 크기 | 따로 늘리지 않았다(기본 1MB). 사진·음성은 서명 URL로 S3에 직접 올리기 때문이다 |

도메인을 바꾸면 `server_name`과 인증서 경로를 함께 바꾼다. 정적 파일 설치 스크립트는 `infra/nginx/install-app-link-assets.sh`, `install-admin-web.sh`, `install-landing.sh`다.

### 4.3 운영 환경파일

```bash
cp infra/.env.prod.example infra/.env.prod
chmod 600 infra/.env.prod
```

반드시 채워야 하는 값:

| 변수 | 설명 |
|---|---|
| `JWT_SECRET` | 32바이트 이상 JWT 서명키 |
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | 운영 DB |
| `REDIS_PASSWORD` | Redis 비밀번호 |
| `KAFKA_CLUSTER_ID` | Kafka KRaft 클러스터 ID |
| `GMS_KEY` | SSAFY GMS 키. AI 서버가 `AI_API_KEY`로 받아 쓴다 |
| `REPORT_INTERNAL_TOKEN` | Backend와 AI가 서로 호출할 때 쓰는 토큰(양쪽 같은 값) |
| `KAKAO_REST_API_KEY`, `KAKAO_CLIENT_SECRET`, `NAVER_CLIENT_ID`, `NAVER_CLIENT_SECRET` | 소셜 로그인, 지오코딩 |
| `PUBLIC_DATA_SERVICE_KEY` | 공공데이터포털 키(아파트·실거래 적재) |
| `BATCH_INTERNAL_TOKEN` | 적재 배치 내부 API 토큰 |
| `MEDIA_GATEWAY_ENABLED`, `MEDIA_GATEWAY_BASE_URL`, `MEDIA_GATEWAY_INTERNAL_TOKEN` | 사진·음성 저장. 토큰은 32자 이상 |
| `MEDIA_S3_BUCKET`, `MEDIA_AWS_REGION`, `MEDIA_AWS_ACCESS_KEY_ID`, `MEDIA_AWS_SECRET_ACCESS_KEY` | Media Gateway가 쓰는 S3 |
| `RAG_DB_USER`, `RAG_DB_PASSWORD`, `RAG_INDEX_DB_USER`, `RAG_INDEX_DB_PASSWORD`, `AI_REPORT_DB_USER`, `AI_REPORT_DB_PASSWORD` | AI 서버가 DB를 읽을 때 쓰는 전용 계정 |
| `DEIDENTIFICATION_INTERNAL_TOKEN` | GPU 워커 인증 토큰(32자 이상) |

변수 이름과 기본값의 정본은 `infra/.env.prod.example`과 `infra/docker-compose.prod.yml`이다.

### 4.4 Compose 배포

저장소 루트에서 실행한다.

```bash
# 이미지 빌드
docker compose --env-file infra/.env.prod -f infra/docker-compose.prod.yml build postgres app ai

# 설정 검증 후 기동
docker compose --env-file infra/.env.prod -f infra/docker-compose.prod.yml config --quiet
docker compose --env-file infra/.env.prod -f infra/docker-compose.prod.yml up -d

# 사진·음성 저장까지 쓰려면 media 프로필을 함께
docker compose --env-file infra/.env.prod -f infra/docker-compose.prod.yml --profile media up -d --build

# 상태와 로그
docker compose --env-file infra/.env.prod -f infra/docker-compose.prod.yml ps --all
docker compose --env-file infra/.env.prod -f infra/docker-compose.prod.yml logs --tail=200 app ai
```

Backend가 처음 뜰 때 Flyway가 스키마를 만든다. 운영 데이터를 옮기려면 Backend를 띄우기 전에 `postgres`만 먼저 올리고 덤프를 복원한다(`database/README.md`).

### 4.5 배포 확인

```bash
curl -fsS https://<도메인>/actuator/health
bash infra/scripts/prod-smoke-test.sh
```

- HTTP 요청이 HTTPS로 308 전환된다.
- Health가 `UP`이다.
- 인증 없이 보호된 API를 부르면 401이다.
- `/ws` WebSocket 연결이 101로 맺어진다.
- 앱에서 로그인이 되고 지도에 아파트가 보인다.

### 4.6 CI/CD 흐름

| 단계 | 동작 | 위치 |
|---|---|---|
| MR 검증 | Jenkins 잡 `F104-mr-verify`가 5분마다 열린 MR을 찾아 develop과 합친 결과를 일회용 컨테이너에서 검사하고, 결과를 GitLab 커밋 상태로 남긴다 | `infra/ci/mr-verify/` |
| 마이그레이션 검사 | Jenkins 잡 `F104-flyway-guard`가 MR에 든 Flyway SQL을 검사한다(위험한 변경은 사람 검토 필요) | `infra/cd/Jenkinsfile.migration-guard`, `infra/cd/*.py` |
| develop 빌드 | Jenkins 잡 `F104-backend-ci`가 develop을 빌드·테스트한다 | 서버 Jenkins |
| 자동 배포 | 서버의 systemd 타이머 `f104-auto-deploy`가 1분마다 CI를 통과한 최신 develop 커밋을 확인해 `app`·`ai` 이미지를 새로 만들고 교체한다. 새 마이그레이션이 있으면 백업 → 격리 DB 복원 → Flyway 적용 → 행 수 확인을 거친 뒤 운영에 적용한다. 기동에 실패하면 이전 이미지로 되돌린다 | 서버 `/usr/local/sbin/f104-*`, `infra/cd/ops/` |
| TLS 갱신 | `certbot.timer` | 서버 |
| 장애 알림 | cron `f104-health-alert`가 Health·디스크·백업 상태를 보고 Mattermost로 알린다 | `infra/monitoring/` |
| DB 백업 | `f104-daily-backup`, `f104-backup-retention` | `infra/backup/` |

Jenkins는 외부에 열려 있지 않다. SSH 터널(`ssh -L 18081:127.0.0.1:8081 …`)로 접속한다.

### 4.7 배포 시 특이사항

1. **자동 배포는 `app`과 `ai` 이미지만 바꾼다.** 서버의 `infra/docker-compose.prod.yml`과 `.env.prod`는 자동으로 갱신되지 않는다. 새 환경변수가 생기면 서버에서 직접 넣어야 한다.
2. **운영 Compose는 파일 5개를 겹쳐 쓴다.** 저장소의 `docker-compose.prod.yml`에 서버 전용 override 4개가 더해진다. 서버에서 `docker compose`를 직접 돌릴 때는 5개를 모두 `-f`로 넘겨야 한다. 빠뜨리면 소셜 로그인·푸시 설정이 사라지고 10월의 `:prod` 이미지로 떠 버린다.

   | 파일(`/home/ubuntu/.config/ssabangpalbang-f104/`) | 역할 |
   |---|---|
   | `firebase.override.yml` | Firebase 서비스 계정 파일(`firebase-adminsdk.json`)을 `app`에 연결 |
   | `oauth.override.yml` | 카카오·네이버 등 `app` 추가 환경변수 |
   | `stt-paused.override.yml` | `ai`의 STT·시간 제한 등 추가 환경변수(`AI_READ_TIMEOUT=45` 포함) |
   | `cd/f104-image-pins.compose.yml` | 현재 배포된 이미지 태그 고정 |

3. **Media Gateway, 관리자 웹, 랜딩 페이지는 자동 배포 대상이 아니다.**
   - Media Gateway: `--profile media`로 직접 올린다.
   - 관리자 웹: 빌드한 뒤 `infra/nginx/install-admin-web.sh`로 `/var/www/ssabangpalbang/admin-web`에 설치한다(`docs/ops/ADMIN_WEB_RELEASE.md`).
   - 랜딩 페이지: `infra/nginx/install-landing.sh`(`docs/ops/LANDING_PAGE_RELEASE.md`).
4. **DB는 자동으로 되돌려지지 않는다.** 이미지는 실패 시 이전 버전으로 돌아가지만, 적용된 마이그레이션은 그대로 남는다. 이전 이미지와 새 스키마가 맞는지 확인한 뒤 되돌린다.
5. **AI 컨테이너가 리포트를 만드는 도중 재시작되면** 그 리포트에 30분짜리 처리 잠금(`report.processing_lease_expires_at`)이 남아 뒤 리포트가 밀린다. 잠금 만료 시각을 현재로 바꾸면 풀린다.
6. **적재 배치는 `app` 컨테이너 안에서 돈다.** 매일 04:00에 최근 3개월 실거래를 다시 받는다(`BATCH_SCHEDULE_ENABLED=true`). 배치가 도는 중에 `app`을 재시작하면 배치가 끊긴다. 대량 재적재를 할 때는 자동 배포 타이머를 잠시 멈춘다(`docs/BATCH_INGEST.md`).
7. **AI 서버는 처음 뜰 때 모델을 내려받는다.** 임베딩 모델과 STT 모델(`large-v3-turbo`)을 Hugging Face에서 받아 볼륨에 저장하므로 첫 기동은 몇 분 걸리고 외부 통신이 필요하다.
8. **GPU 워커는 이 저장소에 없다.** 사진 가리기·사진 관찰(VLM)·음성 처리를 맡는 워커는 별도 GPU 서버에서 돌며 백엔드의 `/internal/v1/deidentification/**`를 폴링한다. 워커가 없으면 사진 AI 분석과 공개용 사진 가리기가 `대기` 상태로 남는다. 나머지 기능은 영향이 없다.
9. **운영 DB·볼륨에 `down -v`, `docker volume rm`, 전체 prune을 쓰지 않는다.** DB 복원은 별도 컨테이너에서 먼저 검증한다(`infra/scripts/restore-postgres-isolated.sh`).
10. **도메인을 바꿀 때 함께 바꿔야 하는 곳**: DNS와 인증서, Nginx `server_name`, 앱의 `EXPO_PUBLIC_API_BASE_URL`·`EXPO_PUBLIC_WS_URL`·`EXPO_PUBLIC_APP_LINK_ORIGIN`(앱 재빌드 필요), 카카오·네이버 콘솔의 Redirect URI, `SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL`, `APARTMENT_IMAGE_PUBLIC_BASE_URL`, 앱 링크 파일 `assetlinks.json`.

## 5. 환경변수

(S)는 비밀값이다. 괄호 안은 기본값이다.

### 5.1 Backend

정의: `backend/src/main/resources/application.yaml`, `application-local.yaml`, `application-prod.yaml`. 운영 주입: `infra/docker-compose.prod.yml`의 `app`.

| 묶음 | 변수 | 비고 |
|---|---|---|
| 기동 | `SPRING_PROFILES_ACTIVE`(`local`, 운영 `prod`), `SERVER_PORT`(8080), `TZ`(`Asia/Seoul`) | |
| 인증 | `JWT_SECRET`(S) | 필수 |
| PostgreSQL | `POSTGRES_HOST`, `POSTGRES_PORT`(5432), `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`(S) | 운영 필수 |
| Redis | `REDIS_HOST`, `REDIS_PORT`(6379), `REDIS_PASSWORD`(S) | 운영 필수 |
| Kafka | `KAFKA_BOOTSTRAP_SERVERS`(로컬 `localhost:9092`, 운영 `kafka:19092`) | 운영 필수 |
| 소셜 로그인·카카오 API | `KAKAO_REST_API_KEY`, `KAKAO_CLIENT_SECRET`(S), `NAVER_CLIENT_ID`, `NAVER_CLIENT_SECRET`(S) | 비면 해당 기능만 실패 |
| 푸시 | `FCM_ENABLED`(false), `FCM_SERVICE_ACCOUNT_PATH` | 운영은 `/run/secrets/firebase-service-account.json` 고정 |
| 메일 | `MAIL_HOST`, `MAIL_PORT`(587), `MAIL_USERNAME`, `MAIL_PASSWORD`(S) | 비면 비밀번호 재설정 메일을 보내지 않는다(운영 현재 미설정) |
| 공공데이터 | `PUBLIC_DATA_SERVICE_KEY`(S), `KMA_WEATHER_ALERT_SERVICE_KEY`(S), `DATALOAD_KAPT_REQUEST_DELAY_MS`(2000), `DATALOAD_KAPT_LIST_URL`, `DATALOAD_KAPT_BASIC_INFO_URL`, `DATALOAD_KAPT_DETAIL_INFO_URL`, `DATALOAD_APT_TRADE_URL`, `DATALOAD_CONNECT_TIMEOUT`(5s), `DATALOAD_READ_TIMEOUT`(15s) | 서비스 키가 없으면 적재만 실패. `KMA_*`·`DATALOAD_*`는 운영 Compose에 전달하지 않아 기본값을 쓴다 |
| 적재 배치 | `BATCH_INTERNAL_TOKEN`(S), `BATCH_SCHEDULE_ENABLED`(false, 운영 true), `BATCH_SCHEDULE_CRON`(`0 0 4 * * *`), `BATCH_SCHEDULE_RECENT_MONTHS`(3), `BATCH_INGEST_APARTMENT_CHUNK_SIZE`(1000), `BATCH_INGEST_TRANSACTION_CHUNK_SIZE`(1000), `BATCH_INGEST_*_RETRY_LIMIT`(3), `BATCH_INGEST_*_RETRY_BACKOFF_MS`(1000), `BATCH_INGEST_TRANSACTION_MAX_MONTHS`(240) | 토큰이 비면 내부 배치 API가 401 |
| 미디어 | `MEDIA_GATEWAY_ENABLED`(false, 운영 true), `MEDIA_GATEWAY_BASE_URL`(운영 `http://media-gateway:8090`), `MEDIA_GATEWAY_INTERNAL_TOKEN`(S), `MEDIA_GATEWAY_CONNECT_TIMEOUT`(3s), `MEDIA_GATEWAY_READ_TIMEOUT`(10s), `MEDIA_STT_RETENTION`(24h), `APARTMENT_IMAGE_PUBLIC_BASE_URL`, `SSABANGPALBANG_BM_PHOTOS_ENABLED`(false), `SSABANGPALBANG_BM_PHOTOS_STORAGE_HOSTS` | 켜면 주소·토큰 필수 |
| GPU 워커 창구 | `DEIDENTIFICATION_ENABLED`(false, 운영 true), `DEIDENTIFICATION_INTERNAL_TOKEN`(S), `DEIDENTIFICATION_LEASE_DURATION`(10m), `DEIDENTIFICATION_MAX_ATTEMPTS`(3), `STT_GPU_WORKER_ENABLED`(false, 운영 true), `TTS_GPU_WORKER_ENABLED`(false, 운영 true), `TTS_LEASE_DURATION`(2m), `TTS_MAX_ATTEMPTS`(3) | |
| 사진 작업 | `PHOTO_JOB_ENABLED`(false, 운영 true), `PHOTO_DRAFT_ANALYSIS_ENABLED`(false, 운영 true), `PHOTO_DRAFT_CATALOG_SUGGESTION_ENABLED`(false, 운영 true), `PHOTO_DRAFT_ANALYSIS_MAX_CANDIDATES`(200), `PHOTO_DRAFT_MAX_CATALOG_CANDIDATES`(300), `PHOTO_JOB_REQUEST_TOPIC`, `PHOTO_JOB_RESULT_TOPIC`, `PHOTO_JOB_RESULT_DLT_TOPIC`, `PHOTO_JOB_BACKEND_CONSUMER_GROUP`, 그 외 `PHOTO_JOB_*` 재시도·시간 제한 | `app`과 `ai`의 `PHOTO_JOB_ENABLED`가 같아야 한다 |
| AI 서버 연결 | `CHATBOT_AI_BASE_URL`(운영 `http://ai:8000`), `CHATBOT_AI_READ_TIMEOUT`(60s), `CHATBOT_ANSWER_*`(복구 주기·시간 제한), `FIELD_VISIT_AI_BASE_URL`, `FIELD_VISIT_AI_GENERATE_PATH`, `FIELD_VISIT_AI_SELECT_PATH`, `FIELD_VISIT_AI_DISTRIBUTION_PATH`, `FIELD_VISIT_AI_DISTRIBUTION_READ_TIMEOUT`(60s), `CHECKLIST_CATALOG_SELECTION_ENABLED`(true), `CHECKLIST_CATALOG_SHORTLIST_SIZE`(50), `CHECKLIST_CATALOG_TARGET_ITEM_COUNT`(25) | |
| 임장 | `FIELD_VISIT_START_ALLOWED_RADIUS_METERS`(1000) | 임장 시작 허용 반경 |
| 리포트 | `REPORT_INTERNAL_TOKEN`(S), `REPORT_KAFKA_ENABLED`(false, 운영 true), `REPORT_KAFKA_TOPIC`, `REPORT_KAFKA_PARTITIONS`(1), `REPORT_KAFKA_REPLICATION_FACTOR`(1), `REPORT_KAFKA_RETENTION_MS`, `REPORT_KAFKA_PUBLISH_TIMEOUT`(10s), `REPORT_PROCESSING_LEASE_DURATION`(30m), `REPORT_RAG_INDEX_ENABLED`(true), `REPORT_RAG_BASE_URL`, `REPORT_RAG_INDEX_PATH`, `REPORT_RAG_CONNECT_TIMEOUT`, `REPORT_RAG_READ_TIMEOUT` | 토큰은 AI와 같은 값 |
| 음성(STT) | `STT_KAFKA_ENABLED`(false, 운영 true), `STT_KAFKA_REQUEST_TOPIC`, `STT_KAFKA_RESULT_TOPIC`, `STT_KAFKA_DLQ_TOPIC`, `STT_KAFKA_RESULT_DLT_TOPIC`, `STT_KAFKA_BACKEND_CONSUMER_GROUP`, `STT_RELIABILITY_ENABLED`, `STT_PENDING_TIMEOUT`(5m), `STT_PROCESSING_TIMEOUT`(15m), 그 외 `STT_*` 재시도·정리 주기 | |
| 개인정보·운영 정책 | `SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL`, `SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL`, `SSABANGPALBANG_MEMBER_PURGE_ENABLED`(false), `SSABANGPALBANG_LOCATION_LEDGER_RETENTION_DAYS`(180), `SSABANGPALBANG_LOCATION_LEDGER_PURGE_ENABLED`(false), `SSABANGPALBANG_LOCATION_LEDGER_VIEWER_ADMIN_IDS` | |
| 관리자 첫 계정 | `SSABANGPALBANG_ADMIN_BOOTSTRAP_LOGIN_ID`, `SSABANGPALBANG_ADMIN_BOOTSTRAP_PASSWORD`(S, 12자 이상), `SSABANGPALBANG_ADMIN_BOOTSTRAP_NAME` | 관리자 계정이 하나도 없을 때 첫 계정을 만든다 |

### 5.2 AI 서버

정의: `ai/app/config.py`, `ai/app/providers/llm_provider.py`, `ai/app/rag/`. 예시: `ai/.env.example`. 운영 주입: Compose의 `ai`.

| 묶음 | 변수 | 비고 |
|---|---|---|
| LLM | `GMS_KEY`(S), `AI_PROVIDER`(`gms-gemini`), `AI_API_BASE_URL`, `AI_API_KEY`(S, Compose가 `GMS_KEY`를 넘긴다), `AI_MODEL`(운영 `gemini-3.5-flash`), `AI_TEMPERATURE`, `AI_THINKING_LEVEL`, `AI_JSON_RETRY_COUNT`(2), `AI_STRUCTURED_OUTPUT`(true), `AI_CONNECT_TIMEOUT`(3), `AI_READ_TIMEOUT`(20, 운영 45) | |
| 용도별 모델 | `CHATBOT_AI_PROVIDER`, `CHATBOT_AI_API_BASE_URL`, `CHATBOT_AI_API_KEY`(S), `CHATBOT_AI_MODEL`, `PHOTO_SUGGESTION_AI_PROVIDER`, `PHOTO_SUGGESTION_AI_API_BASE_URL`, `PHOTO_SUGGESTION_AI_API_KEY`(S), `PHOTO_SUGGESTION_AI_MODEL` | 비우면 위 `AI_*`를 쓴다 |
| 모델 비교 평가 | `GMS_GEMINI_ENDPOINT_URL`, `GMS_GEMINI_MODEL`, `GMS_OPENAI_ENDPOINT_URL`, `GMS_OPENAI_MODEL`, `GMS_ANTHROPIC_ENDPOINT_URL`, `GMS_ANTHROPIC_MODEL`, `GMS_ANTHROPIC_VERSION`, `GMS_ANTHROPIC_MAX_TOKENS` | 평가 스크립트 전용. 서비스 동작과 무관 |
| 리포트 워커 | `REPORT_WORKER_ENABLED`(false, 운영 true), `REPORT_KAFKA_BOOTSTRAP_SERVERS`, `REPORT_KAFKA_TOPIC`, `REPORT_KAFKA_GROUP_ID`, `REPORT_KAFKA_DLT_TOPIC`, `REPORT_KAFKA_REJECTION_POLICY`, `REPORT_KAFKA_DLT_RETENTION_MS`, `REPORT_KAFKA_AUTO_OFFSET_RESET`, `REPORT_KAFKA_MAX_POLL_INTERVAL_MS`, `REPORT_RETRY_BACKOFF_SECONDS`, `REPORT_BACKEND_BASE_URL`, `REPORT_BACKEND_TIMEOUT_SECONDS`, `REPORT_INTERNAL_TOKEN`(S) | 켜면 필수값이 없을 때 기동 실패 |
| 리포트 입력 DB | `AI_REPORT_DB_ENABLED`(false, 운영 true), `AI_REPORT_DB_HOST`, `AI_REPORT_DB_PORT`, `AI_REPORT_DB_NAME`, `AI_REPORT_DB_USER`, `AI_REPORT_DB_PASSWORD`(S), `AI_REPORT_DB_CONNECT_TIMEOUT_SECONDS`, `AI_REPORT_DB_STATEMENT_TIMEOUT_MS` | 읽기 전용 계정 사용 |
| RAG·임베딩 | `RAG_ENABLED`(false, 운영 true), `RAG_DB_HOST`, `RAG_DB_PORT`, `RAG_DB_NAME`, `RAG_DB_USER`, `RAG_DB_PASSWORD`(S), `RAG_INDEX_DB_USER`, `RAG_INDEX_DB_PASSWORD`(S), `RAG_EMBEDDING_MODEL`(`dragonkue/multilingual-e5-small-ko-v2`), `RAG_EMBEDDING_DEVICE`(cpu), `RAG_EMBEDDING_BATCH_SIZE`(16), `VOICE_DISTRIBUTION_MIN_SCORE`, `VOICE_DISTRIBUTION_MIN_MARGIN`, `VOICE_DISTRIBUTION_MAX_CANDIDATES` | 켜면 DB 값이 없을 때 기동 실패 |
| 챗봇 | `CHATBOT_TOP_K`, `CHATBOT_MAX_CONTEXT_CHARS`, `CHATBOT_SEARCH_REWRITE_ENABLED`, `CHATBOT_WEB_RESULT_FILTER_ENABLED`, `CHATBOT_LAZY_WEB_ENABLED`, `CHATBOT_ANSWER_TIMEOUT_SECONDS`, `WEB_SEARCH_PROVIDER`(`none`), `WEB_SEARCH_API_KEY`(S), `WEB_SEARCH_BASE_URL`, `WEB_SEARCH_TOP_K`, `WEB_SEARCH_TIMEOUT_SECONDS`, `WEB_SEARCH_COLLECTIONS`, `WEB_SEARCH_MAX_AGE_DAYS` | 웹 검색은 운영에서 꺼져 있다 |
| 음성(STT) | `STT_ENABLED`(운영 true), `STT_PROVIDER`(운영 `faster-whisper`. `openai`·`fake`도 가능), `STT_MODEL`(운영 `large-v3-turbo`), `STT_DEVICE`(cpu), `STT_COMPUTE_TYPE`(int8), `STT_MODEL_CACHE_DIR`, `STT_OPENAI_API_KEY`(S), `STT_OPENAI_BASE_URL`, `STT_OPENAI_TIMEOUT_SECONDS`, `STT_MAX_CONCURRENCY`(1), `STT_TIMEOUT_SECONDS`(600), `STT_CHUNK_SECONDS`(600), `STT_CHUNK_OVERLAP_SECONDS`(10), `STT_MAX_AUDIO_SECONDS`(0), `STT_WARMUP_TIMEOUT_SECONDS`(300), `STT_KAFKA_*`, `STT_REDIS_*`, `STT_FFMPEG_*`, `AUDIO_STORE_PROVIDER`(`media-gateway`) | `openai`를 고르면 `STT_OPENAI_API_KEY` 필수 |
| 사진 작업 | `PHOTO_JOB_ENABLED`(false, 운영 true), `PHOTO_JOB_REQUEST_TOPIC`, `PHOTO_JOB_RESULT_TOPIC`, `PHOTO_JOB_REQUEST_DLQ_TOPIC`, `PHOTO_JOB_CONSUMER_GROUP`, `PHOTO_JOB_MAX_CONCURRENCY`(1), `PHOTO_JOB_MAX_DELIVERIES`(3), `PHOTO_JOB_TIMEOUT_SECONDS`(60), 그 외 `PHOTO_JOB_*` | |
| 공통 | `KAFKA_BOOTSTRAP_SERVERS`, `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`(S), `MEDIA_GATEWAY_BASE_URL`, `MEDIA_GATEWAY_INTERNAL_TOKEN`(S), `MEDIA_GATEWAY_TIMEOUT_SECONDS`(15), `MEDIA_DOWNLOAD_TIMEOUT_SECONDS`(120), `LOG_LEVEL`(INFO), `HF_HOME`, `TZ` | |

### 5.3 Media Gateway

정의: `media-gateway/app/config.py`.

| 변수 | 설명 | 기본값 |
|---|---|---|
| `MEDIA_GATEWAY_INTERNAL_TOKEN`(S) | 내부 호출 인증 토큰. 필수, 32자 이상 | |
| `MEDIA_S3_BUCKET` | S3 버킷 이름. 필수 | |
| `AWS_REGION` | 리전(Compose가 `MEDIA_AWS_REGION`에서 넘긴다) | `ap-northeast-2` |
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`(S) | S3 자격증명(Compose가 `MEDIA_AWS_ACCESS_KEY_ID`, `MEDIA_AWS_SECRET_ACCESS_KEY`에서 넘긴다) | |
| `MEDIA_UPLOAD_URL_TTL_SECONDS` | 업로드 주소 유효 시간 | 900 |
| `MEDIA_DOWNLOAD_URL_TTL_SECONDS` | 다운로드 주소 유효 시간 | 300 |
| `MEDIA_S3_ENDPOINT_URL`, `MEDIA_S3_PUBLIC_ENDPOINT_URL`, `MEDIA_S3_CREATE_BUCKET` | S3 호환 저장소(MinIO 등)를 쓸 때. 로컬 전용 | 비움 |

### 5.4 Android 앱(빌드할 때 쓰는 값)

정의: `frontend/app.config.ts`, `frontend/src/lib/env.ts`, `frontend/eas.json`. 예시: `frontend/.env.example`, `.env.production.example`.

| 변수 | 설명 | 필수 |
|---|---|---|
| `EXPO_PUBLIC_API_BASE_URL` | Backend 주소 | 배포 빌드는 `https` 필수 |
| `EXPO_PUBLIC_WS_URL` | WebSocket 주소 | 배포 빌드는 `wss` 필수 |
| `EXPO_PUBLIC_MAPBOX_TOKEN` | Mapbox 공개 토큰(`pk.`) | 배포 빌드 필수 |
| `EXPO_PUBLIC_KAKAO_APP_KEY` | 카카오 네이티브 앱 키 | 배포 빌드 필수 |
| `EXPO_PUBLIC_KAKAO_REST_API_KEY` | 카카오 REST API 키(로그인 인가 요청) | 배포 빌드 필수 |
| `EXPO_PUBLIC_NAVER_CLIENT_ID` | 네이버 Client ID | 배포 빌드 필수 |
| `EXPO_PUBLIC_DEMO_MODE_ENABLED` | 시연용 가상 GPS 허용 | 배포 빌드는 `false`(`preview-gps-developer`만 `true`) |
| `EXPO_PUBLIC_RELEASE_TRACK` | `gps`(전체 기능) 또는 `core`(위치 기능 제외). 비우면 `gps` | 선택 |
| `EXPO_PUBLIC_APP_LINK_ORIGIN` | 공유 링크 도메인(기본 `https://ssabangpalbang.kr`) | 선택 |
| `GOOGLE_SERVICES_JSON` | `google-services.json` 파일 경로 | `gps` 트랙의 EAS 빌드에서 필수 |
| `APP_ENV`, `APP_VARIANT` | 빌드 프로필 구분(`eas.json`이 넣는다) | 자동 |

### 5.5 관리자 웹

정의: `admin/.env.example`.

| 변수 | 설명 | 기본값 |
|---|---|---|
| `VITE_ADMIN_AUTH_MODE` | `server`(실제 로그인) 또는 `mock`(개발 서버 전용 가짜 로그인) | `server` |
| `VITE_DEV_API_TARGET` | 개발 서버의 `/api` 프록시 대상 | `http://localhost:8080` |
| `VITE_KAKAO_MAP_APP_KEY` | 카카오 JavaScript 키. 비우면 OpenStreetMap 지도로 동작 | 비움 |

### 5.6 인프라 전용

| 묶음 | 변수 | 위치 |
|---|---|---|
| 이미지 | `BACKEND_IMAGE`(`ssabangpalbang-backend:prod`), `MEDIA_GATEWAY_IMAGE`(`ssabangpalbang-media-gateway:prod`) | `infra/docker-compose.prod.yml` |
| 포트(로컬) | `POSTGRES_PORT`, `REDIS_PORT`, `KAFKA_PORT`, `MEDIA_GATEWAY_PORT` | `infra/docker-compose.local.yml` |
| Firebase 비밀 | `FCM_SERVICE_ACCOUNT_JSON`(S) — Compose secret으로 `/run/secrets/firebase-service-account.json`에 놓인다 | `infra/docker-compose.prod.yml` |
| 백업·복원 | `BACKUP_DIR`, `ISOLATED_RESTORE_*`, `PRODUCTION_POSTGRES_DB`, `PRODUCTION_POSTGRES_VOLUME`, `CONFIRM_*` | `infra/scripts/backup-postgres.sh`, `restore-postgres-isolated.sh` |
| 장애 알림 | `F104_PUBLIC_URL`, `F104_ALERT_*` | `infra/monitoring/f104-health-alert` |
| 배포 스크립트 | `F104_SOURCE_DIR`, `F104_CONFIG_DIR`, `F104_JENKINS_CONTAINER` 등 `F104_*` | `infra/cd/ops/lib.sh` |

## 6. 계정·프로퍼티가 정의된 파일 목록

### 6.1 저장소에 있는 파일(비밀값 없음)

| 파일 | 내용 |
|---|---|
| `backend/src/main/resources/application.yaml` | Backend 공통 설정. 모든 환경변수 이름과 기본값 |
| `backend/src/main/resources/application-local.yaml` | 로컬 프로필. DB·Redis·Kafka 접속, `../infra/.env.local` 자동 읽기 |
| `backend/src/main/resources/application-prod.yaml` | 운영 프로필. DB·Redis·Kafka·메일 접속(전부 환경변수 참조) |
| `backend/src/main/resources/application-test.yaml` | 테스트 프로필 |
| `backend/src/main/resources/db/migration/V*.sql` | DB 스키마(Flyway, V1~V118) |
| `infra/.env.example` | 로컬 환경변수 템플릿 |
| `infra/.env.prod.example` | 운영 환경변수 템플릿 |
| `infra/docker-compose.local.yml` | 로컬 인프라·AI 구성 |
| `infra/docker-compose.prod.yml` | 운영 전체 구성. 컨테이너별 환경변수 주입 |
| `infra/postgres/Dockerfile` | DB 이미지(pgvector + PostGIS) |
| `infra/nginx/ssabangpalbang.conf`, `ssabangpalbang-bootstrap.conf`, `snippets/*.conf` | Nginx 설정 |
| `ai/.env.example`, `ai/app/config.py` | AI 서버 설정 |
| `media-gateway/app/config.py` | Media Gateway 설정 |
| `frontend/.env.example`, `frontend/.env.production.example` | 앱 환경변수 템플릿 |
| `frontend/app.config.ts` | 앱 ID·권한·딥링크·빌드 값 검사 |
| `frontend/eas.json` | 빌드 프로필 |
| `admin/.env.example`, `admin/vite.config.ts` | 관리자 웹 설정 |

### 6.2 Git에 넣지 않는 파일(실제 값이 들어 있음)

| 파일 | 내용 | 위치 |
|---|---|---|
| `infra/.env.local` | 로컬 DB·Redis 비밀번호, JWT 키, API 키 | 개발자 PC |
| `backend/src/main/resources/application-local-secret.yaml` | 로컬 추가 비밀값(있을 때만 읽는다) | 개발자 PC |
| `frontend/.env.local`, `admin/.env.local` | 로컬 앱·관리자 웹 설정 | 개발자 PC |
| `frontend/app/google-services.json` | Firebase Android 설정 | 개발자 PC, EAS 파일 비밀 |
| `infra/.env.prod` | **운영 DB 계정·비밀번호**, Redis 비밀번호, JWT 키, GMS 키, 카카오·네이버 키, 공공데이터 키, S3 자격증명, 내부 토큰 | 운영 서버 `/home/ubuntu/apps/S15P31F104/infra/` |
| `firebase-adminsdk.json` | Firebase 서버용 서비스 계정 키 | 운영 서버 `/home/ubuntu/.config/ssabangpalbang-f104/` |
| `firebase.override.yml`, `oauth.override.yml`, `stt-paused.override.yml` | 운영 Compose 추가 설정 | 같은 폴더 |
| `cd/f104-image-pins.compose.yml` | 배포된 이미지 태그 | 같은 폴더의 `cd/` |
| `/etc/f104-health-alert/webhook.url` | Mattermost 알림 주소 | 운영 서버 |
| `/etc/letsencrypt/live/ssabangpalbang.kr/` | TLS 인증서와 개인키 | 운영 서버 |
| SSH 접속 키(PEM) | 운영 서버 접속 | 팀 비공개 보관 |

### 6.3 DB 계정

| 계정 | 쓰는 곳 | 정의 키 |
|---|---|---|
| 애플리케이션 계정(DB 소유자) | Backend, Flyway | `POSTGRES_USER`, `POSTGRES_PASSWORD` |
| RAG 조회 계정 | AI 챗봇 검색 | `RAG_DB_USER`, `RAG_DB_PASSWORD` |
| RAG 색인 계정 | AI 문서 색인 | `RAG_INDEX_DB_USER`, `RAG_INDEX_DB_PASSWORD` |
| 리포트 조회 계정(읽기 전용) | AI 리포트 워커 | `AI_REPORT_DB_USER`, `AI_REPORT_DB_PASSWORD` |

DB 이름은 `ssabangpalbang`, 포트는 5432(컨테이너 내부)다. 값은 모두 `infra/.env.prod`(운영)와 `infra/.env.local`(로컬)에 있다. 관리자 웹 로그인 계정은 DB의 `admin_account` 테이블에 있고, 첫 계정은 `SSABANGPALBANG_ADMIN_BOOTSTRAP_*`로 만든다.

## 7. DB

- DBMS: PostgreSQL 17 + `vector`, `postgis`, `pgcrypto`, `pg_trgm` 확장
- 스키마 정본: `backend/src/main/resources/db/migration/` (Flyway `V1`~`V118`)
- 덤프: `exec/database/ssabangpalbang_prod_20261117.sql.gz` — 2026-11-17 운영 DB 전체(스키마 + 데이터)
- 복원 방법과 검증 결과: [`database/README.md`](database/README.md)

## 8. 장애 진단

점검 순서:

1. `curl https://<도메인>/actuator/health`
2. `docker compose … ps --all`로 컨테이너 상태 확인
3. `docker compose … logs --tail=200 app ai`
4. `sudo nginx -t`, 인증서 만료일(`sudo certbot certificates`)
5. 빠진 환경변수 이름(로그의 `Could not resolve placeholder`, `missing required … settings`)
6. Jenkins에서 실패한 단계

자주 나오는 증상:

| 증상 | 원인 |
|---|---|
| Backend가 바로 죽는다 | `JWT_SECRET` 또는 DB·Redis·Kafka 접속 값이 없다. Flyway 검증 실패도 여기서 드러난다 |
| AI가 `unhealthy` | `RAG_ENABLED=true`인데 DB 계정 값이 없거나, STT를 `openai`로 두고 키가 없거나, 모델을 내려받는 중이다 |
| 체크리스트가 `기본 양식으로 제공됨`으로만 나온다 | `GMS_KEY`가 없거나 GMS 응답이 실패했다 |
| 리포트가 계속 생성 중이다 | AI 재시작으로 처리 잠금이 남았다(4.7절 5번) |
| 사진 분석이 끝나지 않는다 | GPU 워커가 꺼져 있거나 Media Gateway가 내려가 있다 |
| 소셜 로그인만 실패한다 | 카카오·네이버 콘솔의 Redirect URI가 현재 도메인과 다르다 |

## 9. 최종 확인 목록

- [ ] JDK 17, Node.js 22.13 이상, Docker Compose 확인
- [ ] 실제 비밀값이 Git에 들어가지 않았다
- [ ] PostgreSQL·Redis·Kafka·AI가 `healthy`
- [ ] Backend `/actuator/health`가 `UP`
- [ ] Flyway가 `V118`까지 적용됐다
- [ ] (데이터 이전 시) 덤프 복원 후 `apartment` 3,419행, `apartment_transaction` 217,449행
- [ ] Frontend `lint`·`typecheck`·`test` 통과
- [ ] APK 설치 후 로그인, 지도, 임장 시작이 된다
- [ ] HTTPS·WSS 주소가 앱에 반영됐다
- [ ] 카카오·네이버 Redirect URI와 Android 패키지명·키 해시가 등록됐다
- [ ] Firebase 앱 설정(`google-services.json`)과 서버 키가 같은 프로젝트다

## 10. 참고 문서

| 주제 | 문서 |
|---|---|
| 로컬 개발 | `docs/LOCAL_DEVELOPMENT.md`, `frontend/README.md`, `admin/README.md` |
| API | `docs/API.md` |
| ERD | `docs/ERD.md`, `ERD/` |
| 운영 배포·복구 | `docs/ops/F104_CD_RECOVERY_STATUS.md`, `docs/ops/F104_BACKUP_RESTORE_RUNBOOK.md` |
| 계정·키 관리 | `docs/ops/INF-006_ACCOUNT_KEY_OWNERSHIP.md` |
| MR 검증·마이그레이션 검사 | `docs/ops/F104_MR_VERIFY.md`, `docs/ops/FLYWAY_MIGRATION_GUARD.md` |
| 관리자 웹·랜딩 배포 | `docs/ops/ADMIN_WEB_RELEASE.md`, `docs/ops/LANDING_PAGE_RELEASE.md` |
| 적재 배치 | `docs/BATCH_INGEST.md` |
| 사진 작업·가리기 워커 | `docs/PHOTO_JOB_QUEUE.md`, `docs/DEIDENTIFICATION_WORKER_API.md` |
