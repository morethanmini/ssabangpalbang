import { useInfiniteQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';

import {
  BORDER_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import { useDistricts } from '@/features/region/api/useRegions';
import { useAuthStore } from '@/store/authStore';

import { getCommunityPosts } from './api/getCommunityPosts';
import { communityPostsQueryRoot } from './api/useCommunityPosts';
import { recruitStudyLine } from './recruitStudyLine';

type Region = { cityCode: string | null; districtCode: string | null };
const ALL_REGION: Region = { cityCode: null, districtCode: null };

/**
 * MENTOR-06 스터디 모집 게시판. 커뮤니티 탭의 "스터디 모집"에서 쓴다. 전체·서울·서울 구 단위로 걸러 보고,
 * 글을 누르면 게시글 상세로, "스터디 보기"를 누르면 실제 스터디(신청 화면)로 간다.
 * 서버가 지금 신청받는 스터디의 글만 주므로 마감·취소된 스터디는 따로 거르지 않는다.
 */
export function RecruitBoardSection({
  onOpenPost,
  onOpenStudy,
}: {
  onOpenPost: (postId: number) => void;
  onOpenStudy: (studyId: number) => void;
}) {
  const accessToken = useAuthStore((state) => state.accessToken);
  const sessionVersion = useAuthStore((state) => state.sessionVersion);
  const [region, setRegion] = useState<Region>(ALL_REGION);
  const districtsQuery = useDistricts();
  // 키를 커뮤니티 목록 root 아래에 둬서 글 등록·수정·삭제 뒤 같이 새로 받는다.
  const postsQuery = useInfiniteQuery({
    queryKey: [
      ...communityPostsQueryRoot(sessionVersion),
      'RECRUIT',
      region.cityCode,
      region.districtCode,
    ],
    enabled: accessToken !== null,
    initialPageParam: null as string | null,
    queryFn: ({ signal, pageParam }) =>
      getCommunityPosts(
        accessToken ?? '',
        'RECRUIT',
        'LATEST',
        signal,
        sessionVersion,
        pageParam,
        region,
      ),
    getNextPageParam: (lastPage) =>
      lastPage.pageInfo.hasNext ? lastPage.pageInfo.nextCursor : undefined,
  });
  const posts = postsQuery.data?.pages.flatMap((page) => page.content) ?? [];
  const cityCode = districtsQuery.data?.cityCode ?? null;
  const chips: { key: string; label: string; region: Region }[] = [
    { key: 'ALL', label: '전체', region: ALL_REGION },
    ...(cityCode
      ? [
          {
            key: cityCode,
            label: districtsQuery.data?.cityName ?? '서울',
            region: { cityCode, districtCode: null },
          },
        ]
      : []),
    ...(districtsQuery.data?.districts ?? []).map((district) => ({
      key: district.districtCode,
      label: district.districtName,
      region: { cityCode: null, districtCode: district.districtCode },
    })),
  ];

  return (
    <View style={styles.section}>
      <Text style={styles.title}>함께 임장 갈 스터디 찾기</Text>
      <Text style={styles.mutedText}>모집글은 내 스터디 관리 화면에서 올릴 수 있어요.</Text>
      <ScrollView
        horizontal
        showsHorizontalScrollIndicator={false}
        contentContainerStyle={styles.chips}
      >
        {chips.map((chip) => {
          const selected =
            chip.region.cityCode === region.cityCode &&
            chip.region.districtCode === region.districtCode;
          return (
            <Pressable
              accessibilityRole="button"
              accessibilityState={{ selected }}
              key={chip.key}
              onPress={() => setRegion(chip.region)}
              style={[styles.chip, selected && styles.chipSelected]}
            >
              <Text style={[styles.chipText, selected && styles.chipTextSelected]}>
                {chip.label}
              </Text>
            </Pressable>
          );
        })}
      </ScrollView>

      {postsQuery.isPending ? (
        <ActivityIndicator color={PRIMARY_COLOR} style={styles.state} />
      ) : postsQuery.isError ? (
        <Pressable accessibilityRole="button" onPress={() => void postsQuery.refetch()}>
          <Text style={styles.mutedText}>모집글을 불러오지 못했어요. 눌러서 다시 시도</Text>
        </Pressable>
      ) : posts.length === 0 ? (
        <Text style={styles.mutedText}>지금 모집 중인 스터디 글이 없어요.</Text>
      ) : (
        posts.map((post) => (
          <Pressable
            accessibilityRole="button"
            key={post.postId}
            onPress={() => onOpenPost(post.postId)}
            style={({ pressed }) => [styles.row, pressed && styles.pressed]}
          >
            <View style={styles.rowBody}>
              <Text numberOfLines={1} style={styles.rowTitle}>
                {post.title}
              </Text>
              <Text numberOfLines={2} style={styles.preview}>
                {post.contentPreview}
              </Text>
              <Text numberOfLines={1} style={styles.mutedText}>
                {[post.apartment?.name, post.study ? recruitStudyLine(post.study) : null]
                  .filter(Boolean)
                  .join(' · ')}
              </Text>
            </View>
            {post.study ? (
              <Pressable
                accessibilityLabel={`${post.study.title} 스터디 보기`}
                accessibilityRole="button"
                hitSlop={8}
                onPress={() => onOpenStudy(post.study!.studyId)}
                style={({ pressed }) => [styles.studyButton, pressed && styles.pressed]}
              >
                <Text style={styles.studyButtonText}>스터디 보기</Text>
              </Pressable>
            ) : null}
          </Pressable>
        ))
      )}
      {postsQuery.hasNextPage ? (
        <Pressable
          accessibilityRole="button"
          disabled={postsQuery.isFetchingNextPage}
          onPress={() => void postsQuery.fetchNextPage()}
          style={({ pressed }) => [styles.more, pressed && styles.pressed]}
        >
          <Text style={styles.chipText}>
            {postsQuery.isFetchingNextPage ? '불러오는 중' : '더 보기'}
          </Text>
        </Pressable>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  section: {
    marginBottom: 18,
    padding: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 20,
    backgroundColor: SURFACE_COLOR,
    gap: 10,
  },
  title: { color: TEXT_COLOR, fontSize: 16, fontWeight: '900' },
  chips: { gap: 6 },
  chip: {
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 14,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
  },
  chipSelected: { backgroundColor: SOFT_GREEN_COLOR, borderColor: PRIMARY_COLOR },
  chipText: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '700' },
  chipTextSelected: { color: PRIMARY_COLOR, fontWeight: '800' },
  state: { paddingVertical: 12 },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    paddingVertical: 10,
    borderTopWidth: 1,
    borderTopColor: BORDER_COLOR,
  },
  rowBody: { flex: 1, minWidth: 0, gap: 3 },
  rowTitle: { color: TEXT_COLOR, fontSize: 14, fontWeight: '800' },
  preview: { color: TEXT_COLOR, fontSize: 13, lineHeight: 18 },
  studyButton: {
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 14,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  studyButtonText: { color: PRIMARY_COLOR, fontSize: 12, fontWeight: '800' },
  more: { alignSelf: 'center', paddingVertical: 6, paddingHorizontal: 12 },
  mutedText: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '600', lineHeight: 18 },
  pressed: { opacity: 0.65 },
});
