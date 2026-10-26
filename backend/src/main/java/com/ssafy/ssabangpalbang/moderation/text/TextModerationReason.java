package com.ssafy.ssabangpalbang.moderation.text;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;

/**
 * BE-028 커뮤니티 글 자동 점검 사유. {@code blocking=true}면 저장하지 않고, false면 저장한 뒤
 * 운영자 검토용 자동 신고(content_report, source=AUTO_MODERATION)를 남긴다.
 */
public enum TextModerationReason {

    /** 주민등록번호 형식. */
    RESIDENT_NUMBER(true, ContentReportReason.PRIVACY, "주민등록번호처럼 보이는 숫자"),
    /** 휴대전화 번호(개인 연락처). 지역번호·대표번호는 검토로만 보낸다. */
    MOBILE_PHONE(true, ContentReportReason.PRIVACY, "개인 휴대전화 번호"),
    /** 오픈채팅·텔레그램·디스코드 초대 링크. */
    SPAM_LINK(true, ContentReportReason.SPAM, "오픈채팅·메신저 초대 링크"),
    /** 불법 도박·조건만남 홍보 표현. */
    ILLEGAL(true, ContentReportReason.SEXUAL_ILLEGAL, "불법 도박·조건만남 홍보 표현"),
    /** 욕설·비하 표현. 문맥 오탐이 있어 저장은 하고 검토로 보낸다. */
    ABUSE(false, ContentReportReason.ABUSE, "욕설·비하 표현"),
    /** 마약·온라인카지노·출장안마 등 신고·논의에도 나오는 불법 관련 표현. */
    ILLEGAL_MENTION(false, ContentReportReason.SEXUAL_ILLEGAL, "불법 관련 표현"),
    /** 이메일·지역번호. 동·호수만 있는 글은 보내지 않는다. */
    PRIVACY_REVIEW(false, ContentReportReason.PRIVACY, "연락처·이메일"),
    /** 단축 주소. 공지 공유에도 쓰여 검토만 한다. */
    SHORT_LINK(false, ContentReportReason.SPAM, "단축 주소"),
    /** 링크가 많은 글. */
    LINK_FLOOD(false, ContentReportReason.SPAM, "많은 링크");

    private final boolean blocking;
    private final ContentReportReason reportReason;
    private final String label;

    TextModerationReason(boolean blocking, ContentReportReason reportReason, String label) {
        this.blocking = blocking;
        this.reportReason = reportReason;
        this.label = label;
    }

    public boolean blocking() {
        return blocking;
    }

    public ContentReportReason reportReason() {
        return reportReason;
    }

    /** 사용자 안내 문구에 쓰는 짧은 이름. 탐지된 원문은 담지 않는다. */
    public String label() {
        return label;
    }
}
