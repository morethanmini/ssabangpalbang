/**
 * 리포트의 체크 항목 숫자는 "참여자 전원의 개인 체크리스트 항목 합"이다(참여자마다 맞춤 체크리스트가
 * 따로 생성된다). 한 사람이 본 개수와 달라 보이지 않도록 합산 기준을 문구로 알려 준다.
 * 사람마다 항목 수가 같다는 보장이 없으므로 "× m개"가 아니라 "평균"으로만 표현한다.
 */
export function checklistTotalNote(totalItemCount: number, participantCount: number): string | null {
  if (participantCount <= 1 || totalItemCount <= 0) return null;
  if (totalItemCount % participantCount === 0) {
    return `참여자 ${participantCount}명 합산 · 1인당 평균 ${totalItemCount / participantCount}개`;
  }
  return `참여자 ${participantCount}명의 체크 항목을 합산한 수예요`;
}

/** 카테고리 칩의 숫자가 순번이 아니라 항목 수임을 알리는 안내(칩 목록 위에 한 줄). */
export function checklistChipNote(participantCount: number): string {
  return participantCount > 1
    ? '숫자는 카테고리별 체크 항목 수(참여자 전원 합산)예요'
    : '숫자는 카테고리별 체크 항목 수예요';
}
