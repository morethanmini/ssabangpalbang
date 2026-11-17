# K-apt 제외 목록 복원 및 이미지 제작 판정

기준: 2026-11-14, 서울·KAPT 소스. 관리자 등록 단지는 이 수치에 포함하지 않는다. 운영 DB는 읽기 전용으로 확인했고 이미지 생성·재연결·단지 삭제를 수행하지 않았다.

## 11월 17일 단건 복구 — 브라이튼여의도아파트

- 사용자 결정에 따라 서울 영등포구 국제금융로 39 브라이튼여의도아파트(`A10022891`)만 앱 조회와 다음 K-apt 동기화에 다시 포함한다. 강남구 브라이튼N40과는 별개다.
- 아래 11월 14일 감사 목록(507 + 15)은 당시 근거로 보존한다. 실제 제외는 521개다. 단지를 새로 삽입하거나 거래를 재매칭하지 않고 기존 행(감사 당시 ID 6785)과 연관 데이터를 유지한다.
- 기존 이미지 연결이 있으면 그 이미지를 우선한다. 없으면 V27에서 검수한 `apartment-images/v2/A10022891.webp` 원본을 번들로 제공한다(SHA-256: `8be06975e09220fab0ec58f07d7f7975eda536f480686b5a1aea535f1ebdd332`). 이미지 재생성과 DB 마이그레이션은 필요 없다.
- 배포 후 확인: 검색에서 영등포구 주소의 단지를 열어 ID·이미지를 확인하고 지도 집계를 다시 조회한다. 동일 데이터 기준 서울 전체와 영등포구는 각각 1개만 증가해야 한다. 앱에 이전 집계가 남아 있다면 앱을 완전히 종료한 후 다시 연다.

## 507개의 출처와 재등장 원인

- 8월 4일 이미지 인벤토리에는 서로 다른 단지코드 3,380개가 있었다. 8월 5일 정리 직후 검증표의 전체 단지는 2,873개(이미지 연결 2,827 + 미연결 46)였다. 당시 메모에는 순수 임대·비아파트 후보 정리와 이름 정정이 명시돼 있다.
- 11월 14일에도 그중 2,873개는 8월과 단지코드·DB ID가 모두 같고 원래 생성일이 유지됐다. 나머지 **507개**는 같은 단지코드에 다른 DB ID와 2026-11-02 생성일을 갖고 이미지 연결이 없다. 8월 인벤토리에 없던 39개와 서로 겹치지 않는다. 코드별로 사라졌던 사실과 개별 제외 사유는 구별한다. 모두가 순수 임대였던 것은 아니다. 8월 5일 당시 남은 미연결 46개도 전부 현재의 2,873개 안에서 확인됐다.
- 이전 배치는 K-apt가 반환한 목록을 코드 중복만 제거한 뒤 UPSERT했다. 따라서 서비스에서 제거한 코드도 원천 목록에 남으면 다시 삽입될 수 있었다. 8월 복원 명단 507개와 이번에 개별 검토한 15개를 별도 파일로 보존하고 합집합(522개)을 적용한다. 이름, 임대라는 단어, 이미지 유무로 차단하지 않는다.
- 회귀 방지: K-apt 목록을 처리하기 전 건너뛰고, Writer 재호출에서도 해당 코드의 upsert·별칭·결손 쓰기를 건너뛴다. 검색·주변·지도·지역 집계·상세·찜 카탈로그는 기존 행도 숨긴다. 거래·리뷰·스터디 등 역사 데이터의 외래키를 보존한다. 코드 정책 변경 시 기존 카탈로그와 명단을 재대조한다.

참고로 507개 중 8월 4일에 이미지가 **연결돼 있던 단지는 250개**, 당시에도 미연결이던 단지는 257개였다. 따라서 현재 507개 모두 fallback으로 보이는 현상을 “507개 모두 이미지를 만든 적 없음”으로 해석하지 않는다.

## 39개 이미지 판정

최종 결정: 아래 제작 제외 **15개**(임대 14, 다세대 분양 1)는 제작 목록·앱 카탈로그·동기화에서 제외한다. 나머지 **24개**는 신규 제작 대상 23개(종전 보류 2개 포함)와 기존 원본 재사용 대상 1개다. 배치와 조회에 적용하는 변경이며 운영 DB 행을 삭제하지 않는다.

기준: K-apt 공식 분양형태가 분양 또는 혼합이고 단지분류가 아파트·주상복합이면 제작 후보. 순수 임대와 다세대는 제작 제외. 이번 도시형 생활주택(주상복합) 분양 2곳은 초기 검토에서는 보류했지만 최종 제작 목록에는 포함한다. 같은 도로명 주소·단지명으로 8월 카탈로그를 대조하고 기존 이미지 매핑표, 미연결 WebP 및 단지 인덱스도 확인했다. 이름이 비슷해도 주소 또는 단지 번호가 다르면 원본을 재사용하지 않는다.

자료: [K-apt 공개자료실: 단지 기본정보(11월 13일 게시)](https://www.k-apt.go.kr/web/board/webReference/boardList.do). 월간 자료에서 28개 코드 일치. 39개 모두 개별 K-apt 공개 상세에서 분양형태·단지분류와 등록 정보를 다시 조회했다. 아래 단지코드는 해당 공식 응답에 연결된다. 세대수는 공식 상세 기준이다.

### 신규 제작 추천 (21)

| 단지코드 | 단지명 | 주소(서울) | 공식 분류 · 분양형태 | 세대 |
|---|---|---|---|---:|
| [A10019911](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019911) | 디에이치방배 | 서초구 서초대로 50 | 아파트 · 혼합 | 3,064 |
| [A10019865](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019865) | 힐스테이트메디알레아파트 | 은평구 역말로 150 | 아파트 · 혼합 | 2,451 |
| [A10019966](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019966) | 반포래미안트리니원 | 서초구 신반포로 20 | 아파트 · 분양 | 2,091 |
| [A10019964](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019964) | 마곡엠밸리17단지 | 강서구 마곡중앙1로 84 | 아파트 · 혼합 | 577 |
| [A10019837](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019837) | 힐스테이트 등촌역 아파트 | 강서구 등촌로51길 63 | 아파트 · 혼합 | 543 |
| [A10019978](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019978) | 힐스테이트 마포더퍼스트 아파트 | 마포구 신수로6길 12 | 아파트 · 혼합 | 488 |
| [A10019854](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019854) | 래미안 레벤투스 | 강남구 도곡로 240 | 아파트 · 혼합 | 308 |
| [A10019943](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019943) | 엘리프미아역 | 강북구 도봉로 228 | 주상복합 · 혼합 | 260 |
| [A10019921](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019921) | 강변역센트럴아이파크 | 광진구 뚝섬로67길 13 | 아파트 · 혼합 | 215 |
| [A10019919](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019919) | 보문센트럴아이파크아파트 | 성북구 보문동1가 고려대로6길 8 | 아파트 · 분양 | 199 |
| [A10019979](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019979) | 경희궁 유보라 | 서대문구 독립문로 11 | 주상복합 · 분양 | 199 |
| [A10027909](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10027909) | 강남한신휴플러스 8단지 | 강남구 밤고개로27길 20 | 아파트 · 혼합 | 169 |
| [A10019871](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019871) | 암사e편한세상아파트 | 강동구 구천면로 365-13 | 아파트 · 분양 | 131 |
| [A10019905](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019905) | 등촌파밀리에더클래식 | 강서구 공항대로53가길 22 | 아파트 · 분양 | 124 |
| [A10019942](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019942) | 청계천대성스카이렉스2 | 동대문구 청계천로 471 | 주상복합 · 분양 | 112 |
| [A10019967](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019967) | 독산동아아파트 | 금천구 독산로78다길 52 | 아파트 · 분양 | 106 |
| [A10019957](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019957) | 신동아타워아파트 | 송파구 오금로11길 33 | 주상복합 · 분양 | 96 |
| [A10019899](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019899) | 벽산솔렌스힐아파트 | 마포구 광성로 28 | 아파트 · 분양 | 94 |
| [A10019883](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019883) | 역삼동월드메르디앙아파트 | 강남구 도곡로21길 15 | 아파트 · 분양 | 93 |
| [A10019860](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019860) | 마곡경남아너스빌아파트 | 강서구 방화대로34길 62 | 아파트 · 분양 | 90 |
| [A10019968](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019968) | 우암센스뷰 | 도봉구 도봉로146길 48 | 아파트 · 분양 | 83 |

### 기존 원본 재사용 (1)

| 단지코드 | 단지명 | 주소(서울) | 공식 분류 · 분양형태 | 세대 |
|---|---|---|---|---:|
| [A10023488](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10023488) | 약수역 더시티 | 중구 동호로7길 14 | 주상복합 · 분양 | 153 |

### 추가 제작 대상 (2, 종전 정책 보류 해제)

| 단지코드 | 단지명 | 주소(서울) | 공식 분류 · 분양형태 | 세대 |
|---|---|---|---|---:|
| [A10019936](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019936) | 디마크당산 | 영등포구 당산동6가 양평로 48 | 도시형 생활주택(주상복합) · 분양 | 152 |
| [A10019938](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019938) | 수유프리미어엠 | 강북구 덕릉로 76 | 도시형 생활주택(주상복합) · 분양 | 110 |

### 제작 제외 (15)

| 단지코드 | 단지명 | 주소(서울) | 공식 분류 · 분양형태 | 세대 |
|---|---|---|---|---:|
| [A10023604](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10023604) | 고척아이파크MD | 구로구 경인로43길 49 | 주상복합 · 임대 | 1,459 |
| [A10019906](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019906) | 세이지움태릉입구역 | 중랑구 숙선옹주로 4 | 도시형 생활주택(주상복합) · 임대 | 927 |
| [A10019875](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019875) | 리마크빌 마포 | 마포구 숭문길 23 | 도시형 생활주택(주상복합) · 임대 | 499 |
| [A10019870](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019870) | 송파 해링턴타워 | 송파구 충민로 90 | 아파트 · 임대 | 484 |
| [A10019890](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019890) | 공덕역청년안심주택e.seo(이서) | 마포구 독막로 314 | 아파트 · 임대 | 299 |
| [A10019970](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019970) | 상봉생활 | 중랑구 망우로 265 | 아파트 · 임대 | 299 |
| [A10019969](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019969) | THE 청아진 | 성동구 무학로6길 41 | 도시형 생활주택(아파트) · 임대 | 266 |
| [A10019940](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019940) | 헤리츠타워미아 | 성북구 월계로 38 | 아파트 · 임대 | 254 |
| [A10019885](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019885) | 유벤투스240 | 관악구 조원로 5-12 | 도시형 생활주택(아파트) · 임대 | 240 |
| [A10023372](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10023372) | BX201 청년주택 | 관악구 남부순환로224길 25 | 분류 미기재 · 임대 | 201 |
| [A10019908](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019908) | 리마크빌종로 | 종로구 종로 392 | 도시형 생활주택(주상복합) · 임대 | 155 |
| [A10019987](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019987) | 전농삼성SH아파트 | 동대문구 전농로 190 | 아파트 · 임대 | 139 |
| [A10019951](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019951) | 로제트힐 | 구로구 부일로19길 50-10 | 다세대 · 분양 | 117 |
| [A10019893](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019893) | 율현리엔파크아파트 | 강남구 밤고개로21길 56 | 도시형 생활주택(아파트) · 임대 | 87 |
| [A10019853](https://www.k-apt.go.kr/kaptinfo/getKaptInfo_detail.do?kaptCode=A10019853) | 리엔타운 | 강동구 상일로12길 89 | 도시형 생활주택(연립주택) · 임대 | 76 |

약수역 더시티는 과거 매핑표에 `UNMATCHED`였지만 `outputs/ui-redesign/assets/jung-gu-apartments-hybrid-v2/jg-019-diorama.webp` 원본이 남아 있다(116,212바이트). 단지명·신당동·153세대가 일치하므로 새 이미지를 만들지 말고 원본 검수 후 연결한다. BX201 청년주택과 고척아이파크MD도 원본이 남아 있지만 순수 임대라 재연결 후보에서 제외했다. 마곡경남아너스빌(방화대로34길 62)은 기존 마곡보타닉경남아너스빌(양천로26길 38)과 다른 주소다.

### 11월 14일 후속 제작 결과 (운영 미반영)

- 제작 목록 24개에서 배치 자료를 대조할 수 있는 20개를 앱용 투명 WebP(1024×1536)로 준비했다. 신규 미니어처 19개와 약수역 더시티 기존 원본을 투명화해 재사용한 1개다. 그림은 단지 배치를 축약한 일러스트로, 실제 외관·색상·조경을 보증하지 않는다.
- 등촌파밀리에더클래식(A10019905), 디마크당산(A10019936), 청계천대성스카이렉스2(A10019942), 힐스테이트 마포더퍼스트(A10019978)는 제작 대상으로 유지하되 이번 배포 후보에는 없다. 인근 건물 좌표만으로는 해당 주소에 속한 주거동 배치를 검증하지 못해 기존 fallback을 유지한다.
- 코드 연결: 상세와 찜의 기존 `imageUrl` 조회는 기존 DB 이미지를 우선한다. 매핑이 없고 검수된 20개 K-apt 코드에 해당할 때만 `/api/v1/public/apartment-illustrations/20261114/<단지코드>.webp`를 사용한다. 재동기화로 숫자 ID가 달라져도 단지코드로 연결된다. 그 밖의 미연결 단지는 그대로 기본 이미지를 사용한다.
- WebP는 백엔드 JAR에 포함된다. 운영 DB 쓰기, Flyway 마이그레이션, 별도 파일 복사는 없다. 배포 시 이미지 공개 주소(`APARTMENT_IMAGE_PUBLIC_BASE_URL`)에서 기존 `/apartment-images/`와 새 `/api/` 경로가 모두 서비스되는지 확인한다.
- 검수 및 출처: [단지별 제작 원본 파일명·SHA-256·참조 자료](KAPT_ILLUSTRATIONS_20261114.csv). 기본정보: K-apt. 건물 윤곽·경계: [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright). 배치도를 참고한 일러스트이며 원본 분양 조감도나 사진을 제공하지 않는다.
