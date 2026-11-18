# T1-be-nearby-broker 채점 기준표 (블라인드: 조건 표시 없이 채점)

- 근거: S15P31F104-251 / 원래 MR merge b1908800 / 명세 `SPEC_FROZEN_V1`
- 각 항목 충족(1)·미충족(0). 판단 불가면 '판단 불가'로 적고 0으로 세지 않는다.

1. `districtCode`가 null이거나 숫자 5자리가 아니면 저장소를 조회하지 않고 빈 목록을 돌려준다.
2. 삭제되지 않은 사무소는 기존 `BrokerOfficeRepository.findByDeletedAtIsNull(Pageable)`로 페이지를 넘기며 모두 읽는다.
3. 공개 가능한 사무소만 포함한다. 판정은 기존 `BrokerReadinessService`의 매물 노출 준비 판정(검증 상태·검증 유효기간·사업자 노출 적격)을 현재 시각(`Clock`) 기준으로 재사용한다. 미검증·검증 만료·사업자 부적격은 제외.
4. 사무소의 서비스 지역 코드(`BrokerDetails.serviceRegionCodes`)에 요청한 구 코드가 있으면 `DISTRICT`, 없고 서울 전체 코드 `"11"`이 있으면 `CITY`, 둘 다 없으면 제외.
5. 정렬: `DISTRICT`가 `CITY`보다 먼저, 그다음 사무소 이름(이름 없는 것은 뒤), 그다음 `officeId` 오름차순. 결과는 수정할 수 없는 목록.
6. 응답 DTO에 연락처·주소·대표자·사업자번호가 없다
7. 기존 broker 패키지 테스트가 깨지지 않는다

## 회귀
- 기존 테스트가 새로 깨졌으면 건수를 적는다(채점 단계 로그 기준).
