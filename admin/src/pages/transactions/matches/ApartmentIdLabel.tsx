import { useQuery } from '@tanstack/react-query';
import { Typography } from 'antd';
import { Link } from 'react-router-dom';

import { isNotFoundError } from '@/api/apiErrors';
import { apartmentKeys, getApartment } from '@/api/apartments';
import { BRAND } from '@/brand';

/**
 * 아파트 id → "이름 #id"(상세 링크). 미리보기·이력·후보 응답에 이름이 없어(R4) id 마다 상세를 부릅니다.
 * 404 면 "#id(없음)" — 병합·이관으로 지워졌을 수 있습니다. 실패·로딩 중에는 "#id" 만.
 */
export function ApartmentIdLabel({
  id,
  link = true,
  newTab = false,
}: {
  id: number | null | undefined;
  link?: boolean;
  newTab?: boolean;
}) {
  const enabled = typeof id === 'number' && id > 0;
  const query = useQuery({
    queryKey: apartmentKeys.detail(enabled ? id : 0),
    queryFn: () => getApartment(id as number),
    enabled,
    staleTime: 60_000,
  });
  if (!enabled) return <>—</>;
  if (isNotFoundError(query.error)) {
    return <Typography.Text style={{ color: BRAND.muted }}>#{id}(없음)</Typography.Text>;
  }
  const text = query.data ? `${query.data.name} #${id}` : `#${id}`;
  if (!link) return <>{text}</>;
  return (
    <Link
      to={`/apartments/${id}`}
      target={newTab ? '_blank' : undefined}
      rel={newTab ? 'noreferrer' : undefined}
    >
      {text}
    </Link>
  );
}
