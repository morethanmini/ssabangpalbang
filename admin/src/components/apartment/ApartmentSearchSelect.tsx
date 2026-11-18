import { useQuery } from '@tanstack/react-query';
import { Flex, Select, Typography } from 'antd';
import { useEffect, useMemo, useState } from 'react';

import {
  apartmentKeys,
  searchApartments,
  type AdminApartmentListItem,
  type ApartmentSearchParams,
  type ApartmentSource,
} from '@/api/apartments';
import { describeQueryError } from '@/api/apiErrors';
import { BRAND } from '@/brand';

import { ApartmentSourceTag } from './ApartmentSourceTag';

const DEBOUNCE_MS = 300;
const SIZE = 20;
/** 옵션 한 줄 높이(출처 태그 포함). visibleCount 로 목록 높이를 정할 때 씁니다 */
const OPTION_HEIGHT = 32;

export interface ApartmentSearchSelectProps {
  value: number | null | undefined;
  onChange: (id: number | null, item: AdminApartmentListItem | null) => void;
  source?: ApartmentSource;
  districtCode?: string | null;
  excludeIds?: readonly number[];
  placeholder?: string;
  disabled?: boolean;
  /** 드롭다운에 한 번에 보이는 결과 수(나머지는 스크롤). 없으면 antd 기본 높이 */
  visibleCount?: number;
}

function optionText(item: AdminApartmentListItem) {
  return `${item.name} · ${item.address ?? '주소 없음'} · #${item.id}`;
}

/**
 * 아파트 검색 선택(목록 API, 300ms 디바운스). 병합 대상·이관 대상·전환할 수동 단지 고르기 등에 씁니다.
 * 옵션은 "이름 · 주소 · #id" + 출처 태그. 고른 항목은 검색어가 바뀌어도 이름이 보이게 기억해 둡니다.
 */
export function ApartmentSearchSelect({
  value,
  onChange,
  source,
  districtCode,
  excludeIds = [],
  placeholder = '단지명·주소·단지코드로 검색',
  disabled,
  visibleCount,
}: ApartmentSearchSelectProps) {
  const [input, setInput] = useState('');
  const [keyword, setKeyword] = useState('');
  const [selected, setSelected] = useState<AdminApartmentListItem | null>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => setKeyword(input.trim().slice(0, 100)), DEBOUNCE_MS);
    return () => window.clearTimeout(timer);
  }, [input]);

  const params: ApartmentSearchParams = {
    keyword: keyword || undefined,
    source,
    districtCode: districtCode ?? undefined,
    page: 0,
    size: SIZE,
  };
  const { data, isFetching, error } = useQuery({
    queryKey: apartmentKeys.list(params),
    queryFn: () => searchApartments(params),
    enabled: !disabled,
  });

  const items = useMemo(() => {
    const list = (data?.content ?? []).filter((item) => !excludeIds.includes(item.id));
    if (selected && selected.id === value && !list.some((item) => item.id === selected.id))
      return [selected, ...list];
    return list;
  }, [data, excludeIds, selected, value]);

  const options = items.map((item) => ({
    value: item.id,
    label: optionText(item),
    item,
  }));

  return (
    <Select<number>
      style={{ width: '100%' }}
      value={value ?? undefined}
      placeholder={placeholder}
      disabled={disabled}
      allowClear
      loading={isFetching}
      listHeight={visibleCount ? visibleCount * OPTION_HEIGHT : undefined}
      listItemHeight={visibleCount ? OPTION_HEIGHT : undefined}
      showSearch={{ onSearch: setInput, filterOption: false, searchValue: input }}
      onChange={(id, option) => {
        const item = Array.isArray(option)
          ? null
          : ((option as { item?: AdminApartmentListItem })?.item ?? null);
        setSelected(item);
        onChange(id ?? null, item);
      }}
      notFoundContent={
        error ? (
          <Typography.Text style={{ color: BRAND.error }}>
            {describeQueryError(error)}
          </Typography.Text>
        ) : isFetching ? (
          '찾는 중…'
        ) : (
          '검색 결과가 없어요. 표기가 다를 수 있어요.'
        )
      }
      options={options}
      // 미리 정해진 id(주소 쿼리·후보 묶음)라 옵션에 없으면 "#id"로 보여 줌
      labelRender={(props) => props.label ?? `#${String(props.value)}`}
      optionRender={(option) => {
        const item = (option.data as { item: AdminApartmentListItem }).item;
        return (
          <Flex align="center" gap={8} style={{ minWidth: 0 }}>
            <ApartmentSourceTag source={item.source} />
            <Typography.Text ellipsis style={{ flex: 1 }}>
              {optionText(item)}
            </Typography.Text>
          </Flex>
        );
      }}
    />
  );
}
