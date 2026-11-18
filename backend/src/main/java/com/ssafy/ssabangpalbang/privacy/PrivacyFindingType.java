package com.ssafy.ssabangpalbang.privacy;

/**
 * BE-010 공개 텍스트에서 가리는 개인정보 유형과 치환 문구다.
 */
public enum PrivacyFindingType {
    /** 주민등록번호 형식. */
    RESIDENT_NUMBER("[식별번호 비공개]"),
    /** 이메일 주소. */
    EMAIL("[이메일 비공개]"),
    /** 휴대전화·지역번호·인터넷전화. 1588류 대표번호는 제외한다. */
    PHONE("[연락처 비공개]"),
    /** 동·호수처럼 개인 주거 위치를 특정하는 번호. */
    UNIT_NUMBER("[호수 비공개]");

    private final String replacement;

    PrivacyFindingType(String replacement) {
        this.replacement = replacement;
    }

    public String replacement() {
        return replacement;
    }
}
