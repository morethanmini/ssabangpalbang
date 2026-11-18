import { createElement } from 'react';
import { renderToString } from 'react-dom/server';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { describe, expect, it } from 'vitest';
import { BmPhotoManager } from './BmPhotoManager';
import type { PhotoSet, TargetRef } from './types';

describe('BM photo manager rendering', () => {
  const target: TargetRef = { resource: 'listings', id: 17 };
  function render(value: PhotoSet | null, selected: TargetRef | null = target) {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    if (value) client.setQueryData(['admin', 'bm', 'photos', 'listings', 17], value);
    const result = renderToString(
      createElement(
        QueryClientProvider,
        { client },
        createElement(BmPhotoManager, { target: selected, onApplied: () => {} }),
      ),
    );
    client.clear();
    return result;
  }
  it('does not offer upload before the parent draft has an ID', () => {
    const html = render(null, null);
    expect(html).toContain('광고 초안을 먼저 저장');
    expect(html).not.toContain('type="file"');
  });
  it('offers keyboard reorder, cover and evidence on saved photos without exposing storage fields', () => {
    const assetId = '11111111-1111-4111-8111-111111111111';
    const html = render({
      targetVersion: 3,
      detailsRevision: 2,
      photoRevision: 1,
      representativeAssetId: assetId,
      items: [
        {
          assetId,
          previewPath: '/api/v1/admin/bm/listings/17/photos/' + assetId + '/content',
          contentType: 'image/png',
          sizeBytes: 1024,
          width: 32,
          height: 16,
          rightsEvidence: '계약 업체 제공',
        },
      ],
    });
    expect(html).toContain('1번 사진 앞으로');
    expect(html).toContain('1번 사진 뒤로');
    expect(html).toContain('1번 사진 사용권 근거');
    expect(html).toContain('대표사진');
    expect(html).toContain('계약 업체 제공');
    expect(html).toContain('사진 적용');
    expect(html).not.toContain('signature=');
  });
  it('does not present an unchanged draft as already applied or ready to submit', () => {
    const html = render({
      targetVersion: 0,
      detailsRevision: 0,
      photoRevision: 0,
      representativeAssetId: null,
      items: [],
    });
    expect(html).toContain('등록된 사진이 없어요');
    expect(html).toMatch(/disabled=""[^>]*>.*?사진 적용/s);
    expect(html).toContain('적용 전');
  });
});
