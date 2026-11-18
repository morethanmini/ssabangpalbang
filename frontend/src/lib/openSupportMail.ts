import Constants from 'expo-constants';
import { Linking, Platform } from 'react-native';

import { appAlert } from '@/components/AppDialog';
import { SUPPORT_EMAIL } from '@/constants/legal';
import { releaseTrack } from '@/lib/releaseTrack';
import { buildSupportMailUrl } from '@/lib/support';

/**
 * 운영자 문의 메일을 엽니다. 설정 화면(로그인 후)과 로그인 화면(로그인 전)이 같이 씁니다
 * (FE-019·FE-012). 로그인하지 못해도 운영자에게 연락할 수 있어야 해서 인증 정보를 쓰지 않습니다.
 * 메일 앱이 없거나 열리지 않으면 주소를 안내해 다른 메일로도 보낼 수 있게 합니다.
 */
export async function openSupportMail(): Promise<void> {
  const url = buildSupportMailUrl(SUPPORT_EMAIL, {
    appVersion: Constants.expoConfig?.version ?? '',
    releaseTrack,
    platform: Platform.OS,
    osVersion: Platform.Version,
  });
  try {
    await Linking.openURL(url);
  } catch {
    appAlert('문의하기', `메일 앱을 열지 못했어요.\n${SUPPORT_EMAIL} 로 메일을 보내 주세요.`);
  }
}
