import { describe, expect, it } from 'vitest';

import { buildRelinkUrl, parseRelinkParams, relinkPrefillFromRequest } from './relinkLink';

const FROM_UNMATCHED =
  '?aptSeq=11680-9999&scope=DONG&aptDong=101&type=RULE_UPDATE&ruleId=17&apartmentId=3382&from=unmatched&returnTo=%2Ftransactions%2Funmatched%3FaptSeq%3D11680-9999&fromYm=202401';

describe('parseRelinkParams', () => {
  it('225 진입: 범위·목표를 채우고 기간·사유는 읽지 않는다', () => {
    const parsed = parseRelinkParams(`${FROM_UNMATCHED}&toYm=202412&reason=hi`);
    expect(parsed.prefill).toEqual({
      aptSeq: '11680-9999',
      scope: { kind: 'DONG', aptDong: '101' },
      type: 'RULE_UPDATE',
      ruleId: 17,
      apartmentId: 3382,
    });
    expect(parsed.from).toBe('unmatched');
    expect(parsed.returnTo).toBe('/transactions/unmatched?aptSeq=11680-9999');
    expect(JSON.stringify(parsed)).not.toContain('202401');
    expect(JSON.stringify(parsed)).not.toContain('hi');
  });

  it('허용 밖 returnTo 는 버린다', () => {
    expect(parseRelinkParams('?aptSeq=1&returnTo=https://evil.example').returnTo).toBeNull();
    expect(parseRelinkParams('?aptSeq=1&returnTo=%2Fapartments').returnTo).toBeNull();
  });

  it('검수 진입: 범위 없음(미선택), 대상 아파트만', () => {
    const parsed = parseRelinkParams('?aptSeq=11680-9001&apartmentId=2202&from=review');
    expect(parsed.prefill).toEqual({ aptSeq: '11680-9001', apartmentId: 2202 });
    expect(parsed.prefill.scope).toBeUndefined();
    expect(parsed.from).toBe('review');
  });

  it('잘못된 값은 그 항목만 무시', () => {
    const parsed = parseRelinkParams(
      `?aptSeq=11680-9999&scope=DONG&aptDong=${'1'.repeat(31)}&type=RULE_UPDTE&ruleId=x&apartmentId=0&from=elsewhere`,
    );
    expect(parsed.prefill).toEqual({ aptSeq: '11680-9999' });
    expect(parsed.from).toBeNull();
  });

  it('DONG 인데 동이 비면 범위 무시, scope 모르는 값도 무시', () => {
    expect(parseRelinkParams('?scope=DONG&aptDong=').prefill.scope).toBeUndefined();
    expect(parseRelinkParams('?scope=ALL').prefill.scope).toBeUndefined();
    expect(parseRelinkParams('?scope=COMPLEX&aptDong=101').prefill.scope).toEqual({
      kind: 'COMPLEX',
    });
  });

  it('목표 종류에 필요 없는 값은 버린다', () => {
    expect(parseRelinkParams('?type=RULE_RELEASE&ruleId=17&apartmentId=3382').prefill).toEqual({
      type: 'RULE_RELEASE',
      ruleId: 17,
    });
    expect(parseRelinkParams('?type=REMATCH&ruleId=17&apartmentId=3382').prefill).toEqual({
      type: 'REMATCH',
    });
    expect(parseRelinkParams('?type=RULE_APPLY&ruleId=17&apartmentId=3382').prefill).toEqual({
      type: 'RULE_APPLY',
      apartmentId: 3382,
    });
  });

  it('21자 aptSeq 는 무시', () => {
    expect(parseRelinkParams('?aptSeq=123456789012345678901').prefill.aptSeq).toBeUndefined();
  });
});

describe('buildRelinkUrl', () => {
  it('검수 → 재연결(후보)', () => {
    expect(buildRelinkUrl({ aptSeq: '11680-9001', apartmentId: 2202 }, { from: 'review' })).toBe(
      '/transactions/matches/relink?aptSeq=11680-9001&apartmentId=2202&from=review',
    );
  });

  it('만든 주소를 다시 읽으면 같은 prefill', () => {
    const prefill = {
      aptSeq: '11680-9999',
      scope: { kind: 'DONG' as const, aptDong: '101' },
      type: 'RULE_UPDATE' as const,
      ruleId: 17,
      apartmentId: 3382,
    };
    const url = buildRelinkUrl(prefill, {
      from: 'unmatched',
      returnTo: '/transactions/unmatched?aptSeq=11680-9999',
    });
    expect(parseRelinkParams(url.slice(url.indexOf('?'))).prefill).toEqual(prefill);
  });

  it('허용 밖 returnTo 는 넣지 않는다', () => {
    expect(buildRelinkUrl({ aptSeq: '1' }, { returnTo: 'https://evil.example' })).toBe(
      '/transactions/matches/relink?aptSeq=1',
    );
  });

  it('제외 409(relinkRequest 없음): 범위만 넘긴다', () => {
    expect(
      buildRelinkUrl(
        { aptSeq: '11680-9999', scope: { kind: 'COMPLEX' } },
        { from: 'unmatched', returnTo: '/transactions/unmatched' },
      ),
    ).toBe(
      '/transactions/matches/relink?aptSeq=11680-9999&scope=COMPLEX&from=unmatched&returnTo=%2Ftransactions%2Funmatched',
    );
  });
});

describe('relinkPrefillFromRequest', () => {
  it('207 409 relinkRequest(단지 전체 규칙 적용) → prefill → URL', () => {
    const prefill = relinkPrefillFromRequest({
      aptSeq: '11680-9999',
      aptDong: '',
      target: { type: 'RULE_APPLY', apartmentId: 3382 },
    });
    expect(prefill).toEqual({
      aptSeq: '11680-9999',
      scope: { kind: 'COMPLEX' },
      type: 'RULE_APPLY',
      apartmentId: 3382,
    });
    const url = buildRelinkUrl(prefill!, {
      from: 'unmatched',
      returnTo: '/transactions/unmatched?aptSeq=11680-9999',
    });
    expect(url).toContain('scope=COMPLEX&type=RULE_APPLY&apartmentId=3382');
    expect(url).toContain('from=unmatched');
  });

  it('동 규칙 변경', () => {
    expect(
      relinkPrefillFromRequest({
        aptSeq: '11680-9999',
        aptDong: '101',
        target: { type: 'RULE_UPDATE', ruleId: 17, apartmentId: 3382 },
      }),
    ).toEqual({
      aptSeq: '11680-9999',
      scope: { kind: 'DONG', aptDong: '101' },
      type: 'RULE_UPDATE',
      ruleId: 17,
      apartmentId: 3382,
    });
  });

  it.each([
    [{ aptSeq: '11680-9999', aptDong: '', target: { apartmentId: 3382 } }],
    [{ aptSeq: '11680-9999', aptDong: '', target: { type: 'RULE_APPLY', apartmentId: '3382' } }],
    [{ aptSeq: '11680-9999', aptDong: '', target: { type: 'RULE_UPDATE', apartmentId: 3382 } }],
    [{ aptSeq: '11680-9999', aptDong: '', target: { type: 'NOPE' } }],
    [{ aptDong: '', target: { type: 'REMATCH' } }],
    [{ aptSeq: '11680-9999', aptDong: 5, target: { type: 'REMATCH' } }],
    [null],
    ['text'],
  ])('모양이 다르면 null (%j)', (value) => {
    expect(relinkPrefillFromRequest(value)).toBeNull();
  });
});
