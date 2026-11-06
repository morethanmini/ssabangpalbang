# GPS 버전 위치 기능 범위·권한·Play 선언 초안 (FE-016)

- 이슈: S15P31F104-128 [FE-016] GPS 기능 범위·위치 FGS/배경 권한 선언·시연 검토
- 연결: FE-015(위치 고지·동의), FE-017(산출물 권한 검사, `docs/ANDROID_PERMISSION_CHECK.md`), INF-004(최종 AAB), QA-008(심사 시연 자료), PLAY-GPS-001(GPS 테스트 트랙)
- 기준: develop `577645df`(2026-10-27) 코드와 gps 디버그 빌드의 merged manifest. **최종 제출 전 릴리즈 AAB로 다시 확인한다.**
- 상태: 초안. Play Console 입력·시연 영상 링크·최종 문구는 PM-013(Play 계정)·PM-016(국내 위치 적용성) 결과에 맞춰 확정한다.

## 1. 위치를 쓰는 기능 (실제 코드 기준)

| # | 기능 | 화면·코드 | 측정 방식 | 서버 전송 | 언제 |
| --- | --- | --- | --- | --- | --- |
| 1 | 홈 날씨·주변 요약 | 홈, `features/home/useHomeLocation.ts` | 앱 사용 중 1회 (`getCurrentPositionAsync`) | 위도·경도를 홈 요약 API 조회 값으로 보냄 (`getHomeSummary`) | 홈 진입 |
| 2 | 지도 내 위치·주변 단지 | 지도 탭, `app/(app)/(tabs)/map.tsx` | 앱 사용 중 1회 (마지막 위치 → 없으면 현재 위치, Balanced) | 지도 중심을 옮기는 데만 씀. 단지 목록은 화면 범위로 조회 | 지도 진입·내 위치 버튼 |
| 3 | 임장 시작 근처 확인 | 스터디 상세, `app/(app)/study/[id].tsx` → `startFieldVisit` | 앱 사용 중 1회 | 위도·경도를 임장 시작 API로 보냄 | "밀어서 임장 시작하기" |
| 4 | 챗봇 "내 위치 기준" 질문 | 챗봇, `features/chatbot/useChatbotLocation.ts` (FE-001) | 사용자가 위치 버튼을 누를 때만 1회, High, 2분 지나면 다시 측정 | 질문에 `location`(소수 5자리)을 함께 보냄 (서버는 아직 저장·사용 안 함, BE-002) | 위치 버튼 |
| 5 | **임장 이동 궤적** | 임장 화면, `features/field/fieldTrackRunner.ts` | **위치 포그라운드 서비스**(expo-location TaskManager), High, 2초·5m 간격, 정확도 50m 넘는 점은 버림 | **보내지 않음.** 기기 안에서 경로 요약 이미지를 만들고, 사용자가 원하면 갤러리에 저장 | 임장 중에만 |

- **서버 기록(BE-032, S15P31F104-127)**: 서버가 좌표를 받는 1·3·4번은 받을 때마다 위치정보 이용 기록 원장(`location_usage_ledger`)에 1행이 남는다(시각·목적·결과·동의 상태, **좌표 없음**). 목적 코드는 1번 `HOME_WEATHER`, 3번 `FIELD_VISIT_START_CHECK`, 4번 `CHATBOT_LOCATION`(서버는 받기만 하고 쓰지 않아 결과 `RECEIVED_UNUSED`)이다. 2·5번은 서버가 좌표를 받지 않아 기록 대상이 아니다. 아파트 주변 검색 API(`APARTMENT_NEARBY_SEARCH`)도 기록되지만 현재 앱은 호출하지 않는다. 데모 모드 가상 좌표도 서버는 구분하지 못해 같이 기록된다.
- 1번 홈 날씨는 서버가 날씨·특보 조회를 위해 좌표를 Open-Meteo와 Kakao 로컬(서울 구 확인)로 보낸다. 회원 식별자는 보내지 않는다. 이것이 '제공'에 해당하는지는 144(사업자 지위) 결과에 따르며, 지금 원장에는 처리 유형 `USE`로만 남긴다.
- 백그라운드 위치(`ACCESS_BACKGROUND_LOCATION`)는 **쓰지 않는다**. 1~4는 화면이 떠 있을 때 한 번 측정하고, 5는 알림이 떠 있는 포그라운드 서비스로만 받는다.
- core 빌드에는 위치 권한·포그라운드 서비스가 없다(FE-017에서 검사 통과).

## 2. 임장 궤적 포그라운드 서비스 동작

| 항목 | 동작 | 코드 근거 |
| --- | --- | --- |
| 시작 | 사용자가 임장을 시작해 임장 화면에 들어오면 시작. 위치 권한이 없으면 시작하지 않고 임장은 그대로 진행 | `startFieldTrackRunner` — `getForegroundPermissionsAsync` 확인 후 시작 |
| 사용 중 표시 | 상단 알림 "임장 기록 중 / 이동 경로를 기록하고 있어요". 알림이 있는 동안에만 위치가 들어옴 | `foregroundService.notificationTitle/Body` |
| 앱 최소화·화면 꺼짐 | 계속 기록 (그 구간 경로가 비지 않게 하는 것이 목적) | `foregroundServiceType=location` |
| 다른 화면으로 이동 | 계속 기록 (수집 상태를 화면이 아니라 모듈이 들고 있음) | 모듈 상태 `runningSessionId` |
| 임장 종료 | 서비스 중지, 알림 내림, 마지막 위치 1점 추가 후 경로 확정 | `stopAndFinishFieldTrack` |
| 로그아웃·세션 만료 | 서비스 중지 + 기기에 남은 좌표까지 삭제 | `discardFieldTrack` |
| 앱 완전 종료(최근 앱에서 밀기) | 서비스도 함께 내려감, 알림이 남지 않음 | `killServiceOnDestroy: true` |
| 앱이 다시 살아났는데 임장이 끝난 경우 | 남은 서비스를 스스로 정리 | 태스크에서 `runningSessionId === null`이면 `stopLocationService` |

## 3. gps 빌드 권한 (확정안)

| 권한 | 필요 | 이유 |
| --- | --- | --- |
| ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION | ✅ | 1~5. 앱 사용 중 권한만 요청 |
| FOREGROUND_SERVICE / FOREGROUND_SERVICE_LOCATION | ✅ | 5. 임장 궤적 (`foregroundServiceType="location"`) |
| ACCESS_BACKGROUND_LOCATION | ❌ 선언 안 함 | 배경 위치를 쓰지 않음. `blockedPermissions`로 제거 중 |
| ACTIVITY_RECOGNITION | ❌ **제거 권장** | 출처는 Mapbox가 아니라 `expo-sensors`(걸음 수 Pedometer용, manifest-merger 보고서로 확인). 앱은 흔들기 제스처에 `Accelerometer`만 쓰고(`features/home/useShakeGesture.ts`) Pedometer는 쓰지 않는다. 가속도 센서는 권한이 필요 없다. → gps `blockedPermissions`에 추가하면 Play 선언 대상이 줄어든다 (`app.config.ts` 공용 파일이라 팀 확인 후 반영) |

## 4. Play Console 선언 초안

### 4-1. 포그라운드 서비스 권한 선언 (FOREGROUND_SERVICE_LOCATION)

- 유형: 위치(Location)
- 기능 설명(초안):
  > 사용자가 아파트 임장(현장 답사)을 시작하면, 답사가 끝날 때까지 걸어 다닌 경로를 기록합니다. 기록 중에는 "임장 기록 중" 알림이 계속 표시되고, 사용자가 임장을 종료하거나 로그아웃하거나 앱을 완전히 종료하면 즉시 멈춥니다. 기록한 경로는 기기 안에서 답사 요약 이미지를 만드는 데만 쓰고 서버로 보내지 않습니다.
- 사용자에게 보이는가: 예 (상단 알림)
- 사용자가 시작하는가: 예 ("밀어서 임장 시작하기")
- 중단되면 영향: 화면을 끄거나 다른 앱을 보는 동안의 경로가 빠져, 답사 요약 지도에 실제로 걸은 길이 끊겨 보인다. 임장 기록(사진·메모·체크리스트) 자체는 영향 없음.
- 시연 영상: (촬영 후 링크) — 5절 시나리오대로 촬영

### 4-2. 위치 권한

- 배경 위치 접근을 요청하지 않으므로 "백그라운드 위치 액세스" 선언은 해당 없음.
- 권한 요청 문구(`app.config.ts` expo-location): "주변 아파트를 지도에 표시하고, 임장 시작 시 대상 아파트 근처인지 확인하기 위해 위치 정보를 사용합니다." → 임장 궤적 기록 목적이 빠져 있어 **문구 보완 필요**(FE-015 고지 문구와 함께 정리).

### 4-3. 데이터 보안 섹션 참고 (PM-014에 전달)

- 정확한 위치: 수집함(앱 기능). 서버로 보내는 것은 홈 요약 조회, 임장 시작 위치 확인, 챗봇 위치 질문. 임장 궤적은 보내지 않음.
- 보관·삭제 기준(BE-032 구현, 2026-11-04): 서버는 원좌표를 저장하지 않는다. 남는 것은 (1) 위치정보 이용 기록 원장(좌표 없이 시각·목적·결과·동의 상태), (2) 위치 동의·철회 이력, (3) 임장 시작 위치 해시(`field_visit_start_request`)다.
  - 원장: 보존 기간 **미정(Q9)**. 설정값 180일은 144(사업자 지위) 결과 전 잠정값이고, 파기 스케줄러는 꺼진 채 배포한다. 탈퇴해도 원장은 보존 기간 동안 남는다(회원 ID로 남음).
  - 동의 이력: 탈퇴 파기 때 삭제.
  - 시작 위치 해시: 탈퇴 파기 때 삭제. 원장 파기 작업을 켜면 세션 종료 30일 뒤에도 삭제(Q8).
- 보존 기간 정본: [DATA_RETENTION_INVENTORY.md](privacy/DATA_RETENTION_INVENTORY.md) 5절 "위치정보 이용·제공사실 확인자료"·5-2절.

## 5. 시연·검증 시나리오 (에뮬레이터·실기기)

1. 위치 권한 허용 상태에서 임장 시작 → 알림 "임장 기록 중" 표시, `LocationTaskService` 실행 확인
2. 홈 버튼으로 앱 최소화 → 알림 유지, 서비스 유지
3. 화면 끄기 → 서비스 유지 (이동하면 점이 쌓이는지)
4. 최근 앱에서 앱 밀어 종료 → 서비스·알림 함께 사라짐
5. 위치 권한 거부 상태에서 임장 화면 진입 → 서비스·알림 없음, 임장 기록은 계속 가능
6. 임장 종료 → 서비스·알림 사라짐 (운영 데이터가 확정되므로 테스트 계정·테스트 스터디로만)

검증 결과는 아래 6절에 남긴다.

## 6. 검증 결과

### 6-1. 에뮬레이터 점검 (2026-10-27)

- 환경: Pixel_8 에뮬레이터(Android, targetSdk 36), gps 디버그 dev client, develop `577645df`, 운영 서버 연결, 진행 중인 테스트 임장(역삼경남)에 재진입. 위치는 `adb emu geo fix`로 강남 일대 좌표를 넣음.
- 확인 방법: `adb shell dumpsys activity services`(서비스 상태), `dumpsys notification`(알림), `dumpsys location`(GPS 요청), 화면 캡처

| # | 시나리오 | 결과 | 근거 |
| --- | --- | --- | --- |
| 1 | 임장 화면 진입 → 앱 안내 → OS 권한 창 | ✅ OS 창에 "앱 사용 중 허용 / 이번만 허용 / 허용 안 함"만 나오고 **"항상 허용"이 없음** | 캡처 |
| 2 | 앱 안내에서 "취소"(권한 거부) | ✅ 위치 서비스·알림 없음, 임장 화면(체크리스트 등)은 그대로 사용 가능 | `LocationTaskService` 없음 |
| 3 | "앱 사용 중 허용" | ✅ `LocationTaskService` `isForeground=true`, `types=0x8`(location), 알림 "임장 기록 중 / 이동 경로를 기록하고 있어요", 상태바 위치 아이콘 표시 | dumpsys, 캡처 |
| 4 | 홈 버튼으로 앱 최소화 | ✅ 서비스·알림 유지 | dumpsys |
| 5 | 화면 끄기 | ✅ 서비스·알림 유지 | dumpsys, 캡처 |
| 6 | 최근 앱에서 밀어 종료 | ✅ 알림·상태바 위치 아이콘 사라짐, `isForeground` 0건, GPS 요청 `ProviderRequest[OFF]`(종료 즉시) | dumpsys location |
| 7 | 임장 종료 | ⏸ 이번에는 하지 않음 — 운영 서버의 테스트 임장이 실제로 종료·확정되므로, 테스트 전용 스터디로 따로 확인 | 코드: `stopAndFinishFieldTrack` → `stopFieldTrackRunner` |

### 6-2. 점검 중 발견한 문제

1. **임장 화면 안내 문구가 실제 동작과 다름**: 위치 권한 앱 안내에 "위치는 확인 목적으로만 사용하고 저장하지 않아요"라고 나오지만, 임장 중에는 포그라운드 서비스로 이동 경로를 계속 기록해 기기에 저장한다(서버 전송은 없음). Play 심사·사용자 고지 기준으로 "경로를 기록한다"는 내용이 들어가야 한다. → FE-015 고지 문구와 함께 수정
2. **OS 권한 요청 문구(`locationWhenInUsePermission`)에 임장 경로 기록 목적이 없음**: 4-2절 참고. iOS용 문구라 Android 동작에는 영향 없지만 함께 정리
3. **ACTIVITY_RECOGNITION**: 3절대로 `expo-sensors` 기본 선언. 쓰지 않으므로 gps에서도 제거 권장(공용 파일 `app.config.ts` 변경이라 팀 확인 후)

### 6-3. 남은 확인

- 릴리즈 AAB(INF-004)로 같은 시나리오 재확인 + 실기기에서 실제로 걸으며 경로가 끊기지 않는지(화면 꺼짐 구간 포함)
- 임장 종료·로그아웃 시 서비스 중지(테스트 스터디)
- 시연 영상 촬영(QA-008 심사 자료와 같이)
