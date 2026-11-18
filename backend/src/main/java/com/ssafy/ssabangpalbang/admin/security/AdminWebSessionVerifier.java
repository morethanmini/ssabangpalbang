package com.ssafy.ssabangpalbang.admin.security;

/** The verified current admin-web request identity. Never an app member ID. */
public interface AdminWebSessionVerifier {
    Long requireVerifiedAdminId();
}
