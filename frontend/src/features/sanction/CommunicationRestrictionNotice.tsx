import { useQueryClient } from '@tanstack/react-query';
import { router } from 'expo-router';
import { useEffect, useRef } from 'react';

import { appAlert } from '@/components/AppDialog';
import { openSupportMail } from '@/lib/openSupportMail';

import { registerCommunicationRestrictedHandler } from './restrictionNotice';
import { restrictionNoticeMessage } from './sanction';
import { mySanctionsQueryRoot } from './useMySanctions';

/**
 * 막힌 쓰기를 눌렀을 때 뜨는 공통 안내(FE-011). 루트 레이아웃에 한 번 마운트한다.
 * 화면들은 실패하면 각자 일반 오류창을 띄우는데 알림창은 마지막 것 하나만 보이므로,
 * 화면 쪽 오류창 뒤에 뜨도록 조금 늦게 띄워 같은 제한 안내가 남게 한다.
 */
const SHOW_DELAY_MS = 300;
/** 같은 거절이 연달아 와도(사진·글 함께 전송 등) 한 번만 띄운다. */
const DEDUPE_MS = 2000;

export function CommunicationRestrictionNotice() {
  const queryClient = useQueryClient();
  const lastShownAt = useRef(0);

  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | null = null;
    const unregister = registerCommunicationRestrictedHandler((restrictedUntil, options) => {
      // 배너·내 제재 화면이 바로 맞춰지게 다시 불러온다.
      void queryClient.invalidateQueries({ queryKey: mySanctionsQueryRoot });
      if (options.notify === false) return;
      const now = Date.now();
      if (now - lastShownAt.current < DEDUPE_MS) return;
      lastShownAt.current = now;
      if (timer) clearTimeout(timer);
      timer = setTimeout(() => {
        appAlert('소통 제한 중이에요', restrictionNoticeMessage(restrictedUntil), [
          { text: '문의하기', onPress: () => void openSupportMail() },
          { text: '내 제재 보기', onPress: () => router.push('/(app)/sanctions') },
          { text: '확인', style: 'cancel' },
        ]);
      }, SHOW_DELAY_MS);
    });
    return () => {
      unregister();
      if (timer) clearTimeout(timer);
    };
  }, [queryClient]);

  return null;
}
