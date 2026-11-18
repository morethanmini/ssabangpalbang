package com.ssafy.ssabangpalbang.apartment.admin.merge;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Collection;

/**
 * 병합 JDBC 공용 도구. {@code Long[]} 인자는 PostgreSQL {@code bigint[]}로 넘긴다({@code = ANY (?)}용).
 */
final class MergeStatements {

    private MergeStatements() {
    }

    static Long[] ids(Collection<Long> ids) {
        return ids.toArray(Long[]::new);
    }

    static PreparedStatement prepare(Connection connection, String sql, Object... parameters) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        for (int index = 0; index < parameters.length; index++) {
            Object parameter = parameters[index];
            if (parameter instanceof Long[] array) {
                statement.setArray(index + 1, connection.createArrayOf("bigint", array));
            } else {
                statement.setObject(index + 1, parameter);
            }
        }
        return statement;
    }
}
