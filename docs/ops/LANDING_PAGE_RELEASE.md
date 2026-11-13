# 랜딩 페이지 정적 배포·운영 적용 절차 (INF-010, S15P31F104-292)

- 공개 주소: `https://ssabangpalbang.kr/`. 페이지 파일은 `/landing/` 아래에서 내려간다.
- 같은 server 블록의 다른 이름(`k15f104.p.ssafy.io`)으로 온 `/`와 `/landing/*` 요청은 `308 https://ssabangpalbang.kr<같은 경로>`로 보낸다.
  **적용 전에는 `k15f104.p.ssafy.io/`가 Spring의 401이었다.** 이 응답에 기대는 점검이 있으면 적용 전에 알려야 한다.
- 운영 적용은 사람이 한다. 실행: EC2 키 보유자(관리자 웹 절차와 같음), 승인: 담당자. Claude·CI는 운영 서버에 접속하지 않는다.
- 이번 작업 범위는 **컨테이너 리허설까지**다. 운영 적용(3절)은 팀 승인 뒤 따로 한다.

## 0. 상태 구분

| 구분 | 뜻 | 완료 근거 |
| --- | --- | --- |
| 정적 배포 기반 확보 | 페이지 파일·스니펫·설치 스크립트·리허설 테스트가 저장소에 있고 컨테이너에서 통과 | 5절 리허설 결과 |
| 운영 공개 | 운영 nginx에 include가 들어가고 운영 주소에서 4절 확인 통과 | 3·4절 기록 |

"테스트 완료"를 "운영 공개"로 적지 않는다. 운영 공개 전까지 `https://ssabangpalbang.kr/`는 Spring이 응답한다(401, 2026-11-11 확인).

## 1. 구성 요소

| 파일 | 역할 |
| --- | --- |
| `infra/nginx/www/landing/` | HTML·CSS·JS, 심볼과 이미지, `fonts/`(글꼴 두 개와 OFL 라이선스). 외부 글꼴 서버에 요청하지 않는다. |
| `infra/nginx/snippets/ssabangpalbang-landing.conf` | location 2개(`= /`, `^~ /landing/`). 전역 이름 정의 없음. 운영 위치 `/etc/nginx/snippets/ssabangpalbang-landing.conf` |
| `infra/nginx/install-landing.sh` | `check`·`install`·`rollback`·`status`. 릴리즈 디렉터리 원자 교체(`install-admin-web.sh`와 같은 구조) |
| `infra/nginx/tests/landing-nginx.test.sh` | 운영 사이트 파일 구조(`tests/fixtures/live-site.conf`) + include로 nginx 리허설(nginx:stable 컨테이너) |

운영 사이트 파일은 `/etc/nginx/sites-available/ssabangpalbang-f104`다. 그 파일의 443 server 블록, 첫 `location / {` 앞에 include 한 줄만 넣는다.
`location = /`는 URI가 정확히 `/`일 때만 잡으므로 `/api/`, `/ws`, `/admin/`, `/report/*`, `/share/*`, `/oauth/*`, `/account/delete`,
`/community-rules`, `/actuator/health`, `/apartment-images/`, `/.well-known/assetlinks.json`은 바뀌지 않는다.
저장소 참조 설정 `infra/nginx/ssabangpalbang.conf`(운영에 설치하지 않음)는 이번에 바꾸지 않았다.

설치 레이아웃(`LANDING_ROOT` 기본 `/var/www/ssabangpalbang/landing`, 끝이 `/landing`이 아니면 거부):

```
landing/releases/<UTC yyyymmddThhmmssZ>-<sha12>/landing/{index.html,landing.css,landing.js,symbol.png,img/,fonts/}
landing/releases/<id>/RELEASE        # revision, installed_at, release_id, sha256 목록 (/landing/ 밖이라 서빙 안 됨)
landing/current  -> releases/<id>
landing/previous -> releases/<id 이전>
```

응답 헤더: `/`는 `Cache-Control: no-cache`, `X-Frame-Options: DENY`, CSP(`script-src 'self'`, `font-src 'self'`). 큰 제목(h1·h2)은 Gmarket Sans Bold, 나머지 텍스트는 Wanted Sans Variable을 쓴다. 파일 출처와 저작권 표기는 `fonts/OFL.txt`에 있다.
그래서 `index.html`에는 인라인 `<script>`·`<style>`·`on*=` 속성을 둘 수 없고, `install-landing.sh check`가 이를 막는다.
`/landing/*`는 `Cache-Control: public, max-age=3600, must-revalidate`.

## 2. 페이지를 고칠 때

1. `infra/nginx/www/landing/` 파일을 고친다. 새 이미지는 `img/` 아래 PNG로 넣고 `/landing/img/<이름>.png`로 참조한다.
2. `sh infra/nginx/install-landing.sh check` → `LANDING_RESULT=PASS`.
3. 5절 리허설을 돌린다.
4. 스니펫이 그대로인 콘텐츠 갱신은 MR 병합 뒤 3-2만 다시 실행한다(nginx reload 없음).

**이미 공개된 랜딩에 자체 호스팅 글꼴을 처음 적용할 때:** 기존 스니펫의 `font-src`는 Google Fonts만 허용한다. 운영 담당자가 기존 스니펫을 백업하고, 병합된 동일 커밋에서 3-2로 콘텐츠를 설치한 뒤 `infra/nginx/snippets/ssabangpalbang-landing.conf`로 설치된 스니펫을 교체한다(root:root 0644). 기존 include는 그대로 두고 `sudo nginx -t && sudo systemctl reload nginx`를 실행한다. 검사·reload 실패 또는 글꼴 검증 실패 시 이전 스니펫을 복원하고 3-4의 콘텐츠 롤백 후 다시 검사·reload한다. 운영 확인은 4절을 따른다.

## 3. 운영 적용 절차 (EC2 키 보유자 실행, 담당자 승인)

### 3-1. 사전 확인 (읽기만, 하나라도 다르면 멈추고 담당자에게 묻는다)

```bash
curl -s -o /dev/null -w '%{http_code}\n' https://ssabangpalbang.kr/                                        # 1
sudo grep -n -E 'server_name|^    location / \{$|snippets/' /etc/nginx/sites-available/ssabangpalbang-f104  # 2
sudo nginx -T 2>/dev/null | grep -n -E 'location (= /|\^~ /landing/) '                                     # 3
sudo nginx -T 2>/dev/null | grep -n open_file_cache                                                        # 4
```

| # | 확인 | 기대 |
| --- | --- | --- |
| 1 | 아직 Spring이 응답 | `401` |
| 2 | 사이트 파일 구조 | 443 블록에 `server_name k15f104.p.ssafy.io ssabangpalbang.kr;`와 `    location / {`(4칸 들여쓰기). 이미 들어간 include 줄을 적어 둔다 |
| 3 | `= /`·`/landing/` 경로가 아직 없음 | 0줄 |
| 4 | `open_file_cache` 없음 | 0줄. 있으면 릴리즈 교체가 캐시 시간만큼 늦다 |

4절 표의 "적용 전" 열도 이때 채운다.

### 3-2. 릴리즈 설치 (nginx에 연결되기 전에는 공개 영향 없음)

병합된 develop checkout에서 실행한다. `<sha40>`은 그 checkout의 `git rev-parse HEAD`.

```bash
sh infra/nginx/install-landing.sh check
sudo sh infra/nginx/install-landing.sh install --revision <sha40>
sh infra/nginx/install-landing.sh status
```

`LANDING_RESULT=PASS`, `LANDING_CURRENT`가 `none`·`INVALID`가 아니어야 한다.

### 3-3. 스니펫 설치와 include 한 줄 (실패하면 원래 사이트 파일로 복원)

```bash
sudo bash -Eeuo pipefail <<'APPLY'
SITE=/etc/nginx/sites-available/ssabangpalbang-f104
SNIP=/etc/nginx/snippets/ssabangpalbang-landing.conf
SRC=infra/nginx/snippets/ssabangpalbang-landing.conf
[ -f /var/www/ssabangpalbang/landing/current/landing/index.html ] || { echo "NO_LANDING_RELEASE: run 3-2 first"; exit 1; }
grep -q 'ssabangpalbang-landing.conf' "$SITE" && { echo "ALREADY_INCLUDED"; exit 1; }
BK=/root/f104-landing-$(date -u +%Y%m%dT%H%M%SZ)
install -d -m 0700 "$BK"
tar -czf "$BK/etc-nginx.tgz" -C /etc nginx
cp -p "$SITE" "$BK/site.orig"
# 첫 "    location / {" 앞에 한 줄(INF-003·INF-007과 같은 위치 규칙)
awk '!done && /^    location \/ \{$/ { print "    include /etc/nginx/snippets/ssabangpalbang-landing.conf;  # S15P31F104-292 landing page"; print ""; done=1 }
     { print } END { if (!done) exit 3 }' "$BK/site.orig" > "$BK/site.candidate"
diff -u "$BK/site.orig" "$BK/site.candidate" || true
install -o root -g root -m 0644 "$SRC" "$SNIP"
cp -p "$BK/site.candidate" "$SITE"
if ! nginx -t; then
    cp -p "$BK/site.orig" "$SITE"; rm -f "$SNIP"; nginx -t
    echo "ROLLED_BACK: nginx -t failed, site file restored"; exit 1
fi
systemctl reload nginx
echo "APPLIED backup=$BK"
APPLY
```

diff는 include 한 줄과 빈 줄 하나만 보여야 한다. 다르면 reload 전에 멈춘다.

### 3-4. 롤백

- 페이지만 이전 판으로: `sudo sh infra/nginx/install-landing.sh rollback` (reload 없음).
- nginx 변경까지 되돌리기: 사이트 파일에서 include 줄을 지우거나 `$BK/site.orig`를 되돌린 뒤 `sudo nginx -t && sudo systemctl reload nginx`.
  그러면 `/`는 다시 Spring의 401이 된다.

## 4. 적용 전후 확인 (운영 주소, 읽기만)

| 요청 | 적용 전 | 적용 뒤 기대 |
| --- | --- | --- |
| `GET https://ssabangpalbang.kr/` | 401 | 200, `<title>싸방팔방</title>` |
| `GET https://ssabangpalbang.kr/landing/landing.css` | 401 | 200 `text/css` |
| `GET /landing/fonts/{gmarket-sans-bold,wanted-sans}.woff2` (각각) | (기록) | 둘 다 200 `font/woff2`; 랜딩 HTML의 CSP는 `font-src 'self'` |
| `GET https://ssabangpalbang.kr/landing/img/palbang.png` | 401 | 200 `image/png` |
| `GET https://k15f104.p.ssafy.io/` | 401 | 308 → `https://ssabangpalbang.kr/` |
| `GET /actuator/health` | (기록) | 같음 |
| `GET /api/v1/members/me` (토큰 없이) | (기록) | 같음 |
| `GET /admin/` | (기록) | 같음 |
| `GET /report/1` | (기록) | 같음 |
| `GET /.well-known/assetlinks.json` | (기록) | 같음 |
| 앱 로그인·지도·WebSocket 채팅 한 번씩 | 정상 | 정상 |

브라우저로 `https://ssabangpalbang.kr/`를 열어 건물·캐릭터 이미지가 모두 보이는지, 체험 영역에서 체크하면 리포트가 바뀌는지,
개발자 도구 콘솔에 CSP 차단 메시지가 없는지 본다.

## 5. 컨테이너 리허설 (저장소에서 실행, 운영 무관)

```bash
docker run --rm -v "$PWD:/repo:ro" nginx:stable sh /repo/infra/nginx/tests/landing-nginx.test.sh
```

마지막 줄이 `LANDING_NGINX_TEST=PASS`여야 한다. 2026-11-11 기준 37개 항목 PASS(로컬 Docker 29.8.0, nginx:stable):
스니펫 형태, 설치 스크립트 거부 규칙 7종, 적용 전 401, 적용 뒤 `/` 200과 헤더, 참조 파일 19개 200, 다른 호스트 308,
기존 경로 12종의 응답 코드가 두 호스트 모두 적용 전과 같음, 둘째 릴리즈·롤백이 reload 없이 반영, include 제거 시 401 복귀.

리허설이 확인하지 못하는 것: 운영 사이트 파일이 fixture와 같은지(3-1의 2번), 운영 인증서·방화벽·CDN 캐시, 실제 브라우저 표시.
브라우저 표시는 같은 스니펫을 로컬 컨테이너에 걸고 headless Edge로 1280px 한 화면을 확인했다(스타일·글꼴·이미지 표시, 스크립트 실행).

## 6. 남은 일

- 공개 문구 팀 확인: "Android 출시 준비 중", 다운로드 링크 없음, 사업자 제휴 설명.
- 운영 적용 시점과 실행자 확정(11/11 RC 기능 고정 이후 여부).
- 운영 적용과 4절 확인 기록. 그 전에는 이 업무를 Done으로 두지 않는다.
- 휴대폰 속 화면은 예시로 그린 것이다. 실제 앱 캡처로 바꿀지 결정.
