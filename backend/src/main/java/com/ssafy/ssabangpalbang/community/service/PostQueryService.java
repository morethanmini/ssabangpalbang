package com.ssafy.ssabangpalbang.community.service;

import com.ssafy.ssabangpalbang.community.domain.PostAttachment;
import com.ssafy.ssabangpalbang.community.domain.BoardType;
import com.ssafy.ssabangpalbang.community.dto.request.PostListCondition;
import com.ssafy.ssabangpalbang.community.dto.request.PostSort;
import com.ssafy.ssabangpalbang.community.dto.response.CursorPageInfoResponse;
import com.ssafy.ssabangpalbang.community.dto.response.PostDetailResponse;
import com.ssafy.ssabangpalbang.community.dto.response.PostListItemResponse;
import com.ssafy.ssabangpalbang.community.dto.response.PostListResponse;
import com.ssafy.ssabangpalbang.community.dto.response.PostRecruitStudyResponse;
import com.ssafy.ssabangpalbang.community.repository.PostAttachmentRepository;
import com.ssafy.ssabangpalbang.community.repository.PostCommandRepository;
import com.ssafy.ssabangpalbang.community.repository.PostListFilter;
import com.ssafy.ssabangpalbang.community.repository.PostQueryRepository;
import com.ssafy.ssabangpalbang.community.repository.projection.PostDetailRow;
import com.ssafy.ssabangpalbang.community.repository.projection.PostInteractionRow;
import com.ssafy.ssabangpalbang.community.repository.projection.PostListCardRow;
import com.ssafy.ssabangpalbang.community.repository.projection.PostListKeyRow;
import com.ssafy.ssabangpalbang.community.repository.projection.PostReactionCountRow;
import com.ssafy.ssabangpalbang.community.support.PostCursor;
import com.ssafy.ssabangpalbang.community.support.PostCursorCodec;
import com.ssafy.ssabangpalbang.community.support.PostResponseAssembler;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.service.MediaFileQueryPort;
import com.ssafy.ssabangpalbang.media.service.MediaFileSnapshot;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.moderation.repository.MemberBlockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

@Service
@RequiredArgsConstructor
public class PostQueryService {

    private final MemberRepository memberRepository;
    private final PostCommandRepository postCommandRepository;
    private final PostQueryRepository postQueryRepository;
    private final PostAttachmentRepository postAttachmentRepository;
    private final MediaFileQueryPort mediaFileQueryPort;
    private final PostResponseAssembler postResponseAssembler;
    private final PostCursorCodec postCursorCodec;
    private final MemberBlockRepository memberBlockRepository;

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public PostListResponse getPosts(
            Long memberId,
            PostListCondition condition
    ) {
        validateActiveMember(memberId);

        PostListCondition normalized = condition.normalize();
        validateListRequest(normalized);
        BoardType boardType = parseBoardType(normalized.boardType());
        PostListFilter filter = parseFilter(normalized, boardType);
        PostSort sort = PostSort.parse(normalized.sort());
        String filterHash = postCursorCodec.filterHash(
                boardType,
                sort,
                normalized.keyword(),
                filterKey(filter)
        );
        PostCursor cursor = normalized.cursor() == null
                ? null
                : postCursorCodec.decode(
                        normalized.cursor(),
                        sort,
                        filterHash
                );

        List<PostListKeyRow> fetchedKeys =
                postQueryRepository.findListKeys(
                        boardType,
                        sort,
                        normalized.keyword(),
                        cursor,
                        normalized.size() + 1,
                        memberBlockRepository.findBlockedIds(memberId),
                        filter
                );
        boolean hasNext = fetchedKeys.size() > normalized.size();
        List<PostListKeyRow> pageKeys = hasNext
                ? List.copyOf(fetchedKeys.subList(
                        0,
                        normalized.size()
                ))
                : List.copyOf(fetchedKeys);
        List<Long> postIds = pageKeys.stream()
                .map(PostListKeyRow::postId)
                .toList();

        List<PostListCardRow> rows =
                postQueryRepository.findListCards(postIds);
        List<PostReactionCountRow> reactions =
                postQueryRepository.findReactionCounts(postIds, memberId);
        List<PostAttachment> attachments = postIds.isEmpty()
                ? List.of()
                : postAttachmentRepository
                .findAllByPostIdInOrderByPostIdAscDisplayOrderAscIdAsc(
                        postIds
                );
        List<Long> fileIds = attachments.stream()
                .map(PostAttachment::getFileId)
                .distinct()
                .toList();
        List<MediaFileSnapshot> files = fileIds.isEmpty()
                ? List.of()
                : mediaFileQueryPort.findAllById(fileIds);

        List<PostListItemResponse> content = withRecruitStudies(
                postResponseAssembler.assembleList(
                        pageKeys,
                        rows,
                        memberId,
                        reactions,
                        attachments,
                        files
                )
        );
        boolean effectiveHasNext = hasNext && !content.isEmpty();
        String nextCursor = effectiveHasNext
                ? encodeNextCursor(
                        pageKeys,
                        content.get(content.size() - 1).postId(),
                        sort,
                        filterHash
                )
                : null;

        return new PostListResponse(
                boardType == null ? null : boardType.name(),
                sort.name(),
                normalized.keyword(),
                content,
                new CursorPageInfoResponse(
                        normalized.size(),
                        nextCursor,
                        effectiveHasNext
                )
        );
    }

    @Transactional
    public PostDetailResponse getDetail(Long memberId, Long postId) {
        validateActiveMember(memberId);

        OptionalLong updatedViewCount =
                postCommandRepository.incrementViewCountIfVisible(postId);
        if (updatedViewCount.isEmpty()) {
            throw new BusinessException(ErrorCode.POST_NOT_FOUND);
        }

        // 차단한 작성자의 글은 없는 글처럼 다룬다. 예외로 끝나면 위 조회수 증가도 롤백된다.
        PostDetailRow row = postQueryRepository
                .findVisibleDetail(postId)
                .filter(detail -> !memberBlockRepository.exists(
                        memberId,
                        detail.authorId()
                ))
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.POST_NOT_FOUND
                ));
        PostInteractionRow interactions = postQueryRepository
                .findInteractions(postId, memberId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.POST_NOT_FOUND
                ));
        List<PostAttachment> attachments = postAttachmentRepository
                .findAllByPostIdOrderByDisplayOrderAscIdAsc(postId);
        List<MediaFileSnapshot> files = mediaFileQueryPort.findAllById(
                attachments.stream()
                        .map(PostAttachment::getFileId)
                        .toList()
        );

        PostDetailResponse detail = postResponseAssembler.assembleDetail(
                row,
                memberId,
                updatedViewCount.getAsLong(),
                interactions,
                attachments,
                files
        );
        return row.boardType() == BoardType.RECRUIT
                ? detail.withStudy(postQueryRepository
                        .findRecruitStudies(List.of(postId))
                        .get(postId))
                : detail;
    }

    private void validateActiveMember(Long memberId) {
        memberRepository.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.MEMBER_NOT_FOUND
                ));
    }

    private void validateListRequest(PostListCondition condition) {
        int keywordLength = condition.keyword() == null
                ? 0
                : condition.keyword().codePointCount(
                        0,
                        condition.keyword().length()
                );
        if (keywordLength > 100) {
            throw new BusinessException(
                    ErrorCode.INVALID_INPUT_VALUE,
                    Map.of(
                            "field", "keyword",
                            "reason", "검색어는 100자 이하여야 합니다."
                    )
            );
        }
        if (condition.size() < 1 || condition.size() > 50) {
            throw new BusinessException(
                    ErrorCode.INVALID_INPUT_VALUE,
                    Map.of(
                            "field", "size",
                            "reason", "페이지 크기는 1~50이어야 합니다."
                    )
            );
        }
    }

    /**
     * MENTOR-06 목록 필터. 지역·단지는 어느 게시판에서나, 모집 상태는 모집 게시판에서만 뜻이 있다.
     * 모집 게시판은 따로 말하지 않으면 지금 신청받는 스터디의 글만 낸다.
     */
    private PostListFilter parseFilter(
            PostListCondition condition,
            BoardType boardType
    ) {
        String cityCode = condition.cityCode();
        String districtCode = condition.districtCode();
        if (cityCode != null && !cityCode.matches("\\d{2}")) {
            throw invalidFilter("cityCode", "시도 코드는 숫자 2자리여야 합니다.");
        }
        if (districtCode != null && (!districtCode.matches("\\d{5}")
                || (cityCode != null && !districtCode.startsWith(cityCode)))) {
            throw invalidFilter(
                    "districtCode",
                    "시군구 코드는 시도 코드로 시작하는 숫자 5자리여야 합니다."
            );
        }
        String recruitmentStatus = condition.recruitmentStatus();
        if (recruitmentStatus != null
                && !recruitmentStatus.equals("RECRUITING")
                && !recruitmentStatus.equals("ALL")) {
            throw invalidFilter(
                    "recruitmentStatus",
                    "모집 상태는 RECRUITING 또는 ALL이어야 합니다."
            );
        }
        return new PostListFilter(
                districtCode != null ? districtCode : cityCode,
                condition.apartmentId(),
                boardType == BoardType.RECRUIT
                        && !"ALL".equals(recruitmentStatus)
        );
    }

    private BusinessException invalidFilter(String field, String reason) {
        return new BusinessException(
                ErrorCode.INVALID_INPUT_VALUE,
                Map.of("field", field, "reason", reason)
        );
    }

    /** 커서가 다른 필터의 목록에서 재사용되지 않게 필터를 해시에 넣는다. 필터가 없으면 빈 문자열(예전 커서와 호환). */
    private String filterKey(PostListFilter filter) {
        if (filter.equals(PostListFilter.NONE)) {
            return "";
        }
        return filter.regionPrefix() + "|" + filter.apartmentId()
                + "|" + filter.recruitingOnly();
    }

    private List<PostListItemResponse> withRecruitStudies(
            List<PostListItemResponse> content
    ) {
        List<Long> recruitPostIds = content.stream()
                .filter(item -> item.boardType() == BoardType.RECRUIT)
                .map(PostListItemResponse::postId)
                .toList();
        if (recruitPostIds.isEmpty()) {
            return content;
        }
        Map<Long, PostRecruitStudyResponse> studies =
                postQueryRepository.findRecruitStudies(recruitPostIds);
        return content.stream()
                .map(item -> item.withStudy(studies.get(item.postId())))
                .toList();
    }

    private BoardType parseBoardType(String value) {
        if (value == null) {
            return null;
        }
        try {
            return BoardType.valueOf(value);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(
                    ErrorCode.POST_BOARD_TYPE_INVALID,
                    Map.of(
                            "field", "boardType",
                            "allowedValues", List.of(
                                    "INFORMATION",
                                    "FREE",
                                    "RECRUIT"
                            )
                    )
            );
        }
    }

    private String encodeNextCursor(
            List<PostListKeyRow> pageKeys,
            Long lastPostId,
            PostSort sort,
            String filterHash
    ) {
        PostListKeyRow lastKey = pageKeys.stream()
                .filter(key -> key.postId().equals(lastPostId))
                .findFirst()
                .orElseThrow();
        PostCursor cursor = sort == PostSort.HOT
                ? PostCursor.hot(
                        lastKey.hotScore(),
                        lastKey.createdAt(),
                        lastKey.postId(),
                        filterHash
                )
                : PostCursor.latest(
                        lastKey.createdAt(),
                        lastKey.postId(),
                        filterHash
                );
        return postCursorCodec.encode(cursor);
    }
}
