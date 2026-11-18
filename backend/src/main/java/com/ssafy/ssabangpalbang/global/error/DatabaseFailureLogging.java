package com.ssafy.ssabangpalbang.global.error;

import org.slf4j.Logger;
import org.springframework.dao.DataAccessException;

import java.sql.SQLException;

/**
 * DB 예외 메시지에는 제약 위반 값(예: {@code Key (email)=(...)})이 그대로 들어간다.
 * 그래서 DB 예외는 예외 클래스와 SQLState만 남기고 메시지·스택은 남기지 않는다(BE-016).
 */
public final class DatabaseFailureLogging {

    // 원인 체인이 순환하거나 지나치게 깊어도 멈추게 한다.
    private static final int MAX_CAUSE_DEPTH = 32;

    private DatabaseFailureLogging() {
    }

    /**
     * DB 예외면 클래스와 SQLState만 로그에 남기고 true를 반환한다. 그 밖의 예외는 남기지 않고 false.
     */
    public static boolean logIfDatabaseFailure(
            Logger log,
            String message,
            Throwable exception
    ) {
        if (!isDatabaseFailure(exception)) {
            return false;
        }
        log.error(
                "{} type={} sqlState={}",
                message,
                exception.getClass().getName(),
                sqlState(exception)
        );
        return true;
    }

    static boolean isDatabaseFailure(Throwable exception) {
        return exception instanceof DataAccessException
                || findSqlException(exception) != null;
    }

    static String sqlState(Throwable exception) {
        SQLException sqlException = findSqlException(exception);
        return sqlException == null ? null : sqlException.getSQLState();
    }

    private static SQLException findSqlException(Throwable exception) {
        Throwable current = exception;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (current instanceof SQLException sqlException) {
                return sqlException;
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                return null;
            }
            current = cause;
        }
        return null;
    }
}
