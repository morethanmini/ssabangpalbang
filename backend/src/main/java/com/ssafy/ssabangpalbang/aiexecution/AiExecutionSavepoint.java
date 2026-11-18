package com.ssafy.ssabangpalbang.aiexecution;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;

/**
 * Runs report records inside the caller's report transaction behind a JDBC savepoint.
 *
 * <p>The JPA transaction manager does not support NESTED propagation with Hibernate, so the
 * savepoint is set on the transaction's own JDBC connection (the one JdbcClient joins). A failing
 * record rolls back to the savepoint only; the report transaction, including its unflushed JPA
 * changes, continues and commits normally. Records therefore commit or roll back together with
 * the report state change.
 */
@Component
@RequiredArgsConstructor
public class AiExecutionSavepoint {

    private final DataSource dataSource;
    private final PlatformTransactionManager transactionManager;

    public void run(Runnable record) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> record.run());
            return;
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        if (!DataSourceUtils.isConnectionTransactional(connection, dataSource)) {
            DataSourceUtils.releaseConnection(connection, dataSource);
            // Without the transaction's connection a savepoint cannot isolate the record.
            throw new IllegalStateException("transaction connection unavailable");
        }
        try {
            Savepoint savepoint = savepoint(connection);
            try {
                record.run();
            } catch (RuntimeException exception) {
                rollback(connection, savepoint);
                throw exception;
            }
            release(connection, savepoint);
        } finally {
            // Balances getConnection; the transaction keeps the connection open.
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private static Savepoint savepoint(Connection connection) {
        try {
            return connection.setSavepoint();
        } catch (SQLException exception) {
            throw new IllegalStateException("savepoint unavailable", exception);
        }
    }

    private static void rollback(Connection connection, Savepoint savepoint) {
        try {
            connection.rollback(savepoint);
        } catch (SQLException exception) {
            throw new IllegalStateException("savepoint rollback failed", exception);
        }
    }

    private static void release(Connection connection, Savepoint savepoint) {
        try {
            connection.releaseSavepoint(savepoint);
        } catch (SQLException exception) {
            throw new IllegalStateException("savepoint release failed", exception);
        }
    }
}
