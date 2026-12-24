package io.github.andreabattaglia.jobguard;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

import javax.sql.DataSource;

/**
 * A {@link JobGuard} on PostgreSQL advisory locks held by an open transaction.
 *
 * <p>Every job takes the lock "all-jobs" shared and the lock of its own name. A job that runs
 * alone takes "all-jobs" exclusive. The keys are hashes of the names. When the transaction ends,
 * or the application dies and the connection drops, the database releases the lock: it cannot
 * stay taken by mistake.
 *
 * <p>Each entered job keeps one connection of the data source until {@link #leave(String)}.
 */
public class PostgresJobGuard implements JobGuard {

    private static final String ALL_JOBS = "all-jobs";
    private static final String TRY_SHARED = "select pg_try_advisory_xact_lock_shared(hashtextextended(?, 0))";
    private static final String TRY_EXCLUSIVE = "select pg_try_advisory_xact_lock(hashtextextended(?, 0))";

    private final DataSource dataSource;
    private final ThreadLocal<Map<String, Connection>> held = new ThreadLocal<>();

    public PostgresJobGuard(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public boolean tryEnter(String jobName) throws JobGuardException {
        return enter(jobName, TRY_SHARED);
    }

    @Override
    public boolean tryEnterAlone(String jobName) throws JobGuardException {
        return enter(jobName, TRY_EXCLUSIVE);
    }

    @Override
    public void leave(String jobName) throws JobGuardException {
        Connection connection = heldByThisThread().remove(jobName);
        if (connection == null) {
            return;
        }
        try {
            connection.rollback();
        } catch (SQLException e) {
            throw new JobGuardException("Cannot release the lock of the job " + jobName, e);
        } finally {
            close(connection);
        }
    }

    private boolean enter(String jobName, String allJobsLock) throws JobGuardException {
        Connection connection = null;
        try {
            connection = dataSource.getConnection();
            connection.setAutoCommit(false);
            if (tryLock(connection, allJobsLock, ALL_JOBS) && tryLock(connection, TRY_EXCLUSIVE, jobName)) {
                heldByThisThread().put(jobName, connection);
                return true;
            }
            close(connection);
            return false;
        } catch (SQLException e) {
            close(connection);
            throw new JobGuardException("Cannot take the lock of the job " + jobName, e);
        }
    }

    private Map<String, Connection> heldByThisThread() {
        Map<String, Connection> connections = held.get();
        if (connections == null) {
            connections = new HashMap<>();
            held.set(connections);
        }
        return connections;
    }

    private boolean tryLock(Connection connection, String sql, String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getBoolean(1);
            }
        }
    }

    private void close(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException e) {
            // The connection is already unusable: nothing else to release.
        }
    }
}
