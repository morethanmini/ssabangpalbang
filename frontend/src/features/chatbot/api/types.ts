// 챗봇 API 계약 타입.
// 엔드포인트: /api/v1/apartments/{apartmentId}/chatbot/conversations[...]
// 답변은 SSE 스트리밍이 아니라 "질문 접수(202) → 이력 조회 폴링" 방식이다.

import type { AiGeneration } from '@/features/aiGeneration/aiGeneration';

export type ChatbotRole = 'USER' | 'ASSISTANT';

export type ChatbotMessageStatus =
  | 'PENDING'
  | 'PROCESSING'
  | 'COMPLETED'
  | 'FAILED';

/**
 * 답변 근거 모드. USER 메시지는 항상 NONE. PUBLIC_DATA는 실거래 질문 답변(공공데이터 기반)이다.
 * 서버 근거 계약 v2(docs/API.md 「근거 계약 v2」)와 같다. 모르는 값이 오면 라벨을 숨기고
 * 출처를 title·url 기준으로 표시한다(MIXED는 계약상 예약 값).
 */
export type ChatbotBasisType = 'REPORT' | 'WEB' | 'PUBLIC_DATA' | 'NONE';

/**
 * 답변 근거 상태(이력 조회 응답에만 있다). 진행 중 메시지는 null.
 *  - GROUNDED: 근거와 함께 완료
 *  - NO_EVIDENCE: 근거 없이 완료(장애 아님)
 *  - UPSTREAM_ERROR: 외부 장애·시간 초과로 확인하지 못함(FAILED, retryable로 재시도 안내)
 */
export type ChatbotEvidenceStatus = 'GROUNDED' | 'NO_EVIDENCE' | 'UPSTREAM_ERROR';

export interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T;
}

export class ChatbotApiError extends Error {
  code: string;
  /** 409/429 등 오류 응답의 부가 data(assistantMessageId, retryAfterSeconds 등). */
  data?: unknown;

  constructor(code: string, message: string, data?: unknown) {
    super(message);
    this.name = 'ChatbotApiError';
    this.code = code;
    this.data = data;
  }
}

export interface ChatbotApartment {
  apartmentId: number;
  name: string;
  /** 대화 시작 응답에만 포함. 이력 조회 응답에는 없다. */
  address?: string;
}

export interface ChatbotAvailableReport {
  reportId: number;
  publicId?: string;
  title: string;
}

/**
 * 답변 출처. sourceType에 따라 채워지는 필드가 다르다.
 *  - REPORT: sourceId·reportId, sectionLabel (url=null)
 *  - WEB: url, observedAt(게시일, 모르면 null)
 *  - REAL_ESTATE_TRANSACTION: observedAt(보유 데이터 중 최근 거래일), transactionFilter (ID·url=null)
 * 이력 조회 응답 공통: retrievedAt(서버가 근거를 받은 시각, 2026-11-05 이전 답변은 null),
 * apartmentId(대화 단지), referenceId(sourceId·reportId 중 있는 값을 문자열로).
 * 모르는 sourceType은 title·url로만 표시한다.
 */
export interface ChatbotSource {
  sourceType: string;
  sourceId: number | null;
  reportId?: number | null;
  publicId?: string | null;
  title: string;
  sectionLabel?: string | null;
  /** 근거의 기준 시점(거래일·게시일). ISO 날짜 또는 일시. */
  observedAt?: string | null;
  /** 근거를 조회한 시점. ISO 일시. */
  retrievedAt?: string | null;
  apartmentId?: number | null;
  referenceId?: string | null;
  url: string | null;
  /** 실거래 출처(REAL_ESTATE_TRANSACTION)에만 있다. 상세 실거래 목록을 같은 조건으로 연다. */
  transactionFilter?: { exclusiveArea: number | null; fromDate: string } | null;
}

/** 답변에 붙는 승인된 비식별 임장 사진(BE-012 공개본 사본). 철회된 사진은 서버가 빼서 준다. */
export interface ChatbotPhoto {
  photoId: number;
  url: string | null;
  urlExpiresAt?: string | null;
  category?: string | null;
  reportId?: number | null;
  apartmentId?: number | null;
  visitedOn?: string | null;
  caption?: string | null;
}

/** 주변 장소 한 곳(BE-002). 카카오 Local 원본 값이며 LLM이 만든 장소가 아니다. */
export interface ChatbotPlace {
  placeId: string;
  name: string;
  category?: string | null;
  address?: string | null;
  latitude: number;
  longitude: number;
  /** 기준점에서의 직선거리(m). 도보 거리가 아니다. 내 위치 기준이면 100m 단위 근사값. */
  distanceMeters: number;
  /** 카카오맵 장소 페이지(https://place.map.kakao.com/...). 없으면 null. */
  placeUrl?: string | null;
  /**
   * 도보 경로 상태(BE-003): OK·NO_ROUTE·QUOTA_EXCEEDED·ROUTE_UNAVAILABLE·NOT_PROVIDED(내 위치 기준)·
   * NOT_REQUESTED(가까운 3곳 밖). 도보 기능 이전 결과는 없음.
   */
  walkingStatus?: ChatbotWalkingStatus | string | null;
  /** 카카오 보행 경로 거리(m). OK일 때만. 직선거리(distanceMeters)와 다르다. */
  walkingDistanceMeters?: number | null;
  /** 카카오 보행 경로 시간(초, 원본). OK일 때만. */
  walkingDurationSeconds?: number | null;
  /** 표시용 분(초 올림). OK일 때만. */
  walkingMinutes?: number | null;
}

export type ChatbotWalkingStatus =
  | 'OK'
  | 'NO_ROUTE'
  | 'QUOTA_EXCEEDED'
  | 'ROUTE_UNAVAILABLE'
  | 'NOT_PROVIDED'
  | 'NOT_REQUESTED';

export type ChatbotPlaceSearchStatus = 'FOUND' | 'NO_RESULT' | 'UNAVAILABLE';
export type ChatbotLocationBasis = 'CURRENT_LOCATION' | 'APARTMENT_CENTER';

/**
 * 장소 질문 답변의 주변 장소 검색 결과(이력 조회 ASSISTANT 메시지, 장소 질문일 때만).
 * NO_RESULT(반경 안에 없음)와 UNAVAILABLE(외부 실패·쿼터 초과, retryable)을 다르게 안내한다.
 */
export interface ChatbotPlaceSearch {
  status: ChatbotPlaceSearchStatus | string;
  /** UNAVAILABLE일 때 QUOTA_EXCEEDED·PROVIDER_UNAVAILABLE. */
  reason?: string | null;
  retryable?: boolean;
  facilityType?: string | null;
  /** 화면에 보일 시설 이름(예: "편의점", "초등학교"). */
  facilityLabel?: string | null;
  locationBasis?: ChatbotLocationBasis | string | null;
  radiusMeters?: number | null;
  /** 내 위치 기준이면 100(원점을 약 500m 격자로 바꾸고 거리를 100m 단위로 반올림). 단지 중심 기준이면 null. */
  distanceRoundingMeters?: number | null;
  /** 장소 출처. 현재 "KAKAO_LOCAL". */
  provider?: string | null;
  /** 검색 시각(ISO 일시). 장소 데이터에는 별도 기준 시점이 없다. */
  retrievedAt?: string | null;
  /** 학교 검색이면 배정학교 단정 금지 안내. */
  notice?: string | null;
  places: ChatbotPlace[];
}

/**
 * 대화 메시지 한 건. 이력 조회(content[])는 failReason·retryable을 항상 포함하고,
 * 질문 전송 응답의 userMessage/assistantMessage는 일부를 생략하므로 optional로 둔다.
 * ASSISTANT가 PENDING/PROCESSING인 동안 content는 null.
 */
export interface ChatbotMessage {
  messageId: number;
  role: ChatbotRole;
  content: string | null;
  status: ChatbotMessageStatus;
  basisType: ChatbotBasisType;
  basisLabel: string | null;
  /** 이력 조회 응답에만 있다. */
  evidenceStatus?: ChatbotEvidenceStatus | null;
  /** 이력 조회의 ASSISTANT 메시지는 "2", USER 메시지는 null. 없으면 기존(v1) 형식으로 해석한다. */
  contractVersion?: string | null;
  sources: ChatbotSource[];
  /** 사진 질문 답변에만 있다. 없으면 undefined. */
  photos?: ChatbotPhoto[];
  /** 장소 질문 답변에만 있다. 그 밖에는 null 또는 undefined. */
  placeSearch?: ChatbotPlaceSearch | null;
  failReason?: string | null;
  retryable?: boolean;
  /**
   * AI-014: 이력 조회 ASSISTANT 메시지의 AI 생성 표시(저장된 생성 방식으로 서버가 판정). USER 메시지는 null,
   * 질문 전송 응답·구버전 서버는 없음. 금칙어 점검으로 바꾼 답변은 '기본 양식'으로 온다.
   */
  aiGeneration?: AiGeneration | null;
  createdAt: string;
  completedAt: string | null;
}

/** POST .../conversations — 대화 시작 */
export interface CreateChatbotConversationResult {
  conversationId: number;
  apartment: ChatbotApartment;
  /** 질문 전송 전 예상 근거 모드(안내용). 최종 basisType은 질문 처리 시 재결정. */
  preferredBasisType: ChatbotBasisType;
  preferredBasisLabel: string;
  availableReport: ChatbotAvailableReport | null;
  recommendedQuestions: string[];
  lastMessageAt: string | null;
  createdAt: string;
}

export interface ChatbotBasisPolicy {
  basisType: ChatbotBasisType;
  basisLabel: string | null;
  reportId: number | null;
}

/** POST .../messages — 질문 전송(202 Accepted) */
export interface SendChatbotMessageResult {
  conversationId: number;
  basisPolicy: ChatbotBasisPolicy;
  userMessage: ChatbotMessage;
  assistantMessage: ChatbotMessage;
  polling: {
    /** 이력 조회 API 경로. 이 경로를 recommendedIntervalMs 간격으로 폴링. */
    messageHistoryApi: string;
    recommendedIntervalMs: number;
  };
}

/** GET .../messages — 대화 이력 조회(폴링 대상) */
export interface ChatbotMessageList {
  conversationId: number;
  apartment: ChatbotApartment;
  /** 오름차순(과거 → 최신). */
  content: ChatbotMessage[];
  nextCursor: number | null;
  hasNext: boolean;
  lastMessageAt: string | null;
  /** PENDING/PROCESSING 답변이 있으면 true. false가 되면 폴링을 멈춘다. */
  hasResponseInProgress: boolean;
}
