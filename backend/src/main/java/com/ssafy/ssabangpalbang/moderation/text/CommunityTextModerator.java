package com.ssafy.ssabangpalbang.moderation.text;

import com.ssafy.ssabangpalbang.privacy.PrivacyFinding;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BE-028(S15P31F104-114) 커뮤니티 게시글·댓글을 저장 전에 규칙으로 점검한다.
 *
 * <ul>
 *   <li>서버 안의 규칙만 쓴다. 글을 외부 서비스로 보내지 않는다.</li>
 *   <li>오탐이 적은 것(주민번호·휴대전화·메신저 초대 링크·도박·조건만남 홍보 표현)만 저장을 막고, 문맥에 따라
 *       정상일 수 있는 것(욕설, 신고·논의에도 나오는 불법 표현, 이메일·지역번호, 단축 주소, 많은 링크)은 저장한 뒤
 *       운영자 검토로 보낸다. 동·호수만 있는 글은 단지 이야기에 흔해 검토로도 보내지 않는다.</li>
 *   <li>욕설은 띄어쓰기 단위 낱말 안에서만 비교한다("공사 시 발생"은 걸리지 않는다). 낱말 안에 숫자·기호를 끼우거나
 *       ("씨1발") 한 글자씩 띄워 쓰는("씨 발") 회피는 잡는다.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class CommunityTextModerator {

    private static final int LINK_FLOOD_THRESHOLD = 4;

    /** 한글·자모·영문만 남긴다. */
    private static final Pattern NOT_LETTER = Pattern.compile("[^가-힣ㄱ-ㅎㅏ-ㅣa-z]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** 정상 낱말이 욕설 낱말을 품는 경우. 비교 전에 지운다. */
    private static final List<String> ABUSE_FALSE_FRIENDS = List.of(
            "시발점", "시발역", "시발택시", "시발자동차"
    );

    private static final List<String> ABUSE_WORDS = List.of(
            "씨발", "시발", "씨빨", "씨바", "ㅅㅂ", "ㅆㅂ", "개새끼", "개새기", "개색기", "병신", "ㅂㅅ",
            "좆", "지랄", "엠창", "느금마", "니애미", "니애비", "미친놈", "미친년"
    );

    /** 홍보에만 쓰이는 표현. 띄어 써도 잡도록 글 전체를 붙여 비교한다. */
    private static final List<String> ILLEGAL_PROMOTION_WORDS = List.of(
            "사설토토", "토토사이트", "바카라사이트", "카지노사이트", "조건만남"
    );

    /** 신고·논의에도 나오는 표현("마약 판매하는 것 같아 신고했어요"). 저장하고 검토로 보낸다. */
    private static final Pattern ILLEGAL_MENTION = Pattern.compile(
            "필로폰|마약판매|마약구매|대마초판매|온라인카지노|출장안마(?!의자|기)|출장마사지"
    );

    private static final Pattern URL = Pattern.compile(
            "(?i)(?<![a-z0-9@._\\-])(?:https?://)?((?:[a-z0-9-]+\\.)+([a-z]{2,}))(?::\\d+)?(?:/[^\\s]*)?"
    );

    /** 파일 이름("photo.jpg")은 링크로 세지 않는다. */
    private static final Set<String> FILE_EXTENSIONS = Set.of(
            "jpg", "jpeg", "png", "gif", "webp", "heic", "bmp", "pdf", "hwp", "hwpx", "doc", "docx", "xls",
            "xlsx", "ppt", "pptx", "zip", "txt", "csv", "mp3", "mp4", "mov", "avi", "js", "ts", "java", "py"
    );

    /** 메신저 초대·오픈채팅. 정상 공유에 거의 쓰이지 않아 저장을 막는다. */
    private static final List<String> INVITE_HOSTS = List.of(
            "open.kakao.com", "t.me", "telegram.me", "discord.gg"
    );

    /** 단축 주소. 공지 공유에도 쓰여 저장하고 검토로 보낸다. */
    private static final List<String> SHORTENER_HOSTS = List.of(
            "bit.ly", "han.gl", "me2.do", "url.kr", "tinyurl.com", "goo.gl", "t.ly", "vo.la", "buly.kr"
    );

    private final PublicTextPrivacyInspector privacyInspector;

    public TextModerationResult inspect(String... texts) {
        Set<TextModerationReason> reasons = EnumSet.noneOf(TextModerationReason.class);
        int linkCount = 0;
        for (String text : texts) {
            if (text == null || text.isBlank()) {
                continue;
            }
            inspectPrivacy(text, reasons);
            linkCount += inspectLinks(text, reasons);
            inspectIllegal(text, reasons);
            inspectAbuse(text, reasons);
        }
        if (linkCount >= LINK_FLOOD_THRESHOLD) {
            reasons.add(TextModerationReason.LINK_FLOOD);
        }
        return reasons.isEmpty() ? TextModerationResult.CLEAN : new TextModerationResult(reasons);
    }

    private void inspectPrivacy(String text, Set<TextModerationReason> reasons) {
        for (PrivacyFinding finding : privacyInspector.inspect(text)) {
            switch (finding.type()) {
                case RESIDENT_NUMBER -> reasons.add(TextModerationReason.RESIDENT_NUMBER);
                case PHONE -> reasons.add(isMobile(text.substring(finding.start(), finding.end()))
                        ? TextModerationReason.MOBILE_PHONE
                        : TextModerationReason.PRIVACY_REVIEW);
                case EMAIL -> reasons.add(TextModerationReason.PRIVACY_REVIEW);
                case UNIT_NUMBER -> {
                    // "1203호 앞 택배"처럼 단지 이야기에 흔해 검토로도 보내지 않는다.
                }
            }
        }
    }

    private static boolean isMobile(String phone) {
        String digits = phone.replaceAll("\\D", "");
        return digits.matches("01[016-9]\\d{7,8}") || digits.matches("820?1[016-9]\\d{7,8}");
    }

    private static int inspectLinks(String text, Set<TextModerationReason> reasons) {
        int count = 0;
        Matcher matcher = URL.matcher(text);
        while (matcher.find()) {
            String tld = matcher.group(2).toLowerCase(Locale.ROOT);
            boolean hasScheme = matcher.group().regionMatches(true, 0, "http", 0, 4);
            if (!hasScheme && FILE_EXTENSIONS.contains(tld)) {
                continue;
            }
            count++;
            String host = matcher.group(1).toLowerCase(Locale.ROOT);
            if (matchesHost(host, INVITE_HOSTS)) {
                reasons.add(TextModerationReason.SPAM_LINK);
            } else if (matchesHost(host, SHORTENER_HOSTS)) {
                reasons.add(TextModerationReason.SHORT_LINK);
            }
        }
        return count;
    }

    private static boolean matchesHost(String host, List<String> hosts) {
        return hosts.stream().anyMatch(candidate -> host.equals(candidate) || host.endsWith("." + candidate));
    }

    private static void inspectIllegal(String text, Set<TextModerationReason> reasons) {
        String squashed = squash(text);
        if (ILLEGAL_PROMOTION_WORDS.stream().anyMatch(squashed::contains)) {
            reasons.add(TextModerationReason.ILLEGAL);
        } else if (ILLEGAL_MENTION.matcher(squashed).find()) {
            reasons.add(TextModerationReason.ILLEGAL_MENTION);
        }
    }

    private static void inspectAbuse(String text, Set<TextModerationReason> reasons) {
        for (String word : abuseCandidates(text)) {
            String candidate = word;
            for (String falseFriend : ABUSE_FALSE_FRIENDS) {
                candidate = candidate.replace(falseFriend, "");
            }
            String checked = candidate;
            if (ABUSE_WORDS.stream().anyMatch(checked::contains)) {
                reasons.add(TextModerationReason.ABUSE);
                return;
            }
        }
    }

    /**
     * 띄어쓰기 단위 낱말(기호·숫자 제거)과, 한 글자짜리 낱말이 이어진 묶음("씨 발" → "씨발")을 돌려준다.
     * 두 글자 이상 낱말끼리는 붙이지 않아 "아저씨 바로", "병 신고"가 욕설이 되지 않는다.
     */
    static List<String> abuseCandidates(String text) {
        List<String> candidates = new ArrayList<>();
        StringBuilder singles = new StringBuilder();
        for (String token : WHITESPACE.split(text.toLowerCase(Locale.ROOT))) {
            String word = NOT_LETTER.matcher(token).replaceAll("");
            if (word.isEmpty()) {
                continue;
            }
            candidates.add(word);
            if (word.length() == 1) {
                singles.append(word);
                continue;
            }
            flushSingles(singles, candidates);
        }
        flushSingles(singles, candidates);
        return candidates;
    }

    private static void flushSingles(StringBuilder singles, List<String> candidates) {
        if (singles.length() > 1) {
            candidates.add(singles.toString());
        }
        singles.setLength(0);
    }

    private static String squash(String text) {
        return NOT_LETTER.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
    }
}
