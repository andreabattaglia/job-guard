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

/**
 * The lock lives in PostgreSQL: a lock taken on another connection, as another instance of the
 * application would do, keeps this instance out.
 */
class PostgresJobGuardTest {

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

    @Test
    void secondEntryIsRefusedUntilTheFirstLeaves() throws JobGuardException {
        assertTrue(guard.tryEnter("job-a"));
        try {
            assertFalse(guard.tryEnter("job-a"));
        } finally {
            guard.leave("job-a");
        }

        assertTrue(guard.tryEnter("job-a"));
        guard.leave("job-a");
    }

    @Test
    void differentJobsDoNotBlockEachOther() throws JobGuardException {
        assertTrue(guard.tryEnter("job-a"));
        try {
            assertTrue(guard.tryEnter("job-b"));
            guard.leave("job-b");
        } finally {
            guard.leave("job-a");
        }
    }

    @Test
    void aHeavyRunDoesNotStartWhileAnotherJobRuns() throws JobGuardException {
        assertTrue(guard.tryEnter("job-a"));
        try {
            assertFalse(guard.tryEnterAlone("job-b"));
        } finally {
            guard.leave("job-a");
        }
    }

    @Test
    void noJobStartsWhileAHeavyRunIsRunning() throws JobGuardException {
        assertTrue(guard.tryEnterAlone("job-a"));
        try {
            assertFalse(guard.tryEnter("job-b"));
        } finally {
            guard.leave("job-a");
        }

        assertTrue(guard.tryEnter("job-b"));
        guard.leave("job-b");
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

    @Test
    void leavingWithoutHavingEnteredDoesNothing() throws JobGuardException {
        guard.leave("never-entered");

        assertTrue(guard.tryEnter("never-entered"));
        guard.leave("never-entered");
    }
}
