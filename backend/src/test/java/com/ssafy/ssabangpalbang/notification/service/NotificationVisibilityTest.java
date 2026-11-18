package com.ssafy.ssabangpalbang.notification.service;

import com.ssafy.ssabangpalbang.moderation.repository.MemberBlockRepository;
import com.ssafy.ssabangpalbang.notification.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationVisibilityTest {

    @Mock MemberBlockRepository memberBlockRepository;
    @Mock NotificationRepository notificationRepository;
    @InjectMocks NotificationVisibility visibility;

    @Test
    void 차단_목록이_비면_NOT_IN에_넘길_안전값_0을_돌려준다() {
        when(memberBlockRepository.findBlockedIds(1L)).thenReturn(List.of());

        assertThat(visibility.hiddenActorIds(1L)).containsExactly(0L);
    }

    @Test
    void 회원_ID만_주면_차단_목록을_읽어_센다() {
        when(memberBlockRepository.findBlockedIds(1L)).thenReturn(List.of(7L));
        when(notificationRepository.countVisibleUnread(1L, List.of(7L))).thenReturn(3L);

        assertThat(visibility.countVisibleUnread(1L)).isEqualTo(3L);
    }

    @Test
    void 숨김_목록을_받으면_차단_목록을_다시_읽지_않는다() {
        when(notificationRepository.countVisibleUnread(1L, List.of(7L, 8L))).thenReturn(2L);

        assertThat(visibility.countVisibleUnread(1L, List.of(7L, 8L))).isEqualTo(2L);
        verify(notificationRepository).countVisibleUnread(1L, List.of(7L, 8L));
        verifyNoInteractions(memberBlockRepository);
    }
}
