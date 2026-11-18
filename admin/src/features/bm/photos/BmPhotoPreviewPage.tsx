import { useMemo, useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Flex, Select, Switch, Typography } from 'antd';
import { ApiError } from '@/api/client';
import { PageHeader } from '@/components/PageHeader';
import { BmPhotoManager } from './BmPhotoManager';
import type { BmPhotoApi, PhotoSet, TargetRef } from './types';

/** Imported by a DEV-only route. No production endpoint, login bypass or live advertisement data. */
function previewApi(options: { failNext: boolean; slow: boolean }): BmPhotoApi {
  const sets = new Map<string, PhotoSet>(),
    blobs = new Map<string, Blob>();
  let failConsumed = false;
  const key = (target: TargetRef) => `${target.resource}:${target.id}`;
  const empty = (): PhotoSet => ({
    targetVersion: 1,
    detailsRevision: 1,
    photoRevision: 0,
    representativeAssetId: null,
    items: [],
  });
  const wait = (signal?: AbortSignal) =>
    new Promise<void>((resolve, reject) => {
      const timer = setTimeout(
        () => {
          signal?.removeEventListener('abort', abort);
          resolve();
        },
        options.slow ? 1600 : 200,
      );
      const abort = () => {
        clearTimeout(timer);
        reject(new DOMException('Aborted', 'AbortError'));
      };
      if (signal?.aborted) abort();
      else signal?.addEventListener('abort', abort, { once: true });
    });
  return {
    async load(target, signal) {
      await wait(signal);
      return sets.get(key(target)) ?? empty();
    },
    async prepare(_, body, signal) {
      await wait(signal);
      if (options.failNext && !failConsumed) {
        failConsumed = true;
        throw new ApiError(503, null, '예시 실패');
      }
      return {
        assetId: body.clientRequestId,
        uploadUrl: 'https://example.invalid/development-only',
        method: 'PUT',
        requiredHeaders: { 'Content-Type': body.contentType },
        expiresAt: new Date(Date.now() + 300000).toISOString(),
      };
    },
    async put(upload, file, { signal, onProgress }) {
      onProgress?.(35);
      await wait(signal);
      onProgress?.(100);
      blobs.set(upload.assetId, file);
    },
    async complete(_, id, __, signal) {
      await wait(signal);
      const blob = blobs.get(id);
      if (!blob) throw new ApiError(404, null, '없음');
      return {
        assetId: id,
        state: 'READY',
        previewPath: '',
        contentType: blob.type as 'image/png' | 'image/jpeg',
        sizeBytes: blob.size,
        width: 800,
        height: 600,
      };
    },
    async cancel(_, id, signal) {
      await wait(signal);
      blobs.delete(id);
    },
    async replace(target, body, signal) {
      await wait(signal);
      const prior = sets.get(key(target)) ?? empty();
      if (
        prior.targetVersion !== body.expectedTargetVersion ||
        prior.photoRevision !== body.expectedPhotoRevision
      )
        throw new ApiError(409, null, '예시 충돌');
      const next: PhotoSet = {
        targetVersion: prior.targetVersion + 1,
        detailsRevision: prior.detailsRevision + 1,
        photoRevision: prior.photoRevision + 1,
        representativeAssetId: body.representativeAssetId,
        items: body.orderedItems.map((item) => ({
          assetId: item.assetId,
          rightsEvidence: item.rightsEvidence,
          previewPath: '',
          contentType: 'image/png',
          sizeBytes: blobs.get(item.assetId)?.size ?? 1,
          width: 800,
          height: 600,
        })),
      };
      sets.set(key(target), next);
      return next;
    },
    async preview(_, id, signal) {
      await wait(signal);
      const blob = blobs.get(id);
      if (!blob) throw new ApiError(404, null, '없음');
      return blob;
    },
  };
}
async function sampleFile(number: number): Promise<File> {
  const canvas = document.createElement('canvas');
  canvas.width = 800;
  canvas.height = 600;
  const ctx = canvas.getContext('2d')!;
  ctx.fillStyle = ['#e6f3ed', '#e9eff6', '#f6efe5'][number % 3];
  ctx.fillRect(0, 0, 800, 600);
  ctx.fillStyle = ['#a8ceba', '#b5c5d8', '#dfc9ad'][number % 3];
  ctx.fillRect(180, 120, 440, 390);
  ctx.fillStyle = '#fff';
  for (let y = 165; y < 460; y += 85)
    for (let x = 225; x < 580; x += 100) ctx.fillRect(x, y, 52, 48);
  ctx.fillStyle = '#214b3a';
  ctx.fillRect(355, 430, 90, 80);
  ctx.fillRect(0, 510, 800, 90);
  ctx.font = '24px sans-serif';
  ctx.fillStyle = '#fff';
  ctx.fillText(`SAMPLE ${number + 1} · illustrative fixture`, 24, 560);
  const blob = await new Promise<Blob>((resolve, reject) =>
    canvas.toBlob(
      (value) => (value ? resolve(value) : reject(new Error('예시 생성 실패'))),
      'image/png',
    ),
  );
  return new File([blob], `sample-${number + 1}.png`, { type: 'image/png' });
}
export default function BmPhotoPreviewPage() {
  const queryClient = useQueryClient();
  const [resource, setResource] = useState<TargetRef['resource']>('presale-campaigns'),
    [id, setId] = useState(1),
    [failNext, setFailNext] = useState(false),
    [slow, setSlow] = useState(false),
    [version, setVersion] = useState(1),
    [generation, setGeneration] = useState(0);
  const options = useRef({ failNext, slow });
  options.current.failNext = failNext;
  options.current.slow = slow;
  const api = useMemo(() => previewApi(options.current), [generation]);
  const target = { resource, id };
  // File input is exercised through the same production editor, including its queue and READY gate.
  async function addSamples() {
    const files = await Promise.all([sampleFile(0), sampleFile(1), sampleFile(2)]);
    const input = document.querySelector<HTMLInputElement>('.bm-photo-manager input[type=file]');
    if (!input) return;
    const transfer = new DataTransfer();
    files.forEach((file) => transfer.items.add(file));
    input.files = transfer.files;
    input.dispatchEvent(new Event('change', { bubbles: true }));
  }
  return (
    <Flex vertical gap={20}>
      <PageHeader title="광고 사진 관리" />
      <Alert
        type="warning"
        showIcon
        title="개발 미리보기 · 예시 데이터"
        description="실제 업체·광고·저장소와 연결되지 않아요. 이미지 예시는 직접 그린 테스트용 도형입니다. 새로고침하면 초기화됩니다."
      />
      <Flex gap={12} align="center" wrap>
        <Select
          aria-label="예시 광고 종류"
          value={resource}
          onChange={(value) => {
            setResource(value);
            setVersion(1);
          }}
          options={[
            { value: 'presale-campaigns', label: '분양 광고' },
            { value: 'partners', label: '이사·인테리어 제휴' },
            { value: 'listings', label: '중개 매물' },
          ]}
        />
        <Select
          aria-label="예시 광고 대상"
          value={id}
          onChange={(value) => {
            setId(value);
            setVersion(1);
          }}
          options={[
            { value: 1, label: '광고 A' },
            { value: 2, label: '광고 B' },
          ]}
        />
        <Typography.Text type="secondary">부모 폼 version: {version}</Typography.Text>
        <Button onClick={() => void addSamples()}>예시 사진 3장 선택</Button>
      </Flex>
      <Flex gap={16} wrap>
        <span>
          <Switch checked={failNext} onChange={setFailNext} /> 첫 업로드 실패 예시
        </span>
        <span>
          <Switch checked={slow} onChange={setSlow} /> 지연 응답 예시
        </span>
        <Button
          size="small"
          onClick={() => {
            queryClient.removeQueries({ queryKey: ['admin', 'bm', 'photos'] });
            setGeneration((x) => x + 1);
            setVersion(1);
          }}
        >
          예시 초기화
        </Button>
      </Flex>
      <BmPhotoManager
        key={generation}
        target={target}
        api={api}
        onApplied={(result) => setVersion(result.targetVersion)}
      />
    </Flex>
  );
}
