import type { AdScreenContext, SponsoredContent } from './adModel';

export type PartnerInquiryKind = 'MOVING' | 'INTERIOR';
export const SEOUL_DISTRICTS = [
  ['11110', '종로구'],
  ['11140', '중구'],
  ['11170', '용산구'],
  ['11200', '성동구'],
  ['11215', '광진구'],
  ['11230', '동대문구'],
  ['11260', '중랑구'],
  ['11290', '성북구'],
  ['11305', '강북구'],
  ['11320', '도봉구'],
  ['11350', '노원구'],
  ['11380', '은평구'],
  ['11410', '서대문구'],
  ['11440', '마포구'],
  ['11470', '양천구'],
  ['11500', '강서구'],
  ['11530', '구로구'],
  ['11545', '금천구'],
  ['11560', '영등포구'],
  ['11590', '동작구'],
  ['11620', '관악구'],
  ['11650', '서초구'],
  ['11680', '강남구'],
  ['11710', '송파구'],
  ['11740', '강동구'],
] as const;
export const isSeoulDistrict = (v: unknown): v is string =>
  typeof v === 'string' && SEOUL_DISTRICTS.some(([code]) => code === v);
export type PartnerFields = {
  desiredDistrict: string;
  desiredDate: string;
  housingAreaSqm: string;
  requestNote: string;
};
export type PartnerFieldErrors = Partial<Record<keyof PartnerFields, string>>;
export function validatePartnerFields(
  fields: PartnerFields,
  allowed: readonly string[],
  now: number,
): PartnerFieldErrors {
  const errors: PartnerFieldErrors = {};
  if (!isSeoulDistrict(fields.desiredDistrict) || !allowed.includes(fields.desiredDistrict))
    errors.desiredDistrict = '업체가 상담 가능한 자치구를 선택해 주세요.';
  const date = fields.desiredDate.trim();
  if (date) {
    const parsed = Date.parse(`${date}T00:00:00Z`);
    const today = new Date(now + 9 * 3600_000).toISOString().slice(0, 10);
    if (
      !/^\d{4}-\d{2}-\d{2}$/.test(date) ||
      !Number.isFinite(parsed) ||
      new Date(parsed).toISOString().slice(0, 10) !== date ||
      date < today
    )
      errors.desiredDate = '오늘 이후의 올바른 날짜를 선택해 주세요.';
  }
  const area = fields.housingAreaSqm.trim();
  if (area && (!/^\d{1,4}(?:\.\d{1,2})?$/.test(area) || Number(area) <= 0 || Number(area) > 1000))
    errors.housingAreaSqm = '면적은 0 초과 1,000㎡ 이하, 소수 둘째 자리까지 입력해 주세요.';
  if (
    fields.requestNote.length > 500 ||
    /[\u0000-\u0009\u000B\u000C\u000E-\u001F\u007F-\u009F]/u.test(fields.requestNote)
  )
    errors.requestNote = '요청 사항은 줄바꿈을 포함해 500자 이내로 입력해 주세요.';
  return errors;
}
/** This is navigation context, never an authority for the recipient business. */
export function partnerInquiryTarget(
  ad: Pick<SponsoredContent, 'category' | 'serviceType' | 'partnerProfileId'>,
  context: Pick<AdScreenContext, 'placement' | 'districtCode'>,
) {
  if (
    ad.category !== 'SERVICE' ||
    context.placement !== 'detail' ||
    !Number.isSafeInteger(ad.partnerProfileId) ||
    (ad.partnerProfileId ?? 0) <= 0 ||
    !['MOVING_PARTNER', 'INTERIOR_PARTNER'].includes(ad.serviceType ?? '')
  )
    return null;
  return {
    profileId: ad.partnerProfileId!,
    kind: (ad.serviceType === 'MOVING_PARTNER' ? 'MOVING' : 'INTERIOR') as PartnerInquiryKind,
    initialDistrict: isSeoulDistrict(context.districtCode) ? context.districtCode : '',
  };
}
