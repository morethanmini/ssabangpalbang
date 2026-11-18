import Ionicons from '@expo/vector-icons/Ionicons';
import { ActivityIndicator, Pressable, StyleSheet, Text, View } from 'react-native';
import { TAB_LABEL_FONT_BOLD, TAB_LABEL_FONT_SEMIBOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  BUTTON_BACKGROUND_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  SOFT_BACKGROUND_COLOR,
} from '@/constants/colors';

/** Small secondary action using the same mint, rounded treatment as apartment sheets. */
export function AdActionButton({
  label,
  accessibilityLabel,
  onPress,
  loading = false,
  icon = 'reload-outline',
}: {
  label: string;
  accessibilityLabel: string;
  onPress: () => void;
  loading?: boolean;
  icon?: 'reload-outline' | 'chevron-down';
}) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={accessibilityLabel}
      accessibilityState={{ disabled: loading, busy: loading }}
      disabled={loading}
      onPress={loading ? undefined : onPress}
      style={({ pressed }) => [
        styles.action,
        pressed && !loading && styles.pressed,
        loading && styles.disabled,
      ]}
    >
      {loading ? (
        <ActivityIndicator size="small" color={DARK_GREEN_COLOR} />
      ) : (
        <Ionicons name={icon} size={16} color={DARK_GREEN_COLOR} />
      )}
      <Text style={styles.actionText}>{label}</Text>
    </Pressable>
  );
}

export function AdRetryState({
  title,
  onRetry,
  accessibilityLabel,
  retrying = false,
  photo = false,
}: {
  title: string;
  onRetry?: () => void;
  accessibilityLabel: string;
  retrying?: boolean;
  photo?: boolean;
}) {
  return (
    <View style={styles.panel}>
      <View style={styles.iconCircle}>
        <Ionicons
          name={photo ? 'image-outline' : 'cloud-offline-outline'}
          size={21}
          color={DARK_GREEN_COLOR}
        />
      </View>
      <View style={styles.copy}>
        <Text accessibilityRole="alert" style={styles.title}>
          {title}
        </Text>
        <Text style={styles.description}>잠시 후 다시 시도해 주세요.</Text>
      </View>
      {onRetry ? (
        <AdActionButton
          label="다시 불러오기"
          accessibilityLabel={accessibilityLabel}
          onPress={onRetry}
          loading={retrying}
        />
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  action: {
    alignSelf: 'center',
    minHeight: 44,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 7,
    paddingHorizontal: 18,
    paddingVertical: 10,
    borderRadius: 24,
    backgroundColor: BUTTON_BACKGROUND_COLOR,
    maxWidth: '100%',
  },
  actionText: {
    color: DARK_GREEN_COLOR,
    fontSize: 13,
    lineHeight: 20,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
    flexShrink: 1,
    textAlign: 'center',
  },
  pressed: { opacity: 0.74 },
  disabled: { opacity: 0.6 },
  panel: {
    width: '100%',
    minHeight: 190,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 12,
    padding: 20,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
  iconCircle: {
    width: 40,
    height: 40,
    borderRadius: 20,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: BUTTON_BACKGROUND_COLOR,
  },
  copy: { alignSelf: 'stretch', gap: 4 },
  title: {
    color: DARK_GREEN_COLOR,
    fontSize: 14,
    lineHeight: 21,
    fontFamily: TAB_LABEL_FONT_BOLD,
    textAlign: 'center',
  },
  description: { color: LABEL_COLOR, fontSize: 12, lineHeight: 18, textAlign: 'center' },
});
