---
description: 싸방팔방 프론트엔드(Expo/RN dev client)를 안드로이드 에뮬레이터에서 실행·조작·디버깅하는 방법. "홈 화면 확인해봐", "에뮬레이터로 테스트해줘", "앱 켜서 확인" 같은 요청에 사용.
---

# 싸방팔방 프론트엔드 실행 (Android 에뮬레이터)

Expo Go 불가(`@rnmapbox/maps` 커스텀 네이티브) — development build로만 실행됨.
보통 다음이 이미 준비돼 있는 상태로 세션이 시작됨: 에뮬레이터(`emulator-5554`) 부팅됨,
Metro 번들러 8081 포트에서 실행 중, dev client 앱(`com.ssafy.ssabangpalbang`) 설치·실행 중.
아래는 이 상태를 전제로 한 확인/조작 방법.

## 상태 확인

```bash
adb devices                                    # 에뮬레이터 연결 확인
curl -s -m 2 http://localhost:8081/status      # Metro 살아있는지 (packager-status:running 나오면 정상)
adb shell dumpsys window | grep mCurrentFocus  # 현재 포그라운드 액티비티 확인
```

## 화면 스크린샷으로 확인

```bash
adb exec-out screencap -p > <스크래치패드>/파일명.png
```

그 다음 Read 도구로 이미지를 직접 본다(터미널에서 파싱하려 하지 말 것).

**좌표 배율 주의**: 실기기 해상도는 1080x2400, 스크린샷을 볼 때 표시 크기가 900x2000처럼
축소되어 나올 수 있음. 탭 좌표를 계산할 때는 항상 실제 해상도 기준으로 계산하거나
표시 좌표 × 1.2 배율을 곱해서 `adb shell input tap`에 넘길 것.

## 탭/터치 조작이 안 먹힐 때

이 프로젝트에서 `adb shell input tap x y`, `adb shell input touchscreen tap x y`가
에러 없이 실행되지만 화면에 아무 반응이 없는 경우가 있었음(원인 불명, 재현 조건 불명).
증상: 명령은 exit 0으로 성공하지만 스크린샷을 찍어봐도 이전과 완전히 동일한 화면.

- 먼저 아무 화면에서나 간단한 탭 1번을 보내고 스크린샷으로 반응이 있는지 확인해서
  이 문제가 실제로 발생했는지부터 확인할 것.
- 발생했다면 재시도(좌표를 살짝 바꿔서, 또는 `input tap` vs `input touchscreen tap`)를
  몇 번 해볼 수는 있지만, 계속 안 먹히면 무한정 재시도하지 말고 아래 "딥링크로
  재연결" 방법처럼 탭 없이 상태를 강제로 맞추는 우회 경로를 우선 고려할 것.
- **`adb shell am force-stop com.ssafy.ssabangpalbang`으로 강제 종료하지 말 것.**
  다시 켜면 JS 번들에 안 붙은 Expo dev-launcher(프로젝트 선택 화면)에 멈추고,
  거기서도 탭이 안 먹히면 앱을 되살릴 방법이 딥링크 재연결(아래)밖에 없어서
  오히려 상황이 더 꼬인다.

## 앱이 dev-launcher 화면에 멈췄을 때 (Metro 연결 끊김)

"Development Build" / "Start a local development server with: npx expo start" 화면이
보이면 JS 번들에 연결이 안 된 상태. 탭으로 "Recently opened" 항목을 누르는 대신
딥링크로 바로 재연결하는 게 더 안정적:

```bash
adb shell am start -a android.intent.action.VIEW \
  -d "ssabangpalbang://expo-development-client/?url=http%3A%2F%2F10.0.2.2%3A8081" \
  com.ssafy.ssabangpalbang
```

- scheme(`ssabangpalbang`)은 `frontend/app.config.ts`의 `scheme` 값.
- `10.0.2.2:8081`은 안드로이드 에뮬레이터에서 호스트 머신의 Metro(8081)를 가리키는
  고정 주소(실기기라면 실제 LAN IP:8081로 바꿔야 함).
- 실행 후 5초 정도(번들 로딩) 기다렸다가 스크린샷으로 확인할 것.

## 가속도계(흔들기 등 센서 제스처) 시뮬레이션

```bash
adb -s emulator-5554 emu sensor get acceleration        # 현재값 확인
adb -s emulator-5554 emu sensor set acceleration 0:9.8:0    # 정지 상태(중력만)
```

흔들기 제스처처럼 짧은 시간에 큰 가속도 변화를 만들려면 값을 여러 번 빠르게 바꿔서 보낸다:

```bash
adb -s emulator-5554 emu sensor set acceleration 0:9.8:0
adb -s emulator-5554 emu sensor set acceleration 15:-12:8
adb -s emulator-5554 emu sensor set acceleration -14:13:-9
adb -s emulator-5554 emu sensor set acceleration 16:10:12
adb -s emulator-5554 emu sensor set acceleration -13:-11:-8
adb -s emulator-5554 emu sensor set acceleration 0:9.8:0
```

각 호출 사이 원래는 짧은 sleep(0.1~0.15초)을 두면 더 자연스럽지만, 명령 자체의
프로세스 기동 지연만으로도 충분히 델타가 발생해 감지되는 경우가 많음.

애니메이션(스케일/회전 등) 지속 시간이 300~500ms 정도로 짧으면 스크린샷 타이밍을
맞추기 어렵다 — 명령 왕복 지연 때문에 정확히 애니메이션 중간을 캡처하기 힘드니,
로직이 정상 동작했는지는 스크린샷보다 아래 로그 확인 방법을 우선 신뢰할 것.

## JS 콘솔 로그 확인

```bash
adb logcat -c                              # 버퍼 비우기(노이즈 감소)
# ... 동작 트리거 ...
adb logcat -d | grep "ReactNativeJS"       # RN JS 콘솔 로그만 확인
```

`console.log`를 임시로 넣어서 로직이 실제로 실행됐는지 로그로 확인하는 게, 짧은
애니메이션 등 화면으로 검증하기 어려운 로직에는 스크린샷보다 더 확실한 검증 방법.
**검증 끝나면 임시 `console.log`는 반드시 지울 것** (커밋에 디버깅 코드 남기지 않기).

## 알아두면 좋은 것

- 이 프로젝트는 Android 전용이라 위치 권한 외에 별도 모션 센서 런타임 권한은 필요 없음.
- Metro가 오래 떠 있으면 최신 컨트롤러 매핑을 못 읽어 백엔드 API가 404로 보일 수 있음
  (이건 프론트가 아니라 백엔드 재시작 이슈 — `curl`로 기존 엔드포인트와 비교해서 판별).
- Metro가 이미 떠 있는 상태에서 나중에 추가된 asset 파일(새 이미지 등)은 파일 워처가
  못 잡아 빈 화면으로 나올 수 있음 — 해당 파일을 다시 touch하고 앱을 완전히 Reload.
