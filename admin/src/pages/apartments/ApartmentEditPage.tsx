import { ArrowLeftOutlined } from '@ant-design/icons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App as AntApp, Alert, Button, Card, Flex, Form, Result, Skeleton } from 'antd';
import { useMemo, useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';

import {
  apartmentKeys,
  getApartment,
  updateApartment,
  type AdminApartmentDetail,
  type ManualApartmentBody,
} from '@/api/apartments';
import { describeApiError, hasErrorCode, isNotFoundError } from '@/api/apiErrors';
import { BRAND } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { NotFoundPage } from '@/pages/NotFoundPage';

import {
  parseApartmentId,
  toApartmentFieldErrors,
  toFormValues,
  toManualApartmentBody,
  type ApartmentFormValues,
} from './apartmentForm';
import type { ApartmentDetailLocationState } from './ApartmentDetailPage';
import { DETAIL_COPY, REGISTER_ERROR_COPY } from './copy';
import { ManualApartmentForm } from './ManualApartmentForm';

/** 수동 단지 수정(PATCH 전체 교체). K-apt 단지는 폼을 열지 않습니다. */
export function ApartmentEditPage() {
  const { id: idParam } = useParams();
  const id = parseApartmentId(idParam);
  if (id === null) return <NotFoundPage />;
  return <ApartmentEdit key={id} id={id} />;
}

function NotFoundResult() {
  return (
    <Result
      status="404"
      title={DETAIL_COPY.notFoundTitle}
      subTitle={DETAIL_COPY.notFoundDescription}
      extra={
        <Link to="/apartments">
          <Button type="primary">목록으로</Button>
        </Link>
      }
    />
  );
}

function ApartmentEdit({ id }: { id: number }) {
  const navigate = useNavigate();
  const query = useQuery({ queryKey: apartmentKeys.detail(id), queryFn: () => getApartment(id) });
  const [gone, setGone] = useState(false);

  const back = (
    <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(`/apartments/${id}`)}>
      상세로
    </Button>
  );

  if (query.isLoading) {
    return (
      <>
        <PageHeader title="수동 단지 수정" extra={back} />
        <Skeleton active paragraph={{ rows: 10 }} />
      </>
    );
  }
  if (gone || isNotFoundError(query.error)) {
    return (
      <>
        <PageHeader title="수동 단지 수정" />
        <NotFoundResult />
      </>
    );
  }
  if (query.isError || !query.data) {
    return (
      <>
        <PageHeader title="수동 단지 수정" extra={back} />
        <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
      </>
    );
  }
  if (query.data.source !== 'MANUAL') {
    return (
      <>
        <PageHeader title="수동 단지 수정" extra={back} />
        <Result
          status="info"
          title={DETAIL_COPY.editKaptBlocked}
          subTitle={DETAIL_COPY.kaptReadOnly}
          extra={
            <Link to={`/apartments/${id}`}>
              <Button type="primary">상세 보기</Button>
            </Link>
          }
        />
      </>
    );
  }
  // 상세가 다시 불러와지면(updatedAt 변경) 폼을 새 값으로 다시 그립니다.
  return (
    <EditForm
      key={query.data.updatedAt}
      detail={query.data}
      back={back}
      onGone={() => setGone(true)}
      onReadOnly={() => void query.refetch()}
    />
  );
}

function EditForm({
  detail,
  back,
  onGone,
  onReadOnly,
}: {
  detail: AdminApartmentDetail;
  back: ReactNode;
  onGone: () => void;
  onReadOnly: () => void;
}) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [form] = Form.useForm<ApartmentFormValues>();
  const initialValues = useMemo(() => toFormValues(detail), [detail]);
  const [formError, setFormError] = useState<string | null>(null);

  const mutation = useMutation({
    mutationFn: (body: ManualApartmentBody) => updateApartment(detail.id, body),
  });

  const save = () =>
    singleFlight(async () => {
      if (mutation.isPending) return;
      setFormError(null);
      try {
        await form.validateFields();
      } catch (error) {
        const name = (error as { errorFields?: { name: string[] }[] }).errorFields?.[0]?.name?.[0];
        if (name) form.scrollToField(name, { behavior: 'smooth', block: 'center' });
        return;
      }
      const values = form.getFieldsValue(true) as ApartmentFormValues;
      try {
        const saved = await mutation.mutateAsync(toManualApartmentBody(values));
        queryClient.setQueryData(apartmentKeys.detail(saved.id), {
          ...saved,
          matchingWarning: null,
        });
        void queryClient.invalidateQueries({ queryKey: apartmentKeys.lists() });
        message.success('저장했어요');
        const state: ApartmentDetailLocationState = {
          matchingWarning: saved.matchingWarning,
          notice: 'updated',
        };
        navigate(`/apartments/${saved.id}`, { state });
      } catch (error) {
        if (hasErrorCode(error, 'APARTMENT_SOURCE_READ_ONLY')) {
          message.warning(DETAIL_COPY.sourceReadOnlyConflict);
          onReadOnly();
          return;
        }
        if (hasErrorCode(error, 'APARTMENT_NOT_FOUND')) {
          queryClient.removeQueries({ queryKey: apartmentKeys.detail(detail.id) });
          onGone();
          return;
        }
        const fields = toApartmentFieldErrors(error);
        if (fields.length > 0) {
          form.setFields(fields);
          form.scrollToField(fields[0].name, { behavior: 'smooth', block: 'center' });
          return;
        }
        setFormError(describeApiError(error, REGISTER_ERROR_COPY));
      }
    });

  return (
    <Flex vertical gap={16}>
      <PageHeader
        title={`${detail.name} 수정`}
        description={`#${detail.id} · ${detail.complexCode} · 전체 값을 한 번에 저장해요(비운 선택값은 “모름”으로 저장).`}
        extra={back}
      />
      <ManualApartmentForm form={form} initialValues={initialValues} mode="edit" />
      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          closable={{ onClose: () => setFormError(null) }}
        />
      )}
      <Card variant="borderless" style={{ border: `1px solid ${BRAND.border}` }}>
        <Flex justify="flex-end" gap={8}>
          <Button
            onClick={() => navigate(`/apartments/${detail.id}`)}
            disabled={mutation.isPending}
          >
            취소
          </Button>
          <Button
            type="primary"
            loading={mutation.isPending}
            disabled={mutation.isPending}
            onClick={() => void save()}
          >
            저장
          </Button>
        </Flex>
      </Card>
    </Flex>
  );
}
