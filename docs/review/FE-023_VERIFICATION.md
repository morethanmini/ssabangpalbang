# FE-023 검증 기록 — 2026-11-02

기준 develop a24b1af / 착수 883f324 / 기반 구현 5de96e5 / UI cc61f92 / 리뷰 보강 2fc728c·7715b6d. 아래는 최종 전체 회귀 및 독립 리뷰 결과다. 운영 검증으로 과장하지 않는다.

## 확인한 증거

- 세션 모델 RED(모듈 없음) → GREEN: 실제 로컬 HTTP 10/10. 동의/입력 검증·소유자 변경·동일 UUID 재확인·응답 유실·잘못된 결과·세션 이탈/abort.
- 서버 HTTP RED(미구현 404) → GREEN: 실제 PostgreSQL/Testcontainers·Flyway·앱 JWT·관리자 BM fixture에서 신규 8 + 기존 수신자 HTTP 5 + 문의 26 + 캠페인 게시 20 = 59/59, 실패/오류/skip 0. 앱 쿠키 권한 혼용·가짜 수신자·중지/만료·중복 POST 포함.
- UI action-wiring RED(신청 CTA/Sheet/callback 없음) → GREEN. 실제 TSX 핸들러·컨트롤러를 실행하며 native renderer/hook 경계만 테스트 대역. 추가 background/공식 링크 AD_CLICK 회귀 포함.
- 전체 frontend npm test 통과, `tsc --noEmit` 통과, 변경 TSX/TS ESLint 오류/경고 0. 추가 회귀 후 최종 수치 아래 기록.
- 실제 RN Scene/Sheet를 RN-web으로 컴파일한 로컬 미리보기(4345), React StrictMode, 가상 terms/접수 HTTP. 입력→두 동의→실제 controller POST→‘접수/미전달’ 및 연락처 UI 폐기를 브라우저에서 확인. 네이티브 검증으로 주장하지 않는다.

## 환경 이슈와 경계

- sandbox loopback EACCES로 기존 HTTP 테스트가 실패한 것은 elevated localhost 실행에서 동일 원본으로 통과. 이를 숨기기 위한 제품 변경 없음.
- 초기 PG 재실행의 fixture 회원 닉네임 UNIQUE 충돌은 합성 닉네임 UUID로만 수정, 제품 코드와 무관.
- 로컬 테스트 동의 문구·30일·암호화 키는 합성 설정. 운영 설정/키/정책/실제 접수·전달·실광고·청구·배포 변경 없음.
- 원본 Flyway 변경 없음. 공통 문의·공개 광고 게이트 기본 차단 유지. 실제 운영 활성화는 문구·증빙 기간 등 기존 정책/허용 준비 후 별도 승인.

## 독립 리뷰와 보강

- 전체 범위 a24b1af..cc61f92 독립 리뷰: Critical/Minor 없음, Important 1건. 상세 자동 갱신 오류가 불확실 접수 sheet까지 unmount해 멱등 UUID를 잃는 결합을 발견.
- stable sibling sheet로 상세 오류/30초 freshness 만료와 신청 수명을 분리. SUBMITTING/UNCERTAIN 실제 controller 및 route element 위치/의존성 회귀 RED 3건 → GREEN. 실제 광고 부적격이면 연락처를 지우고 비-PII 결과불명 안내만 남기며 자동 새 신청을 막음.
- 최종 React refs 정적 검사 실패는 규칙 완화 없이 local display state/effect 참조로 수정. 모델10 + UI9 = 19건 통과. 후속 전체 gate 결과 아래 기록.
- 브라우저: 375×760 세로, 760×375 가로, 정상/응답 유실 뒤 동일 요청 재확인/503 접수 차단을 실제 RN-web 컴포넌트로 확인. 키보드 회피·48px 이상 터치 영역·기본 미체크·애니메이션 none 적용. 네이티브 Dynamic Type/키보드/접근성·다크 모드 검증을 완료했다고 주장하지 않음.
- 기존 Pixel_8_API_36 AVD는 2회 실행 시도 후 offline으로 남아 네이티브 실행 증거를 확보하지 못함. 이번에 시작한 테스트 프로세스만 종료, AVD 파일/기존 사용자 데이터 삭제 없음.

## 유지한 판단·한계

1. 운영 접수·전달·광고·과금은 별도 승인: 승인 설정 전 실제 고객 신청 불가.
2. RN-web을 네이티브 증거로 대체하지 않음: Android/iOS 전용 UI 결함 가능성은 남음.
3. 명시 닫기/실제 이탈 후 영구 중복 방지는 추가하지 않음: 연락처를 지우는 정책상 이후 새 신청이 중복될 수 있음. 닫기 경고/실제 광고 종료 경고로 구분.
4. 기존 명확한 401 갱신 재전송은 동일 본문·UUID로 유지: 서버가 접수 후 잘못 401을 내는 경우에도 서버 멱등성이 최종 안전장치.

## 최종 gate — 코드 7715b6d

- `backend/gradlew -p backend test postgresTest --tests '*PresaleInquiryHttpPostgresTest' --tests '*InquiryRecipientHttpPostgresTest' --tests '*InquiryWorkflowPostgresTest' --tests '*BmCampaignPublicationPostgresTest' --console=plain`: BUILD SUCCESSFUL. 일반 테스트 501 suite, 3,819건 = 3,782 통과 + 조건부 LocalInfra 37 skip, 실패/오류 0. 전체 fresh 실행 8m26s 후 동일 코드/명령의 Gradle UP-TO-DATE 재검증. PG 4 suite 59/59, 실패/오류/skip 0.
- 프론트 `npm test`: 19그룹 397/397, 실패/오류/skip 0. 새 모델10 + UI/실제 route9 포함.
- `npm run typecheck`, 변경 TS/TSX `eslint`, 변경 파일 `prettier --check` 모두 exit0. 경고/규칙 예외 추가 없음.
- 독립 리뷰의 Important 1건은 RED→GREEN 수정 및 전체 suite 통과로 닫음. 추가 reviewer 재호출 없이 검증 완료, Critical/미해결 Important/Minor 없음.
- 신규 migration 없음, 적용된 V51 등 원본 수정 없음. 롤백은 앱/API 연결 코드 되돌림이며 운영 원장/데이터 삭제를 요구하지 않음.
- 로컬 브랜치 `codex/S15P31F104-179-presale-inquiry` 보관. 구현 코드 push/MR/병합/배포는 하지 않음. Jira In Progress·기존5SP·현재S03 유지. MR/네이티브 증거가 없는 상태에서 Jira Done으로 올리지 않음.

재현 스크립트·로그·리뷰 패키지·판단 ledger는 자료 폴더 `tmp/fe023-inquiry-evidence-20261102-7715b6d`에 보관한다. 로컬 미리보기는 실제 컴포넌트 + 합성 HTTP 데이터이며 운영 접수나 네이티브 APK가 아니다.
