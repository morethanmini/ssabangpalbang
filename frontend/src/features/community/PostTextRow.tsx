import { Feather } from '@expo/vector-icons';
import { Pressable, StyleSheet, Text, View } from 'react-native';

import { MUTED_TEXT_COLOR, TEXT_COLOR } from '@/constants/colors';

type PostTextRowProps = {
  title: string;
  authorNickname: string;
  timeLabel: string;
  commentCount: number;
  likeCount: number;
  onPress: () => void;
};

// 정보·자유 게시글의 텍스트 중심 목록 행. 리포트 글은 카드형(TrendingCard)을 그대로 쓴다.
export function PostTextRow({
  title,
  authorNickname,
  timeLabel,
  commentCount,
  likeCount,
  onPress,
}: PostTextRowProps) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={title}
      onPress={onPress}
      style={({ pressed }) => [styles.row, pressed && styles.rowPressed]}
    >
      <Text numberOfLines={2} style={styles.title}>
        {title}
      </Text>
      <View style={styles.metaLine}>
        <Text numberOfLines={1} style={[styles.meta, styles.metaAuthor]}>
          {authorNickname}
        </Text>
        {timeLabel ? <Text style={styles.meta}>· {timeLabel}</Text> : null}
        <View style={styles.spacer} />
        <Feather color={MUTED_TEXT_COLOR} name="message-circle" size={13} />
        <Text style={styles.meta}>{commentCount}</Text>
        <Feather color={MUTED_TEXT_COLOR} name="heart" size={13} />
        <Text style={styles.meta}>{likeCount}</Text>
      </View>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  row: {
    paddingVertical: 14,
    paddingHorizontal: 2,
    borderBottomWidth: StyleSheet.hairlineWidth,
    borderBottomColor: 'rgba(23, 33, 28, 0.14)',
    gap: 6,
  },
  rowPressed: {
    opacity: 0.6,
  },
  title: {
    color: TEXT_COLOR,
    fontSize: 15,
    lineHeight: 21,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
    letterSpacing: -0.3,
  },
  metaLine: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
  },
  meta: {
    color: MUTED_TEXT_COLOR,
    fontSize: 12,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  metaAuthor: {
    maxWidth: '45%',
  },
  spacer: {
    flex: 1,
  },
});
