# 관리자 웹 정적 배포·운영 적용 절차 (INF-007, S15P31F104-221)

- 스펙: [spec-s15p31f104-221.md](../review/spec-s15p31f104-221.md) A절(관리자 웹 정적 배포 기반). 확정 결정 Q1·Q2·Q3·Q11.
- 공개 주소: `https://ssabangpalbang.kr/admin/`(API와 같은 출처, Q1). 같은 server 블록의 다른 이름(`k15f104.p.ssafy.io`)으로 온
  `/admin` 요청은 `308 https://ssabangpalbang.kr<같은 경로>`로 보낸다.
- 운영 적용은 사람이 한다(Q2). 실행: Dani(EC2 키 보유자), 승인: Dani와 담당자. Claude·CI는 운영 서버에 접속하지 않는다.
- 이번 작업 범위는 **컨테이너 리허설까지**다(Q11). 운영 적용(아래 3절)은 Dani 일정에 맞춰 따로 한다.

## 0. 상태 구분 (Jira #221·#228 기록용)

| 구분 | 뜻 | 완료 근거 |
| --- | --- | --- |
| 정적 배포 기반 확보(A) | 스니펫·설치 스크립트·smoke·리허설 테스트가 저장소에 있고 컨테이너에서 통과 | 6절 리허설 결과 |
| 운영 공개 | 운영 nginx에 include가 들어가고 운영 주소에서 smoke PASS, 212 회귀 확인 완료 | 3·7·8절 기록 |

"테스트 완료"를 "운영 공개"로 적지 않는다. 운영 공개 전까지 `/admin/`은 운영에서 Spring이 응답한다(401).

## 1. 구성 요소

| 파일 | 역할 |
| --- | --- |
| `infra/nginx/snippets/ssabangpalbang-admin-web.conf` | location 4개(`= /admin`, `^~ /admin/assets/`, `^~ /admin/`, `^~ /api/v1/admin/`). 전역 이름(upstream·map 등) 정의 없음. 운영 위치 `/etc/nginx/snippets/ssabangpalbang-admin-web.conf` |
| `infra/nginx/install-admin-web.sh` | `check`·`install`·`rollback`·`status`. 릴리즈 디렉터리 원자 교체 |
| `infra/scripts/admin-web-smoke.sh` | 배포 주소 읽기 전용 확인. `KEY=VALUE` 출력, 쿠키·토큰 미출력 |
| `infra/nginx/tests/install-admin-web.test.sh` | 설치 스크립트 동작 테스트(alpine 컨테이너) |
| `infra/nginx/tests/admin-web-nginx.test.sh`, `infra/nginx/tests/fixtures/live-site.conf` | 운영 사이트 파일 구조(INF-003 적용 뒤) + include로 nginx 리허설(nginx:stable 컨테이너) |
| `infra/nginx/ssabangpalbang.conf` | 저장소 참조 설정(운영에 설치하지 않음). 같은 include 한 줄만 추가 |

운영 사이트 파일은 저장소 설정이 아니라 `/etc/nginx/sites-available/ssabangpalbang-f104`다(`infra/cd/ops/domainapply.sh:30`).
그 파일의 443 server 블록, 첫 `location / {` 바로 앞에 include 한 줄만 넣는다. 다른 경로(`/api/`, `/ws`, `/apartment-images/`,
`/actuator/health`, `/.well-known/assetlinks.json`, `/share/*`, `/account/delete`, `/oauth/*`)는 바꾸지 않는다.

설치 레이아웃(`ADMIN_WEB_ROOT` 기본 `/var/www/ssabangpalbang/admin-web`, 끝이 `/admin-web`이 아니면 거부):

```
admin-web/releases/<UTC yyyymmddThhmmssZ>-<sha12>/admin/{index.html,assets/,*.png}
admin-web/releases/<id>/RELEASE        # revision=<sha40>, installed_at, release_id, sha256 목록 (/admin/ 밖이라 서빙 안 됨)
admin-web/current  -> releases/<id>
admin-web/previous -> releases/<id 이전>
admin-web/.install.lock
```

root 소유, 디렉터리 0755, 파일 0644. 최근 5개 릴리즈와 `current`·`previous`는 항상 남긴다. 기존 릴리즈 디렉터리는 덮어쓰지 않는다.
nginx는 요청마다 `current` 링크를 따라가므로 설치·롤백에 reload가 필요 없다(운영 nginx에 `open_file_cache`가 있으면 예외, 3-1 확인 항목).

## 2. Dani 인수 계약 (Jenkins 산출물 → 설치 스크립트, #228)

- 빌드: `cd admin && npm ci && npm run build`(`build`가 typecheck 포함, `admin/package.json`). CI 작업공간에 `admin/.env.local`·
  `admin/.env.production`이 없어야 한다.
- 빌드 env 허용 목록(브라우저에 공개되는 값만):

  | 이름 | 값 | 비고 |
  | --- | --- | --- |
  | `VITE_KAKAO_MAP_APP_KEY` | 카카오 JavaScript 키 | 공개 키(카카오 콘솔 Web 도메인 `https://ssabangpalbang.kr` 제한). 비워도 동작(등록 화면이 기존 방식) |
  | `VITE_FIELD_VISIT_OVERVIEW` | 운영 기본 미설정 | |

  그 밖의 `VITE_*`는 주입하지 않는다(`VITE_ADMIN_AUTH_MODE`, `VITE_DEV_API_TARGET`은 로컬 개발용). API 주소는 빌드 값이 없다(상대경로
  `/api/v1/admin`, `admin/src/api/client.ts:11`).
- 전달물: `admin/dist/` 디렉터리 그대로와 빌드한 커밋 SHA 40자. 산출물을 둘 위치는 Dani가 정하고, 설치 때 `--dist`로 넘긴다.
- Jenkins 빌드 단계 점검(쓰기 없음, root 불필요): `sh infra/nginx/install-admin-web.sh check --dist admin/dist`
  → `ADMIN_WEB_RESULT=PASS`가 아니면 산출물을 전달하지 않는다.
- 점검 규칙(실패 시 `ADMIN_WEB_CHECK_FAILED: <규칙> <상대경로>`, 일치한 값은 출력하지 않음):

  | 규칙 | 실패 조건 |
  | --- | --- |
  | `index-html-missing` | `index.html` 없음 |
  | `noindex-missing` | `index.html`에 `<meta name="robots" content="noindex` 없음 |
  | `script-src-outside-assets` | `<script src>`가 `/admin/assets/`로 시작하지 않음(외부 스크립트 포함) |
  | `link-href-outside-base` | `<link href>`가 `/admin/`도 `https://`도 아님 |
  | `source-map-file`, `source-mapping-url` | `*.map` 파일, `sourceMappingURL` 문자열 |
  | `env-file`, `dotfile` | `.env*`, 그 밖의 점 파일 |
  | `not-regular-file`, `unsafe-file-name` | 심볼릭 링크·장치 파일, 영문·숫자·`._-` 밖의 파일 이름 |
  | `forbidden-pattern` | 개인키 PEM 머리글, AWS 액세스 키 형식, `MEDIA_GATEWAY_INTERNAL_TOKEN`, `RESIDENCE_EVIDENCE_GATEWAY_TOKEN`, `JWT_SECRET`, `POSTGRES_PASSWORD`, `SSABANGPALBANG_ADMIN_BOOTSTRAP`, `VITE_DEV_API_TARGET`, `localhost:8080` |
  | `vite-name-not-allowed` | 번들에 허용 목록 밖 `VITE_[A-Z0-9_]+` 이름 |

- 설치(운영 호스트, root): `sudo sh infra/nginx/install-admin-web.sh install --dist <dist 디렉터리> --revision <sha40>`.
  설치도 같은 점검을 원본과 복사본에 두 번 한다. 실패·잠금 경합이면 `current`는 그대로이고 종료 코드가 0이 아니다.
- 출력: `ADMIN_WEB_RESULT=PASS|FAIL`, `ADMIN_WEB_CURRENT=<id>`, `ADMIN_WEB_PREVIOUS=<id|none>`, `ADMIN_WEB_REVISION=<sha12>`,
  실패 사유 `ADMIN_WEB_FAIL_REASON=<코드>`(`CHECK_FAILED`, `LOCK_BUSY`, `ROOT_INVALID`, `REVISION_INVALID`, `NOT_ROOT`,
  `NO_PREVIOUS_RELEASE`, `CURRENT_EQUALS_PREVIOUS`, `CURRENT_LINK_INVALID` 등). `current`와 `previous`가 같은 릴리즈면(롤백이 두 rename 사이에서 끊긴 경우) `ADMIN_WEB_WARNING=CURRENT_EQUALS_PREVIOUS`를 출력하고, 롤백은 다음 설치 전까지 거부한다.
- 스크립트·스니펫은 운영 앱과 같은 검토된 커밋에서 가져온다(예: Jenkins 작업공간에서 `git archive <커밋> infra/nginx`). 홈 디렉터리의
  사본을 그대로 실행하지 않고 root 소유 위치(예: `/usr/local/lib/f104-ops/`, 0700)에 복사한 뒤 sha256을 MR 기록과 대조한다
  (INF-003 `domainapply`와 같은 원칙).

2026-10-30 확인: `77f740e`의 `admin/`을 깨끗한 디렉터리에 풀어 `npm ci && npm run build`한 결과가 `check`를 통과했다
(번들의 `VITE_*` 이름은 `VITE_KAKAO_MAP_APP_KEY`뿐, 소스맵·`.env` 없음, 외부 링크는 Google Fonts `https://`뿐).

## 3. 운영 적용 절차 (Dani 실행, 담당자 승인)

### 3-1. 사전 확인 (읽기만, 하나라도 다르면 멈추고 담당자에게 묻는다)

```bash
# 1~5: 운영 호스트. 6: 저장소 checkout이 있는 곳 어디서나(읽기 전용)
curl -s -o /dev/null -w '%{http_code}\n' https://ssabangpalbang.kr/actuator/health                       # 1
sudo grep -n -E 'server_name|listen|^    location / \{$' /etc/nginx/sites-available/ssabangpalbang-f104   # 2
sudo nginx -T 2>/dev/null | grep -n -E 'location .*(/admin|/api/v1/admin)'                              # 3
sudo nginx -T 2>/dev/null | grep -n -E 'proxy_set_header|X-Real-IP'                                     # 4
sudo nginx -T 2>/dev/null | grep -n open_file_cache                                                     # 5
sh infra/scripts/admin-web-smoke.sh https://ssabangpalbang.kr                                           # 6
```

| # | 확인 | 기대 |
| --- | --- | --- |
| 1 | INF-003 도메인 적용 완료 | `200` |
| 2 | 사이트 파일 구조가 fixture와 같음 | 443 블록에 `server_name k15f104.p.ssafy.io ssabangpalbang.kr;`, 그 블록에 `    location / {`(4칸 들여쓰기)가 있음 |
| 3 | `/admin`·`/api/v1/admin` 경로가 아직 없음 | 0줄 |
| 4 | 443 server 수준 `proxy_set_header` 없음(location에서 하나라도 정의하면 server 수준 값은 상속되지 않음) | 모두 location 안(`/ws`, `location /`). server 수준에 있으면 멈춤 |
| 5 | `open_file_cache` 없음(있으면 링크 교체가 캐시 시간만큼 늦음) | 0줄. 있으면 3-5 정적 롤백 뒤 `nginx -t`·reload를 더한다 |
| 6 | 기준값 기록 | `ADMIN_WEB_SMOKE=FAIL reason=ADMIN_INDEX_STATUS`(아직 Spring 응답). `WS_UPGRADE_CODE=<값>`을 적어 둔다 |
| 7 | 기존 경로 응답 코드 기록 | 아래 5절 표의 "적용 전" 열 |

### 3-2. 첫 릴리즈 설치 (nginx에 아직 연결되지 않으므로 공개 영향 없음)

```bash
sudo sh /usr/local/lib/f104-ops/admin-web/install-admin-web.sh check --dist <dist 디렉터리>
sudo sh /usr/local/lib/f104-ops/admin-web/install-admin-web.sh install --dist <dist 디렉터리> --revision <sha40>
sudo sh /usr/local/lib/f104-ops/admin-web/install-admin-web.sh status
```

### 3-3. 스니펫 설치와 include 한 줄 (실패하면 원래 사이트 파일로 자동 복원)

**먼저 릴리즈가 설치돼 있는지 확인한다(아니면 중단).** 릴리즈 없이 include하면 `/admin/`이 `try_files` 내부 리다이렉트 순환으로
500이 된다.

```bash
sudo sh /usr/local/lib/f104-ops/admin-web/install-admin-web.sh status
```

`ADMIN_WEB_RESULT=PASS`, `ADMIN_WEB_CURRENT`가 `none`·`INVALID`가 아니고 `ADMIN_WEB_WARNING` 줄이 없어야 한다. 하나라도 다르면 3-2로
돌아가거나 멈추고 묻는다. 아래 블록도 `current/admin/index.html`이 없으면 아무것도 바꾸지 않고 끝난다.

검토된 스니펫 사본이 `/usr/local/lib/f104-ops/admin-web/ssabangpalbang-admin-web.conf`에 있고 sha256이 MR 기록과 같다고 가정한다.

```bash
sudo bash -Eeuo pipefail <<'APPLY'
SITE=/etc/nginx/sites-available/ssabangpalbang-f104
SNIP=/etc/nginx/snippets/ssabangpalbang-admin-web.conf
SRC=/usr/local/lib/f104-ops/admin-web/ssabangpalbang-admin-web.conf
[ -f /var/www/ssabangpalbang/admin-web/current/admin/index.html ] || { echo "NO_ADMIN_WEB_RELEASE: run 3-2 first"; exit 1; }
BK=/root/f104-admin-web-$(date -u +%Y%m%dT%H%M%SZ)
install -d -m 0700 "$BK"
tar -czf "$BK/etc-nginx.tgz" -C /etc nginx
cp -p "$SITE" "$BK/site.orig"
# 첫 "    location / {" 앞에 한 줄(INF-003 patch_conf와 같은 위치 규칙)
awk '!done && /^    location \/ \{$/ { print "    include /etc/nginx/snippets/ssabangpalbang-admin-web.conf;  # S15P31F104-221 admin web"; print ""; done=1 }
     { print } END { if (!done) exit 3 }' "$BK/site.orig" > "$BK/site.candidate"
diff -u "$BK/site.orig" "$BK/site.candidate" || true
# 넣은 줄이 listen 443 블록 안에 정확히 한 번 있어야 한다
PLACEMENT=$(awk '
  /^[[:space:]]*server[[:space:]]*\{/ && depth == 0 { inblk = 1; has443 = 0; hit = 0 }
  { line = $0; sub(/#.*/, "", line); n = gsub(/\{/, "{", line); m = gsub(/\}/, "}", line) }
  inblk && /listen[[:space:]]+443/ { has443 = 1 }
  inblk && /include \/etc\/nginx\/snippets\/ssabangpalbang-admin-web\.conf;/ { hit++ }
  { depth += n - m; if (inblk && depth == 0) { if (hit) print (has443 ? "IN_443_BLOCK" : "NOT_IN_443_BLOCK") " count=" hit; inblk = 0 } }' "$BK/site.candidate")
echo "SNIPPET_PLACEMENT=$PLACEMENT"
[ "$PLACEMENT" = "IN_443_BLOCK count=1" ]
install -d -o root -g root -m 0755 /etc/nginx/snippets
install -o root -g root -m 0644 "$SRC" "$SNIP"
cp "$BK/site.candidate" "$SITE"
if nginx -t && systemctl reload nginx; then
  echo "NGINX_APPLIED backup=$BK"
else
  cp -p "$BK/site.orig" "$SITE"; rm -f "$SNIP"
  nginx -t && systemctl reload nginx
  echo "NGINX_RESTORED backup=$BK"; exit 1
fi
APPLY
```

### 3-4. 적용 뒤 확인

```bash
ADMIN_WEB_SMOKE_OTHER_HOST_URL=https://k15f104.p.ssafy.io \
ADMIN_WEB_SMOKE_EXPECT_WS=<3-1의 WS_UPGRADE_CODE> \
ADMIN_WEB_SMOKE_APARTMENT_IMAGE=/apartment-images/<실제 파일 이름> \
  sh infra/scripts/admin-web-smoke.sh https://ssabangpalbang.kr
```

`ADMIN_WEB_SMOKE=PASS`이고 5절 표의 "적용 뒤" 열이 "적용 전"과 같아야 한다. 하나라도 다르면 3-5 nginx 롤백을 실행한다.
smoke는 GET과, nginx가 거부해야 하는 `POST /admin/` 1건만 보낸다. 쿠키를 보내거나 출력하지 않는다.

### 3-5. 롤백

| 상황 | 명령 | 비고 |
| --- | --- | --- |
| 새 릴리즈 화면 문제(정적 롤백) | `sudo sh .../install-admin-web.sh rollback` | `current`↔`previous` 교체, reload 불필요. `previous`가 없거나 `current`와 같으면 실패하고 아무것도 바꾸지 않음. 같을 때는 원하는 릴리즈를 `install`로 다시 설치 |
| nginx 적용 문제 | `sudo cp -p <BK>/site.orig /etc/nginx/sites-available/ssabangpalbang-f104 && sudo rm -f /etc/nginx/snippets/ssabangpalbang-admin-web.conf && sudo nginx -t && sudo systemctl reload nginx` | `<BK>`는 3-3이 출력한 백업 경로. INF-006 runbook의 nginx 복원과 같은 방식 |
| 전체 복원(최후) | `<BK>/etc-nginx.tgz`를 풀어 `/etc/nginx`를 되돌린 뒤 `nginx -t`·reload | 그 사이 다른 nginx 변경이 있었는지 먼저 확인 |

정적 파일(`/var/www/ssabangpalbang/admin-web`)은 nginx 롤백 뒤 남겨 둬도 공개되지 않는다.

## 4. 같은 출처 세션 확인

| 항목 | 값(코드 근거) | 관리자 웹에 필요한 조건 |
| --- | --- | --- |
| 세션 쿠키 `SSBP_ADMIN_SESSION` | HttpOnly, Secure, SameSite=Strict, Path=`/api/v1/admin` (`AdminAuthController.java:41`, `:105~110`) | 같은 출처의 `/admin/` 페이지가 `/api/v1/admin/...`을 fetch하면 실린다 |
| CSRF 쿠키 `XSRF-TOKEN` | JS가 읽을 수 있음(HttpOnly 아님), Secure, SameSite=Strict (`AdminSecurityConfiguration.java:54~55`). Path=`/`(Spring 기본값). 2026-10-30 A5 백엔드 테스트 `AdminSecurityPolicyTest#XSRF_쿠키는_관리자_웹_경로에서_읽히도록_Path가_루트이고_Secure_Strict다` 통과(Path=/, Secure, SameSite=Strict, HttpOnly 없음) | `/admin/` 페이지 JS가 읽어 `X-XSRF-TOKEN` 헤더로 보낸다. Path가 `/`가 아니면 멈추고 묻는다 |
| CORS | 백엔드에 설정 없음 | 다른 출처(서브도메인)에서는 동작하지 않는다 → 같은 출처 필수(Q1) |
| API 주소 | 상대경로 `/api/v1/admin`, `window.location.origin` 기준(`admin/src/api/client.ts:11`, `:70`) | 빌드 env 없음 |
| 클라이언트 IP | 스니펫이 `/api/v1/admin/`에서 `X-Real-IP`·`X-Forwarded-For`를 `$remote_addr`로 덮어씀(Q3). 운영 `location /`은 `Host`만 넘긴다 | 감사 기록·로그인 잠금의 IP를 클라이언트가 정하지 못함 |

리허설·운영 주소에서 사람이 확인할 것: 로그인 → 개발자 도구 Application 탭에서 두 쿠키의 속성(값은 적지 않음) → 로그아웃 1건이 200.

## 5. 적용 전후 비교 항목

| 항목 | 명령(예) | 적용 전 | 적용 뒤 |
| --- | --- | --- | --- |
| `/ws` 업그레이드 응답 | smoke `WS_UPGRADE_CODE` (두 호스트) | | 같아야 함 |
| `/actuator/health` | `curl -s -o /dev/null -w '%{http_code}' https://ssabangpalbang.kr/actuator/health` (두 호스트) | 200 | 200 |
| `/apartment-images/<파일>` | 같은 형식 | 200 | 200 |
| `/.well-known/assetlinks.json`, `/share/report-open.js` | 같은 형식 | | 같아야 함 |
| `/account/delete`, `/api/v1/members/me`(토큰 없음) | 같은 형식 | | 같아야 함 |
| `/admin/` | 같은 형식 | 401(Spring) | 200 |
| `/api/v1/admin/auth/me`(쿠키 없음) | 같은 형식 | 401 | 401 |
| `k15f104.p.ssafy.io/admin/` | 같은 형식 | 401 | 308 → `https://ssabangpalbang.kr/admin/` |

## 6. 컨테이너 리허설 (저장소에서 실행, 운영 무관)

```bash
docker run --rm -v "$PWD/infra/nginx:/work:ro" alpine:3 sh /work/tests/install-admin-web.test.sh
docker run --rm -v "$PWD/infra/nginx:/work:ro" -v "$PWD/admin/dist:/dist:ro" alpine:3 sh /work/tests/install-admin-web.test.sh  # 실제 빌드 점검 포함
docker run --rm -v "$PWD:/repo:ro" nginx:stable sh /repo/infra/nginx/tests/admin-web-nginx.test.sh
```

기대: `INSTALL_ADMIN_WEB_TEST=PASS`, `ADMIN_WEB_NGINX_TEST=PASS`. nginx 리허설은 운영 사이트 파일 구조(fixture) + include + TLS
(자체 서명) + 스텁 Spring으로 I/O A-1~A-7, include 전후 기존 경로 응답 동일, smoke FAIL(적용 전)·PASS(적용 뒤), 설치 → 롤백 뒤
reload 없이 이전 릴리즈 응답을 확인한다. Windows Git Bash에서는 `MSYS_NO_PATHCONV=1`과 `$(pwd -W)`를 쓴다.

## 7. 기록 양식 (#221, #228에 붙인다. 쿠키·토큰·서명 URL 금지)

```
[관리자 웹 운영 적용] YYYY-MM-DD HH:MM KST, 실행 Dani, 승인 <담당자>
- 구분: 정적 배포 기반 확보(A) / 운영 공개   ← 해당하는 것만
- 커밋: <sha40> (스니펫 sha256 <...>, 설치 스크립트 sha256 <...>)
- 구성 파일: /etc/nginx/sites-available/ssabangpalbang-f104 (include 1줄), /etc/nginx/snippets/ssabangpalbang-admin-web.conf
- 백업: /root/f104-admin-web-<UTC> (site.orig, etc-nginx.tgz)
- 릴리즈: ADMIN_WEB_CURRENT=<id> ADMIN_WEB_PREVIOUS=<id|none> ADMIN_WEB_REVISION=<sha12>
- 사전 확인 3-1: 1~7 결과
- nginx: SNIPPET_PLACEMENT=IN_443_BLOCK count=1, nginx -t OK, NGINX_APPLIED
- smoke 적용 전: ADMIN_WEB_SMOKE=FAIL reason=ADMIN_INDEX_STATUS, WS_UPGRADE_CODE=<값>
- smoke 적용 뒤: ADMIN_WEB_SMOKE=PASS (출력 전문 첨부)
- 5절 비교표: 적용 전/뒤 코드
- 같은 출처 세션(4절): 쿠키 속성 확인 O/X, 로그아웃 200 O/X
- 212 회귀(8절): 표 첨부
- 테스트 URL: https://ssabangpalbang.kr/admin/
```

## 8. 212 회귀 체크리스트 (박효정과 함께, D10)

운영 또는 리허설 주소에서 확인하고 결과를 #221에 표로 남긴다. 스크린샷에 실명·실데이터를 넣지 않는다.

| # | 항목 | 기대 | 결과 |
| --- | --- | --- | --- |
| 1 | `/admin` 입력 | `/admin/`으로 이동, 화면 표시 | |
| 2 | 로그인 → 홈 | 홈 화면, 세션 유지 | |
| 3 | 권한별 메뉴·403 화면 | 권한 없는 메뉴 숨김, 직접 진입 시 403 화면 | |
| 4 | 깊은 경로 새로고침(예: 단지 상세) | 같은 화면 다시 표시 | |
| 5 | 뒤로가기(bfcache) | 이전 화면, 로그아웃 뒤엔 보호 화면 노출 없음 | |
| 6 | 세션 만료 뒤 요청 | 401 처리 → 로그인 화면(유휴 30분 대신 테스트 계정·짧은 설정 검토) | |
| 7 | 로그아웃 | 로그인 화면, 캐시된 데이터 비움 | |
| 8 | 직접 URL로 권한 밖 화면 진입 | 403 화면 | |
| 9 | 카카오 지도 등록 화면(키 있을 때) | 지도 표시. 콘솔 Web 도메인 `https://ssabangpalbang.kr` | |
| 10 | 이미지(로고·favicon) | `/admin/logo.png`, `/admin/favicon.png` 200 | |
| 11 | 다른 호스트 `https://k15f104.p.ssafy.io/admin/` | `https://ssabangpalbang.kr/admin/`으로 이동 | |

## 9. 남은 일 (Deferred)

- `Invoke-F104Ops -Step adminweb`(plan/apply/rollback, CD lock, 자동 복원) 단계화(D2).
- 관리자 웹 CSP 강화(`script-src`·`img-src`·`connect-src` 허용 목록: Google Fonts, `dapi.kakao.com`·`*.daumcdn.net`·`*.kakaocdn.net`,
  `tile.openstreetmap.org`, 218 뒤 증빙 저장소 호스트). 212 회귀 뒤 Report-Only로 시작. 지금은 `frame-ancestors` 등 문서 로딩과
  무관한 지시어만 있다.
- HSTS 헤더, 운영 `/api/` 전체의 `X-Real-IP` 덮어쓰기(이번에는 `/api/v1/admin/`만).
- 하드닝 후보(리뷰 m7, 회귀 아님): 관리자 API 프록시에서 클라이언트가 보낸 `Forwarded`·`X-Forwarded-Host`·`X-Forwarded-Port`·
  `X-Forwarded-Prefix`도 비우거나 고정값으로 덮어쓰기(`proxy_set_header Forwarded "";` 등). `X-Real-IP`·`X-Forwarded-For`는 이미
  덮어쓰므로 Q3 목적은 충족한다. 바꿀 때는 Spring `forward-headers-strategy: framework`의 호스트·포트 해석과 함께 확인한다.
- `admin/README.md` 배포 절의 `alias` 예시 정리는 이 문서를 가리키는 것으로 대체했다. README의 다른 절은 손대지 않았다.
