import { describe, expect, it } from 'vitest';

import type { AdminApartmentDetail, DuplicateCheckResult } from '@/api/apartments';
import { ApiError } from '@/api/client';

import {
  CONFIRMATION_PREFIX,
  EMPTY_FORM_VALUES,
  confirmationLength,
  duplicateCheckKey,
  duplicateResultFromConflict,
  hasOptionalFieldError,
  keepConfirmedIds,
  maxSourceNoteLength,
  parseApartmentId,
  validateKaptCode,
  registrationGate,
  toApartmentFieldErrors,
  toCreateApartmentBody,
  toFormValues,
  toManualApartmentBody,
  validators,
  type ApartmentFormValues,
  type DuplicateCheckState,
} from './apartmentForm';

const values: ApartmentFormValues = {
  ...EMPTY_FORM_VALUES,
  name: '  역삼미등록빌 ',
  address: ' 서울 강남구   역삼로  314 ',
  legalDongCode: '1168010100',
  districtName: '강남구',
  dongName: '역삼동',
  latitude: 37.5,
  longitude: 127.03,
  sourceNote: '현장 확인',
};

const suspected: DuplicateCheckResult = {
  verdict: 'DUPLICATE_SUSPECTED',
  candidates: [
    { apartmentId: 1201, name: 'A', address: null, source: 'KAPT', matchedBy: 'ROAD_ADDRESS' },
    { apartmentId: 1202, name: 'B', address: null, source: 'MANUAL', matchedBy: 'NAME' },
  ],
  kaptLoadFailures: [],
  matchingWarning: null,
};
const noCandidate: DuplicateCheckResult = {
  verdict: 'NO_CANDIDATE',
  candidates: [],
  kaptLoadFailures: [],
};
const loadFailed: DuplicateCheckResult = {
  verdict: 'KAPT_LOAD_FAILED',
  candidates: suspected.candidates,
  kaptLoadFailures: [
    { kaptCode: 'A1', kaptName: null, reasonCode: 'BASIC_INFO_NOT_FOUND', gapId: 9 },
  ],
};

describe('toManualApartmentBody / toCreateApartmentBody', () => {
  it('공백을 정리하고 비운 선택값은 null 로 보낸다(0·빈 문자열 아님)', () => {
    const body = toManualApartmentBody({
      ...values,
      householdCount: null,
      completionYearMonth: '  ',
      parkingSpaceCount: null,
    });
    expect(body).toMatchObject({
      name: '역삼미등록빌',
      address: '서울 강남구 역삼로 314',
      householdCount: null,
      completionYearMonth: null,
      parkingSpaceCount: null,
    });
    expect(toManualApartmentBody({ ...values, parkingSpaceCount: 0 }).parkingSpaceCount).toBe(0);
  });

  it('NO_CANDIDATE 면 confirmDistinct 키를 보내지 않는다', () => {
    const body = toCreateApartmentBody(values, noCandidate);
    expect('confirmDistinct' in body).toBe(false);
    expect('confirmedCandidateIds' in body).toBe(false);
  });

  it('DUPLICATE_SUSPECTED 면 현재 후보 id 전부를 싣는다', () => {
    expect(toCreateApartmentBody(values, suspected)).toMatchObject({
      confirmDistinct: true,
      confirmedCandidateIds: [1201, 1202],
    });
  });
});

describe('toFormValues', () => {
  it('상세 값 전체(확인 기록 줄 포함 sourceNote)를 폼에 싣고 null 은 빈 칸', () => {
    const detail = {
      id: 3382,
      complexCode: 'MANUAL-3382',
      name: '수동',
      address: '서울 강남구 역삼로 314',
      districtCode: '11680',
      districtName: '강남구',
      dongName: '역삼동',
      legalDongCode: '1168010100',
      latitude: 37.5,
      longitude: 127.03,
      householdCount: null,
      completionYearMonth: null,
      parkingSpaceCount: 10,
      source: 'MANUAL',
      sourceNote: `현장 확인${CONFIRMATION_PREFIX}1201,1202`,
      createdBy: 1,
      updatedBy: 1,
      createdAt: '',
      updatedAt: '',
      kaptLinkDecision: null,
      kaptAliases: [],
      matchingWarning: null,
    } satisfies AdminApartmentDetail;
    const form = toFormValues(detail);
    expect(form.sourceNote).toBe(detail.sourceNote);
    expect(form.householdCount).toBeNull();
    expect(form.completionYearMonth).toBe('');
    // 다시 본문으로: 세대수 null 과 sourceNote 전체가 그대로
    const body = toManualApartmentBody(form);
    expect(body.householdCount).toBeNull();
    expect(body.sourceNote).toBe(detail.sourceNote);
  });
});

describe('validators', () => {
  it('서버 규칙과 같은 값으로 막는다', () => {
    expect(validators.legalDongCode('116801010')).not.toBeNull();
    expect(validators.legalDongCode('1168010100')).toBeNull();
    expect(validators.latitude(32.9)).not.toBeNull();
    expect(validators.latitude(38.7)).toBeNull();
    expect(validators.longitude(131.95)).not.toBeNull();
    expect(validators.householdCount(0)).not.toBeNull();
    expect(validators.householdCount(null)).toBeNull();
    expect(validators.parkingSpaceCount(0)).toBeNull();
    expect(validators.completionYearMonth('2004-13')).not.toBeNull();
    expect(validators.completionYearMonth('2004-03')).toBeNull();
    expect(validators.completionYearMonth('')).toBeNull();
    expect(validators.name('가'.repeat(201))).not.toBeNull();
    expect(validators.regionName('시군구 이름')('')).not.toBeNull();
  });

  it('확인 기록 길이만큼 등록 근거 한도를 줄인다', () => {
    expect(CONFIRMATION_PREFIX.length).toBe(35);
    expect(confirmationLength([1201, 1202])).toBe(35 + 9);
    expect(maxSourceNoteLength([1201, 1202])).toBe(500 - 44);
    expect(validators.sourceNote('가'.repeat(460), 44)).toContain('줄여');
    expect(validators.sourceNote('가'.repeat(456), 44)).toBeNull();
    expect(validators.sourceNote('   ')).not.toBeNull();
  });
});

describe('duplicateCheckKey / registrationGate', () => {
  const key = duplicateCheckKey(values);
  const state = (result: DuplicateCheckResult): DuplicateCheckState => ({ key, result });

  it('공백만 다른 입력은 같은 키, 이름이 바뀌면 다른 키', () => {
    expect(duplicateCheckKey({ ...values, address: '서울 강남구 역삼로 314' })).toBe(key);
    expect(duplicateCheckKey({ ...values, name: '다른 이름' })).not.toBe(key);
  });

  it('확인 전·입력 변경 뒤에는 막는다', () => {
    expect(
      registrationGate({ check: null, currentKey: key, confirmedIds: [], coordinateValid: true }),
    ).toBe('NOT_CHECKED');
    expect(
      registrationGate({
        check: state(noCandidate),
        currentKey: duplicateCheckKey({ ...values, name: '바뀜' }),
        confirmedIds: [],
        coordinateValid: true,
      }),
    ).toBe('STALE');
  });

  it('NO_CANDIDATE 는 바로 가능, 좌표가 범위 밖이면 막는다', () => {
    expect(
      registrationGate({
        check: state(noCandidate),
        currentKey: key,
        confirmedIds: [],
        coordinateValid: true,
      }),
    ).toBe('READY');
    expect(
      registrationGate({
        check: state(noCandidate),
        currentKey: key,
        confirmedIds: [],
        coordinateValid: false,
      }),
    ).toBe('INVALID_COORDINATE');
  });

  it('DUPLICATE_SUSPECTED 는 후보 전부를 체크해야 가능', () => {
    expect(
      registrationGate({
        check: state(suspected),
        currentKey: key,
        confirmedIds: [1201],
        coordinateValid: true,
      }),
    ).toBe('NEEDS_CONFIRMATION');
    expect(
      registrationGate({
        check: state(suspected),
        currentKey: key,
        confirmedIds: new Set([1201, 1202]),
        coordinateValid: true,
      }),
    ).toBe('READY');
  });

  it('KAPT_LOAD_FAILED 는 후보를 다 체크해도 막는다', () => {
    expect(
      registrationGate({
        check: state(loadFailed),
        currentKey: key,
        confirmedIds: [1201, 1202],
        coordinateValid: true,
      }),
    ).toBe('KAPT_LOAD_FAILED');
  });

  it('후보가 늘면 기존 체크는 남기고 새 후보는 미체크', () => {
    const grown: DuplicateCheckResult = {
      ...suspected,
      candidates: [
        ...suspected.candidates.slice(1),
        { apartmentId: 1300, name: 'C', address: null, source: 'KAPT', matchedBy: 'NAME_PARTIAL' },
      ],
    };
    const kept = keepConfirmedIds(new Set([1201, 1202]), grown);
    expect([...kept]).toEqual([1202]);
    expect(
      registrationGate({
        check: state(grown),
        currentKey: key,
        confirmedIds: kept,
        coordinateValid: true,
      }),
    ).toBe('NEEDS_CONFIRMATION');
  });
});

describe('서버 오류 매핑', () => {
  it('400 field → 해당 칸', () => {
    const error = new ApiError(400, 'COMMON_INVALID_REQUEST', '입력값을 확인해 주세요.', {
      field: 'householdCount',
      reason: '세대수는 1 이상이어야 합니다.',
    });
    expect(toApartmentFieldErrors(error)).toEqual([
      { name: 'householdCount', errors: ['세대수는 1 이상이어야 합니다.'] },
    ]);
  });

  it('법정동 불일치는 법정동코드 칸 + 주소 검색 결과 코드 목록', () => {
    const error = new ApiError(400, 'APARTMENT_LEGAL_DONG_MISMATCH', 'x', {
      field: 'legalDongCode',
      reason: '주소 검색 결과의 법정동코드와 다릅니다.',
      geocodedLegalDongCodes: ['1168010300', '1168010400'],
    });
    expect(toApartmentFieldErrors(error)).toEqual([
      {
        name: 'legalDongCode',
        errors: [
          '주소 검색 결과의 법정동코드와 다릅니다.',
          '주소 검색 결과 법정동코드: 1168010300, 1168010400',
        ],
      },
    ]);
  });

  it('data 가 null 이면 칸 오류 없음(상단 경고)', () => {
    expect(toApartmentFieldErrors(new ApiError(400, 'COMMON_INVALID_REQUEST', 'x', null))).toEqual(
      [],
    );
  });

  it('등록 409 data → 판정 결과', () => {
    const error = new ApiError(409, 'APARTMENT_KAPT_LOAD_FAILED', 'x', {
      verdict: 'KAPT_LOAD_FAILED',
      candidates: [],
      kaptLoadFailures: loadFailed.kaptLoadFailures,
    });
    expect(duplicateResultFromConflict(error)).toEqual({
      verdict: 'KAPT_LOAD_FAILED',
      candidates: [],
      kaptLoadFailures: loadFailed.kaptLoadFailures,
      matchingWarning: null,
    });
    expect(
      duplicateResultFromConflict(new ApiError(409, 'ADMIN_APARTMENT_INGEST_RUNNING', 'x')),
    ).toBeNull();
  });
});

describe('parseApartmentId', () => {
  it('양의 정수만 받는다', () => {
    expect(parseApartmentId('3382')).toBe(3382);
    for (const bad of ['abc', '0', '-1', '1.5', '01', '', undefined, '99999999999999999'])
      expect(parseApartmentId(bad)).toBeNull();
  });
});

describe('validateKaptCode', () => {
  it('MANUAL- 접두·51자·특수문자는 막는다', () => {
    expect(validateKaptCode('A10027999')).toBeNull();
    expect(validateKaptCode('MANUAL-1')).not.toBeNull();
    expect(validateKaptCode('A'.repeat(51))).not.toBeNull();
    expect(validateKaptCode('A'.repeat(50))).toBeNull();
    expect(validateKaptCode('A1 2')).not.toBeNull();
    expect(validateKaptCode('')).not.toBeNull();
  });
});

describe('hasOptionalFieldError', () => {
  it('선택 항목(세대수·준공 연월·주차) 오류가 있을 때만 true', () => {
    expect(hasOptionalFieldError(['latitude'])).toBe(false);
    expect(hasOptionalFieldError(['name', 'parkingSpaceCount'])).toBe(true);
    expect(hasOptionalFieldError(['completionYearMonth'])).toBe(true);
    expect(hasOptionalFieldError([null, undefined])).toBe(false);
  });
});
