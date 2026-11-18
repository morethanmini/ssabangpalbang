package com.ssafy.ssabangpalbang.admin.service;

import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.EnumSet;

/**
 * 서버가 뜰 때 환경변수로 첫 관리자 1명을 만든다(BE-071). 같은 아이디가 이미 있으면 아무것도 하지 않는다.
 * 비밀번호를 리포·마이그레이션에 남기지 않기 위한 방식이다. 관리자 추가·권한 변경 화면은 아직 없다.
 *
 * <p>{@code SSABANGPALBANG_ADMIN_BOOTSTRAP_LOGIN_ID} · {@code SSABANGPALBANG_ADMIN_BOOTSTRAP_PASSWORD}
 * (· 선택 {@code SSABANGPALBANG_ADMIN_BOOTSTRAP_NAME})
 */
@Slf4j
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    static final int MIN_PASSWORD_LENGTH = 12;

    private final AdminAccountRepository adminAccountRepository;
    private final PasswordEncoder passwordEncoder;
    private final String loginId;
    private final String password;
    private final String name;

    public AdminBootstrapRunner(
            AdminAccountRepository adminAccountRepository,
            PasswordEncoder passwordEncoder,
            @Value("${ssabangpalbang.admin.bootstrap.login-id:}") String loginId,
            @Value("${ssabangpalbang.admin.bootstrap.password:}") String password,
            @Value("${ssabangpalbang.admin.bootstrap.name:관리자}") String name
    ) {
        this.adminAccountRepository = adminAccountRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginId = loginId.strip();
        this.password = password;
        this.name = name.strip();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (loginId.isEmpty() || password.isEmpty()) {
            return;
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            log.warn("첫 관리자 비밀번호가 {}자 미만이라 계정을 만들지 않았습니다.", MIN_PASSWORD_LENGTH);
            return;
        }
        if (adminAccountRepository.existsByLoginId(loginId)) {
            return;
        }

        adminAccountRepository.save(AdminAccount.create(
                loginId,
                passwordEncoder.encode(password),
                name,
                EnumSet.allOf(AdminPermission.class)
        ));
        log.info("첫 관리자 계정을 만들었습니다. loginId={}", loginId);
    }
}
