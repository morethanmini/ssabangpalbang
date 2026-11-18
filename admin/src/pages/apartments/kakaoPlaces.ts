import type {
  KakaoAddressResult,
  KakaoNamespace,
  KakaoPlace,
  KakaoRegionResult,
} from '@/components/apartment/kakao/kakaoTypes';

import {
  legalDongFromRegions,
  pickLegalDong,
  placeAddress,
  type LegalDongPick,
} from './placeSearch';

/**
 * 카카오 SDK services 콜백을 Promise 로 감싼 얇은 함수(단위 테스트 대상 아님 — 조합하는 순수 함수는 placeSearch.ts).
 * 콜백이 오지 않는 경우를 대비해 호출마다 시간 제한을 둡니다.
 */
const CALL_TIMEOUT_MS = 10_000;
const PAGE_SIZE = 15;

/** 서울 경계 사각형(남서·북동). 검색 범위만 줄이고, 섞여 나오는 서울 밖 결과는 arrangePlaces 가 걸러 냅니다. */
const SEOUL_SW = { latitude: 37.4133, longitude: 126.7341 };
const SEOUL_NE = { latitude: 37.7151, longitude: 127.2693 };

export type PlaceSearchResult =
  { status: 'OK'; places: KakaoPlace[] } | { status: 'ZERO' } | { status: 'ERROR' };

function withTimeout<T>(run: (done: (value: T) => void) => void, fallback: T): Promise<T> {
  return new Promise<T>((resolve) => {
    let settled = false;
    const done = (value: T) => {
      if (settled) return;
      settled = true;
      window.clearTimeout(timer);
      resolve(value);
    };
    const timer = window.setTimeout(() => done(fallback), CALL_TIMEOUT_MS);
    try {
      run(done);
    } catch {
      done(fallback);
    }
  });
}

/** 장소 키워드 검색(첫 페이지 15건, 서울 경계 사각형 안) */
export function searchPlaces(kakao: KakaoNamespace, keyword: string): Promise<PlaceSearchResult> {
  const { maps } = kakao;
  const { Status } = maps.services;
  return withTimeout<PlaceSearchResult>(
    (done) => {
      const bounds = new maps.LatLngBounds(
        new maps.LatLng(SEOUL_SW.latitude, SEOUL_SW.longitude),
        new maps.LatLng(SEOUL_NE.latitude, SEOUL_NE.longitude),
      );
      new maps.services.Places().keywordSearch(
        keyword,
        (data, status) => {
          if (status === Status.OK) done({ status: 'OK', places: Array.isArray(data) ? data : [] });
          else if (status === Status.ZERO_RESULT) done({ status: 'ZERO' });
          else done({ status: 'ERROR' });
        },
        { bounds, size: PAGE_SIZE },
      );
    },
    { status: 'ERROR' },
  );
}

function addressSearch(kakao: KakaoNamespace, address: string): Promise<KakaoAddressResult[]> {
  const { services } = kakao.maps;
  return withTimeout<KakaoAddressResult[]>((done) => {
    new services.Geocoder().addressSearch(address, (result, status) =>
      done(status === services.Status.OK && Array.isArray(result) ? result : []),
    );
  }, []);
}

function coord2RegionCode(
  kakao: KakaoNamespace,
  longitude: number,
  latitude: number,
): Promise<KakaoRegionResult[]> {
  const { services } = kakao.maps;
  return withTimeout<KakaoRegionResult[]>((done) => {
    new services.Geocoder().coord2RegionCode(longitude, latitude, (result, status) =>
      done(status === services.Status.OK && Array.isArray(result) ? result : []),
    );
  }, []);
}

/**
 * 장소 → 법정동. 등록할 주소(도로명 우선) 문자열로 addressSearch 한 결과의 b_code 를 씁니다
 * (서버가 등록 때 같은 주소를 카카오 주소 검색으로 다시 찾아 b_code 를 비교하므로 출처를 맞춤).
 * 못 찾으면 장소 좌표의 coord2RegionCode 법정동(B), 그것도 없으면 null.
 */
export async function resolveLegalDong(
  kakao: KakaoNamespace,
  place: KakaoPlace,
): Promise<LegalDongPick | null> {
  const address = placeAddress(place);
  if (address) {
    const picked = pickLegalDong(await addressSearch(kakao, address), place);
    if (picked) return picked;
  }
  const longitude = Number(place.x);
  const latitude = Number(place.y);
  if (!place.x || !place.y || !Number.isFinite(longitude) || !Number.isFinite(latitude))
    return null;
  return legalDongFromRegions(await coord2RegionCode(kakao, longitude, latitude));
}
