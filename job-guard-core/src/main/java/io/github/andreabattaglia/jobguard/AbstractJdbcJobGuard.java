package io.github.andreabattaglia.jobguard;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

import javax.sql.DataSource;

/**
 * Base of the guards on a SQL database (Template Method). Every job takes the lock
 * {@value #ALL_JOBS} shared and the lock of its own name; a job that runs alone takes
 * {@value #ALL_JOBS} exclusive. The locks live in one open transaction: when it ends, or the
 * application dies and the connection drops, the database releases them.
 *
 * <p>A subclass says how one named lock is taken on its database. Each entered job keeps one
 * connection of the data source until {@link #leave(String)}.
 */
public abstract class AbstractJdbcJobGuard implements JobGuard {

    /** Name of the lock that every job takes shared. */
    protected static final String ALL_JOBS = "all-jobs";

    private final DataSource dataSource;
    private final ThreadLocal<Map<String, Connection>> held = new ThreadLocal<>();

    protected AbstractJdbcJobGuard(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public boolean tryEnter(String jobName) throws JobGuardException {
        return enter(jobName, false);
    }

    @Override
    public boolean tryEnterAlone(String jobName) throws JobGuardException {
        return enter(jobName, true);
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

    /**
     * Called with the connection in auto-commit, before the transaction of the locks starts, for
     * every lock name that is about to be taken. It does nothing by default.
     */
    protected void prepare(Connection connection, String name) throws SQLException {
    }

    /**
     * Takes the lock without waiting.
     *
     * @param exclusive true for an exclusive lock, false for a shared one
     * @return true if the lock is taken, false if another transaction holds a lock in conflict
     */
    protected abstract boolean tryLock(Connection connection, String name, boolean exclusive) throws SQLException;

    private boolean enter(String jobName, boolean alone) throws JobGuardException {
        Connection connection = null;
        try {
            connection = dataSource.getConnection();
            connection.setAutoCommit(true);
            prepare(connection, ALL_JOBS);
            prepare(connection, jobName);
            connection.setAutoCommit(false);
            if (tryLock(connection, ALL_JOBS, alone) && tryLock(connection, jobName, true)) {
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
