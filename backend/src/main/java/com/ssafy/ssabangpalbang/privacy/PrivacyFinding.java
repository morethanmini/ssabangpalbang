package com.ssafy.ssabangpalbang.privacy;

/**
 * 원문에서 발견한 개인정보 위치다. 일치한 문자열은 담지 않는다.
 *
 * @param start 포함 시작 인덱스
 * @param end 제외 끝 인덱스
 */
public record PrivacyFinding(PrivacyFindingType type, int start, int end) {
}
