import {
  ArrowLeftOutlined,
  ArrowRightOutlined,
  DeleteOutlined,
  PictureOutlined,
  StarFilled,
  StarOutlined,
  UploadOutlined,
} from '@ant-design/icons';
import {
  Alert,
  Button,
  Empty,
  Flex,
  Input,
  Popconfirm,
  Progress,
  Spin,
  Tag,
  Typography,
  Upload,
} from 'antd';
import { useEffect, useRef, useState } from 'react';
import { BRAND } from '@/brand';
import { bmPhotoApi } from './api';
import { movePhoto, removePhoto, selectRepresentative, setPhotoEvidence } from './photoDraft';
import { PhotoEditorScope } from './photoScope';
import type { BmPhotoApi, PhotoSet, TargetRef } from './types';
import { useBmPhotos } from './useBmPhotos';
import './photos.css';

function PhotoThumbnail({
  target,
  id,
  number,
  api,
}: {
  target: TargetRef;
  id: string;
  number: number;
  api: BmPhotoApi;
}) {
  const [url, setUrl] = useState<string | null>(null),
    [failed, setFailed] = useState(false);
  const scope = useRef(new PhotoEditorScope()).current;
  useEffect(() => {
    scope.enter(`${target.resource}:${target.id}:${id}`);
    const lease = scope.begin();
    setUrl(null);
    setFailed(false);
    void api
      .preview(target, id, lease.signal)
      .then((blob) => {
        const next = lease.urlFor(blob);
        if (next) lease.accept(() => setUrl(next));
      })
      .catch(() => lease.accept(() => setFailed(true)))
      .finally(lease.finish);
    return () => scope.close();
  }, [target.resource, target.id, id, api, scope]);
  return (
    <div className="bm-photo-image">
      {url ? (
        <img
          src={url}
          alt={`${number}번 광고 사진`}
          onError={() => setFailed(true)}
          style={failed ? { display: 'none' } : undefined}
        />
      ) : null}
      {!url || failed ? (
        <Flex vertical align="center" gap={6}>
          <PictureOutlined style={{ fontSize: 28 }} />
          <span>{failed ? '사진을 불러올 수 없어요' : '미리보기 준비 중'}</span>
        </Flex>
      ) : null}
    </div>
  );
}
export interface BmPhotoManagerProps {
  target: TargetRef | null;
  onApplied: (result: PhotoSet) => void;
  api?: BmPhotoApi;
}
export function BmPhotoManager({ target, onApplied, api = bmPhotoApi }: BmPhotoManagerProps) {
  if (!target)
    return (
      <Alert
        type="info"
        showIcon
        title="광고 초안을 먼저 저장해 주세요"
        description="저장된 광고에만 사진을 연결할 수 있어요."
      />
    );
  return (
    <PhotoEditor
      key={`${target.resource}:${target.id}`}
      target={target}
      onApplied={onApplied}
      api={api}
    />
  );
}
function PhotoEditor({
  target,
  onApplied,
  api,
}: {
  target: TargetRef;
  onApplied: (result: PhotoSet) => void;
  api: BmPhotoApi;
}) {
  const state = useBmPhotos(target, onApplied, api),
    [reason, setReason] = useState('');
  if (state.loading && !state.draft)
    return (
      <div aria-busy="true">
        <Spin /> 사진을 불러오고 있어요.
      </div>
    );
  const disabled = state.saving || state.busy;
  return (
    <section className="bm-photo-manager" aria-label="광고 사진 관리">
      <Flex justify="space-between" align="start" gap={12} wrap>
        <div>
          <Typography.Title level={4} style={{ margin: '0 0 6px', color: BRAND.darkGreen }}>
            광고 사진 <span className="bm-photo-count">{state.draft?.items.length ?? 0} / 20</span>
          </Typography.Title>
          <Typography.Text type="secondary">
            대표사진은 카드에, 나머지 사진은 상세 갤러리에 표시돼요.
          </Typography.Text>
        </div>
        <Tag color={state.changed ? 'orange' : 'green'}>
          {state.changed ? '적용 전 변경사항' : '저장된 사진'}
        </Tag>
      </Flex>
      <Alert
        type="info"
        showIcon
        title="사진 적용 전까지 기존 광고 사진은 유지돼요"
        description="적용하면 기존 승인이 해제돼요. 사용권을 확인하고 다시 검수해 주세요."
      />
      {state.error ? (
        <Alert
          type="error"
          showIcon
          title={state.error}
          action={
            <Popconfirm
              title="편집 내용을 버리고 서버 사진을 불러올까요?"
              onConfirm={() => void state.reload()}
              okText="다시 불러오기"
              cancelText="유지"
            >
              <Button size="small" disabled={disabled}>
                서버 사진 불러오기
              </Button>
            </Popconfirm>
          }
        />
      ) : null}
      {state.notice ? <Alert type="success" showIcon title={state.notice} /> : null}
      <Upload.Dragger
        multiple
        accept="image/jpeg,image/png"
        disabled={!state.draft || state.saving}
        showUploadList={false}
        beforeUpload={(file, files) => {
          if (file.uid === files[0]?.uid) state.upload(files as File[]);
          return Upload.LIST_IGNORE;
        }}
        onDrop={(event) => event.preventDefault()}
      >
        <div style={{ padding: '8px 0' }}>
          <UploadOutlined style={{ fontSize: 28, color: BRAND.primary }} />
          <Typography.Paragraph style={{ margin: '10px 0 4px', fontWeight: 600 }}>
            클릭하거나 사진을 여기에 놓아 주세요
          </Typography.Paragraph>
          <Typography.Text type="secondary">
            JPEG · PNG / 장당 10MiB 이하 / 최대 20장
          </Typography.Text>
        </div>
      </Upload.Dragger>
      {state.rows
        .filter((row) => row.status !== 'ready')
        .map((row) => (
          <div className="bm-photo-upload-row" key={row.id}>
            <div style={{ minWidth: 0, flex: 1 }}>
              <Typography.Text ellipsis>{row.file.name}</Typography.Text>
              <Progress
                percent={row.progress}
                status={row.status === 'failed' ? 'exception' : undefined}
                size="small"
              />
              <Typography.Text type={row.status === 'failed' ? 'danger' : 'secondary'}>
                {row.error ??
                  {
                    queued: '업로드 대기',
                    uploading: '업로드 중',
                    verifying: '안전한 사진 검증 중',
                    cancelled: '취소됨',
                    failed: '업로드 실패',
                    ready: '완료',
                  }[row.status]}
              </Typography.Text>
            </div>
            {row.status === 'failed' ? (
              <Button size="small" onClick={() => state.retry(row.id)}>
                재시도
              </Button>
            ) : null}
            {row.status !== 'cancelled' ? (
              <Button size="small" onClick={() => void state.cancel(row.id)}>
                취소
              </Button>
            ) : null}
          </div>
        ))}
      {state.draft?.items.length ? (
        <div className="bm-photo-grid">
          {state.draft.items.map((photo, index) => (
            <article className="bm-photo-tile" key={photo.assetId}>
              <PhotoThumbnail target={target} id={photo.assetId} number={index + 1} api={api} />
              <div className="bm-photo-tile-body">
                <Flex justify="space-between" align="center" gap={6}>
                  <Typography.Text strong>사진 {index + 1}</Typography.Text>
                  <Button
                    size="small"
                    type={
                      photo.assetId === state.draft?.representativeAssetId ? 'primary' : 'default'
                    }
                    icon={
                      photo.assetId === state.draft?.representativeAssetId ? (
                        <StarFilled />
                      ) : (
                        <StarOutlined />
                      )
                    }
                    disabled={state.saving}
                    onClick={() => state.edit((d) => selectRepresentative(d, photo.assetId))}
                    aria-label={`${index + 1}번 사진 대표사진 선택`}
                  >
                    대표사진
                  </Button>
                </Flex>
                <label className="bm-photo-evidence">
                  사용권 근거
                  <Input
                    aria-label={`${index + 1}번 사진 사용권 근거`}
                    maxLength={500}
                    value={photo.rightsEvidence}
                    disabled={state.saving}
                    placeholder="예: 계약 업체 제공·사용 동의 확인"
                    onChange={(event) =>
                      state.edit((d) => setPhotoEvidence(d, photo.assetId, event.target.value))
                    }
                  />
                </label>
                <Flex gap={6} wrap>
                  <Button
                    size="small"
                    icon={<ArrowLeftOutlined />}
                    aria-label={`${index + 1}번 사진 앞으로`}
                    disabled={state.saving || index === 0}
                    onClick={() => state.edit((d) => movePhoto(d, photo.assetId, -1))}
                  />
                  <Button
                    size="small"
                    icon={<ArrowRightOutlined />}
                    aria-label={`${index + 1}번 사진 뒤로`}
                    disabled={state.saving || index === (state.draft?.items.length ?? 0) - 1}
                    onClick={() => state.edit((d) => movePhoto(d, photo.assetId, 1))}
                  />
                  <Button
                    size="small"
                    danger
                    icon={<DeleteOutlined />}
                    disabled={state.saving}
                    onClick={() => state.edit((d) => removePhoto(d, photo.assetId))}
                  >
                    제거
                  </Button>
                </Flex>
              </div>
            </article>
          ))}
        </div>
      ) : (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="등록된 사진이 없어요" />
      )}
      <div className="bm-photo-footer">
        <label className="bm-photo-evidence">
          변경 사유
          <Input
            aria-label="사진 변경 사유"
            value={reason}
            maxLength={500}
            disabled={disabled}
            onChange={(event) => setReason(event.target.value)}
            placeholder="사진을 추가하거나 변경한 이유를 입력해 주세요"
          />
        </label>
        <Flex justify="end" gap={8} wrap>
          <Button
            disabled={disabled || !state.changed}
            onClick={() => {
              state.discard();
              setReason('');
            }}
          >
            편집 취소
          </Button>
          <Button
            type="primary"
            disabled={disabled || !state.changed || !reason.trim()}
            loading={state.saving}
            onClick={() => void state.apply(reason)}
          >
            사진 적용
          </Button>
        </Flex>
      </div>
    </section>
  );
}
