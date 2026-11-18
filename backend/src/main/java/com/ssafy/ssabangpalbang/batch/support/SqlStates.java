package com.ssafy.ssabangpalbang.batch.support;

import java.sql.SQLException;

/**
 * 배치 로그용 SQLState 추출. 예외 메시지는 남기지 않는다(PostgreSQL Detail에 행 값이 담길 수 있다).
 */
public final class SqlStates {

    private static final int MAX_DEPTH = 16;

    private SqlStates() {
    }

    /** 원인 사슬에서 첫 SQLState. 없으면 {@code "-"}. */
    public static String of(Throwable exception) {
        Throwable cause = exception;
        for (int depth = 0; cause != null && depth < MAX_DEPTH; depth++) {
            if (cause instanceof SQLException sqlException && sqlException.getSQLState() != null) {
                return sqlException.getSQLState();
            }
            Throwable next = cause.getCause();
            cause = next == cause ? null : next;
        }
        return "-";
    }
}
