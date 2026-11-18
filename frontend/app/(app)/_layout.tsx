import { Redirect, Stack, usePathname } from 'expo-router';
import { useEffect } from 'react';
import { StyleSheet, View } from 'react-native';

import { appAlert } from '@/components/AppDialog';
import { SplashScreen } from '@/components/SplashScreen';
import { ActiveFieldVisitReturnButton } from '@/features/field/ActiveFieldVisitReturnButton';
import {
  parsePendingReportId,
  parsePendingPresaleId,
} from '@/features/navigation/pendingAppLinkStore';
import { useFcmTokenRegistration } from '@/features/notification/useFcmTokenRegistration';
import { usePushNotificationSync } from '@/features/notification/usePushNotificationSync';
import { APP_HOME_ROUTE, isCoreTrack, isPathBlockedInCore } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';

export default function AppLayout() {
  const status = useAuthStore((s) => s.status);
  const sessionVersion = useAuthStore((s) => s.sessionVersion);
  const pathname = usePathname();

  // core 빌드는 푸시 알림을 쓰지 않습니다 — 권한 요청·FCM 토큰 등록을 하지 않습니다.
  const pushEnabled = status === 'authenticated' && !isCoreTrack;
  useFcmTokenRegistration(pushEnabled, sessionVersion);
  usePushNotificationSync(pushEnabled, sessionVersion);

  if (status === 'loading') {
    return <SplashScreen />;
  }

  // core 빌드에서 제외한 화면(스터디·임장·채팅·커뮤니티·리포트·챗봇 등)은
  // 딥링크나 남은 이동 코드로 들어와도 안내한 뒤 첫 화면(지도)으로 돌려보냅니다.
  if (isCoreTrack && isPathBlockedInCore(pathname)) {
    return <CoreUnavailableRedirect />;
  }

  if (status === 'unauthenticated') {
    const returnToReportId = parsePendingReportId(pathname);
    const returnToPresaleId = parsePendingPresaleId(pathname);
    const isInvalidReportAppLink =
      /^(?:\/\(app\))?\/open\/report(?:\/|$)/.test(pathname) && !returnToReportId;

    // 잘못된 App Link는 로그인으로 보내 정상 진입처럼 보이게 하지 않고,
    // 브리지 화면이 오류 상태를 직접 설명하도록 둡니다.
    if (isInvalidReportAppLink) {
      return renderAppStack();
    }

    return (
      <Redirect
        href={
          returnToReportId
            ? {
                pathname: '/(auth)/login',
                params: { returnToReportId },
              }
            : returnToPresaleId
              ? { pathname: '/(auth)/login', params: { returnToPresaleId } }
              : '/(auth)/login'
        }
      />
    );
  }

  return renderAppStack();
}

/** core 에서 열 수 없는 화면에 들어왔을 때, 조용히 넘기지 않고 이유를 알린 뒤 지도로 보냅니다. */
function CoreUnavailableRedirect() {
  useEffect(() => {
    appAlert(
      '지금 버전에서는 열 수 없는 화면이에요',
      '지도에서 단지를 찾고 실거래와 관심 단지를 확인해 보세요.',
    );
  }, []);

  return <Redirect href={APP_HOME_ROUTE} />;
}

function renderAppStack() {
  return (
    <View style={styles.container}>
      <Stack>
        <Stack.Screen name="(tabs)" options={{ headerShown: false }} />
        <Stack.Screen name="profile-edit" options={{ headerShown: false }} />
        <Stack.Screen name="settings" options={{ headerShown: false }} />
        <Stack.Screen name="blocked-members" options={{ headerShown: false }} />
        <Stack.Screen name="sanctions" options={{ headerShown: false }} />
        <Stack.Screen name="residence-verification/index" options={{ headerShown: false }} />
        <Stack.Screen name="residence-verification/apply" options={{ headerShown: false }} />
        <Stack.Screen name="ads-preview" options={{ headerShown: false }} />
        <Stack.Screen name="member/[memberId]" options={{ headerShown: false }} />
        <Stack.Screen name="member/[memberId]/reviews" options={{ headerShown: false }} />
        <Stack.Screen name="message/[memberId]" options={{ headerShown: false }} />
        <Stack.Screen name="apartment/[id]" options={{ title: '단지 상세' }} />
        <Stack.Screen name="field/[sessionId]" options={{ headerShown: false }} />
        <Stack.Screen name="field-summary/[sessionId]" options={{ headerShown: false }} />
        <Stack.Screen name="field-visit-waiting/[studyId]" options={{ headerShown: false }} />
        <Stack.Screen name="report-generating/[reportId]" options={{ headerShown: false }} />
        <Stack.Screen name="report/[reportId]" options={{ headerShown: false }} />
        <Stack.Screen name="report/[reportId]/publication" options={{ headerShown: false }} />
        <Stack.Screen name="report/[reportId]/photo/[fieldRecordId]" options={{ headerShown: false }} />
        <Stack.Screen name="report-publication/[publicationId]" options={{ headerShown: false }} />
        <Stack.Screen name="open/report/[reportId]" options={{ headerShown: false }} />
        <Stack.Screen name="post/create" options={{ headerShown: false }} />
        <Stack.Screen name="post/[id]" options={{ headerShown: false }} />
        <Stack.Screen name="study/create" options={{ headerShown: false }} />
        <Stack.Screen name="study/[id]" options={{ headerShown: false, gestureEnabled: false }} />
        <Stack.Screen name="study/[id]/overview" options={{ headerShown: false }} />
        <Stack.Screen name="study/[id]/records" options={{ headerShown: false }} />
        <Stack.Screen name="study/[id]/manage" options={{ headerShown: false }} />
        <Stack.Screen name="study/[id]/settings" options={{ headerShown: false }} />
        <Stack.Screen name="chat/[roomId]" options={{ headerShown: false }} />
        <Stack.Screen name="chatbot" options={{ title: 'AI 상담' }} />
      </Stack>
      {!isCoreTrack && <ActiveFieldVisitReturnButton />}
    </View>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1 },
});
