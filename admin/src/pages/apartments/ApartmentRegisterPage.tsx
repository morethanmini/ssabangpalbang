import { ArrowLeftOutlined, SearchOutlined } from '@ant-design/icons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App as AntApp,
  Alert,
  Button,
  Card,
  Flex,
  Form,
  Input,
  Skeleton,
  Table,
  Typography,
} from 'antd';
import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';

import {
  apartmentKeys,
  checkApartmentDuplicate,
  createApartment,
  searchApartments,
  type AdminApartmentDetail,
  type AdminApartmentListItem,
  type CreateApartmentBody,
  type DuplicateCheckResult,
} from '@/api/apartments';
import { describeApiError, hasErrorCode } from '@/api/apiErrors';
import { BRAND } from '@/brand';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import type { KakaoNamespace, KakaoPlace } from '@/components/apartment/kakao/kakaoTypes';
import { useKakaoMaps } from '@/components/apartment/kakao/useKakaoMaps';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { findSeoulDistrictName } from '@/constants/seoulDistricts';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { formatNumber } from '@/utils/format';

import {
  EMPTY_FORM_VALUES,
  confirmationLength,
  duplicateCheckKey,
  duplicateResultFromConflict,
  hasOptionalFieldError,
  isCoordinateValid,
  normalizeAddress,
  keepConfirmedIds,
  registrationGate,
  toApartmentFieldErrors,
  toCreateApartmentBody,
  toDuplicateCheckRequest,
  type ApartmentFormValues,
  type DuplicateCheckState,
} from './apartmentForm';
import {
  DUPLICATE_CHECK_COPY,
  FIND_EXISTING_COPY,
  GATE_COPY,
  PLACE_SEARCH_COPY,
  REGISTER_ERROR_COPY,
  registerContextCopy,
  registerReturnCopy,
} from './copy';
import { DuplicateCheckPanel } from './DuplicateCheckPanel';
import { ManualApartmentForm } from './ManualApartmentForm';
import { MatchingWarningAlert } from './MatchingWarningAlert';
import { resolveLegalDong } from './kakaoPlaces';
import { PlaceSearchPanel } from './PlaceSearchPanel';
import {
  PLACE_OVERWRITE_FIELDS,
  applyPlaceFill,
  placeAddress,
  placeFillValues,
  placeSearchKeyword,
  type LegalDongPick,
} from './placeSearch';
import { buildReturnUrl, classifyReturnTo, parseApartmentRegisterParams } from './registerLink';

const CHECK_FIELDS = ['name', 'address', 'legalDongCode'] as const;
const COORDINATE_FIELDS: readonly string[] = ['latitude', 'longitude'];

function errorFieldNames(error: unknown): string[] {
  const fields = (error as { errorFields?: { name: (string | number)[] }[] })?.errorFields ?? [];
  return fields
    .map((field) => field.name?.[0])
    .filter((name): name is string => typeof name === 'string');
}

function firstErrorField(error: unknown): string | null {
  return errorFieldNames(error)[0] ?? null;
}

/** 마지막으로 고른 지도 장소(주소 칸 아래 참고 안내용)와 법정동을 못 찾았는지 */
interface SelectedPlaceInfo {
  place: KakaoPlace;
  legalDongMissing: boolean;
}

/**
 * 수동 등록. 카카오 지도 SDK 를 쓸 수 있으면(로딩 중 포함) 지도 장소 검색 배치:
 *   지도에서 단지 찾기 → 결과 클릭으로 8칸 덮어쓰기 → 서버 중복 확인 자동 실행 → [등록].
 * 키가 없거나 SDK 로드에 실패하면 224 배치: 1) 기존 단지 찾기 → 2) 주소 검색·지도 좌표·등록 정보 → 3) 서버 중복 확인 → 등록.
 * 같은 입력으로 확인한 판정이 있어야 등록 버튼이 켜집니다(KAPT_LOAD_FAILED 면 항상 꺼짐).
 * 225(미매칭)·227(재연결)에서 returnTo 와 함께 오면 등록·기존 단지 선택 결과를 linkApartmentId 로 돌려줍니다.
 * 돌아갈 화면 이름은 returnTo 경로로 고르고, returnTo 가 없거나 허용 밖이라 무시되면 "돌아가요" 안내를 하지 않습니다.
 */
export function ApartmentRegisterPage() {
  const location = useLocation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message, modal } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [form] = Form.useForm<ApartmentFormValues>();

  const { prefill, returnTo } = useMemo(
    () => parseApartmentRegisterParams(location.search),
    [location.search],
  );
  const returnScreen = returnTo ? classifyReturnTo(returnTo) : null;
  const returnCopy = returnScreen ? registerReturnCopy(returnScreen) : null;
  const contextCopy = registerContextCopy(prefill.aptSeq, returnScreen);
  const initialValues = useMemo<ApartmentFormValues>(
    () => ({
      ...EMPTY_FORM_VALUES,
      name: prefill.name ?? '',
      address: prefill.address ?? '',
      legalDongCode: prefill.legalDongCode ?? '',
      dongName: prefill.dongName ?? '',
      districtName: findSeoulDistrictName(prefill.legalDongCode?.slice(0, 5)) ?? '',
    }),
    [prefill],
  );

  const [check, setCheck] = useState<DuplicateCheckState | null>(null);
  const [confirmedIds, setConfirmedIds] = useState<Set<number>>(new Set());
  const [candidatesChanged, setCandidatesChanged] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [created, setCreated] = useState<AdminApartmentDetail | null>(null);

  const kakaoMaps = useKakaoMaps();
  const placeMode = kakaoMaps.status === 'ready' || kakaoMaps.status === 'loading';
  const searchKeyword = useMemo(() => placeSearchKeyword(prefill), [prefill]);
  const [optionalOpen, setOptionalOpen] = useState(false);
  const [selectedPlace, setSelectedPlace] = useState<SelectedPlaceInfo | null>(null);
  const [selectingPlaceId, setSelectingPlaceId] = useState<string | null>(null);
  const [focusSeq, setFocusSeq] = useState(0);
  /** 결과 선택 순번: 늦게 도착한 이전 선택의 지오코딩·중복 확인 응답을 버림 */
  const selectSeq = useRef(0);
  /** 중복 확인 요청 순번: 마지막 요청의 응답만 반영 */
  const checkSeq = useRef(0);
  const placePanelRef = useRef<HTMLDivElement>(null);

  const watchedName = Form.useWatch('name', form) ?? initialValues.name;
  const watchedAddress = Form.useWatch('address', form) ?? initialValues.address;
  const watchedLegalDongCode = Form.useWatch('legalDongCode', form) ?? initialValues.legalDongCode;
  const latitude = Form.useWatch('latitude', form);
  const longitude = Form.useWatch('longitude', form);

  const currentInput = toDuplicateCheckRequest({
    name: watchedName,
    address: watchedAddress,
    legalDongCode: watchedLegalDongCode,
  });
  const currentKey = duplicateCheckKey(currentInput);
  const gate = registrationGate({
    check,
    currentKey,
    confirmedIds,
    coordinateValid: isCoordinateValid(latitude, longitude),
  });
  const reservedSourceNoteLength =
    check?.result.verdict === 'DUPLICATE_SUSPECTED'
      ? confirmationLength(check.result.candidates.map((candidate) => candidate.apartmentId))
      : 0;

  // 확인 기록 길이가 바뀌면 이미 쓴 등록 근거를 다시 검사
  useEffect(() => {
    if (form.isFieldTouched('sourceNote'))
      void form.validateFields(['sourceNote']).catch(() => undefined);
  }, [form, reservedSourceNoteLength]);

  const checkMutation = useMutation({ mutationFn: checkApartmentDuplicate });
  const createMutation = useMutation({
    mutationFn: (body: CreateApartmentBody) => createApartment(body),
  });

  /**
   * changed=false: 관리자가 직접 다시 확인 — 입력이 바뀌었을 수 있으니 별개 확인 체크를 처음부터 다시 받습니다.
   * changed=true: 등록 409 로 다시 불러옴 — 입력은 그대로라 남은 후보 체크는 유지하고 새 후보만 미체크.
   */
  const applyCheck = (key: string, result: DuplicateCheckResult, changed: boolean) => {
    setCheck({ key, result });
    setConfirmedIds((previous) => (changed ? keepConfirmedIds(previous, result) : new Set()));
    setCandidatesChanged(changed);
  };

  /**
   * 오류 칸으로 스크롤. 지도 검색 배치에서 오류 중 선택 항목이 있으면 접힌 선택 항목을 펼친 뒤 스크롤하고,
   * 숨긴 위도·경도 칸이면 지도 카드로 스크롤합니다.
   */
  const scrollTo = (field: string | null, allFields: readonly string[] = field ? [field] : []) => {
    if (!field) return;
    const scrollField = () => form.scrollToField(field, { behavior: 'smooth', block: 'center' });
    if (placeMode && hasOptionalFieldError(allFields) && !optionalOpen) {
      setOptionalOpen(true);
      window.setTimeout(scrollField, 50);
      return;
    }
    if (placeMode && COORDINATE_FIELDS.includes(field)) {
      placePanelRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
      return;
    }
    scrollField();
  };

  /**
   * 서버 중복 확인. 직접 누르면(224 그대로) 확인 중엔 무시하고 검증 오류 칸으로 스크롤합니다.
   * auto(지도 결과 선택 직후)는 확인 중이어도 보내고 스크롤하지 않으며, 그 사이 다른 결과를 골랐거나
   * 더 나중 확인이 있으면 응답을 버립니다.
   */
  const runCheck = async (options: { auto?: boolean; selection?: number } = {}) => {
    const { auto = false, selection } = options;
    const isCurrentSelection = () => selection === undefined || selection === selectSeq.current;
    if (!auto && checkMutation.isPending) return;
    try {
      await form.validateFields([...CHECK_FIELDS]);
    } catch (error) {
      if (!auto) scrollTo(firstErrorField(error));
      return;
    }
    if (!isCurrentSelection()) return;
    const values = form.getFieldsValue(true) as ApartmentFormValues;
    const requestSeq = ++checkSeq.current;
    const isLatest = () => requestSeq === checkSeq.current && isCurrentSelection();
    try {
      const result = await checkMutation.mutateAsync(toDuplicateCheckRequest(values));
      if (isLatest()) applyCheck(duplicateCheckKey(values), result, false);
    } catch (error) {
      if (!isLatest()) return;
      const fields = toApartmentFieldErrors(error);
      if (fields.length > 0) {
        form.setFields(fields);
        if (!auto) scrollTo(fields[0].name);
      }
    }
  };

  /**
   * 지도 결과 선택: 법정동을 찾고(최신 선택일 때만) 8칸을 덮어쓴 뒤, 판정·별개 확인 체크·상단 등록 오류를 지우고
   * 중복 확인을 자동 실행합니다. 선택 항목(세대수·준공 연월·주차)은 건드리지 않습니다.
   */
  const selectPlace = async (kakao: KakaoNamespace, place: KakaoPlace) => {
    if (created) return;
    const selection = ++selectSeq.current;
    setSelectingPlaceId(place.id);
    setFocusSeq(selection);
    let legalDong: LegalDongPick | null = null;
    try {
      legalDong = await resolveLegalDong(kakao, place);
    } catch {
      legalDong = null;
    }
    if (selection !== selectSeq.current) return;
    setSelectingPlaceId(null);
    setSelectedPlace({ place, legalDongMissing: !legalDong });

    const current = form.getFieldsValue(true) as ApartmentFormValues;
    form.setFieldsValue(applyPlaceFill(current, placeFillValues(place, legalDong)));
    form.setFields(PLACE_OVERWRITE_FIELDS.map((name) => ({ name, errors: [] })));
    void form.validateFields([...PLACE_OVERWRITE_FIELDS]).catch(() => undefined);

    setCheck(null);
    setConfirmedIds(new Set());
    setCandidatesChanged(false);
    setFormError(null);
    checkMutation.reset();
    await runCheck({ auto: true, selection });
  };

  /** 핀 드래그·빈 지도 클릭: 좌표만 바꿉니다(좌표는 중복 확인 키가 아니라 판정 유지). */
  const movePin = (lat: number, lng: number) => {
    if (created) return;
    form.setFieldsValue({ latitude: lat, longitude: lng });
    void form.validateFields([...COORDINATE_FIELDS]).catch(() => undefined);
  };

  const chooseExisting = (apartmentId: number) => {
    navigate(returnTo ? buildReturnUrl(returnTo, apartmentId) : `/apartments/${apartmentId}`);
  };

  const onCreated = (detail: AdminApartmentDetail) => {
    setCreated(detail);
    queryClient.setQueryData(apartmentKeys.detail(detail.id), { ...detail, matchingWarning: null });
    void queryClient.invalidateQueries({ queryKey: apartmentKeys.lists() });
    message.success('등록했어요');
    if (returnTo && returnCopy) {
      const target = buildReturnUrl(returnTo, detail.id);
      modal.success({
        title: `#${detail.id} ${detail.name} 을(를) 등록했어요`,
        content: (
          <Flex vertical gap={8}>
            <Typography.Text>{returnCopy.created(detail.complexCode)}</Typography.Text>
            <MatchingWarningAlert warning={detail.matchingWarning} />
          </Flex>
        ),
        okText: returnCopy.ok,
        keyboard: false,
        mask: { closable: false },
        onOk: () => navigate(target),
      });
      return;
    }
    navigate(`/apartments/${detail.id}`, {
      state: { matchingWarning: detail.matchingWarning, notice: 'created' },
    });
  };

  const handleCreateError = async (error: unknown, values: ApartmentFormValues) => {
    if (
      hasErrorCode(error, 'APARTMENT_DUPLICATE_SUSPECTED') ||
      hasErrorCode(error, 'APARTMENT_KAPT_LOAD_FAILED')
    ) {
      setFormError(describeApiError(error, REGISTER_ERROR_COPY));
      const key = duplicateCheckKey(values);
      try {
        // 409 data 에는 매칭 경고가 없어 중복 확인을 다시 불러 경고까지 갱신
        const result = await checkApartmentDuplicate(toDuplicateCheckRequest(values));
        applyCheck(key, result, true);
      } catch {
        const fallback = duplicateResultFromConflict(error);
        if (fallback) applyCheck(key, fallback, true);
      }
      return;
    }
    const fields = toApartmentFieldErrors(error);
    if (fields.length > 0) {
      form.setFields(fields);
      scrollTo(
        fields[0].name,
        fields.map((field) => field.name),
      );
      return;
    }
    setFormError(describeApiError(error, REGISTER_ERROR_COPY));
  };

  const submit = () =>
    singleFlight(async () => {
      if (createMutation.isPending || created) return;
      setFormError(null);
      try {
        await form.validateFields();
      } catch (error) {
        scrollTo(firstErrorField(error), errorFieldNames(error));
        return;
      }
      const values = form.getFieldsValue(true) as ApartmentFormValues;
      const gateNow = registrationGate({
        check,
        currentKey: duplicateCheckKey(values),
        confirmedIds,
        coordinateValid: isCoordinateValid(values.latitude, values.longitude),
      });
      if (gateNow !== 'READY' || !check) return;
      try {
        const detail = await createMutation.mutateAsync(
          toCreateApartmentBody(values, check.result),
        );
        onCreated(detail);
      } catch (error) {
        await handleCreateError(error, values);
      }
    });

  const busy = createMutation.isPending || Boolean(created);
  const origin = window.location.origin;

  // 고른 장소의 참고 안내는 주소·법정동코드 칸이 그 장소에서 채운 상태일 때만 보여 줍니다.
  const selectedAddress = selectedPlace ? placeAddress(selectedPlace.place) : null;
  const addressFromPlace =
    selectedAddress !== null &&
    normalizeAddress(watchedAddress) === normalizeAddress(selectedAddress);
  const selectedRoad = selectedPlace?.place.road_address_name?.trim() ?? '';
  const selectedJibun = selectedPlace?.place.address_name?.trim() ?? '';
  let addressNote: ReactNode = null;
  if (selectedPlace && addressFromPlace) {
    if (!selectedRoad)
      addressNote = (
        <Typography.Text style={{ fontSize: 12, color: BRAND.warning }}>
          {PLACE_SEARCH_COPY.noRoadAddress}
        </Typography.Text>
      );
    else if (selectedJibun)
      addressNote = (
        <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
          {PLACE_SEARCH_COPY.jibun(selectedJibun)}
        </Typography.Text>
      );
  }
  const legalDongNote =
    selectedPlace?.legalDongMissing && !(watchedLegalDongCode ?? '').trim() ? (
      <Typography.Text style={{ color: BRAND.warning }}>
        {PLACE_SEARCH_COPY.legalDongNotFound}
      </Typography.Text>
    ) : undefined;

  return (
    <Flex vertical gap={16}>
      <PageHeader
        title="아파트 수동 등록"
        description={
          placeMode
            ? '지도에서 단지를 찾아 누르면 칸이 채워지고 중복 확인을 자동으로 해요. 확인을 마치면 등록해요.'
            : '기존 단지를 먼저 찾고, 없을 때만 주소 검색·중복 확인을 거쳐 등록해요.'
        }
        extra={
          <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(returnTo ?? '/apartments')}>
            {returnCopy?.back ?? '목록으로'}
          </Button>
        }
      />
      {kakaoMaps.status === 'no-key' && (
        <Alert type="info" showIcon title={PLACE_SEARCH_COPY.noKey} />
      )}
      {kakaoMaps.status === 'failed' && (
        <Alert
          type="warning"
          showIcon
          title={PLACE_SEARCH_COPY.loadFailed(origin)}
          action={
            <Button size="small" onClick={kakaoMaps.retry}>
              다시 시도
            </Button>
          }
        />
      )}
      {contextCopy && <Alert type="info" showIcon title={contextCopy} />}

      {placeMode ? (
        <div ref={placePanelRef}>
          {kakaoMaps.status === 'ready' ? (
            <PlaceSearchPanel
              kakao={kakaoMaps.kakao}
              initialKeyword={searchKeyword}
              selectedPlaceId={selectingPlaceId ?? selectedPlace?.place.id ?? null}
              selectingPlaceId={selectingPlaceId}
              focusSeq={focusSeq}
              latitude={latitude}
              longitude={longitude}
              onSelect={(place) => void selectPlace(kakaoMaps.kakao, place)}
              onPinMove={movePin}
              onUseExisting={chooseExisting}
              disabled={busy}
            />
          ) : (
            <Card
              title={PLACE_SEARCH_COPY.title}
              variant="borderless"
              style={{ border: `1px solid ${BRAND.border}` }}
            >
              <Skeleton active paragraph={{ rows: 8 }} />
            </Card>
          )}
        </div>
      ) : (
        <FindExistingCard initialKeyword={prefill.name ?? ''} onUse={chooseExisting} />
      )}

      <Typography.Title level={5} style={{ margin: '8px 0 0' }}>
        {placeMode ? '등록 정보' : '2. 등록 정보'}
      </Typography.Title>
      <ManualApartmentForm
        form={form}
        initialValues={initialValues}
        mode="create"
        reservedSourceNoteLength={reservedSourceNoteLength}
        disabled={Boolean(created)}
        variant={placeMode ? 'placeSearch' : 'standard'}
        optionalOpen={optionalOpen}
        onOptionalOpenChange={setOptionalOpen}
        addressNote={addressNote}
        legalDongNote={legalDongNote}
      />

      <Typography.Title level={5} style={{ margin: '8px 0 0' }}>
        {placeMode ? '중복 확인·등록' : '3. 중복 확인·등록'}
      </Typography.Title>
      <DuplicateCheckPanel
        gate={gate}
        check={check}
        input={currentInput}
        confirmedIds={confirmedIds}
        onToggleConfirm={(id, checked) =>
          setConfirmedIds((previous) => {
            const next = new Set(previous);
            if (checked) next.add(id);
            else next.delete(id);
            return next;
          })
        }
        onUseExisting={chooseExisting}
        onCheck={() => void runCheck()}
        checking={checkMutation.isPending}
        checkError={
          checkMutation.isError && toApartmentFieldErrors(checkMutation.error).length === 0
            ? checkMutation.error
            : null
        }
        candidatesChanged={candidatesChanged}
        disabled={busy}
        notCheckedText={placeMode ? DUPLICATE_CHECK_COPY.notCheckedPlace : undefined}
      />

      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          closable={{ onClose: () => setFormError(null) }}
        />
      )}

      <Card variant="borderless" style={{ border: `1px solid ${BRAND.border}` }}>
        <Flex align="center" justify="space-between" gap={16} wrap>
          <Typography.Text style={{ color: gate === 'READY' ? BRAND.primary : BRAND.muted }}>
            {gate === 'READY' ? '확인을 마쳤어요. 등록할 수 있어요.' : GATE_COPY[gate]}
          </Typography.Text>
          <Flex gap={8}>
            <Button
              onClick={() => navigate(returnTo ?? '/apartments')}
              disabled={createMutation.isPending}
            >
              취소
            </Button>
            <Button
              type="primary"
              loading={createMutation.isPending}
              disabled={gate !== 'READY' || busy}
              onClick={() => void submit()}
            >
              등록
            </Button>
          </Flex>
        </Flex>
      </Card>
    </Flex>
  );
}

function FindExistingCard({
  initialKeyword,
  onUse,
}: {
  initialKeyword: string;
  onUse: (apartmentId: number) => void;
}) {
  const [input, setInput] = useState(initialKeyword);
  const [keyword, setKeyword] = useState(initialKeyword.trim());
  const params = { keyword, page: 0, size: 10 };
  const query = useQuery({
    queryKey: apartmentKeys.list(params),
    queryFn: () => searchApartments(params),
    enabled: keyword.length > 0,
  });

  return (
    <Card
      title="1. 기존 단지 찾기"
      variant="borderless"
      style={{ border: `1px solid ${BRAND.border}` }}
      styles={{ body: { display: 'flex', flexDirection: 'column', gap: 12 } }}
    >
      <Input.Search
        value={input}
        maxLength={100}
        placeholder="단지명·주소·단지코드로 찾기"
        enterButton={<Button icon={<SearchOutlined />}>찾기</Button>}
        onChange={(event) => setInput(event.target.value)}
        onSearch={(value) => setKeyword(value.trim())}
        loading={query.isFetching}
      />
      {keyword.length === 0 ? (
        <Typography.Text style={{ color: BRAND.muted }}>
          등록하기 전에 같은 단지가 이미 있는지 이름·주소로 먼저 찾아 주세요.
        </Typography.Text>
      ) : query.isError ? (
        <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <>
          <Table<AdminApartmentListItem>
            size="small"
            rowKey="id"
            loading={query.isLoading}
            pagination={false}
            dataSource={query.data?.content}
            locale={{ emptyText: FIND_EXISTING_COPY.empty }}
            columns={[
              {
                title: '단지명',
                dataIndex: 'name',
                render: (name: string, item) => (
                  <Flex align="center" gap={6}>
                    <ApartmentSourceTag source={item.source} />
                    {name}
                  </Flex>
                ),
              },
              {
                title: '주소',
                dataIndex: 'address',
                render: (value: string | null) => value ?? '—',
              },
              {
                title: '시군구 / 법정동',
                render: (_, item) => `${item.districtName ?? '—'} / ${item.dongName ?? '—'}`,
              },
              {
                title: '세대수',
                dataIndex: 'householdCount',
                render: (value: number | null) => formatNumber(value),
              },
              {
                title: '',
                width: 170,
                render: (_, item) => (
                  <Flex gap={6}>
                    <Button size="small" type="primary" ghost onClick={() => onUse(item.id)}>
                      이 단지 사용
                    </Button>
                    <Link to={`/apartments/${item.id}`} target="_blank" rel="noreferrer">
                      <Button size="small">상세</Button>
                    </Link>
                  </Flex>
                ),
              },
            ]}
          />
          {query.data && query.data.totalElements > query.data.content.length && (
            <Typography.Text style={{ color: BRAND.muted }}>
              {query.data.totalElements}건 중 {query.data.content.length}건만 보여요. 검색어를 더
              구체적으로 입력해 주세요.
            </Typography.Text>
          )}
          <Typography.Text style={{ color: BRAND.muted }}>
            {FIND_EXISTING_COPY.hint}
          </Typography.Text>
        </>
      )}
    </Card>
  );
}
