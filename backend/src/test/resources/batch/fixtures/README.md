# 배치 적재 통합 테스트 픽스처 (S15P31F104-164)

`IngestPipelineIntegrationPostgresTest`가 `IngestFixtures`를 통해 쓰는 외부 API 응답 형식이다.

| 파일 | 형식 | 쓰는 곳 |
| --- | --- | --- |
| `trade-response.xml`, `trade-item.xml` | 국토부 아파트 매매 실거래 API(XML) 페이지·항목 | 실제 `AptTradeClient`가 `MockRestServiceServer`로 받아 해석한다(페이지 수·건수 검증 포함) |
| `apartment-list-response.json`, `apartment-list-item.json` | K-apt 시군구 단지목록 API(JSON) | 실제 `AptListClient`가 `MockRestServiceServer`로 받아 해석한다 |

- `{{name}}` 자리는 `IngestFixtures`가 채운다. 빈 값은 빈 문자열로 채우며 클라이언트가 null로 읽는다.
- 값은 모두 가짜다(단지명 `백육십사…`, 도로명 `백육십사로` 등). 실제 API 응답을 저장한 것이 아니다.
- 서비스 키·요청 URL·토큰을 넣지 않는다. 테스트는 실제 공공데이터·카카오 API를 호출하지 않는다.
