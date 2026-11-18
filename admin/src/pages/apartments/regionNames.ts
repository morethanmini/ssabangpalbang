import type { GeocodeCandidate } from '@/api/apartments';
import { findSeoulDistrictName } from '@/constants/seoulDistricts';

/**
 * 주소 검색 후보 → 시군구·법정동 이름 추정(주소 검색 응답에 이름 필드가 없음, 다른 레이어 요청 R3).
 * - 시군구: 법정동코드 앞 5자리 → 서울 구 표. 없으면 지번(없으면 도로명) 주소에서 시·도 다음 `시|군|구` 토큰
 * - 법정동: 지번 주소에서 시군구 다음 `동|가|리` 로 끝나는 첫 토큰
 * 추정값이라 관리자가 고칠 수 있게 폼에 미리 채우기만 합니다.
 */
const DISTRICT_TOKEN = /^[가-힣]+(시|군|구)$/;
const DONG_TOKEN = /^[가-힣0-9·.]+(동|가|리)$/;

function tokens(address: string | null | undefined): string[] {
  return (address ?? '').trim().split(/\s+/).filter(Boolean);
}

function districtFromAddress(
  address: string | null | undefined,
): { name: string; index: number } | null {
  const parts = tokens(address);
  // 첫 토큰은 시·도("서울", "서울특별시"). 그 뒤 시|군|구 중 마지막 연속 토큰(예: "성남시 분당구" → 분당구)
  let found: { name: string; index: number } | null = null;
  for (let index = 1; index < parts.length; index += 1) {
    if (DISTRICT_TOKEN.test(parts[index])) found = { name: parts[index], index };
    else if (found) break;
  }
  return found;
}

export function deriveRegionNames(
  candidate: Pick<GeocodeCandidate, 'legalDongCode' | 'jibunAddress' | 'roadAddress'>,
): {
  districtName: string | null;
  dongName: string | null;
} {
  const fromCode = findSeoulDistrictName(candidate.legalDongCode?.slice(0, 5));
  const jibunDistrict = districtFromAddress(candidate.jibunAddress);
  const districtName =
    fromCode ?? jibunDistrict?.name ?? districtFromAddress(candidate.roadAddress)?.name ?? null;

  let dongName: string | null = null;
  const parts = tokens(candidate.jibunAddress);
  const start = jibunDistrict ? jibunDistrict.index + 1 : 1;
  for (let index = start; index < parts.length; index += 1) {
    if (DONG_TOKEN.test(parts[index])) {
      dongName = parts[index];
      break;
    }
  }
  return { districtName, dongName };
}

/** 주소 칸에 채울 값: 도로명 우선(중복 확인의 도로명 키), 없으면 지번 */
export function pickCandidateAddress(
  candidate: Pick<GeocodeCandidate, 'roadAddress' | 'jibunAddress'>,
): string {
  return candidate.roadAddress?.trim() || candidate.jibunAddress?.trim() || '';
}
