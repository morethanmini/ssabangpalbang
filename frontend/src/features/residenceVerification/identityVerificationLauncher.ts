import type { IdentityVerificationStart } from '@/features/residenceVerification/residenceVerification';

/**
 * 본인확인(PortOne) 화면을 띄우는 자리. SDK가 아직 앱에 없어서 지금은 항상 'unavailable'이다.
 *
 * 붙일 때 지킬 것(docs/contracts/identity-residence-binding.md "앱"):
 * - SDK에는 서버 응답의 공개 값(storeId·channelKey·identityVerificationId)만 넘긴다. 비밀값은 앱에 두지 않는다.
 * - SDK 종료·redirect 결과는 참고 신호다. 성공처럼 보여도 반드시 서버 `/complete`로 확정한다.
 * - 이름·성공 여부를 서버에 보내지 않는다.
 *
 * 'finished'는 "사용자가 SDK 화면을 끝냈다"는 뜻일 뿐 성공이 아니다.
 */
export type IdentityLaunchResult = 'finished' | 'canceled' | 'unavailable';

export const IDENTITY_SDK_ATTACHED = false;

export async function launchIdentityVerification(
  start: IdentityVerificationStart,
): Promise<IdentityLaunchResult> {
  void start;
  return 'unavailable';
}
