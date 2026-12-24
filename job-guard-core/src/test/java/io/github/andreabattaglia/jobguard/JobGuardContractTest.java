package io.github.andreabattaglia.jobguard;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * What every guard must do, whatever its database. A test class of a module extends it and says
 * how to build the guard.
 */
public abstract class JobGuardContractTest {

    protected abstract JobGuard guard();

    @Test
    void secondEntryIsRefusedUntilTheFirstLeaves() throws JobGuardException {
        JobGuard guard = guard();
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
        JobGuard guard = guard();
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
        JobGuard guard = guard();
        assertTrue(guard.tryEnter("job-a"));
        try {
            assertFalse(guard.tryEnterAlone("job-b"));
        } finally {
            guard.leave("job-a");
        }
    }

    @Test
    void noJobStartsWhileAHeavyRunIsRunning() throws JobGuardException {
        JobGuard guard = guard();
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
    void leavingWithoutHavingEnteredDoesNothing() throws JobGuardException {
        JobGuard guard = guard();
        guard.leave("never-entered");

        assertTrue(guard.tryEnter("never-entered"));
        guard.leave("never-entered");
    }
}
