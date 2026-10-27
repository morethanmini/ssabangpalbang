import { Tag } from 'antd';

import type { ApartmentSource } from '@/api/apartments';
import { BRAND } from '@/brand';

const SOURCE_STYLE: Record<ApartmentSource, { label: string; color: string; background: string }> =
  {
    KAPT: { label: 'K-apt', color: BRAND.primary, background: BRAND.softGreen },
    MANUAL: { label: '수동 등록', color: BRAND.info, background: BRAND.infoBackground },
  };

export const SOURCE_LABELS: Record<ApartmentSource, string> = {
  KAPT: SOURCE_STYLE.KAPT.label,
  MANUAL: SOURCE_STYLE.MANUAL.label,
};

/** 출처 태그: KAPT → "K-apt", MANUAL → "수동 등록" (색으로도 구분) */
export function ApartmentSourceTag({ source }: { source: ApartmentSource }) {
  const style = SOURCE_STYLE[source];
  return (
    <Tag
      variant="filled"
      style={{
        color: style.color,
        background: style.background,
        fontWeight: 600,
        marginInlineEnd: 0,
      }}
    >
      {style.label}
    </Tag>
  );
}
