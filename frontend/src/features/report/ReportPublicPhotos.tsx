import Ionicons from '@expo/vector-icons/Ionicons';
import { Image } from 'expo-image';
import { Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';

import type { ReportDetailPublication } from './publication';

const INK = '#12211C';
const DEEP_MINT = '#00B583';
const MUTED = '#7A8B84';
const SOFT_BACKGROUND = '#EEF2F8';

/**
 * 리포트 상세의 공개 사진(FE-047). 참여자 전원 동의·사진 작성자 승인·스터디장 공개를 마친
 * 공개본의 비식별 사본만 보여 준다. 스터디에 참여하지 않은 회원도 같은 사진을 본다.
 */
export function ReportPublicPhotos({
  onOpenPublication,
  publication,
}: {
  onOpenPublication: (publicationId: number) => void;
  publication: ReportDetailPublication;
}) {
  const { photos } = publication;

  return (
    <View style={styles.section}>
      <Text style={styles.title}>
        임장 사진 <Text style={styles.accent}>{photos.length}장</Text>을{`\n`}
        함께 볼 수 있어요
      </Text>
      <ScrollView
        contentContainerStyle={styles.strip}
        horizontal
        showsHorizontalScrollIndicator={false}
      >
        {photos.map((photo) =>
          photo.url ? (
            <Image
              accessibilityLabel={`${photo.category} 사진`}
              contentFit="cover"
              key={photo.photoId}
              source={{ uri: photo.url }}
              style={styles.photo}
            />
          ) : (
            <View key={photo.photoId} style={[styles.photo, styles.photoMissing]}>
              <Ionicons color={MUTED} name="image-outline" size={22} />
              <Text style={styles.photoMissingText}>사진을 불러오지 못했어요</Text>
            </View>
          ),
        )}
      </ScrollView>
      <Text style={styles.notice}>
        얼굴·차량 번호판을 가린 사본이고, 찍은 사람이 공개를 승인한 사진만 보여요.
      </Text>
      <Pressable
        accessibilityHint="공개된 분석과 사진을 한 화면에서 봐요"
        accessibilityRole="button"
        hitSlop={6}
        onPress={() => onOpenPublication(publication.publicationId)}
        style={({ pressed }) => [styles.link, pressed && styles.pressed]}
      >
        <Text style={styles.linkText}>공개 리포트 전체 보기</Text>
        <Ionicons color={DEEP_MINT} name="chevron-forward" size={15} />
      </Pressable>
    </View>
  );
}

const styles = StyleSheet.create({
  section: { paddingTop: 32 },
  title: {
    paddingHorizontal: 26,
    color: INK,
    fontFamily: 'NotoSansKR_900Black',
    fontSize: 24,
    lineHeight: 32,
    letterSpacing: -0.55,
  },
  accent: { color: DEEP_MINT },
  strip: { paddingHorizontal: 26, paddingTop: 18, gap: 10 },
  photo: { width: 148, height: 148, borderRadius: 16, backgroundColor: SOFT_BACKGROUND },
  photoMissing: { alignItems: 'center', justifyContent: 'center', gap: 6, padding: 10 },
  photoMissingText: { color: MUTED, fontSize: 11, fontWeight: '600', textAlign: 'center' },
  notice: { paddingHorizontal: 26, marginTop: 12, color: MUTED, fontSize: 12, lineHeight: 18 },
  link: {
    marginHorizontal: 26,
    marginTop: 10,
    flexDirection: 'row',
    alignItems: 'center',
    alignSelf: 'flex-start',
    gap: 2,
  },
  linkText: { color: DEEP_MINT, fontSize: 13, fontWeight: '800' },
  pressed: { opacity: 0.7 },
});
