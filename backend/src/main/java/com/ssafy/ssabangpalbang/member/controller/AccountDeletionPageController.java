package com.ssafy.ssabangpalbang.member.controller;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.auth.domain.SocialProvider;
import com.ssafy.ssabangpalbang.member.service.WebAccountDeletionService;
import com.ssafy.ssabangpalbang.member.service.WebSocialAccountDeletionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Google Play Console에 등록하는 계정 삭제 요청 페이지다. 앱을 지운 사용자도 브라우저만으로
 * 탈퇴를 요청하고 처리 상태를 확인할 수 있다.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "계정 삭제 웹 페이지", description = "앱 없이 브라우저에서 계정 삭제 요청")
public class AccountDeletionPageController {

    static final String PATH = "/account/delete";

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy년 M월 d일 HH:mm");
    private static final String CONTENT_SECURITY_POLICY =
            "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; "
                    + "form-action 'self'; frame-ancestors 'none'";
    // 파기 범위 안내. MemberDataPurgeRepository와 docs/API.md "회원 탈퇴" 처리 기준이 같은 항목을 말해야 한다.
    private static final String DELETION_NOTICE = """
            <ul>
              <li>요청 후 <b>14일 동안</b>은 앱에서 다시 로그인하면 계정을 복구할 수 있어요.</li>
              <li>14일이 지나면 이메일·닉네임·비밀번호, 소셜 로그인 연결, 관심 단지·리포트 찜,
                  팔로우·차단 목록, 받은 알림, 내가 보낸 팔로우·스터디 신청 알림, 스터디 신청 소개글,
                  챗봇 대화, 임장 기록(메모·사진·음성), 리포트 음성 파일, 받은 스터디원 평가를 지우고 계정 정보를 익명 처리해요.</li>
              <li>작성한 게시글·댓글·채팅·스터디원 평가·아파트 리뷰와 보낸 쪽지는 남아요.
                  게시글·댓글·아파트 리뷰는 작성자가 "탈퇴한 회원"으로, 채팅과 보낸 쪽지는 익명화된 닉네임(탈퇴회원#…)으로 보여요.
                  스터디원 평가에는 원래 작성자가 보이지 않아요.
                  함께 지우려면 아래에서 선택해 주세요. 선택하면 제목·본문까지 지워요.</li>
              <li>스터디장으로 만든 스터디의 제목·소개·공지·모임 장소는 스터디원과 함께 쓴 공동 기록이라 남아요.</li>
              <li>이미 만들어진 임장 리포트는 스터디의 공동 결과물이라 남아요.</li>
              <li>탈퇴 요청 후 상담 문의의 연락처 열람·추가 전달을 중지하고, 14일 뒤 원본 연락처를 파기해요.
                  이미 전달한 업체 사본은 삭제 필요·요청·확인을 따로 추적하고, 동의·전달 증빙은 고지된 기간 동안 보관해요.</li>
              <li>신고 기록은 처리 후 1년 동안 보관하고, 신고한 사람과의 연결은 끊어요.</li>
              <li>위치정보 이용 기록(시각·목적, 좌표 없음)은 정해진 보존 기간 동안 남았다가 지워져요.</li>
              <li>스터디장으로 운영 중인 스터디는 14일 안에 복구하지 않으면 종료되고
                  스터디원에게 알림이 가요.</li>
              <li>지운 정보도 운영 백업에는 최대 30일(복구용 최신 백업 1개는 다음 백업이 생길 때까지) 남았다가 지워져요.</li>
            </ul>
            """;
    private static final String DELETE_CONTENTS_CHECKBOX = """
            <label class="check"><input type="checkbox" name="deleteContents" value="true">
              작성한 게시글·댓글·채팅·스터디원 평가·아파트 리뷰와 보낸 쪽지도 함께 삭제</label>
            """;

    private final WebAccountDeletionService webAccountDeletionService;
    private final WebSocialAccountDeletionService webSocialAccountDeletionService;

    @Value("${ssabangpalbang.account-deletion.contact-email:}")
    private String contactEmail;

    @GetMapping(value = PATH, produces = MediaType.TEXT_HTML_VALUE)
    @Operation(summary = "계정 삭제 요청 페이지")
    public ResponseEntity<String> form() {
        return html(HttpStatus.OK, formPage(null));
    }

    @PostMapping(
            value = PATH,
            consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.TEXT_HTML_VALUE
    )
    @Operation(summary = "계정 삭제 요청 접수")
    public ResponseEntity<String> request(
            @RequestParam(required = false) String email,
            @RequestParam(required = false) String password,
            @RequestParam(required = false) String confirmationText,
            @RequestParam(defaultValue = "false") boolean deleteContents
    ) {
        try {
            WebAccountDeletionService.Result result =
                    webAccountDeletionService.request(
                            email,
                            password,
                            confirmationText,
                            deleteContents
                    );
            return html(HttpStatus.OK, resultPage(result));
        } catch (BusinessException exception) {
            return html(
                    exception.getErrorCode().getStatus(),
                    formPage(errorMessage(exception))
            );
        }
    }

    @GetMapping(PATH + "/oauth/{provider}")
    @Operation(summary = "소셜 본인 확인 시작 — 네이버·카카오 로그인 화면으로 이동")
    public ResponseEntity<String> startSocial(@PathVariable String provider) {
        try {
            String authorizeUrl = webSocialAccountDeletionService.authorizeUrl(
                    SocialProvider.from(provider)
            );
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create(authorizeUrl))
                    .cacheControl(CacheControl.noStore())
                    .build();
        } catch (BusinessException exception) {
            return html(
                    exception.getErrorCode().getStatus(),
                    formPage(socialErrorMessage(exception))
            );
        }
    }

    @GetMapping(value = PATH + "/oauth/{provider}/callback", produces = MediaType.TEXT_HTML_VALUE)
    @Operation(summary = "소셜 본인 확인 콜백 — 확인되면 탈퇴 확인 화면")
    public ResponseEntity<String> socialCallback(
            @PathVariable String provider,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String error
    ) {
        if (error != null) {
            return html(
                    HttpStatus.UNAUTHORIZED,
                    formPage("간편 로그인을 취소했거나 동의하지 않았어요. 다시 시도해 주세요.")
            );
        }
        try {
            String token = webSocialAccountDeletionService.verify(
                    SocialProvider.from(provider),
                    code,
                    state
            );
            return html(HttpStatus.OK, socialConfirmPage(token));
        } catch (BusinessException exception) {
            return html(
                    exception.getErrorCode().getStatus(),
                    formPage(socialErrorMessage(exception))
            );
        }
    }

    @PostMapping(
            value = PATH + "/social",
            consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.TEXT_HTML_VALUE
    )
    @Operation(summary = "소셜 본인 확인 후 계정 삭제 요청 접수")
    public ResponseEntity<String> confirmSocial(
            @RequestParam(required = false) String token,
            @RequestParam(required = false) String confirmationText,
            @RequestParam(defaultValue = "false") boolean deleteContents
    ) {
        try {
            WebAccountDeletionService.Result result =
                    webSocialAccountDeletionService.confirm(
                            token,
                            confirmationText,
                            deleteContents
                    );
            return html(HttpStatus.OK, resultPage(result));
        } catch (BusinessException exception) {
            return html(
                    exception.getErrorCode().getStatus(),
                    formPage(socialErrorMessage(exception))
            );
        }
    }

    private String socialErrorMessage(BusinessException exception) {
        return switch (exception.getErrorCode()) {
            case AUTH_SOCIAL_AUTHENTICATION_FAILED, AUTH_SOCIAL_PROVIDER_INVALID ->
                    "간편 로그인 확인에 실패했어요. 처음부터 다시 시도해 주세요.";
            case AUTH_LOGIN_FAILED ->
                    "이 간편 로그인으로 가입한 계정을 찾지 못했거나 확인 시간(10분)이 지났어요. "
                            + "처음부터 다시 시도해 주세요.";
            case MEMBER_WITHDRAW_CONFIRMATION_INVALID ->
                    "확인 문구가 달라 요청하지 않았어요. 간편 로그인부터 다시 시도해 주세요.";
            default -> errorMessage(exception);
        };
    }

    private String errorMessage(BusinessException exception) {
        return switch (exception.getErrorCode()) {
            case MEMBER_WITHDRAW_CONFIRMATION_INVALID ->
                    "확인 문구 칸에 회원탈퇴를 정확히 입력해 주세요.";
            case AUTH_LOGIN_FAILED ->
                    "이메일 또는 비밀번호를 확인해 주세요. 네이버·카카오로 가입했다면 "
                            + "아래 간편 로그인으로 확인해 주세요.";
            case MEMBER_WITHDRAWAL_FIELD_SESSION_IN_PROGRESS ->
                    "진행 중인 임장이 있어요. 임장을 마친 뒤 다시 요청해 주세요.";
            case MEMBER_ALREADY_WITHDRAWN ->
                    "이미 탈퇴를 요청했거나 처리가 끝난 계정이에요.";
            default -> exception.getErrorCode().getMessage();
        };
    }

    private String formPage(String errorMessage) {
        String error = errorMessage == null
                ? ""
                : "<p class=\"error\" role=\"alert\">%s</p>"
                        .formatted(HtmlUtils.htmlEscape(errorMessage));
        return layout("""
                <h1>싸방팔방 계정 삭제 요청</h1>
                <p>앱을 지웠어도 이 페이지에서 계정 삭제를 요청할 수 있어요.</p>
                %s
                %s
                <form method="post" action="%s">
                  <label>이메일<input type="email" name="email" autocomplete="email" required></label>
                  <label>비밀번호<input type="password" name="password" autocomplete="current-password" required></label>
                  <label>확인 문구 (회원탈퇴 입력)<input type="text" name="confirmationText" required></label>
                  %s
                  <button type="submit">계정 삭제 요청</button>
                </form>
                <p class="divider">네이버·카카오로 가입했다면</p>
                <div class="social">
                  <a class="kakao" href="%s/oauth/kakao">카카오로 본인 확인</a>
                  <a class="naver" href="%s/oauth/naver">네이버로 본인 확인</a>
                </div>
                %s
                """.formatted(
                DELETION_NOTICE,
                error,
                PATH,
                DELETE_CONTENTS_CHECKBOX,
                PATH,
                PATH,
                contactSection()
        ));
    }

    private String socialConfirmPage(String token) {
        return layout("""
                <h1>본인 확인이 끝났어요</h1>
                <p>아래에서 확인 문구를 입력하면 계정 삭제를 요청해요. 이 화면은 10분 동안만 유효해요.</p>
                %s
                <form method="post" action="%s/social">
                  <input type="hidden" name="token" value="%s">
                  <label>확인 문구 (회원탈퇴 입력)<input type="text" name="confirmationText" required></label>
                  %s
                  <button type="submit">계정 삭제 요청</button>
                </form>
                %s
                """.formatted(
                DELETION_NOTICE,
                PATH,
                HtmlUtils.htmlEscape(token),
                DELETE_CONTENTS_CHECKBOX,
                contactSection()
        ));
    }

    private String resultPage(WebAccountDeletionService.Result result) {
        String headline = result.alreadyRequested()
                ? "이미 계정 삭제를 요청한 계정이에요"
                : "계정 삭제 요청을 접수했어요";
        return layout("""
                <h1>%s</h1>
                <p><b>%s</b>에 개인정보를 파기해요.</p>
                <p>그 전에 싸방팔방 앱에서 다시 로그인하면 계정을 복구할 수 있어요.</p>
                %s
                """.formatted(
                headline,
                formatDate(result.purgeScheduledAt()),
                contactSection()
        ));
    }

    private String contactSection() {
        if (contactEmail == null || contactEmail.isBlank()) {
            return "";
        }
        String escaped = HtmlUtils.htmlEscape(contactEmail);
        return "<p class=\"contact\">문의: <a href=\"mailto:%s\">%s</a></p>"
                .formatted(escaped, escaped);
    }

    private String formatDate(OffsetDateTime dateTime) {
        return dateTime.format(DATE_FORMAT);
    }

    private String layout(String body) {
        return """
                <!doctype html>
                <html lang="ko">
                  <head>
                    <meta charset="utf-8" />
                    <meta name="viewport" content="width=device-width, initial-scale=1" />
                    <title>싸방팔방 계정 삭제</title>
                    <style>
                      body { margin: 0; padding: 24px 16px; font-family: system-ui, sans-serif;
                             color: #1f2937; background: #f8fafc; line-height: 1.6; }
                      main { max-width: 480px; margin: 0 auto; }
                      h1 { font-size: 22px; }
                      form { display: grid; gap: 12px; margin-top: 16px; }
                      label { display: grid; gap: 4px; font-size: 14px; }
                      label.check { display: flex; gap: 8px; align-items: center; }
                      input[type=email], input[type=password], input[type=text] {
                             padding: 10px; border: 1px solid #cbd5e1; border-radius: 8px; font-size: 16px; }
                      button { padding: 12px; border: 0; border-radius: 8px; background: #dc2626;
                               color: #fff; font-size: 16px; }
                      .error { padding: 12px; border-radius: 8px; background: #fee2e2; color: #991b1b; }
                      .contact { margin-top: 24px; font-size: 14px; color: #475569; }
                      .divider { margin-top: 24px; font-size: 14px; color: #475569; }
                      .social { display: grid; gap: 8px; }
                      .social a { display: block; padding: 12px; border-radius: 8px; text-align: center;
                                  text-decoration: none; font-size: 16px; }
                      .social .kakao { background: #fee500; color: #191919; }
                      .social .naver { background: #03c75a; color: #fff; }
                    </style>
                  </head>
                  <body>
                    <main>
                %s
                    </main>
                  </body>
                </html>
                """.formatted(body);
    }

    private ResponseEntity<String> html(HttpStatus status, String body) {
        return ResponseEntity.status(status)
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noStore())
                .header("Content-Security-Policy", CONTENT_SECURITY_POLICY)
                .header("Referrer-Policy", "no-referrer")
                .header("X-Content-Type-Options", "nosniff")
                .header("X-Frame-Options", "DENY")
                .body(body);
    }
}
