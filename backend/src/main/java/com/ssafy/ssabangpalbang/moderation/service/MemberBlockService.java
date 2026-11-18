package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.FollowRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.moderation.dto.response.BlockedMemberListResponse;
import com.ssafy.ssabangpalbang.moderation.repository.MemberBlockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * BE-023 개인별 사용자 차단. 차단한 회원 기준의 보호 설정이며 운영자 7일 제재(BE-025)와 별개다.
 *
 * <p>BE-024: 차단하면 양방향 팔로우를 끊는다. 쪽지는 팔로우해야 보낼 수 있어서 이것으로 같이 막힌다.
 * 차단 중 다시 팔로우하는 건 {@code MemberFollowService}가 막는다. 해제해도 팔로우는 되살리지 않는다.
 */
@Service
@RequiredArgsConstructor
public class MemberBlockService {

    private final MemberBlockRepository memberBlockRepository;
    private final MemberRepository memberRepository;
    private final FollowRepository followRepository;

    /** 새로 차단했으면 true, 이미 차단한 회원이면 false다. */
    @Transactional
    public boolean block(Long blockerId, Long targetId) {
        if (blockerId.equals(targetId)) {
            throw new BusinessException(ErrorCode.MEMBER_SELF_BLOCK_NOT_ALLOWED);
        }
        memberRepository.findById(targetId)
                .filter(target -> target.getStatus() == MemberStatus.ACTIVE
                        && target.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        boolean blocked = memberBlockRepository.insertIfAbsent(blockerId, targetId);
        followRepository.deleteRelation(blockerId, targetId);
        followRepository.deleteRelation(targetId, blockerId);
        return blocked;
    }

    /** 탈퇴 유예 중인 회원도 해제할 수 있게 대상 상태는 보지 않는다. 해제했으면 true다. */
    @Transactional
    public boolean unblock(Long blockerId, Long targetId) {
        return memberBlockRepository.delete(blockerId, targetId);
    }

    @Transactional(readOnly = true)
    public BlockedMemberListResponse getBlocks(Long blockerId, Long cursor, int size) {
        return BlockedMemberListResponse.of(
                memberBlockRepository.findPage(blockerId, cursor, size + 1),
                size
        );
    }
}
