import type {
  IdentityVerificationCapabilities,
  IdentityVerificationStart,
  IdentityVerificationStatus,
  MyResidenceVerification,
  ResidenceApplication,
  ResidenceDocumentType,
  ResidenceUploadGrant,
} from '@/features/residenceVerification/residenceVerification';
import { RESIDENCY_CONSENT_VERSION } from '@/features/residenceVerification/residenceVerification';
import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

/**
 * 선택형 거주 인증(FE-038) 서버 호출. 계약: docs/API.md "BE-075 거주 인증 신청·심사·배지",
 * "BE-074 영속 본인확인 흐름". 업로드 주소·본인확인 응답은 저장하거나 로그에 남기지 않는다.
 */

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
}

export class ResidenceVerificationApiError extends Error {
  code: string;

  constructor(code: string, message: string) {
    super(message);
    this.name = 'ResidenceVerificationApiError';
    this.code = code;
  }
}

export const residenceVerificationQueryKeys = {
  mine: ['member', 'me', 'residence-verification'] as const,
  capabilities: ['identity-verification', 'capabilities'] as const,
};

async function request<T>(path: string, init: RequestInit, fallbackMessage: string): Promise<T> {
  let response: Response;
  try {
    response = await authenticatedFetch(path, {
      ...init,
      headers: {
        Accept: 'application/json',
        ...(init.body ? { 'Content-Type': 'application/json' } : {}),
      },
    });
  } catch (error) {
    rethrowSessionFailure(error);
    throw new ResidenceVerificationApiError('NETWORK_ERROR', '네트워크 연결을 확인해 주세요.');
  }

  const body = (await response.json().catch(() => null)) as ApiEnvelope<T> | null;
  if (!response.ok || !body?.success || body.data === null) {
    throw new ResidenceVerificationApiError(
      body?.code ?? 'UNKNOWN',
      body?.message ?? fallbackMessage,
    );
  }
  return body.data;
}

const post = (body?: unknown): RequestInit => ({
  method: 'POST',
  body: JSON.stringify(body ?? {}),
});

export function getIdentityVerificationCapabilities(): Promise<IdentityVerificationCapabilities> {
  return request(
    '/api/v1/identity-verifications/capabilities',
    { method: 'GET' },
    '본인확인 사용 가능 여부를 확인하지 못했어요.',
  );
}

export function getMyResidenceVerification(): Promise<MyResidenceVerification> {
  return request(
    '/api/v1/residence-applications/me',
    { method: 'GET' },
    '거주 인증 상태를 불러오지 못했어요.',
  );
}

/** 거주 인증 본인확인 요청. 서버가 10분 기한의 요청 ID와 SDK에 넘길 공개 값을 준다. */
export function startIdentityVerification(): Promise<IdentityVerificationStart> {
  return request(
    '/api/v1/identity-verifications/requests',
    post({
      purpose: 'RESIDENCY',
      consentAccepted: true,
      consentVersion: RESIDENCY_CONSENT_VERSION,
    }),
    '본인확인을 시작하지 못했어요.',
  );
}

/** SDK 결과는 참고만 하고, 서버가 PortOne에 다시 조회해 확정한다. */
export function completeIdentityVerification(
  requestId: string,
): Promise<IdentityVerificationStatus> {
  return request(
    `/api/v1/identity-verifications/requests/${encodeURIComponent(requestId)}/complete`,
    post(),
    '본인확인 결과를 확인하지 못했어요.',
  );
}

export function cancelIdentityVerification(requestId: string): Promise<IdentityVerificationStatus> {
  return request(
    `/api/v1/identity-verifications/requests/${encodeURIComponent(requestId)}/cancel`,
    post(),
    '본인확인을 취소하지 못했어요.',
  );
}

export function reserveEvidenceUpload(input: {
  contentType: string;
  sizeBytes: number;
}): Promise<ResidenceUploadGrant> {
  return request(
    '/api/v1/residence-evidence-files',
    post(input),
    '증빙 업로드를 준비하지 못했어요.',
  );
}

/**
 * 서명 주소로 증빙을 올린다. RN fetch는 Blob.type을 Content-Type으로 보내므로
 * 발급 때 선언한 type으로 감싼다(mediaUpload.ts와 같은 이유).
 */
export async function putEvidenceFile(
  grant: ResidenceUploadGrant,
  localUri: string,
  contentType: string,
  timeoutMs = 120_000,
): Promise<void> {
  const failed = () =>
    new ResidenceVerificationApiError('EVIDENCE_UPLOAD_FAILED', '사진을 올리지 못했어요.');
  let body: Blob;
  try {
    const local = await fetch(localUri);
    if (!local.ok) throw failed();
    const raw = await local.blob();
    const headers = new Headers(grant.requiredHeaders);
    const type = headers.get('Content-Type') ?? contentType;
    body = raw.type === type ? raw : new Blob([raw], { type });
  } catch {
    throw failed();
  }

  const headers = new Headers(grant.requiredHeaders);
  if (!headers.has('Content-Type')) headers.set('Content-Type', contentType);
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetch(grant.uploadUrl, {
      method: grant.method || 'PUT',
      headers,
      body,
      signal: controller.signal,
    });
    if (!response.ok) throw failed();
  } catch {
    throw failed();
  } finally {
    clearTimeout(timer);
  }
}

export function submitResidenceApplication(input: {
  apartmentId: number;
  documentType: ResidenceDocumentType;
  evidenceFileIds: number[];
  identityVerificationRequestId: string;
}): Promise<ResidenceApplication> {
  return request('/api/v1/residence-applications', post(input), '거주 인증을 신청하지 못했어요.');
}

export function resubmitResidenceApplication(
  applicationId: string,
  input: { evidenceFileIds: number[]; identityVerificationRequestId?: string },
): Promise<ResidenceApplication> {
  return request(
    `/api/v1/residence-applications/${encodeURIComponent(applicationId)}/resubmit`,
    post(input),
    '보완 자료를 내지 못했어요.',
  );
}

export function cancelResidenceApplication(applicationId: string): Promise<ResidenceApplication> {
  return request(
    `/api/v1/residence-applications/${encodeURIComponent(applicationId)}/cancel`,
    post(),
    '신청을 취소하지 못했어요.',
  );
}

/** "이사했어요": 유효한 인증을 내린다. 이미 쓴 리뷰의 작성 당시 표시는 남는다. */
export function moveOutResidence(applicationId: string): Promise<ResidenceApplication> {
  return request(
    `/api/v1/residence-applications/${encodeURIComponent(applicationId)}/revoke`,
    post(),
    '거주 인증을 내리지 못했어요.',
  );
}
