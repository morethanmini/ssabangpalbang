# DB 덤프 최신본·복원

## 1. 포함된 파일

| 파일 | 내용 |
|---|---|
| `ssabangpalbang_prod_20261117.sql.gz` | 운영 DB 전체 덤프(스키마 + 데이터), gzip 압축 SQL |
| `ssabangpalbang_prod_20261117.sql.gz.sha256` | 위 파일의 SHA-256 |

| 항목 | 값 |
|---|---|
| 덤프 시각 | 2026-11-17 (KST) |
| 원본 | 운영 서버 `k15f104.p.ssafy.io`의 `ssabangpalbang-prod-postgres-1` 컨테이너, DB `ssabangpalbang` |
| DBMS | PostgreSQL 17.10 |
| DB 이미지 | `ssabangpalbang-postgres:17-vector-postgis` (`infra/postgres/Dockerfile`, 기반 `pgvector/pgvector:0.8.5-pg17-trixie` + `postgresql-17-postgis-3`) |
| 생성 도구 | `pg_dump` 17.10, 옵션 `--no-owner --no-acl` |
| 최신 Flyway | `V118__add_field_participant_publication_consent.sql` (이력 108행, 전부 성공) |
| 확장 | `vector` 0.8.5, `postgis` 3.6.4, `pgcrypto` 1.3, `pg_trgm` 1.6 |
| 테이블 수 | `public` 스키마 141개 |
| 크기 | 압축 40,425,451바이트(약 40MB), 복원 후 DB 약 370MB |
| SHA-256 | `52ee99884411ea639227dd2d94f1692831715678f5341413830fc9089ee5703d` |

주요 테이블 행 수(덤프 시점, 복원본과 운영 값이 일치함을 확인):

| 테이블 | 행 수 | 설명 |
|---|---|---|
| `apartment` | 3,419 | 아파트 단지(K-apt 기준) |
| `apartment_transaction` | 217,449 | 매매 실거래 |
| `member` | 92 | 회원 |
| `field_record` | 767 | 임장 현장 기록 |
| `report` | 104 | AI 리포트 |
| `post` | 133 | 커뮤니티 게시글 |

> 이 덤프는 운영 데이터 전체이므로 회원 이메일, 비밀번호 해시, 현장 기록 등 사용자 데이터가 들어 있다. 제출·평가 목적 외에는 사용하지 않는다.

## 2. 복원 방법

덤프는 소유자·권한 정보를 뺀 일반 SQL이라 어떤 계정으로든 복원된다. 필요한 조건은 세 가지다.

- PostgreSQL 17 서버에 `vector`, `postgis` 확장이 설치되어 있어야 한다. 프로젝트 이미지(`infra/postgres/Dockerfile`)를 쓰면 충족된다.
- 복원 계정이 확장을 만들 수 있어야 한다(컨테이너 기본 계정은 superuser라 가능).
- `psql`이 17.6 이상이어야 한다. 덤프 안의 `\restrict` 명령을 그 아래 버전은 모른다. 컨테이너 안의 `psql`을 쓰면 충족된다.

### 2.1 로컬 compose의 DB에 복원

레포 루트에서 실행한다. `infra/.env.local` 준비는 `exec/README.md` 2.3절을 따른다. **Backend를 띄우기 전, 빈 DB 상태에서** 복원해야 한다(Flyway가 먼저 테이블을 만들면 충돌한다).

```bash
# 1) 체크섬 확인
cd exec/database && sha256sum --check ssabangpalbang_prod_20261117.sql.gz.sha256 && cd ../..

# 2) PostgreSQL만 기동 (이미지가 없으면 자동으로 빌드된다)
docker compose --env-file infra/.env.local -f infra/docker-compose.local.yml up -d postgres

# 3) 복원 — 계정·DB 이름은 컨테이너 환경변수(.env.local의 POSTGRES_USER/POSTGRES_DB)를 그대로 쓴다
gunzip -c exec/database/ssabangpalbang_prod_20261117.sql.gz \
  | docker compose --env-file infra/.env.local -f infra/docker-compose.local.yml \
      exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -q -o /dev/null'
```

이미 Backend를 한 번 띄워 테이블이 생긴 상태라면 volume을 지우고 다시 시작한다.

```bash
docker compose --env-file infra/.env.local -f infra/docker-compose.local.yml down -v
```

### 2.2 별도 컨테이너에 복원(검증용)

```bash
docker build -t ssabangpalbang-postgres:17-vector-postgis infra/postgres

docker run -d --name ssabang-restore \
  -e POSTGRES_USER=ssabang -e POSTGRES_PASSWORD='<임의 비밀번호>' -e POSTGRES_DB=ssabangpalbang \
  -p 5433:5432 ssabangpalbang-postgres:17-vector-postgis

gunzip -c exec/database/ssabangpalbang_prod_20261117.sql.gz \
  | docker exec -i ssabang-restore psql -U ssabang -d ssabangpalbang -v ON_ERROR_STOP=1 -q -o /dev/null
```

Windows PowerShell에서는 파이프가 바이너리를 깨뜨릴 수 있으므로 Git Bash에서 실행하거나, 파일을 컨테이너에 복사한 뒤 안에서 푼다.

```powershell
docker cp exec/database/ssabangpalbang_prod_20261117.sql.gz ssabang-restore:/tmp/dump.sql.gz
docker exec ssabang-restore sh -c "gunzip -c /tmp/dump.sql.gz | psql -U ssabang -d ssabangpalbang -v ON_ERROR_STOP=1 -q -o /dev/null"
```

### 2.3 복원 확인

```sql
-- 맨 위가 version 118, success = t 여야 한다
SELECT installed_rank, version, description, success
FROM flyway_schema_history
ORDER BY installed_rank DESC
LIMIT 3;

SELECT extname, extversion FROM pg_extension ORDER BY extname;

SELECT count(*) FROM apartment;              -- 3419
SELECT count(*) FROM apartment_transaction;  -- 217449
```

복원 후 Backend를 기동하면 Flyway가 이력을 검증(`validate`)하고, 레포에 V118보다 뒤 마이그레이션이 있으면 그것만 이어서 적용한다.

이 덤프는 2026-11-17에 위 2.2 방식으로 빈 컨테이너에 복원해 오류 없이 끝나는 것과 위 행 수를 확인했다.

## 3. 빈 DB로 시작하는 방법

데이터 없이 스키마만 필요하면 덤프 없이 Backend를 띄우면 된다. Flyway가 `backend/src/main/resources/db/migration/`의 V1~V118을 순서대로 적용한다(Hibernate DDL은 `none`).

```bash
docker compose --env-file infra/.env.local -f infra/docker-compose.local.yml up -d postgres
cd backend
SPRING_PROFILES_ACTIVE=local ./gradlew bootRun
```

이 경우 아파트·실거래 데이터는 비어 있으며, 배치 적재(`docs/BATCH_INGEST.md`)를 돌려야 채워진다.

## 4. 덤프를 다시 만드는 방법

운영 서버에서 DB 컨테이너의 `pg_dump`를 그대로 쓴다. 읽기 전용 작업이라 서비스에 영향이 없다.

```bash
ssh -o IdentitiesOnly=yes -i <PEM 키> ubuntu@k15f104.p.ssafy.io \
  'sudo docker exec ssabangpalbang-prod-postgres-1 sh -c '"'"'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner --no-acl | gzip -9'"'" \
  > exec/database/ssabangpalbang_prod_$(date +%Y%m%d).sql.gz

cd exec/database && sha256sum ssabangpalbang_prod_*.sql.gz > ssabangpalbang_prod_$(date +%Y%m%d).sql.gz.sha256
```

정기 운영 백업은 별도다. 서버에서 `infra/backup/f104-daily-backup`이 매일 custom format 덤프를 만들고 `f104-backup-retention`이 보관 기간을 관리한다(`infra/backup/README.md`). 격리 복원 검증 스크립트는 `infra/scripts/restore-postgres-isolated.sh`다.

## 5. DB 접속 정보가 정의된 위치

| 환경 | 위치 | 키 |
|---|---|---|
| 로컬 | `infra/.env.local` (Git 제외) | `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` |
| 운영 | 서버 `/home/ubuntu/apps/S15P31F104/infra/.env.prod` 및 `/home/ubuntu/.config/ssabangpalbang-f104/` | 위와 같음 |
| Backend 설정 | `backend/src/main/resources/application-local.yaml`, `application-prod.yaml` | `spring.datasource.*`가 위 환경변수를 참조 |
| AI 조회 계정 | 같은 환경파일 | `AI_REPORT_DB_USER`, `AI_REPORT_DB_PASSWORD` |

실제 비밀번호는 이 폴더에 넣지 않는다. 전체 환경변수와 설정 파일 목록은 `exec/README.md` 5절에 있다.
