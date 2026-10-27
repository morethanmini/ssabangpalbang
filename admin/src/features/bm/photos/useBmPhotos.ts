import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { ApiError } from '@/api/client';
import { bmPhotoApi } from './api';
import {
  addReadyPhoto,
  buildReplaceRequest,
  createPhotoDraft,
  hasDraftChanges,
  MAX_BYTES,
  MAX_PHOTOS,
  type PhotoDraft,
} from './photoDraft';
import { PhotoEditorScope } from './photoScope';
import type { BmPhotoApi, PhotoSet, TargetRef } from './types';

type Job = {
  id: string;
  file: File;
  progress: number;
  status: 'queued' | 'uploading' | 'verifying' | 'failed' | 'cancelled' | 'ready';
  error?: string;
  assetId?: string;
  prepareId: string;
  completeId: string;
  controller?: AbortController;
};
const active = (job: Job) => ['queued', 'uploading', 'verifying'].includes(job.status);
export const photoQueryKey = (target: TargetRef) =>
  ['admin', 'bm', 'photos', target.resource, target.id] as const;
export function photoError(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 409)
      return '다른 변경이 있거나 사진이 만료됐어요. 현재 편집 내용은 유지됩니다. 서버 사진을 다시 불러와 확인해 주세요.';
    if (error.status === 401) return '세션이 만료됐어요. 다시 로그인해 주세요.';
    if (error.status === 403) return '사진 관리 권한을 확인해 주세요.';
    if (error.status === 503) return '사진 저장소가 준비되지 않았거나 일시적으로 연결할 수 없어요.';
  }
  return error instanceof Error && !('status' in error)
    ? error.message
    : '사진을 처리하지 못했어요. 다시 시도해 주세요.';
}
/** The parent keys this hook by target; a lifetime guard additionally rejects late asynchronous callbacks. */
export function useBmPhotos(
  target: TargetRef,
  onApplied: (result: PhotoSet) => void,
  api: BmPhotoApi = bmPhotoApi,
) {
  const client = useQueryClient(),
    scope = useRef(new PhotoEditorScope()).current;
  const query = useQuery({
    queryKey: photoQueryKey(target),
    queryFn: ({ signal }) => api.load(target, signal),
    retry: false,
    refetchOnWindowFocus: false,
    staleTime: Infinity,
  });
  const [draft, setDraft] = useState<PhotoDraft | null>(() =>
    query.data ? createPhotoDraft(query.data) : null,
  );
  const draftRef = useRef(draft);
  draftRef.current = draft;
  const jobs = useRef<Job[]>([]),
    [rows, setRows] = useState<Job[]>([]),
    pumping = useRef(false);
  const [saving, setSaving] = useState(false),
    [error, setError] = useState<string | null>(null),
    [notice, setNotice] = useState<string | null>(null);
  const applyAttempt = useRef<{ signature: string; id: string } | null>(null);
  useEffect(() => {
    scope.enter(`${target.resource}:${target.id}`);
    return () => {
      scope.close();
      for (const job of jobs.current) job.controller?.abort();
    };
  }, [scope, target.resource, target.id]);
  useEffect(() => {
    if (query.data && !draftRef.current) {
      const next = createPhotoDraft(query.data);
      draftRef.current = next;
      setDraft(next);
    }
  }, [query.data]);
  const sync = () => setRows(jobs.current.map((job) => ({ ...job })));
  function edit(change: (draft: PhotoDraft) => PhotoDraft) {
    if (!draftRef.current || saving) return;
    try {
      const next = change(draftRef.current);
      draftRef.current = next;
      setDraft(next);
      setError(null);
      setNotice(null);
    } catch (e) {
      setError(photoError(e));
    }
  }
  async function pump() {
    if (pumping.current) return;
    pumping.current = true;
    try {
      for (const job of jobs.current) {
        if (job.status !== 'queued') continue;
        const lease = scope.begin(),
          controller = new AbortController();
        if (lease.signal.aborted) {
          lease.finish();
          break;
        }
        job.controller = controller;
        const abort = () => controller.abort();
        lease.signal.addEventListener('abort', abort, { once: true });
        const accept = (callback: () => void) =>
          !controller.signal.aborted && lease.accept(callback);
        try {
          accept(() => {
            job.status = 'uploading';
            job.error = undefined;
            sync();
          });
          const prepared = await api.prepare(
            target,
            {
              clientRequestId: job.prepareId,
              originalName: job.file.name,
              contentType: job.file.type as 'image/jpeg' | 'image/png',
              sizeBytes: job.file.size,
            },
            controller.signal,
          );
          job.assetId = prepared.assetId;
          if (controller.signal.aborted || lease.signal.aborted) continue;
          await api.put(prepared, job.file, {
            signal: controller.signal,
            onProgress: (progress) =>
              accept(() => {
                job.progress = progress;
                sync();
              }),
          });
          accept(() => {
            job.status = 'verifying';
            sync();
          });
          const ready = await api.complete(
            target,
            prepared.assetId,
            job.completeId,
            controller.signal,
          );
          accept(() => {
            edit((d) => addReadyPhoto(d, ready));
            job.status = 'ready';
            sync();
          });
        } catch (e) {
          accept(() => {
            job.status = 'failed';
            job.error = photoError(e);
            sync();
          });
        } finally {
          lease.signal.removeEventListener('abort', abort);
          lease.finish();
        }
      }
    } finally {
      pumping.current = false;
    }
  }
  function upload(files: File[]) {
    if (!draftRef.current || saving) return;
    const occupied = draftRef.current.items.length + jobs.current.filter(active).length;
    if (occupied + files.length > MAX_PHOTOS) {
      setError('광고당 사진은 최대 20장까지 등록할 수 있어요.');
      return;
    }
    for (const file of files) {
      if (
        !['image/jpeg', 'image/png'].includes(file.type) ||
        file.size < 1 ||
        file.size > MAX_BYTES
      ) {
        setError('JPEG·PNG 파일을 10MiB 이하로 선택해 주세요.');
        continue;
      }
      jobs.current.push({
        id: crypto.randomUUID(),
        file,
        progress: 0,
        status: 'queued',
        prepareId: crypto.randomUUID(),
        completeId: crypto.randomUUID(),
      });
    }
    sync();
    void pump();
  }
  function retry(id: string) {
    const job = jobs.current.find((x) => x.id === id);
    if (!job || job.status !== 'failed' || saving) return;
    if ((draftRef.current?.items.length ?? 20) + jobs.current.filter(active).length >= MAX_PHOTOS) {
      setError('사진 수를 확인해 주세요.');
      return;
    }
    job.status = 'queued';
    job.progress = 0;
    sync();
    void pump();
  }
  async function cancel(id: string) {
    const job = jobs.current.find((x) => x.id === id);
    if (!job || job.status === 'ready') return;
    job.controller?.abort();
    job.status = 'cancelled';
    sync();
    if (job.assetId) {
      const lease = scope.begin();
      try {
        await api.cancel(target, job.assetId, lease.signal);
      } catch (e) {
        lease.accept(() => setError(photoError(e)));
      } finally {
        lease.finish();
      }
    }
  }
  async function apply(reason: string) {
    if (!draftRef.current || saving || jobs.current.some(active)) return;
    const lease = scope.begin();
    try {
      const signature = JSON.stringify([draftRef.current, reason]);
      const attempt =
        applyAttempt.current?.signature === signature
          ? applyAttempt.current
          : { signature, id: crypto.randomUUID() };
      applyAttempt.current = attempt;
      const body = buildReplaceRequest(draftRef.current, attempt.id, reason);
      setSaving(true);
      setError(null);
      const result = await api.replace(target, body, lease.signal);
      lease.accept(() => {
        const next = createPhotoDraft(result);
        draftRef.current = next;
        setDraft(next);
        client.setQueryData(photoQueryKey(target), result);
        jobs.current = [];
        sync();
        applyAttempt.current = null;
        setNotice('사진 적용 완료 · 기존 승인이 해제되어 재검수가 필요해요.');
        onApplied(result);
      });
    } catch (e) {
      lease.accept(() => setError(photoError(e)));
    } finally {
      lease.accept(() => setSaving(false));
      lease.finish();
    }
  }
  async function reload() {
    if (saving || jobs.current.some(active)) return;
    const lease = scope.begin();
    try {
      const result = await api.load(target, lease.signal);
      lease.accept(() => {
        const next = createPhotoDraft(result);
        draftRef.current = next;
        setDraft(next);
        client.setQueryData(photoQueryKey(target), result);
        jobs.current = [];
        sync();
        setError(null);
        setNotice(null);
      });
    } catch (e) {
      lease.accept(() => setError(photoError(e)));
    } finally {
      lease.finish();
    }
  }
  function discard() {
    if (!draftRef.current || saving || jobs.current.some(active)) return;
    const next = createPhotoDraft(draftRef.current.base);
    draftRef.current = next;
    setDraft(next);
    jobs.current = [];
    sync();
    setError(null);
    setNotice(null);
  }
  return {
    draft,
    rows,
    saving,
    error: error ?? (query.error ? photoError(query.error) : null),
    notice,
    loading: query.isPending,
    edit,
    upload,
    retry,
    cancel,
    apply,
    reload,
    discard,
    busy: rows.some(active),
    changed: !!draft && hasDraftChanges(draft),
  };
}
