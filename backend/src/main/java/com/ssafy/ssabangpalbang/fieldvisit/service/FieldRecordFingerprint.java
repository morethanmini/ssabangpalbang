package com.ssafy.ssabangpalbang.fieldvisit.service;

import com.ssafy.ssabangpalbang.fieldvisit.domain.VoiceSourceSpan;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

public final class FieldRecordFingerprint {

    private FieldRecordFingerprint() {
    }

    public static String ofText(Long checklistItemId, String textContent) {
        return hash("TEXT|" + checklistItemId + "|" + textContent.trim());
    }

    public static String ofPhoto(Long checklistItemId, Long photoFileId) {
        return hash("PHOTO|" + checklistItemId + "|" + photoFileId);
    }

    /** FE-007: 같은 반영 요청 재전송을 알아보도록 출처 범위까지 묶는다. */
    public static String ofVoiceDistribution(
            Long checklistItemId,
            String textContent,
            Long sourceRecordId,
            String sourceVersion,
            List<VoiceSourceSpan> spans
    ) {
        StringBuilder raw = new StringBuilder("VOICE|")
                .append(checklistItemId).append('|')
                .append(sourceRecordId).append('|')
                .append(sourceVersion).append('|');
        for (VoiceSourceSpan span : spans) {
            raw.append(span.seq()).append(':')
                    .append(span.charStart()).append('-')
                    .append(span.charEnd()).append(',');
        }
        return hash(raw.append('|').append(textContent.trim()).toString());
    }

    /**
     * BE-076: 사진 초안 일괄 적용 요청 내용. 항목 순서와 무관하게 같은 선택이면 같은 값이다.
     * 각 줄은 "항목ID|관찰ID|완료여부|관찰문"이다.
     */
    public static String ofPhotoDraftApply(Long draftId, List<String> entryLines) {
        // 관찰문에 구분자가 들어 있어도 섞이지 않게 줄마다 먼저 해시한다.
        List<String> sorted = entryLines.stream().map(FieldRecordFingerprint::hash).sorted().toList();
        return hash("PHOTO_DRAFT|" + draftId + "|" + String.join(",", sorted));
    }

    /** FE-007: STT 문장 버전. 분배 제안과 반영 사이에 원문이 바뀌었는지 비교한다. */
    public static String ofSourceText(String textContent) {
        return hash("STT|" + textContent);
    }

    private static String hash(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
