package com.ssafy.ssabangpalbang.chat.config;

import org.springframework.messaging.simp.stomp.StompHeaders;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 클라이언트가 받은 STOMP MESSAGE 프레임 헤더에 차단 관계(서버 내부 정보)가 새지 않았는지 판정한다.
 *
 * <p>헤더 전체 문자열에 회원 id 숫자가 들어 있는지만 보면, 브로커가 무작위로 만드는 {@code message-id}
 * (예: {@code 73174636-1e0b-4bf5-9111-d8c993020158-25})에 같은 숫자가 우연히 들어가 실패한다(Jenkins #224).
 * 그래서 다음을 각각 확인한다.</p>
 * <ul>
 *   <li>헤더 이름은 STOMP MESSAGE 프레임 표준 헤더만 허용한다. 내부 헤더가 다른 이름으로 새도 잡힌다.</li>
 *   <li>{@code message-id}를 뺀 헤더 값에 숨긴 회원 id가 독립된 숫자로 나오면 안 된다.</li>
 *   <li>{@code message-id}는 브로커 형식(영숫자·하이픈)이어야 한다. 집합·목록 표기({@code [}, {@code ,})가 섞이면 실패한다.</li>
 * </ul>
 */
final class StompFrameLeakAssertions {

    static final Set<String> ALLOWED_MESSAGE_HEADERS = Set.of(
            "destination", "content-type", "subscription", "message-id", "content-length"
    );

    private static final String MESSAGE_ID = "message-id";
    private static final Pattern BROKER_MESSAGE_ID = Pattern.compile("[A-Za-z0-9-]+");

    private StompFrameLeakAssertions() {
    }

    /** 위반 내용을 돌려준다. 비어 있으면 새지 않은 것이다. */
    static List<String> leaks(StompHeaders headers, Set<Long> hiddenMemberIds) {
        List<String> leaks = new ArrayList<>();
        for (Map.Entry<String, List<String>> header : headers.entrySet()) {
            String name = header.getKey();
            List<String> values = header.getValue() == null ? List.of() : header.getValue();
            if (!ALLOWED_MESSAGE_HEADERS.contains(name)) {
                leaks.add("unexpected header " + name + "=" + values);
                continue;
            }
            for (String value : values) {
                if (MESSAGE_ID.equals(name)) {
                    if (value == null || !BROKER_MESSAGE_ID.matcher(value).matches()) {
                        leaks.add("message-id not in broker format: " + value);
                    }
                    continue;
                }
                for (Long memberId : hiddenMemberIds) {
                    if (value != null && containsStandaloneNumber(value, memberId)) {
                        leaks.add("member id " + memberId + " in header " + name + "=" + value);
                    }
                }
            }
        }
        return leaks;
    }

    private static boolean containsStandaloneNumber(String value, long number) {
        return Pattern.compile("(?<![0-9])" + number + "(?![0-9])").matcher(value).find();
    }
}
