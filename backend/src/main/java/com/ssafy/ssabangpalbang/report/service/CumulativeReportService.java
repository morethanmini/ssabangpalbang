package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.apartment.repository.ApartmentRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.report.dto.response.CumulativeReportResponse;
import com.ssafy.ssabangpalbang.report.repository.CumulativeReportQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Map;

/**
 * AI-011(S15P31F104-49) 같은 단지 누적 리포트. 저장하지 않고 조회할 때마다 열람 가능한 최근 리포트로 다시 만든다.
 * 그래서 원본이 삭제·취소·재생성 중이면 다음 조회부터 바로 빠지고, 오래된 누적본을 최신처럼 주지 않는다(BE-014).
 * 저장된 파생본이 없으므로 파생본 ID, 무효화 잡, 중복 생성 요청도 없다.
 */
@Service
@RequiredArgsConstructor
public class CumulativeReportService {

    private final MemberRepository memberRepository;
    private final ApartmentRepository apartmentRepository;
    private final CumulativeReportQueryRepository cumulativeReportQueryRepository;
    private final CumulativeReportAssembler assembler;
    private final Clock clock;

    @Transactional(readOnly = true)
    public CumulativeReportResponse getCumulative(Long memberId, Long apartmentId) {
        memberRepository.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (!apartmentRepository.existsById(apartmentId)) {
            throw new BusinessException(
                    ErrorCode.APARTMENT_NOT_FOUND,
                    Map.of("apartmentId", apartmentId)
            );
        }
        return assembler.assemble(
                apartmentId,
                cumulativeReportQueryRepository.findRecentSources(apartmentId),
                clock.instant(),
                cumulativeReportQueryRepository.countRefreshingSources(apartmentId)
        );
    }
}
