---
title: '현장 방문 편도 보행 경로 개선'
type: 'feature'
created: '2026-08-02'
status: 'done'
baseline_commit: '690ebe02253430649ee63250ecbf6ff1d35ad3c2'
context: ['docs/spec-field-visit-route.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 현재 추천은 출발점 80m 안의 시설을 제외하고 직선거리로 출발점 복귀까지 계산한다. 실제 보행 이동과 다르고 병원 결과에는 동물병원이 섞일 수 있다.

**Approach:** 근접 시설도 후보로 유지하고 마지막 시설에서 끝나는 편도 순서를 만든다. Kakao Map 보행 길찾기로 통행 가능한 경로·거리·시간을 확정하고 병원 후보에서 동물병원을 제외한다.

## Boundaries & Constraints

**Always:** 출발점과의 거리에 관계없이 유효 시설을 후보에 넣는다. 경로는 `출발점 → 시설들 → 마지막 시설`에서 끝나며 복귀 구간을 만들거나 합산하지 않는다. 총 거리·시간, 경유지 간 거리·도보 시간, 경로 좌표는 Kakao 보행 응답을 사용한다. 최대 5개 시설 중 앞의 최대 4개는 `via`, 마지막은 `end`로 요청한다. 기존 시설 간 80m 병합은 유지한다. 병원 결과의 카테고리에 `동물병원`/`반려동물`이 있거나 이름에 `동물병원`, `동물의료센터`, `동물메디컬센터`가 있으면 최근접 선정 전에 제외한다. 기존 `KAKAO_REST_API_KEY`만 사용한다.

**Ask First:** API 공급자·인증 변경, 장애 시 직선거리 fallback, 프론트 지도 연결, 기존 응답 필드 삭제가 필요하면 승인받는다.

**Never:** 출발점 근접 시설을 출발점에 흡수하지 않는다. 자동차 길찾기나 직선 연결을 보행 경로로 반환하지 않는다. API 장애 후 부정확한 경로를 저장하지 않는다. 동물병원이나 API 키를 경로 응답·로그에 포함하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 근접 시설 | 출발점 80m 이내 유효 POI | 경유지 후보로 유지 | 시설끼리 80m 이내면 기존 규칙으로 병합 가능 |
| 편도 경로 | 선택 시설 2~5개 | 최대 4 `via`와 마지막 `end`; 복귀 없음 | leg 수가 시설 수와 다르면 실패 |
| 보행선 | 정상 steps/path | 중복점을 제거한 GeoJSON `LineString`과 실제 수치 저장·응답 | 좌표가 비었거나 범위 밖이면 실패 |
| 병원 | 최근접 `HP8`이 동물병원 | 제외 후 다음 사람 대상 병원 선택 | 없으면 기존 POI 부족 정책 적용 |
| API 장애 | timeout, 비정상 body/status, 4xx/5xx | 저장 없이 `503 ROUTE_WALKING_UNAVAILABLE` | 직선 fallback 금지 |
| 기존 경로 | geometry 없는 V16 경로 | 응답 전에 새 규칙으로 재계산 | 재계산 실패 시 503, 기존 데이터 보존 |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/client/` -- POI 필터와 신규 Kakao 보행 클라이언트
- `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/` -- 근접 후보, 편도 순서, 보행 결과 조립·저장·응답
- `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/domain/FieldVisitRoute.java` 및 응답 DTO -- GeoJSON 경로 보존·노출
- `backend/src/main/resources/db/migration/V17__add_field_visit_walking_path.sql` -- 기존 행을 보존하는 nullable JSONB 컬럼
- `backend/src/main/resources/application.yaml`, `global/error/ErrorCode.java` -- 보행 설정과 503 오류
- `docs/spec-field-visit-route.md`, `docs/API.md` -- 편도·보행 API 계약

## Tasks & Acceptance

**Execution:**
- [x] `KakaoLocalPoiClient.java` -- 동물병원 제외 후 다음 유효 병원을 선택한다.
- [x] `client/`, `config/` -- Kakao `/v2/routing/walk`, `SHORTEST` 요청과 status/legs/points 검증을 구현한다.
- [x] `RoutePoiSelector.java`, `RouteSequenceOptimizer.java` -- 출발점 근접 제외와 복귀 계산을 제거한다.
- [x] 서비스·도메인·DTO·V17 -- 실제 leg 수치와 전체 GeoJSON을 저장/반환하고 기존 경로를 안전하게 갱신한다.
- [x] 오류·문서·관련 테스트 -- 위 행렬과 기존 회귀를 반영한다.

**Acceptance Criteria:**
- Given `37.5013, 127.0122`와 80m 이내 유효 시설, when 생성하면, then 시설은 출발점에 흡수되지 않는다.
- Given 여러 시설, when 생성하면, then 마지막 waypoint가 종점이며 거리·시간에 복귀분이 없다.
- Given 정상 보행 응답, when 생성/상세 조회하면, then leg 기반 수치와 저장된 동일 GeoJSON이 반환된다.
- Given 동물병원이 더 가까움, when 병원 POI를 고르면, then 다음 유효 병원이 선택된다.

## Spec Change Log

## Design Notes

최대 5개 방문 순서는 호출 폭증을 막기 위해 기존 직선거리 순열을 편도 기준으로만 사용한다. 최종 추천선과 사용자 노출 수치는 선택된 순서를 한 번 조회한 실제 보행 응답만 신뢰한다. `distanceFromOriginM`은 호환용 직선거리 메타데이터로 유지하고 실제 이동은 `distanceFromPrevM`, `walkMinutesFromPrev`, 총계와 geometry에 반영한다. V17 geometry는 기존 행 때문에 nullable이며, geometry 없는 경로는 새 응답 전에 재계산한다.

## Verification

**Commands:**
- `cd backend && ./gradlew test --tests '*fieldvisit*Route*' --tests '*Kakao*'` -- 경로·POI·보행 테스트 통과
- `cd backend && ./gradlew test` -- 전체 회귀 통과

**Manual checks:**
- 실제 키와 `37.5013, 127.0122`로 `status=OK`, 편도 종점, 동물병원 제외, 도로 geometry를 확인한다.

## Suggested Review Order

**생성·레거시 흐름**

- 신규 생성과 기존 경로 승격을 같은 실제 보행 계약으로 연결한다.
  [`FieldVisitRouteService.java:92`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/FieldVisitRouteService.java#L92)

- 편도 순서를 단일 Kakao 보행 호출의 저장 계획으로 변환한다.
  [`WalkingRoutePlanner.java:22`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/WalkingRoutePlanner.java#L22)

- V16 경로에 현재 POI 필터와 80m 포함 규칙을 재적용한다.
  [`LegacyRouteRecalculationService.java:35`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/LegacyRouteRecalculationService.java#L35)

**보행·POI 검증**

- 최대 다중 경유 요청과 실제 leg·좌표 계약을 엄격히 검증한다.
  [`KakaoWalkingRouteClient.java:35`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/client/KakaoWalkingRouteClient.java#L35)

- 전체 합계, 빈 0거리 leg, GeoJSON 좌표 경계를 검증한다.
  [`KakaoWalkingRouteClient.java:104`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/client/KakaoWalkingRouteClient.java#L104)

- 동물병원을 최근접 사람 병원 선택 전에 제거한다.
  [`KakaoLocalPoiClient.java:186`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/client/KakaoLocalPoiClient.java#L186)

- 출발점 복귀 없이 모든 순열의 편도 직선거리 순서를 비교한다.
  [`RouteSequenceOptimizer.java:14`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/RouteSequenceOptimizer.java#L14)

**저장·공개 계약**

- 레거시 waypoint와 연결을 잠금 안에서 새 경로로 원자 교체한다.
  [`RouteWriter.java:59`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/RouteWriter.java#L59)

- 실제 LineString을 방어 복사하는 JSONB 엔티티 필드로 보존한다.
  [`FieldVisitRoute.java:45`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/domain/FieldVisitRoute.java#L45)

- 기존 V16 행을 보존하도록 nullable JSONB 컬럼을 추가한다.
  [`V17__add_field_visit_walking_path.sql:4`](../../backend/src/main/resources/db/migration/V17__add_field_visit_walking_path.sql#L4)

- 생성 응답에 저장된 GeoJSON을 기존 필드 삭제 없이 추가한다.
  [`FieldVisitRouteGenerateResponse.java:17`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/dto/response/FieldVisitRouteGenerateResponse.java#L17)

**검증**

- 다중 via, 합계 불일치, 0거리, HTTP·좌표 오류를 검증한다.
  [`KakaoWalkingRouteClientTest.java:21`](../../backend/src/test/java/com/ssafy/ssabangpalbang/fieldvisit/client/KakaoWalkingRouteClientTest.java#L21)

- 실제 PostgreSQL에서 JSONB 왕복과 레거시 원자 교체를 검증한다.
  [`FieldVisitRoutePostgresConstraintTest.java:136`](../../backend/src/test/java/com/ssafy/ssabangpalbang/fieldvisit/repository/FieldVisitRoutePostgresConstraintTest.java#L136)

- 공개 API의 편도·보행 geometry·503 의미를 문서화한다.
  [`API.md:30151`](../API.md#L30151)
