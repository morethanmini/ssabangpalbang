# 자동 검증 트리거 정책 — S15P31F104-280

## 승인 범위

사용자가 2026-11-05 승인한 방향: 현재 V76·V97처럼 검증 가능한 트리거 함수는 사람의 SQL 해시 승인 없이 자동 검사로 통과시키고, 임의 함수·위험 SQL·기존 이력 변경은 계속 차단한다. MR 가드와 운영 CD를 함께 맞추되 서버 적용·푸시·MR 병합은 수행하지 않는다. 기존 !206/280의 정책 변경이며 새 업무/SP를 중복 생성하지 않는다. H1/!200 담당·연계 검증은 그대로 남긴다.

## 접근

- 승인 조건만 삭제: 기존 렉서가 함수 본문을 가리므로 위험 SQL도 숨길 수 있어 제외.
- 모든 PostgreSQL/PLpgSQL 해석: 임의 함수의 안전성까지 보장하지 못하고 범위가 커서 제외.
- 선택: 표준 라이브러리만 사용하는 보수적 토큰/문법 allowlist를 공통 모듈로 구현하고, MR 가드 및 생성되는 CD 컨트롤러에 동일 소스를 사용한다.

## 허용·거부

- 인자 없는 `CREATE FUNCTION ... RETURNS trigger LANGUAGE plpgsql AS $tag$...$tag$`, 같은 파일의 해당 함수를 참조하는 `BEFORE UPDATE/DELETE ... FOR EACH ROW` 트리거를 허용한다. 함수·테이블 이름은 단순 unquoted 이름 또는 public schema에 한정한다. 함수/트리거 중복·참조 불일치는 거부한다.
- 함수 본문은 BEGIN/END, IF/ELSE/ELSIF, 순수 조건식(TG_OP, OLD/NEW 필드, NULL/리터럴/비교/AND/OR/NOT), OLD/NEW의 to_jsonb와 고정 문자열 키 제외, RAISE EXCEPTION의 고정 메시지/SQLSTATE, RETURN NEW/OLD/NULL만 허용한다. 임의 호출·SELECT/PERFORM·DML/DDL·EXECUTE·루프·변수 대입·SECURITY DEFINER·search_path 변경 등은 거부한다. 사람의 해시 승인도 이 제한을 우회하지 못한다.
- 함수가 단독으로 아니라 검증된 함수·트리거 쌍만 있는 SQL 파일도 유효한 DDL로 인정한다. 실제 빈 파일/주석뿐인 파일은 계속 거부한다. 이는 과거 reducer 후 EMPTY_MIGRATION 제한과 구분되는 의도된 정책 변경이다.
- 일반 SQL은 기존 additive 정책 그대로 검사한다. 기존 migration 파일·DB history·checksum·버전·SQL 바이트는 수정하지 않는다.
- 토큰 수·중첩 깊이를 제한하고 잘못 닫힌 문자열/주석/본문·모호한 문법은 거부한다. MR은 SQL을 파싱만 한다. CD는 기존 격리 DB 리허설에 더해 읽기 전용 카탈로그/실제 연결 검사를 수행한다.

## 신뢰·운영 경계

새 공통 모듈도 root 보호 release·bootstrap 검사·정확한 source 로드·guard digest에 포함한다. CD 패치 생성 시 보호된 도구 옆 공통 소스를 컨트롤러에 내장하므로 배포할 앱/MR 경로에서 정책을 import하지 않는다. 기존 exact-hash 패치·백업·원자 교체·self-test 절차를 유지한다. 승인 export의 기존 신선도/H1 계약과 운영 백업·격리 복원·Flyway 검증은 유지한다. 로컬 코드 성공은 live 정책 적용을 의미하지 않는다.

## 검증

독립 리뷰 보완: qualified/unqualified 함수 이름은 별개로 취급한다. CD의 현재 schema는 public이어야 하며 운영 전/직전의 표준 카탈로그 검사, 복원 DB 마이그레이션 후 정확한 tgfoid 연결 검사까지 통과해야 자동 허용한다. pg_catalog 밖 동명 to_jsonb·관련 연산자/캐스트, 사용자 타입/I/O 등 불확실성이 있으면 차단한다. 정적 문법만으로 runtime dispatch를 증명하지 않으며 미지의 확장에는 보수적으로 실패한다. 표준 카탈로그·배포 DDL 통제는 신뢰 전제이고 악의적인 DB superuser까지 방어한다고 주장하지 않는다.

V76/V97 무승인 통과, 동등 표기, 단독 함수/트리거 쌍과 일반 DDL 혼합, 함수 본문/헤더/호출·주석·문자열 우회 거부를 RED→GREEN으로 고정한다. 정확한 검토 CD fixture에서 패치한 실제 validate_sql을 실행해 MR 판정과 비교하고 기존 보호 런처 및 전체 infra/CD·백업 복원 회귀를 격리 Linux에서 실행한다.
