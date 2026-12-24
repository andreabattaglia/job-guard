package io.github.andreabattaglia.jobguard;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import javax.sql.DataSource;

/**
 * A {@link JobGuard} on PostgreSQL advisory locks held by an open transaction. The keys are
 * hashes of the lock names. It needs PostgreSQL 11 or later and no table.
 */
public class PostgresJobGuard extends AbstractJdbcJobGuard {

    private static final String TRY_SHARED = "select pg_try_advisory_xact_lock_shared(hashtextextended(?, 0))";
    private static final String TRY_EXCLUSIVE = "select pg_try_advisory_xact_lock(hashtextextended(?, 0))";

    public PostgresJobGuard(DataSource dataSource) {
        super(dataSource);
    }

    @Override
    protected boolean tryLock(Connection connection, String name, boolean exclusive) throws SQLException {
        String sql = exclusive ? TRY_EXCLUSIVE : TRY_SHARED;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getBoolean(1);
            }
        }
    }
}
