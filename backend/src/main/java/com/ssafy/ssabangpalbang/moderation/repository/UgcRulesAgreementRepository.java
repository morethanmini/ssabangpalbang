package com.ssafy.ssabangpalbang.moderation.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class UgcRulesAgreementRepository {

    private final JdbcClient jdbc;

    /** 같은 버전에 이미 동의했으면 아무것도 넣지 않는다. 동의 시각은 처음 동의한 서버 시각으로 남는다. */
    public void insertIfAbsent(Long memberId, int rulesVersion) {
        jdbc.sql("""
                        INSERT INTO ugc_rules_agreement (member_id, rules_version)
                        VALUES (:memberId, :rulesVersion)
                        ON CONFLICT (member_id, rules_version) DO NOTHING
                        """)
                .param("memberId", memberId)
                .param("rulesVersion", rulesVersion)
                .update();
    }

    public boolean exists(Long memberId, int rulesVersion) {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM ugc_rules_agreement
                            WHERE member_id = :memberId AND rules_version = :rulesVersion
                        )
                        """)
                .param("memberId", memberId)
                .param("rulesVersion", rulesVersion)
                .query(Boolean.class)
                .single();
    }
}
