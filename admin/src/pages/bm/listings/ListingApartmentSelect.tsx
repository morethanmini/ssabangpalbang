import { useQuery } from '@tanstack/react-query';
import { Select } from 'antd';
import { useEffect, useState } from 'react';

import { listingKeys, searchListingApartments, type ListingApartmentOption } from '@/api/listings';

const DEBOUNCE_MS = 300;

/** 매물에 연결할 서울 단지 검색. BM 권한으로 쓰며, 기본값은 Form.Item 이 넘깁니다. */
export function ListingApartmentSelect({
  id,
  value,
  onChange,
  currentLabel,
}: {
  id?: string;
  value?: number | null;
  onChange?: (id: number | null) => void;
  /** 수정 때 지금 연결된 단지 이름(검색 결과에 없어도 번호 대신 보여 줍니다) */
  currentLabel?: string;
}) {
  const [input, setInput] = useState('');
  const [keyword, setKeyword] = useState('');
  const [picked, setPicked] = useState<ListingApartmentOption | null>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => setKeyword(input.trim()), DEBOUNCE_MS);
    return () => window.clearTimeout(timer);
  }, [input]);

  const { data, isFetching, isError } = useQuery({
    queryKey: listingKeys.apartments(keyword),
    queryFn: () => searchListingApartments(keyword),
    enabled: keyword.length > 0,
  });

  const options = (data ?? []).map((item) => ({
    value: item.id,
    label: [item.name, item.districtName, item.address].filter(Boolean).join(' · '),
    item,
  }));
  if (picked && !options.some((option) => option.value === picked.id)) {
    options.unshift({ value: picked.id, label: picked.name, item: picked });
  }

  return (
    <Select<number>
      id={id}
      value={value ?? undefined}
      placeholder="단지명·주소로 검색"
      allowClear
      loading={isFetching}
      showSearch={{ onSearch: setInput, filterOption: false, searchValue: input }}
      options={options}
      labelRender={(props) => props.label ?? currentLabel ?? `#${String(props.value)}`}
      notFoundContent={
        isError
          ? '단지를 찾지 못했어요. 잠시 후 다시 시도해 주세요.'
          : keyword
            ? '검색 결과가 없어요.'
            : '단지명이나 주소를 입력해 주세요.'
      }
      onChange={(next, option) => {
        setPicked(
          Array.isArray(option)
            ? null
            : ((option as { item?: ListingApartmentOption })?.item ?? null),
        );
        onChange?.(next ?? null);
      }}
    />
  );
}
