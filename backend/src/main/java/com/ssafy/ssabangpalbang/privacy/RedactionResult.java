package com.ssafy.ssabangpalbang.privacy;

import java.util.List;

/**
 * 가린 텍스트와 원문 기준 발견 위치다.
 */
public record RedactionResult(String text, List<PrivacyFinding> findings) {

    public RedactionResult {
        findings = List.copyOf(findings);
    }

    public boolean redacted() {
        return !findings.isEmpty();
    }
}
