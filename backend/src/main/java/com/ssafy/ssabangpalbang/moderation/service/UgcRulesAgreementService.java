package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.dto.response.UgcRulesAgreementResponse;
import com.ssafy.ssabangpalbang.moderation.repository.UgcRulesAgreementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * FE-012 커뮤니티 이용 규칙 동의. 다른 회원이 보는 글을 저장하기 전에 최신 규칙에 동의했는지 서버 DB로 확인한다.
 * 앱 화면의 동의 팝업만으로는 API 직접 호출을 막지 못하기 때문이다.
 */
@Service
@RequiredArgsConstructor
public class UgcRulesAgreementService {

    /** 앱에 보여 주는 이용 규칙 문구가 바뀌면 올린다. 올리면 모든 회원이 다음 작성 전에 다시 동의해야 한다. */
    public static final int CURRENT_VERSION = 1;

    private final UgcRulesAgreementRepository repository;
    private final MemberSanctionService memberSanctionService;

    @Transactional(readOnly = true)
    public UgcRulesAgreementResponse getStatus(Long memberId) {
        return new UgcRulesAgreementResponse(CURRENT_VERSION, repository.exists(memberId, CURRENT_VERSION));
    }

    /** 앱이 본 규칙이 현재 버전이 아니면 거절한다. 예전 화면에서 누른 동의를 최신 규칙 동의로 치지 않는다. */
    @Transactional
    public UgcRulesAgreementResponse agree(Long memberId, int version) {
        if (version != CURRENT_VERSION) {
            throw new BusinessException(
                    ErrorCode.UGC_RULES_VERSION_MISMATCH,
                    Map.of("currentVersion", CURRENT_VERSION)
            );
        }
        repository.insertIfAbsent(memberId, CURRENT_VERSION);
        return new UgcRulesAgreementResponse(CURRENT_VERSION, true);
    }

    /**
     * 남에게 보이는 글을 쓰거나 고치는 API가 저장 전에 부르는 공통 검사(PM-009 #3).
     * 7일 소통 제한(BE-025)을 먼저 보고, 제한이 아니면 규칙 동의를 본다. 제한 중에도 되는 쓰기(일정 등)는 {@link #requireAgreed}만 부른다.
     */
    @Transactional(readOnly = true)
    public void requireWritable(Long memberId) {
        memberSanctionService.requireNotRestricted(memberId);
        requireAgreed(memberId);
    }

    /** 규칙 동의만 본다. 앱은 data.currentVersion으로 동의 팝업을 띄운다. */
    @Transactional(readOnly = true)
    public void requireAgreed(Long memberId) {
        if (!repository.exists(memberId, CURRENT_VERSION)) {
            throw new BusinessException(
                    ErrorCode.UGC_RULES_AGREEMENT_REQUIRED,
                    Map.of("currentVersion", CURRENT_VERSION)
            );
        }
    }
}
