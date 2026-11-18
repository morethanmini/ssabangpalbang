import type { AdminApartmentListItem } from '@/api/apartments';
import type {
  KakaoAddressResult,
  KakaoPlace,
  KakaoRegionResult,
} from '@/components/apartment/kakao/kakaoTypes';
import { findSeoulDistrictName } from '@/constants/seoulDistricts';

import { LIMITS, type ApartmentFormValues } from './apartmentForm';
import { deriveRegionNames } from './regionNames';
import type { ApartmentRegisterPrefill } from './registerLink';

/**
 * 등록 화면 카카오 장소 검색의 순수 로직(단위 테스트 대상). SDK 호출은 kakaoPlaces.ts, 화면은 PlaceSearchPanel.tsx.
 * 결과를 누르면 PLACE_OVERWRITE_FIELDS 8칸만 그 장소 값으로 덮어쓰고 선택 항목(세대수·준공 연월·주차)은 건드리지 않습니다.
 */
export type PlaceKind = 'APARTMENT' | 'RESIDENTIAL' | 'OTHER';

export interface ArrangedPlace {
  place: KakaoPlace;
  kind: PlaceKind;
  categoryLabel: string;
  seoul: boolean;
  selectable: boolean;
}

export interface LegalDongPick {
  code: string;
  districtName: string | null;
  dongName: string | null;
}

export const PLACE_OVERWRITE_FIELDS = [
  'name',
  'address',
  'legalDongCode',
  'districtName',
  'dongName',
  'latitude',
  'longitude',
  'sourceNote',
] as const satisfies readonly (keyof ApartmentFormValues)[];

export type PlaceOverwriteField = (typeof PLACE_OVERWRITE_FIELDS)[number];
export type PlaceFillValues = Pick<ApartmentFormValues, PlaceOverwriteField>;

export const SEARCH_KEYWORD_MAX = 100;

const LEGAL_DONG_CODE = /^[0-9]{10}$/;
const SEOUL_PREFIX = /^서울(특별시)?(\s|$)/;
const SIDO_TOKEN = /^(서울|서울특별시)$|(특별시|광역시|특별자치시|특별자치도|도)$/;
const RESIDENTIAL = /오피스텔|주상복합|빌라|연립|다세대|도시형생활주택/;

function collapse(value: string | null | undefined): string {
  return (value ?? '').trim().replace(/\s+/g, ' ');
}

function round7(value: number): number {
  return Math.round(value * 1e7) / 1e7;
}

function toCoordinate(value: string | null | undefined): number | null {
  if (!value || !value.trim()) return null;
  const number = Number(value);
  return Number.isFinite(number) ? round7(number) : null;
}

export function isSeoulAddress(address: string | null | undefined): boolean {
  return SEOUL_PREFIX.test((address ?? '').trim());
}

/** 카카오 분류('부동산 > 주거시설 > 아파트') → 정렬 무리·표시 이름 */
export function classifyPlace(categoryName: string): { kind: PlaceKind; label: string } {
  const pieces = (categoryName ?? '')
    .split('>')
    .map((piece) => piece.trim())
    .filter(Boolean);
  const last = pieces[pieces.length - 1];
  if (pieces.some((piece) => piece.includes('아파트')))
    return { kind: 'APARTMENT', label: '아파트' };
  if (pieces.some((piece) => piece.includes('주거시설') || RESIDENTIAL.test(piece)))
    return { kind: 'RESIDENTIAL', label: last ?? '주거시설' };
  return { kind: 'OTHER', label: last ?? '기타' };
}

const KIND_RANK: Record<PlaceKind, number> = { APARTMENT: 0, RESIDENTIAL: 1, OTHER: 2 };

/**
 * 서울 안 아파트 → 서울 안 주거시설 → 서울 안 그 밖 → 서울 밖(선택 불가) 순. 무리 안은 카카오 순서 그대로.
 * 서울 판정은 도로명 주소, 없으면 지번 주소.
 */
export function arrangePlaces(places: KakaoPlace[]): ArrangedPlace[] {
  return places
    .map((place, index) => {
      const { kind, label } = classifyPlace(place.category_name);
      const seoul = isSeoulAddress(place.road_address_name?.trim() || place.address_name);
      const arranged: ArrangedPlace = {
        place,
        kind,
        categoryLabel: label,
        seoul,
        selectable: seoul,
      };
      return { arranged, rank: seoul ? KIND_RANK[kind] : 3, index };
    })
    .sort((a, b) => a.rank - b.rank || a.index - b.index)
    .map(({ arranged }) => arranged);
}

/**
 * 225·227·목록에서 넘어온 prefill → 자동 검색어. 동 이름이 단지명에 없으면 앞에 붙여 정확도를 높입니다.
 * name 이 없으면 address, 둘 다 없으면 null(자동 검색 안 함).
 */
export function placeSearchKeyword(prefill: ApartmentRegisterPrefill): string | null {
  const name = collapse(prefill.name);
  const dongName = collapse(prefill.dongName);
  let keyword: string;
  if (name) keyword = dongName && !name.includes(dongName) ? `${dongName} ${name}` : name;
  else keyword = collapse(prefill.address);
  const limited = keyword.slice(0, SEARCH_KEYWORD_MAX).trim();
  return limited ? limited : null;
}

/** 폼 주소: 도로명 우선(중복 확인 도로명 키), 없으면 지번 */
export function placeAddress(
  place: Pick<KakaoPlace, 'road_address_name' | 'address_name'>,
): string {
  return (place.road_address_name ?? '').trim() || (place.address_name ?? '').trim();
}

/** `카카오맵: {이름} ({place_url})`. 500자를 넘으면 이름을 잘라 맞춥니다. */
export function buildPlaceSourceNote(place: Pick<KakaoPlace, 'place_name' | 'place_url'>): string {
  const prefix = '카카오맵: ';
  const suffix = ` (${place.place_url})`;
  const name = (place.place_name ?? '').trim();
  const room = Math.max(0, LIMITS.sourceNote - prefix.length - suffix.length);
  return `${prefix}${name.slice(0, room)}${suffix}`;
}

/**
 * addressSearch 결과 → 법정동(코드·시군구·법정동 이름). b_code 가 10자리인 결과 중 지번 주소가 장소 지번과 같은 것을 우선합니다.
 * 법정동 이름은 region_3depth_name(법정동)이고 region_3depth_h_name(행정동)은 쓰지 않습니다.
 */
export function pickLegalDong(
  results: KakaoAddressResult[],
  place: Pick<KakaoPlace, 'address_name'>,
): LegalDongPick | null {
  const usable = (results ?? []).filter(
    (result) => result.address && LEGAL_DONG_CODE.test(result.address.b_code ?? ''),
  );
  if (usable.length === 0) return null;
  const jibun = collapse(place.address_name);
  const chosen =
    usable.find((result) => collapse(result.address?.address_name) === jibun) ?? usable[0];
  const address = chosen.address!;
  return {
    code: address.b_code,
    districtName:
      findSeoulDistrictName(address.b_code.slice(0, 5)) ?? (address.region_2depth_name || null),
    dongName: address.region_3depth_name || null,
  };
}

/** coord2RegionCode 결과 중 법정동(region_type 'B')이고 코드가 10자리인 첫 항목 */
export function legalDongFromRegions(results: KakaoRegionResult[]): LegalDongPick | null {
  const region = (results ?? []).find(
    (item) => item.region_type === 'B' && LEGAL_DONG_CODE.test(item.code ?? ''),
  );
  if (!region) return null;
  return {
    code: region.code,
    districtName:
      findSeoulDistrictName(region.code.slice(0, 5)) ?? (region.region_2depth_name || null),
    dongName: region.region_3depth_name || null,
  };
}

/** 결과 클릭 때 덮어쓸 8칸 값. 얻지 못한 법정동은 이전 값을 남기지 않고 빈 값 */
export function placeFillValues(
  place: KakaoPlace,
  legalDong: LegalDongPick | null,
): PlaceFillValues {
  return {
    name: (place.place_name ?? '').trim().slice(0, LIMITS.name),
    address: placeAddress(place),
    legalDongCode: legalDong?.code ?? '',
    districtName:
      legalDong?.districtName ??
      deriveRegionNames({
        legalDongCode: null,
        jibunAddress: place.address_name,
        roadAddress: place.road_address_name,
      }).districtName ??
      '',
    dongName: legalDong?.dongName ?? '',
    latitude: toCoordinate(place.y),
    longitude: toCoordinate(place.x),
    sourceNote: buildPlaceSourceNote(place),
  };
}

/** 8칸만 바꾸고 나머지(선택 항목)는 그대로 */
export function applyPlaceFill(
  current: ApartmentFormValues,
  fill: PlaceFillValues,
): ApartmentFormValues {
  const next = { ...current };
  for (const field of PLACE_OVERWRITE_FIELDS)
    (next as Record<string, unknown>)[field] = fill[field];
  return next;
}

function stripSido(tokens: string[]): string[] {
  return tokens.length > 0 && SIDO_TOKEN.test(tokens[0]) ? tokens.slice(1) : tokens;
}

/** "이미 등록됨" 조회 검색어: 서울이고 도로명 주소가 있을 때 시도 토큰을 뗀 도로명 주소 */
export function registeredLookupKeyword(
  place: Pick<KakaoPlace, 'road_address_name'>,
): string | null {
  const road = collapse(place.road_address_name);
  if (!road || !isSeoulAddress(road)) return null;
  const rest = stripSido(road.split(' ')).join(' ');
  return rest ? rest : null;
}

/**
 * "이미 등록됨"·"같은 주소 단지 있음" 태그를 붙일 결과인가: 서울(선택 가능)이고 정렬 분류(classifyPlace)가 아파트·주거시설.
 * 같은 건물 주소를 쓰는 입출구·관리사무소·중개업소·의원 등 그 밖(OTHER) 결과는 등록 여부를 조회하지 않습니다.
 */
export function checksRegistered(item: Pick<ArrangedPlace, 'kind' | 'selectable'>): boolean {
  return item.selectable && item.kind !== 'OTHER';
}

/** 결과 행의 등록 여부 조회 검색어. 태그 대상이 아니면 null(조회·태그·기존 단지 링크 없음) */
export function registeredLookupFor(
  item: Pick<ArrangedPlace, 'place' | 'kind' | 'selectable'>,
): string | null {
  return checksRegistered(item) ? registeredLookupKeyword(item.place) : null;
}

/** 표시용 도로명 비교 키 `구|도로명|건물번호`. 도로명·번호가 없으면 null */
export function addressMatchKey(address: string | null | undefined): string | null {
  const tokens = stripSido(collapse(address).split(' ').filter(Boolean));
  const district = tokens.find((token) => /(구|군|시)$/.test(token)) ?? '';
  const roadIndex = tokens.findIndex((token) => /(로|길)$/.test(token));
  if (roadIndex < 0) return null;
  const number = tokens[roadIndex + 1];
  if (!number || !/^[0-9]+(-[0-9]+)?$/.test(number)) return null;
  return `${district}|${tokens[roadIndex]}|${number}`;
}

/** 표시용 이름 힌트 키(매처 키 아님): 괄호 안 글·괄호·공백·'아파트' 제거 후 소문자 */
export function hintNameKey(name: string): string {
  return (name ?? '')
    .replace(/\([^)]*\)/g, '')
    .replace(/[()[\]{}]/g, '')
    .replace(/\s+/g, '')
    .replace(/아파트/g, '')
    .toLowerCase();
}

export type RegisteredItem = Pick<AdminApartmentListItem, 'id' | 'name' | 'address'>;

/**
 * 장소 ↔ 목록 응답 항목 비교(참고 표시). 도로명 키가 같은 항목만 남기고, 이름 힌트까지 같으면 sameName.
 * 목록 API 는 부분 일치라 "311" 검색에 "3110" 이 섞이는 것을 여기서 걸러 냅니다.
 */
export function registeredMatches<T extends RegisteredItem>(
  place: Pick<KakaoPlace, 'place_name' | 'road_address_name'>,
  items: readonly T[],
): { sameName: T[]; sameAddressOnly: T[] } {
  const key = addressMatchKey(place.road_address_name);
  const sameName: T[] = [];
  const sameAddressOnly: T[] = [];
  if (!key) return { sameName, sameAddressOnly };
  const nameKey = hintNameKey(place.place_name);
  for (const item of items) {
    if (addressMatchKey(item.address) !== key) continue;
    if (hintNameKey(item.name) === nameKey) sameName.push(item);
    else sameAddressOnly.push(item);
  }
  return { sameName, sameAddressOnly };
}
