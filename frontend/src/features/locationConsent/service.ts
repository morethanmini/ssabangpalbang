import * as SecureStore from 'expo-secure-store';
import { Platform } from 'react-native';

import { appAlert } from '@/components/AppDialog';
import { isCoreTrack } from '@/lib/releaseTrack';
import { getLocationConsentSession, subscribeLocationConsentSession } from './session';

import {
  createLocationConsentController,
  LOCATION_NOTICE_VERSION,
  type ConsentRecord,
} from './controller';

export const LOCATION_SERVICE_NOTICE =
  '위치 이용은 선택이에요. 거부해도 단지를 직접 검색할 수 있어요. 지도 내 위치, 홈 날씨, 임장 시작 확인과 임장 경로 기록에 위치를 사용해요. ' +
  (Platform.OS === 'ios'
    ? '임장 중 위치 사용 표시가 켜진 동안'
    : '임장 중 “임장 기록 중” 알림이 떠 있는 동안') +
  ' 이동 경로를 기기에 임시 저장하며 경로는 서버로 보내지 않아요. 임장 종료·로그아웃 시 임시 경로를 지워요. ' +
  '홈 날씨·임장 시작 확인에는 좌표를 서버로 보내요. 챗봇에서 내 위치를 선택하면 주변 장소 검색에 위치를 사용하며 약 500m 격자로 줄여 Kakao로 전달해요. ' +
  '동의 버전·시각·철회와 위치 이용 기록은 서버에 남아요. 보관 기준과 처리방침은 설정에서 확인할 수 있어요. ' +
  '설정에서 언제든 철회하면 새 위치 처리를 중지하고 기기의 임시 경로를 지워요. OS 권한은 별도로 선택해요.';

const pendingKey = (owner: string) => `location.withdrawal.${owner.split(':')[0]}`;

export const locationConsent = createLocationConsentController({
  session: getLocationConsentSession,
  readPending: async (owner) => (await SecureStore.getItemAsync(pendingKey(owner))) === '1',
  writePending: async (owner, pending) => {
    if (pending) await SecureStore.setItemAsync(pendingKey(owner), '1');
    else await SecureStore.deleteItemAsync(pendingKey(owner));
  },
  request: async (method, owner) => {
    if (isCoreTrack) throw Error('core에서는 위치 기능을 사용하지 않아요.');
    const { authenticatedFetch } = await import('@/lib/authenticatedFetch');
    const response = await authenticatedFetch(
      '/api/v1/members/me/location-consent',
      {
        method,
        headers: {
          Accept: 'application/json',
          ...(method === 'PUT' ? { 'Content-Type': 'application/json' } : {}),
        },
        ...(method === 'PUT'
          ? { body: JSON.stringify({ noticeVersion: LOCATION_NOTICE_VERSION }) }
          : {}),
      },
      { expectedSessionVersion: Number(owner.split(':')[1]) },
    );
    const body = (await response.json()) as { success?: boolean; data?: ConsentRecord };
    if (
      !response.ok ||
      !body.success ||
      !body.data ||
      !['NONE', 'AGREED', 'WITHDRAWN'].includes(body.data.state) ||
      (body.data.state !== 'NONE' &&
        (!body.data.noticeVersion ||
          !body.data.decidedAt ||
          !Number.isFinite(Date.parse(body.data.decidedAt))))
    ) {
      throw Error('위치 동의 상태를 저장·조회하지 못했어요. 다시 시도해 주세요.');
    }
    return body.data;
  },
  confirm: () =>
    new Promise((resolve) => {
      if (isCoreTrack) {
        resolve(false);
        return;
      }
      appAlert('위치정보 이용 동의 · 선택', LOCATION_SERVICE_NOTICE, [
        { text: '동의하지 않음', style: 'cancel', onPress: () => resolve(false) },
        { text: '동의하기', onPress: () => resolve(true) },
      ]);
    }),
});

subscribeLocationConsentSession(() => locationConsent.reset());
