import type { CommunityRecruitStudy } from './api/types';

/** 모집글 카드 한 줄: 모집 상태·인원, 임장일(정해졌으면). */
export function recruitStudyLine(study: CommunityRecruitStudy): string {
  const state = study.recruiting ? '모집 중' : '모집 종료';
  const count = `${study.currentMemberCount}/${study.capacity}명`;
  if (!study.scheduleStartAt) {
    return `${state} ${count}`;
  }
  // 서버가 +09:00으로 준 문자열의 날짜 부분을 그대로 쓴다(기기 시간대에 흔들리지 않게).
  const [, month, day] = study.scheduleStartAt.slice(0, 10).split('-');
  return `${state} ${count} · ${Number(month)}/${Number(day)} 임장`;
}
