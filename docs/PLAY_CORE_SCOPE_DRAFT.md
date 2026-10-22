# core 선행 버전 범위표 (초안)

- 이슈: S15P31F104-192 [PLAY-CORE-001] 최소 기능 범위 확정·검색/실거래/관심 단지 흐름 연결
- 기준 코드: `s15-final/S15P31F104` master `e5bfbfb` (2026-10-07 baseline 가져오기), `frontend/app` 라우트 파일 41개 전수 확인
  - 이 저장소의 `frontend/`는 이전 저장소(S15P11A701) develop `0aa09070`과 같은 내용이다. 이전 저장소에만 있는 GCP 도메인 전환(`2b9be612`)은 들어 있지 않아, 앱 링크 호스트는 아직 `i15a701.p.ssafy.io`다.
- 상태: **초안 — 효정 결정 6건 반영(2026-10-20), 팀 공유 전**. 빌드 분리 구현은 [PLAY-CORE-002](Dani) 담당이라 판정 기준만 여기서 정한다.

## 1. core가 반드시 되는 흐름

```
로그인 → 단지 직접 검색 → 단지 상세·실거래 확인 → 관심 단지 저장 → 재접속 후 관심 단지 확인
```

빈 결과·네트워크 장애·저장/삭제 실패를 이 흐름 안에서 처리한다.

**core에서 빼는 것 (지라 정의 그대로):** 자동 현재 위치, GPS 임장, 경로 추적, 사진/음성, AI(챗봇·리포트), 채팅, 공개 UGC(커뮤니티·리뷰·공개 프로필), 신규 BM.

## 2. 판정 기준

| 판정 | 뜻 |
| --- | --- |
| **유지** | 그대로 쓴다 |
| **유지·수정** | 화면은 쓰되, 안의 위치·AI·UGC 요소를 숨긴다 |
| **숨김** | 화면 전체를 core에서 안 보이게 한다 (탭·메뉴·버튼 진입점 제거) |
| **제외** | 숨김 + 라우트·딥링크·알림으로도 진입 불가 (직접 URL로 열면 안내 후 돌려보냄) |

## 3. 화면 범위표

### 인증·진입

| 화면 | 경로 | 판정 | core에서 할 일 |
| --- | --- | --- | --- |
| 진입 리다이렉트 | `index.tsx` | 유지 | 로그인 후 첫 화면을 지도 탭으로 (홈 결정에 따름, 5절 ①) |
| 로그인 | `(auth)/login.tsx` | 유지 | 이메일 + 카카오 |
| 회원가입 | `(auth)/signup.tsx` | 유지 | 약관 문구에 위치·AI·커뮤니티 언급이 있으면 core용으로 정리 |
| 소셜 가입·콜백 | `(auth)/social-signup.tsx`, `(auth)/callback.tsx`, `oauth.tsx` | 유지 | OAuth 콜백이 `ssabangpalbang://` 스킴을 쓰므로 스킴은 유지 |
| 비밀번호 재설정 | `(auth)/password-reset.tsx` | 유지 | |
| 온보딩 | `(auth)/onboarding.tsx` | 숨김 | core는 `onboardingRequired`를 무시하고 건너뜀 (5절 ②). `index.tsx`·`(auth)/_layout.tsx`의 온보딩 리다이렉트 두 곳 수정 |
| 404 | `+not-found.tsx` | 유지 | 제외 라우트 안내에도 재사용 가능 |

### 하단 탭

| 화면 | 경로 | 판정 | core에서 할 일 |
| --- | --- | --- | --- |
| **지도** | `(tabs)/map.tsx` | **유지·수정** | 핵심 진입점. 키워드 검색·지도 영역 조회·즐겨찾기 유지. **숨김:** 내 위치 버튼, 시작 시 현재 위치로 카메라 이동, 위치 권한 요청, 내 주변(NEARBY) 검색·거리 표시, 임장 지도 임시 버튼(`TODO(임시)`). 권한 없을 때 쓰는 서울 기본 카메라가 이미 있어 그대로 활용 |
| 홈 | `(tabs)/home.tsx` | **숨김 (확정)** | 지금 내용이 날씨·미세먼지(`useHomeLocation`으로 현재 위치 조회), 다음 임장, 스터디 찾기, 알림이라 core에 남는 게 거의 없음. 탭을 숨기고 지도를 첫 탭으로 (5절 ①) |
| 커뮤니티 | `(tabs)/community.tsx` | 제외 | 공개 UGC |
| **찜** | `(tabs)/wishlist.tsx` | **유지·수정** | 장소(PLACES) 탭 = 관심 단지 재조회, 핵심 흐름. **숨김:** 리포트(REPORTS) 탭, 카드의 "연결된 탐색" 정보. 빈 상태에 더미 샘플 카드가 남아 있는지 확인 후 실제 빈 상태로 교체 |
| 마이 | `(tabs)/my.tsx` | 유지·수정 | **숨김:** 참여 스터디·AI 리포트·팔로잉 섹션, 스터디원 리뷰, 임장 달력. **유지:** 프로필, 설정 진입 |

### 스택 화면

| 화면 | 경로 | 판정 | core에서 할 일 |
| --- | --- | --- | --- |
| **단지 상세** | `apartment/[id].tsx` | **유지·수정** | 단지 정보·최근 실거래·추이 차트·관심 저장 유지. **숨김:** 챗봇 FAB·모달, 모집 중 스터디 패널, 완료 리포트 패널. **추가:** 실거래 출처 문구 + 최근 거래일 (수집 기준일은 BE-005 이후, 5절 ④) |
| 설정 | `settings.tsx` | 유지·수정 | 로그아웃·회원 탈퇴·약관·개인정보 유지. 알림 설정 항목 전체 숨김 (5절 ⑤). FE-019 문의·삭제 요청 경로를 여기에 둠 |
| 프로필 편집 | `profile-edit.tsx` | 유지·수정 | 캐릭터 선택(임장 캐릭터) 숨김 검토 |
| 공개 프로필 | `member/[memberId].tsx` | 제외 | 커뮤니티·팔로우 |
| 쪽지 | `message/[memberId].tsx` | 제외 | 사용자 간 소통 |
| 채팅 목록·방 | `chat/index.tsx`, `chat/[roomId].tsx` | 제외 | 채팅 |
| 게시글 상세·작성 | `post/[id].tsx`, `post/create.tsx` | 제외 | 공개 UGC |
| 스터디 전체 | `study/index.tsx`, `study/create.tsx`, `study/[id].tsx`, `study/[id]/overview·records·manage·settings.tsx` | 제외 | 임장 스터디 |
| 임장 | `field/[sessionId].tsx`, `field-summary/[sessionId].tsx`, `field-visit-waiting/[studyId].tsx` | 제외 | GPS 임장·경로·사진·음성 |
| 리포트 | `report/[reportId].tsx`, `report-generating/[reportId].tsx`, `open/report/[reportId].tsx` | 제외 | AI 리포트·공개 리포트 |
| AI 챗봇 | `chatbot.tsx` | 제외 | AI |

**집계:** 라우트 파일 41개 = 레이아웃 4개 + 화면 37개. 화면 37개 중 유지 8 · 유지·수정 6 · 숨김 2(홈·온보딩) · 제외 21 (study 7, 임장 3, 리포트 3, 채팅 2, 게시글 2, 커뮤니티·공개 프로필·쪽지·챗봇 각 1)

## 4. 화면 밖에서 같이 정리할 것

| 항목 | 위치 | core 처리 | 담당 |
| --- | --- | --- | --- |
| 공개 리포트 앱 링크 | `app.config.ts` `intentFilters` (`i15a701.p.ssafy.io/open/report/`) | 제외 | FE-018은 core 선행 조건 아님. SSAFY 도메인이라 gps 단계에서도 운영 도메인으로 교체 필요 |
| 위치·카메라·마이크 권한 | `app.config.ts` `permissions`, `expo-location` 플러그인(위치 FGS) | 제거 | PLAY-CORE-002·FE-017 (Dani·효정) |
| 푸시 알림 | `useFcmTokenRegistration`, `NotificationResponseHandler`, `fcmToken.ts` | core에서 권한 요청·토큰 등록·알림 처리 모두 끔 (5절 ⑤). 매니페스트 `POST_NOTIFICATIONS` 제거 여부는 FE-017에서 확인 | 효정 |
| 제외 라우트 직접 진입 | `(app)/_layout.tsx` | core면 제외 경로를 안내 후 지도로 돌려보내는 가드 | 효정 (빌드 플래그는 PLAY-CORE-002와 맞춤) |

구현(`feature/play-core-001-scope`): 빌드 환경변수 `EXPO_PUBLIC_RELEASE_TRACK=core|gps`(비우면 gps)를 `src/lib/releaseTrack.ts` 한 곳에서 읽어 `isCoreTrack`으로 진입점 숨김·라우트 가드·푸시/위치 끄기에 같이 쓴다. 릴리즈 빌드에서 값이 core/gps가 아니면 `app.config.ts`가 빌드를 멈춘다. 매니페스트 권한·플러그인 분리(위치·카메라·마이크·알림 제거)는 이 변수를 기준으로 PLAY-CORE-002에서 처리.

## 5. 결정 사항 (2026-10-20, 효정 확정 — 팀 공유 전)

| # | 항목 | 결정 | core에서 할 일 |
| --- | --- | --- | --- |
| ① | 홈 탭 | **숨김**, 지도를 첫 탭으로 | 간단 홈(검색창 + 관심 단지 요약 + 서울 날씨)은 비공개 테스트 기간 중 업데이트로 추가 검토 |
| ② | 온보딩 | **건너뛰기** | core 빌드는 `onboardingRequired`를 무시하고 바로 지도로. 답변(연령대·가구·임장 목적·관심 조건·캐릭터)은 AI 체크리스트·임장 캐릭터에만 쓰여 core에서 쓸 데가 없음. 안 받으면 데이터 보안 선언도 단순해짐. gps 버전 첫 실행 때 다시 받기 |
| ③ | 지원 지역 | **서울** | 검색 빈 결과·지도 서울 밖 영역에 "현재 서울 지역만 지원" 안내, 스토어 설명에도 같은 문구 |
| ④ | 데이터 출처·기준일 | **출처 먼저, 수집 기준일은 BE-005 이후** | 지금 상세 API에는 거래별 `dealDate`만 있음. 출처 문구 + "최근 거래일"을 먼저 표시하고, BE-005(Dani)가 수집 기준일 필드를 주면 추가. 출처 문구는 배치 담당에게 데이터 출처명 확인 |
| ⑤ | 푸시 알림 | **core에서 끔** | 알림 종류가 전부 스터디·채팅·임장·리포트·커뮤니티·쪽지라 core에 올 알림이 없음. 알림 권한 요청·FCM 토큰 등록(`useFcmTokenRegistration`) 안 함, 설정의 알림 항목 숨김, `NotificationResponseHandler` 비활성 |
| ⑥ | 지도 시설 필터 | **유지** | 서버 호출·위치 없이 Mapbox 지도 장소 라벨만 거르는 방식(`facilityFilters.ts`). 작업 없음 |
