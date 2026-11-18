import { EnvironmentOutlined, LoadingOutlined, SearchOutlined } from '@ant-design/icons';
import { useQueries } from '@tanstack/react-query';
import { Alert, Button, Card, Col, Empty, Flex, Input, Row, Skeleton, Tag, Typography } from 'antd';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';

import {
  apartmentKeys,
  searchApartments,
  type AdminApartmentListItem,
  type ApartmentSearchParams,
} from '@/api/apartments';
import { BRAND } from '@/brand';
import type { KakaoNamespace, KakaoPlace } from '@/components/apartment/kakao/kakaoTypes';

import { PLACE_SEARCH_COPY } from './copy';
import { searchPlaces } from './kakaoPlaces';
import { KakaoPlaceMap } from './KakaoPlaceMap';
import {
  SEARCH_KEYWORD_MAX,
  arrangePlaces,
  placeAddress,
  registeredLookupFor,
  registeredMatches,
  type ArrangedPlace,
} from './placeSearch';

const MAP_HEIGHT = 420;
const REGISTERED_LOOKUP_SIZE = 5;
const REGISTERED_SHOWN = 2;

type SearchState =
  | { status: 'idle' }
  | { status: 'loading'; keyword: string }
  | { status: 'ok'; keyword: string; places: ArrangedPlace[] }
  | { status: 'zero'; keyword: string }
  | { status: 'error'; keyword: string };

function lookupParams(keyword: string): ApartmentSearchParams {
  return { keyword, page: 0, size: REGISTERED_LOOKUP_SIZE };
}

/**
 * 등록 화면 맨 위 "지도에서 단지 찾기": 검색창 → 왼쪽 결과 목록 + 오른쪽 카카오 지도.
 * 결과(또는 마커)를 누르면 onSelect 로 넘기고, 자동 선택은 하지 않습니다. initialKeyword 가 있으면 준비 직후 1번만 자동 검색합니다.
 * "이미 등록됨"은 결과마다 목록 API 를 시도 뗀 도로명 주소로 불러 화면에서 비교한 참고 표시이고(실패하면 표시 없음),
 * 최종 판단은 고른 장소의 서버 중복 확인입니다.
 */
export function PlaceSearchPanel({
  kakao,
  initialKeyword,
  selectedPlaceId,
  selectingPlaceId,
  focusSeq,
  latitude,
  longitude,
  onSelect,
  onPinMove,
  onUseExisting,
  disabled,
}: {
  kakao: KakaoNamespace;
  initialKeyword: string | null;
  selectedPlaceId: string | null;
  /** 법정동을 찾는 중인 결과(행 로딩 표시) */
  selectingPlaceId: string | null;
  focusSeq: number;
  latitude: number | null | undefined;
  longitude: number | null | undefined;
  onSelect: (place: KakaoPlace) => void;
  onPinMove: (latitude: number, longitude: number) => void;
  onUseExisting: (apartmentId: number) => void;
  disabled?: boolean;
}) {
  const [input, setInput] = useState(initialKeyword ?? '');
  const [search, setSearch] = useState<SearchState>({ status: 'idle' });
  const searchSeq = useRef(0);
  const mounted = useRef(false);
  const autoSearched = useRef(false);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  const runSearch = useCallback(
    async (raw: string) => {
      const keyword = raw.trim().replace(/\s+/g, ' ').slice(0, SEARCH_KEYWORD_MAX);
      if (!keyword) return;
      const seq = ++searchSeq.current;
      setSearch({ status: 'loading', keyword });
      const result = await searchPlaces(kakao, keyword);
      if (!mounted.current || seq !== searchSeq.current) return;
      if (result.status === 'OK')
        setSearch({ status: 'ok', keyword, places: arrangePlaces(result.places) });
      else if (result.status === 'ZERO') setSearch({ status: 'zero', keyword });
      else setSearch({ status: 'error', keyword });
    },
    [kakao],
  );

  // prefill 진입: 준비 직후 1번(StrictMode 재실행에도 1번)
  useEffect(() => {
    if (autoSearched.current || !initialKeyword) return;
    autoSearched.current = true;
    void runSearch(initialKeyword);
  }, [initialKeyword, runSearch]);

  const places = useMemo(() => (search.status === 'ok' ? search.places : []), [search]);

  const lookupKeywords = useMemo(() => {
    const keywords = new Set<string>();
    for (const item of places) {
      const keyword = registeredLookupFor(item);
      if (keyword) keywords.add(keyword);
    }
    return [...keywords];
  }, [places]);

  const lookups = useQueries({
    queries: lookupKeywords.map((keyword) => {
      const params = lookupParams(keyword);
      return {
        queryKey: apartmentKeys.list(params),
        queryFn: () => searchApartments(params),
        staleTime: 60_000,
      };
    }),
  });
  const lookupByKeyword = new Map<string, AdminApartmentListItem[]>();
  lookupKeywords.forEach((keyword, index) => {
    const content = lookups[index]?.data?.content;
    if (content) lookupByKeyword.set(keyword, content);
  });

  const origin = typeof window === 'undefined' ? '' : window.location.origin;

  return (
    <Card
      title={
        <Flex align="center" gap={8}>
          <EnvironmentOutlined style={{ color: BRAND.primary }} />
          {PLACE_SEARCH_COPY.title}
        </Flex>
      }
      extra={
        <Typography.Text style={{ color: BRAND.muted, fontSize: 12 }}>
          {PLACE_SEARCH_COPY.source}
        </Typography.Text>
      }
      variant="borderless"
      style={{ border: `1px solid ${BRAND.border}` }}
      styles={{ body: { display: 'flex', flexDirection: 'column', gap: 12 } }}
    >
      <Input.Search
        value={input}
        maxLength={SEARCH_KEYWORD_MAX}
        placeholder={PLACE_SEARCH_COPY.placeholder}
        enterButton={<Button icon={<SearchOutlined />}>검색</Button>}
        onChange={(event) => setInput(event.target.value)}
        onSearch={(value) => void runSearch(value)}
        loading={search.status === 'loading'}
        disabled={disabled}
        allowClear
      />
      <Typography.Text style={{ color: BRAND.muted, fontSize: 13 }}>
        {PLACE_SEARCH_COPY.idle}
      </Typography.Text>

      <Row gutter={[16, 16]}>
        <Col xs={24} md={10}>
          <div
            style={{
              height: MAP_HEIGHT,
              overflowY: 'auto',
              border: `1px solid ${BRAND.border}`,
              borderRadius: 12,
            }}
          >
            {search.status === 'idle' && (
              <Flex align="center" justify="center" style={{ height: '100%', padding: 16 }}>
                <Empty
                  image={Empty.PRESENTED_IMAGE_SIMPLE}
                  description="단지 이름으로 검색해 주세요"
                />
              </Flex>
            )}
            {search.status === 'loading' && (
              <div style={{ padding: 16 }}>
                <Skeleton active paragraph={{ rows: 6 }} />
              </div>
            )}
            {(search.status === 'zero' ||
              (search.status === 'ok' && search.places.length === 0)) && (
              <div style={{ padding: 12 }}>
                <Alert type="info" showIcon title={PLACE_SEARCH_COPY.empty} />
              </div>
            )}
            {search.status === 'error' && (
              <div style={{ padding: 12 }}>
                <Alert
                  type="warning"
                  showIcon
                  title={PLACE_SEARCH_COPY.searchFailed(origin)}
                  action={
                    <Button size="small" onClick={() => void runSearch(search.keyword)}>
                      다시 시도
                    </Button>
                  }
                />
              </div>
            )}
            {search.status === 'ok' &&
              search.places.map((item) => (
                <PlaceRow
                  key={item.place.id}
                  item={item}
                  selected={item.place.id === selectedPlaceId}
                  selecting={item.place.id === selectingPlaceId}
                  registered={(() => {
                    const keyword = registeredLookupFor(item);
                    const items = keyword ? lookupByKeyword.get(keyword) : undefined;
                    return items ? registeredMatches(item.place, items) : null;
                  })()}
                  onSelect={() => onSelect(item.place)}
                  onUseExisting={onUseExisting}
                  disabled={disabled}
                />
              ))}
          </div>
        </Col>
        <Col xs={24} md={14}>
          <KakaoPlaceMap
            kakao={kakao}
            places={places}
            selectedPlaceId={selectedPlaceId}
            focusSeq={focusSeq}
            latitude={latitude}
            longitude={longitude}
            onPinMove={disabled ? undefined : onPinMove}
            onPlaceClick={disabled ? undefined : onSelect}
            readOnly={disabled}
            height={MAP_HEIGHT}
          />
        </Col>
      </Row>
    </Card>
  );
}

function PlaceRow({
  item,
  selected,
  selecting,
  registered,
  onSelect,
  onUseExisting,
  disabled,
}: {
  item: ArrangedPlace;
  selected: boolean;
  selecting: boolean;
  registered: {
    sameName: AdminApartmentListItem[];
    sameAddressOnly: AdminApartmentListItem[];
  } | null;
  onSelect: () => void;
  onUseExisting: (apartmentId: number) => void;
  disabled?: boolean;
}) {
  const { place, kind, categoryLabel, selectable } = item;
  const clickable = selectable && !disabled;
  const matches = registered ? [...registered.sameName, ...registered.sameAddressOnly] : [];
  const shown = matches.slice(0, REGISTERED_SHOWN);
  const roadAddress = place.road_address_name?.trim();

  return (
    <div
      role={clickable ? 'button' : undefined}
      tabIndex={clickable ? 0 : undefined}
      aria-disabled={!clickable}
      aria-pressed={clickable ? selected : undefined}
      onClick={clickable ? onSelect : undefined}
      onKeyDown={
        clickable
          ? (event) => {
              if (event.target !== event.currentTarget) return;
              if (event.key === 'Enter' || event.key === ' ') {
                event.preventDefault();
                onSelect();
              }
            }
          : undefined
      }
      style={{
        padding: '10px 12px',
        borderBottom: `1px solid ${BRAND.divider}`,
        background: selected ? BRAND.softGreen : BRAND.surface,
        cursor: clickable ? 'pointer' : 'not-allowed',
        opacity: selectable ? 1 : 0.5,
      }}
    >
      <Flex vertical gap={4}>
        <Flex align="center" gap={6} wrap>
          {selecting && <LoadingOutlined style={{ color: BRAND.primary }} />}
          <Typography.Text strong>{place.place_name}</Typography.Text>
          {kind === 'APARTMENT' ? (
            <Tag
              style={{ color: BRAND.primary, background: BRAND.softGreen, borderColor: BRAND.mint }}
            >
              {categoryLabel}
            </Tag>
          ) : (
            <Tag style={{ color: BRAND.label, background: BRAND.softBackground }}>
              {categoryLabel}
            </Tag>
          )}
          {!selectable && (
            <Tag style={{ color: BRAND.muted, background: BRAND.softBackground }}>
              {PLACE_SEARCH_COPY.outsideSeoul}
            </Tag>
          )}
          {registered && registered.sameName.length > 0 && (
            <Tag style={{ color: BRAND.warning, background: BRAND.warningBackground }}>
              {PLACE_SEARCH_COPY.registered}
            </Tag>
          )}
          {registered &&
            registered.sameName.length === 0 &&
            registered.sameAddressOnly.length > 0 && (
              <Tag style={{ color: BRAND.info, background: BRAND.infoBackground }}>
                {PLACE_SEARCH_COPY.sameAddress}
              </Tag>
            )}
        </Flex>
        <Typography.Text style={{ color: BRAND.label, fontSize: 13 }}>
          {placeAddress(place)}
          {!roadAddress && place.address_name ? ' (지번)' : ''}
        </Typography.Text>
        <Flex align="center" gap={8} wrap>
          <a
            href={place.place_url}
            target="_blank"
            rel="noreferrer"
            onClick={(event) => event.stopPropagation()}
            style={{ fontSize: 12 }}
          >
            {PLACE_SEARCH_COPY.openKakao}
          </a>
          {shown.map((apartment) => (
            <Flex key={apartment.id} align="center" gap={4}>
              <Link
                to={`/apartments/${apartment.id}`}
                target="_blank"
                rel="noreferrer"
                onClick={(event) => event.stopPropagation()}
                style={{ fontSize: 12 }}
              >
                #{apartment.id} {apartment.name}
              </Link>
              <Button
                size="small"
                type="link"
                disabled={disabled}
                style={{ padding: 0, height: 'auto', fontSize: 12 }}
                onClick={(event) => {
                  event.stopPropagation();
                  onUseExisting(apartment.id);
                }}
              >
                이 단지 사용
              </Button>
            </Flex>
          ))}
          {matches.length > shown.length && (
            <Typography.Text style={{ color: BRAND.muted, fontSize: 12 }}>
              +{matches.length - shown.length}
            </Typography.Text>
          )}
        </Flex>
      </Flex>
    </div>
  );
}
