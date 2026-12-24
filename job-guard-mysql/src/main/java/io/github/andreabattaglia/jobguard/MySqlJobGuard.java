package io.github.andreabattaglia.jobguard;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

/**
 * A {@link JobGuard} on MySQL row locks held by an open transaction. It needs MySQL 8.0.1 or
 * later (for {@code NOWAIT}) and the table {@code job_guard_lock}: create it once with
 * {@link #createSchema()} or with the statement in the README.
 */
public class MySqlJobGuard extends AbstractJdbcJobGuard {

    private static final int ER_LOCK_NOWAIT = 3572;
    private static final int ER_LOCK_WAIT_TIMEOUT = 1205;

    private static final String CREATE_TABLE =
            "create table if not exists job_guard_lock (name varchar(190) not null primary key) engine=InnoDB";
    private static final String EXISTS = "select count(*) from job_guard_lock where name = ?";
    private static final String REGISTER = "insert ignore into job_guard_lock (name) values (?)";
    private static final String LOCK_SHARED = "select name from job_guard_lock where name = ? for share nowait";
    private static final String LOCK_EXCLUSIVE = "select name from job_guard_lock where name = ? for update nowait";

    private final DataSource dataSource;

    public MySqlJobGuard(DataSource dataSource) {
        super(dataSource);
        this.dataSource = dataSource;
    }

    /**
     * Creates the table of the locks if it does not exist.
     */
    public void createSchema() throws JobGuardException {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute(CREATE_TABLE);
        } catch (SQLException e) {
            throw new JobGuardException("Cannot create the table of the locks", e);
        }
    }

    @Override
    protected void prepare(Connection connection, String name) throws SQLException {
        // A plain read does not wait for the locks of the other jobs; the insert would.
        if (exists(connection, name)) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(REGISTER)) {
            statement.setString(1, name);
            statement.executeUpdate();
        }
    }

    private boolean exists(Connection connection, String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(EXISTS)) {
            statement.setString(1, name);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getInt(1) > 0;
            }
        }
    }

    @Override
    protected boolean tryLock(Connection connection, String name, boolean exclusive) throws SQLException {
        String sql = exclusive ? LOCK_EXCLUSIVE : LOCK_SHARED;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        } catch (SQLException e) {
            if (e.getErrorCode() == ER_LOCK_NOWAIT || e.getErrorCode() == ER_LOCK_WAIT_TIMEOUT) {
                return false;
            }
            throw e;
        }
    }
}
