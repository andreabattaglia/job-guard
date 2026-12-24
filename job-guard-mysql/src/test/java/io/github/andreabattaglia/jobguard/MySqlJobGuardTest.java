package io.github.andreabattaglia.jobguard;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;

import com.mysql.cj.jdbc.MysqlDataSource;

class MySqlJobGuardTest extends JobGuardContractTest {

    private static MySQLContainer mysql;
    private static MysqlDataSource dataSource;
    private static MySqlJobGuard guard;

    @BeforeAll
    static void startDatabase() throws JobGuardException {
        mysql = new MySQLContainer("mysql:8.4");
        mysql.start();
        dataSource = new MysqlDataSource();
        dataSource.setURL(mysql.getJdbcUrl());
        dataSource.setUser(mysql.getUsername());
        dataSource.setPassword(mysql.getPassword());
        guard = new MySqlJobGuard(dataSource);
        guard.createSchema();
    }

    @AfterAll
    static void stopDatabase() {
        mysql.stop();
    }

    @Override
    protected JobGuard guard() {
        return guard;
    }

    @Test
    void aLockTakenByAnotherInstanceKeepsThisOneOut() throws JobGuardException, SQLException {
        guard.tryEnter("job-a");
        guard.leave("job-a");
        Connection other = dataSource.getConnection();
        try {
            other.setAutoCommit(false);
            try (PreparedStatement statement = other.prepareStatement("select name from job_guard_lock where name = ? for update")) {
                statement.setString(1, "job-a");
                statement.executeQuery();
            }

            assertFalse(guard.tryEnter("job-a"));
        } finally {
            other.rollback();
            other.close();
        }

        assertTrue(guard.tryEnter("job-a"));
        guard.leave("job-a");
    }

    @Test
    void createSchemaCanRunTwice() throws JobGuardException {
        guard.createSchema();
        guard.createSchema();
    }
}
