# 🏡 싸방팔방

**임장 준비부터 현장 기록, AI 리포트까지 한곳에서.**

> SSAFY 15기 공통 프로젝트 · 모바일 임장 스터디 플랫폼 · 본선 발표회 2등

<p align="center">
  <img src="assets/screenshots/home-main.jpg" alt="싸방팔방 홈" width="225" />
  <img src="assets/screenshots/map-visit.gif" alt="지도 기반 임장" width="225" />
  <img src="assets/screenshots/report-loading.gif" alt="AI 리포트" width="225" />
</p>

## 프로젝트 소개

**임장**은 관심 있는 지역과 아파트를 직접 방문해 교통, 소음, 주변 환경 등을 확인하는 활동입니다.

임장을 준비할 때는 무엇을 살펴봐야 할지 막막하고, 현장에서 남긴 사진과 메모는 여러 앱에 흩어지기 쉽습니다. 여러 명이 함께 다녀오면 의견을 다시 모아 비교하는 일도 번거롭습니다.

싸방팔방은 **임장 전·중·후를 하나로 연결**해 이런 불편을 줄이고자 만들었습니다. 기획에 앞서 진행한 설문에는 **228명**이 참여했고, 응답자의 **50.2%**가 임장에 관심은 있지만 시작하기 어렵다고 답했습니다.

## 주요 기능

| 단계 | 기능 |
| --- | --- |
| 임장 전 | 아파트·사용자 조건에 맞춘 AI 체크리스트, 스터디 구성 |
| 임장 중 | GPS 기반 임장 시작, 사진·텍스트·음성 기록, 체크리스트 |
| 함께하기 | 스터디별 실시간 채팅과 현장 기록 공유 |
| 임장 후 | 팀 기록을 종합한 AI 리포트, 원본 기록 확인 |
| 다시 살펴보기 | 임장 기록과 리포트 기반 RAG 챗봇 |

**이용 흐름**

```text
스터디 생성·참여 → 체크리스트 준비 → 현장 임장·기록
                → AI 리포트 → 기록 기반 챗봇
```

## 기술 스택

| 영역 | 기술 |
| --- | --- |
| Mobile | React Native, Expo, TypeScript, Mapbox |
| Backend | Java 17, Spring Boot 3, Spring Security, JPA, QueryDSL, WebSocket/STOMP |
| AI | Python, FastAPI, Whisper STT, Gemini 계열 LLM, RAG |
| Data & Messaging | PostgreSQL, PostGIS, pgvector, Redis, Kafka |
| Infra | Docker, Nginx, Jenkins, Flyway |

**기술 설계에서 고민한 점**

- **비동기 처리:** Kafka 기반 STT·AI 리포트 작업으로 시간이 걸리는 처리를 분리
- **실시간 협업:** WebSocket/STOMP로 스터디 채팅과 메시지 처리
- **결과의 근거:** AI 리포트 내용을 실제 현장 기록과 연결
- **운영 안정성:** DB 마이그레이션 및 CI/CD 운영 경험 반영

## 프로젝트 성과

- **228명 설문조사**를 통해 임장 관심과 불편 조사
- **모바일 MVP 구현**, 실제 임장·삼성전자 임직원 사용자 테스트·시연 진행
- **SSAFY 공통 프로젝트 본선 발표회 2등**

---

*SSAFY 15기 공통 프로젝트에서 시작한 싸방팔방은 실제 사용자 검증과 서비스 고도화를 이어가고 있습니다.*
