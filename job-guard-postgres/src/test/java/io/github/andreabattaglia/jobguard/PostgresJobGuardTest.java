package io.github.andreabattaglia.jobguard;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

class PostgresJobGuardTest extends JobGuardContractTest {

    private static PostgreSQLContainer postgres;
    private static PGSimpleDataSource dataSource;
    private static JobGuard guard;

    @BeforeAll
    static void startDatabase() {
        postgres = new PostgreSQLContainer("postgres:17");
        postgres.start();
        dataSource = new PGSimpleDataSource();
        dataSource.setUrl(postgres.getJdbcUrl());
        dataSource.setUser(postgres.getUsername());
        dataSource.setPassword(postgres.getPassword());
        guard = new PostgresJobGuard(dataSource);
    }

    @AfterAll
    static void stopDatabase() {
        postgres.stop();
    }

    @Override
    protected JobGuard guard() {
        return guard;
    }

    @Test
    void aLockTakenByAnotherInstanceKeepsThisOneOut() throws JobGuardException, SQLException {
        Connection other = dataSource.getConnection();
        try {
            other.setAutoCommit(false);
            try (PreparedStatement statement = other.prepareStatement("select pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                statement.setString(1, "job-a");
                statement.execute();
            }

            assertFalse(guard.tryEnter("job-a"));
        } finally {
            other.rollback();
            other.close();
        }

        assertTrue(guard.tryEnter("job-a"));
        guard.leave("job-a");
    }
}
