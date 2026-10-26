# BE-046 검증 기록

2026-10-26 / S15P31F104-181 / 최신 develop 0b33a60에서 별도 작업 브랜치. 운영 DB·실계정·권한·배포는 변경하지 않았다.

## 구현 범위

제휴 프로필/서울 지역/소재 사용권/가격 안내/계약, 검수·보완·반려·중지·만료·논리 삭제·변경 이력, 실제 관리자 BM 세션 연결. 공통 사업자와 버전/상태를 연결한 내부 후보 가드 제공. 공개 광고/추천 API·개인정보 문의 전송·실청구는 비활성이다.

## 테스트 증빙

- 최초 RED: 아직 없는 partner DTO/service/domain 때문에 컴파일 실패(12 errors).
- PostgreSQL 핵심12건: 통과/실패0/건너뜀0. Flyway V57와 DDL validate 적용.
- 서로 다른 관리자·다른 UUID가 같은 사업자를 동시에 생성: 성공1/명확한 충돌1/프로필·감사 각1건.
- 기존 JPA 엔티티가 ACTIVE로 캐시돼도 별도 트랜잭션의 사업자 중지를 스칼라 후보 가드가 반영.
- 생성·수정·검수·중지·삭제 중 감사 실패는 전체 롤백. 사유·스냅샷·기존 검수 근거 보존.
- UNKNOWN 가격·후기 없음, 미승인·업종 불일치·사업자 변경/삭제, 보완/반려 재제출·중지/만료, 오래된 version, 가격/소재/계약/지역 경계 검증.
- 관리자 HTTP H2: 제휴7/기존 중개사무소7/기존 BM 세션7/캠페인 서비스10, 총31건 통과/실패0/건너뜀0. 미구현 경로404 RED7건 이후 GREEN.
- 전체 기본 suite, PostgreSQL 기존 BM 연동 회귀 및 독립 리뷰: 진행 중. 완료 전 운영 출시/전체 완료로 간주하지 않는다.

## 실행

```powershell
cd backend
.\gradlew.bat test --console=plain
.\gradlew.bat postgresTest --tests '*PartnerProfilePostgresTest' --tests '*PartnerAdminHttpPostgresTest' --tests '*Broker*PostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*PresaleCampaignPostgresTest' --tests '*BmAdmin*PostgresTest' --tests '*BmActorMigrationPostgresTest' --console=plain
```

## 구현 판단과 변경 비용

1. 기존 직접 구현 승인으로 내부 BE-046 범위에서 진행. 계약이 다르면 UI 연동 전 API 수정이 필요할 수 있음.
2. 업종·지역은 관계형, 소개/자료는 JSONB, 감사에는 전체 스냅샷. 다른 BM 모델을 재구조화하지 않음. 향후 다중 업종/프로필 또는 전용 버전 조회는 추가 확장 필요.
3. 후기 연동 없이 NONE/0/null, 참고 가격 UNKNOWN/quoteGuaranteed=false. 후기·정식 견적 통합은 별도 개발 필요. PM-018 광고/리드 과금은 확정하지 않음.

## 외부 조건

운영 HTTPS/Redis/실계정·V57 적용은 별도 스테이징 검증 필요. DB 적용 전 백업·번호 충돌 확인, 기존 Flyway repair/이력 변경/초기화 금지. 롤백은 앱 버전만 되돌리고 신규 테이블/감사 이력 보존.
관리자 화면·추천/문의 연결·실제 후기·소재 저장/비식별화·보관/파기·다중 프로필/삭제 복구·검수 책임·공개·가격/실적/이의제기·동의 정책은 후속/팀 합의 필요. 내부 candidateEligible=true를 공개/개인정보 전달 허가로 사용하지 않는다.
