# 배치 적재 통합 테스트 픽스처 (S15P31F104-164)

`IngestPipelineIntegrationPostgresTest`가 `IngestFixtures`를 통해 쓰는 외부 API 응답 형식과, K-apt 클라이언트 테스트가 쓰는
응답 형식이다(2026-10-22 실제 응답 구조에 맞춤, 158 후속).

| 파일 | 형식 | 쓰는 곳 |
| --- | --- | --- |
| `trade-response.xml`, `trade-item.xml` | 국토부 아파트 매매 실거래 API(XML) 페이지·항목 | 실제 `AptTradeClient`가 `MockRestServiceServer`로 받아 해석한다(페이지 수·건수 검증 포함) |
| `apartment-list-response.json`, `apartment-list-item.json` | K-apt 시군구 단지목록 API(JSON, `AptListService4/getSigunguAptList4`). `body.items`가 항목 배열, `totalCount`는 `body` 바로 아래 | 실제 `AptListClient`가 `MockRestServiceServer`로 받아 해석한다 |
| `kapt-basic-info-v5.json`, `kapt-detail-info-v5.json` | K-apt 기본·상세정보 API(JSON, `AptBasisInfoServiceV5/getAphusBassInfoV5`·`getAphusDtlInfoV5`). `body.item` 단건 객체, 수치 필드는 숫자(`kaptdaCnt: 1297.0`) | `AptBasisInfoClientTest`, `ApartmentSyncProcessorTest`가 실제 `AptBasisInfoClient`로 해석한다 |
| `kapt-basic-info-v5-not-found.json`, `kapt-detail-info-v5-not-found.json` | 위 API에 없는 kaptCode를 보냈을 때의 응답(`resultCode=00`, item의 모든 필드 null) | 위와 같다. "단지 없음"(`BASIC_INFO_NOT_FOUND`)으로 해석되는지 확인한다 |
| `kapt-gateway-error-04.json`, `kapt-gateway-error-30.json` | 공공데이터포털 게이트웨이 오류 봉투(JSON, HTTP 200으로도 옴). `OpenAPI_ServiceResponse.cmmMsgHeader.returnReasonCode` 04(HTTP_ERROR, 일시 장애)·30(미등록 키). 04는 2026-10-23 리허설 실제 응답과 같은 형식 | `AptBasisInfoClientTest`, `AptListClientTest`, `ApartmentSyncJobPostgresTest`. 단지 없음이 아니라 `ExternalApiException`(04 재시도, 30 즉시 실패)인지 확인한다 |

- `{{name}}` 자리는 `IngestFixtures`가 채운다. 빈 값은 빈 문자열로 채우며 클라이언트가 null로 읽는다.
- 값은 모두 가짜다(단지명 `백육십사…`·`백오십팔테스트아파트`, 도로명 `백육십사로`·`백오십팔로` 등). 구조(필드 이름·순서·타입)만
  실제 응답과 같고 값은 실제 API 응답이 아니다.
- 서비스 키·요청 URL·토큰을 넣지 않는다. 테스트는 실제 공공데이터·카카오 API를 호출하지 않는다.
