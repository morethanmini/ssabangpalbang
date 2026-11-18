package com.ssafy.ssabangpalbang.moderation.consent;

import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * FE-012 커뮤니티 이용 규칙 공개 페이지. 앱을 설치하지 않았거나 로그인하지 않아도 브라우저로 볼 수 있다.
 *
 * <p>본문은 {@code community-rules/{현재 버전}.txt}이고 앱의 {@code communityRules/content.ts}와 같은 글이다
 * (프론트 {@code communityRules.test.mjs}가 두 파일을 비교한다). 규칙을 바꾸면 버전과 두 파일을 같이 바꾼다.</p>
 */
@RestController
@Tag(name = "커뮤니티 이용 규칙 웹 페이지", description = "로그인 없이 보는 이용 규칙")
public class CommunityRulesPageController {

    static final String PATH = "/community-rules";

    private static final String EMAIL_PLACEHOLDER = "{{SUPPORT_EMAIL}}";
    private static final String CONTENT_SECURITY_POLICY =
            "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; "
                    + "form-action 'none'; frame-ancestors 'none'";

    private final String page;

    public CommunityRulesPageController(
            @Value("${ssabangpalbang.account-deletion.contact-email:}") String contactEmail
    ) {
        this.page = render(readBody(contactEmail));
    }

    @GetMapping(value = PATH, produces = MediaType.TEXT_HTML_VALUE)
    @Operation(summary = "커뮤니티 이용 규칙 페이지")
    public ResponseEntity<String> page() {
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .header("Content-Security-Policy", CONTENT_SECURITY_POLICY)
                .header("Referrer-Policy", "no-referrer")
                .header("X-Content-Type-Options", "nosniff")
                .header("X-Frame-Options", "DENY")
                .body(page);
    }

    private static String readBody(String contactEmail) {
        String path = "community-rules/" + UgcRulesAgreementService.CURRENT_VERSION + ".txt";
        try {
            String body = new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8).strip();
            // 운영 메일 설정이 없으면 앱 "문의하기" 안내만 남긴다.
            return contactEmail == null || contactEmail.isBlank()
                    ? body.replace(", 또는 메일 " + EMAIL_PLACEHOLDER, "")
                    : body.replace(EMAIL_PLACEHOLDER, contactEmail.strip());
        } catch (IOException exception) {
            throw new UncheckedIOException("이용 규칙 본문을 읽지 못했습니다: " + path, exception);
        }
    }

    /** 빈 줄로 나뉜 문단 중 "- "로 시작하는 줄은 목록, "1. "처럼 번호로 시작하는 한 줄은 소제목으로 그린다. */
    private static String render(String body) {
        StringBuilder html = new StringBuilder();
        for (String block : body.split("\\n\\s*\\n")) {
            for (String line : block.strip().split("\\n")) {
                String text = HtmlUtils.htmlEscape(line.strip(), StandardCharsets.UTF_8.name());
                if (line.startsWith("- ")) {
                    html.append("<li>").append(text.substring(2)).append("</li>\n");
                } else if (line.matches("^\\d+\\. .*")) {
                    html.append("<h2>").append(text).append("</h2>\n");
                } else {
                    html.append("<p>").append(text).append("</p>\n");
                }
            }
        }
        String content = html.toString().replaceAll("((?:<li>.*</li>\\n)+)", "<ul>\n$1</ul>\n");
        return """
                <!doctype html>
                <html lang="ko">
                  <head>
                    <meta charset="utf-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1">
                    <title>싸방팔방 커뮤니티 이용 규칙</title>
                    <style>
                      body { margin: 0; font-family: system-ui, -apple-system, sans-serif; color: #0f172a;
                             background: #f8fafc; line-height: 1.7; }
                      main { max-width: 640px; margin: 0 auto; padding: 32px 16px; }
                      h1 { font-size: 24px; margin: 0 0 4px; }
                      h2 { font-size: 18px; margin: 28px 0 8px; }
                      .version { color: #475569; font-size: 14px; margin: 0 0 24px; }
                      ul { padding-left: 20px; }
                    </style>
                  </head>
                  <body>
                    <main>
                      <h1>싸방팔방 커뮤니티 이용 규칙</h1>
                      <p class="version">버전 %s</p>
                %s
                    </main>
                  </body>
                </html>
                """.formatted(UgcRulesAgreementService.CURRENT_VERSION, content);
    }
}
