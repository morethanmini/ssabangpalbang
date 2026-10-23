/**
 * 고객 지원 경로(FE-019): 문의 메일과 웹 계정 삭제 주소를 만듭니다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있습니다.
 */

export interface SupportMailContext {
  appVersion: string;
  releaseTrack: string;
  platform: string;
  osVersion: string | number;
}

/**
 * 문의 메일(mailto) 주소. 확인에 필요한 앱 버전·기기 정보만 본문에 미리 채우고,
 * 계정 이메일·회원 번호 같은 개인정보는 넣지 않습니다.
 */
export function buildSupportMailUrl(email: string, context: SupportMailContext): string {
  const subject = '[싸방팔방 문의] ';
  const body = [
    '문의 내용을 적어 주세요.',
    '',
    '',
    '---',
    '아래 정보는 문제 확인에만 써요. 지우셔도 괜찮아요.',
    `앱 버전: ${context.appVersion || '알 수 없음'} (${context.releaseTrack})`,
    `기기: ${context.platform} ${context.osVersion}`,
  ].join('\n');

  return `mailto:${email}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(body)}`;
}

/** 앱 없이 브라우저에서 계정 삭제를 요청하는 공개 페이지(BE-030, 서버 /account/delete) */
export function buildAccountDeletionUrl(apiBaseUrl: string): string {
  return `${apiBaseUrl.replace(/\/+$/, '')}/account/delete`;
}
