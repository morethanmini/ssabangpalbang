/** 안내 문장의 한 조각. `emphasis`인 조각(인원·개수)은 화면에서 강조색으로 보여 준다. */
export interface ChecklistNoteSegment {
  text: string;
  emphasis: boolean;
}

export type ChecklistNoteLine = ChecklistNoteSegment[];

/**
 * 리포트의 체크 항목 숫자는 "참여자 전원의 개인 체크리스트 항목 합"이다(참여자마다 맞춤 체크리스트가
 * 따로 생성된다). 한 사람이 본 개수와 달라 보이지 않도록 합산 기준을 두 줄 안내로 알려 준다.
 * 사람마다 항목 수가 같다는 보장이 없으므로 나누어떨어질 때만 "평균"으로, 아니면 합계로 말한다.
 */
export function checklistTotalNote(
  totalItemCount: number,
  participantCount: number,
): ChecklistNoteLine[] | null {
  if (participantCount <= 1 || totalItemCount <= 0) return null;
  const participantLine: ChecklistNoteLine = [
    { text: `${participantCount}명`, emphasis: true },
    { text: '이 함께 남긴 기록이에요.', emphasis: false },
  ];
  const countLine: ChecklistNoteLine =
    totalItemCount % participantCount === 0
      ? [
          { text: '한 사람당 평균 ', emphasis: false },
          { text: `${totalItemCount / participantCount}개`, emphasis: true },
          { text: ' 항목을 체크했어요.', emphasis: false },
        ]
      : [
          { text: '모두 합쳐 ', emphasis: false },
          { text: `${totalItemCount}개`, emphasis: true },
          { text: ' 항목을 체크했어요.', emphasis: false },
        ];
  return [participantLine, countLine];
}

/** 카테고리 칩의 숫자가 순번이 아니라 항목 수임을 알리는 안내(칩 목록 위에 한 줄). */
export function checklistChipNote(participantCount: number): string {
  return participantCount > 1
    ? '숫자는 카테고리별 체크 항목 수(참여자 전원 합산)예요'
    : '숫자는 카테고리별 체크 항목 수예요';
}
