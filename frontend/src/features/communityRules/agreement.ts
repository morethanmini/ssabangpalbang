export const RULES_AGREEMENT_PATH = '/api/v1/members/me/ugc-rules-agreement';
export const RULES_AGREEMENT_REQUIRED = 'UGC_RULES_AGREEMENT_REQUIRED';

type AgreementFetch = (path: string, init?: RequestInit) => Promise<Response>;

/** 사용자가 실제로 읽은 버전만 동의한다. 서버의 새 버전을 자동으로 대신 보내지 않는다. */
export async function saveRulesAgreement(fetcher: AgreementFetch, displayedVersion: number): Promise<void> {
  const statusResponse = await fetcher(RULES_AGREEMENT_PATH);
  const status = await statusResponse.json();
  if (!statusResponse.ok || !status.success) {
    throw new Error(status.message || '규칙 버전을 확인하지 못했어요. 다시 시도해 주세요.');
  }
  if (status.data?.currentVersion !== displayedVersion) {
    throw new Error('이용 규칙이 변경되었어요. 앱을 최신 버전으로 업데이트한 뒤 다시 확인해 주세요.');
  }
  if (status.data.agreed === true) return;

  const response = await fetcher(RULES_AGREEMENT_PATH, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ version: displayedVersion }),
  });
  const payload = await response.json();
  if (payload.code === 'UGC_RULES_VERSION_MISMATCH') {
    throw new Error('이용 규칙이 변경되었어요. 앱을 최신 버전으로 업데이트한 뒤 다시 확인해 주세요.');
  }
  if (!response.ok || !payload.success || payload.data?.agreed !== true
    || payload.data?.currentVersion !== displayedVersion) {
    throw new Error(payload.message || '동의를 저장하지 못했어요. 다시 시도해 주세요.');
  }
}
