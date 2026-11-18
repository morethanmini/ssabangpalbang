# iOS 빌드 안내

Android 와 같은 `frontend/` 코드로 iOS 앱을 만든다. iOS 전용 설정은 `frontend/app.config.ts` 의
`ios` 블록과 각 플러그인 옵션에 있고, `frontend/ios/` 는 `frontend/android/` 처럼 prebuild 생성물이라
커밋하지 않는다.

## 준비 (맥 전용)

- Xcode 27 이상, iOS 시뮬레이터 런타임, CocoaPods(`brew install cocoapods`)
- 설치 후 한 번: `sudo xcodebuild -license accept` (동의 전에는 맥의 `git` 도 막힌다)
- `frontend/.env.local` 은 Android 와 같은 값을 쓴다

## 시뮬레이터에서 실행

    cd frontend
    npm ci
    npx expo prebuild --platform ios --no-install
    cd ios && pod install && cd ..
    npm run ios -- --device "iPhone 18 Pro"

`pod install` 이 React Native 코어를 받는 단계에서 매우 느리면 Maven Central 미러를 지정한다.

    ENTERPRISE_REPOSITORY=https://maven-central.storage-download.googleapis.com/maven2 pod install

## iOS 에서 다르게 동작하는 것

| 항목 | 내용 |
|---|---|
| 앱 생명주기 | iOS 27 SDK 는 UIScene 을 쓰지 않으면 실행 직후 종료한다. `expo-build-properties` 의 `ios.enableSceneSupport` 로 켠다(expo 57.0.23 이상 필요) |
| 로그인 | 카카오·네이버 버튼을 숨기고 이메일 로그인만 보인다. 다른 회사 계정 로그인을 넣으면 Apple 로그인도 제공해야 한다(심사 지침 4.8) |
| 푸시 | APNs 경로가 없어 토큰 등록과 알림 권한 요청을 건너뛴다 |
| 임장 위치 | 포그라운드 서비스 대신 백그라운드 모드(`UIBackgroundModes=location`)를 쓴다. 권한은 "앱 사용 중"만 요청한다 |
| 지도 표현식 | `match` 의 후보에 `['literal', 배열]` 을 넣으면 iOS 가 거부한다. 목록 포함 여부는 `['in', 값, ['literal', 배열]]` 로 쓴다 |
| 지도 스타일 | iOS 는 `styleJSON` 문자열 안의 `imports` 를 불러오지 않는다. import 가 있는 스타일은 파일로 써서 `styleURL` 로 넘긴다(임장 지도) |
| 위치 갱신 | `Mapbox.UserLocation` 이 첫 위치 전에 좌표가 `null` 인 갱신을 보낸다. 숫자인지 확인하고 쓴다 |
| 지도 이미지 | Release 빌드는 `Mapbox.Images` 의 `scale` 옵션을 무시한다. 크기는 `iconSize` 로 맞춘다 |

지도·위치·권한·오디오·파일처럼 기기 기능에 닿는 코드를 바꿨으면 iOS 에서도 한 번 열어 본다.
개발용 빌드와 Release 빌드가 다르게 동작하는 경우가 있어(위 지도 이미지) 실기기 확인은 Release 로 한다.

## 실기기에 직접 설치할 때

- Xcode 에 Apple ID 를 넣고, `ios/app.xcworkspace` 의 app 타깃 > Signing & Capabilities > Team 을 고른다.
- 무료 Apple ID(Personal Team)는 푸시 권한을 서명할 수 없다. `ios/app/app.entitlements` 의
  `aps-environment` 를 지우고 빌드한다. 설치본은 7일 뒤 만료된다.
- 테스트용으로 번들 ID 를 바꿀 때는 **app 타깃에만** 준다. `xcodebuild ... PRODUCT_BUNDLE_IDENTIFIER=...`
  처럼 명령줄로 덮어쓰면 Pods 의 리소스 묶음까지 같은 ID 가 되어 Mapbox 가 자기 리소스를 못 찾고
  지도에서 앱이 종료된다.

## 팀 아이폰 원격 업데이트

팀 테스트용 Release 빌드는 `IOS_TEAM_UPDATE=1`로 구성하고 채널 `ios-team-test`, 런타임 `ios-team-1`을 사용한다. 이 빌드가 설치된 아이폰은 인터넷에 연결해 앱을 열면 호환되는 업데이트를 받을 수 있다.

하단 배너에서 다운로드가 끝나고 **재시작** 버튼이 나타나면 누른다. 설정 맨 아래 **현재 업데이트**의 12자리를 배포 ID 끝 12자리와 비교한다. **기본 설치 버전**은 앱에 포함된 코드를 실행 중이라는 뜻이다.
