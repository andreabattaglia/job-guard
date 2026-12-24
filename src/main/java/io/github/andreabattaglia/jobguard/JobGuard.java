package io.github.andreabattaglia.jobguard;

/**
 * Keeps jobs apart, on one instance of the application or on many.
 *
 * <p>A job is identified by a name. The same job cannot run twice at the same time. A heavy job
 * can ask to run alone: it starts only if no job is running, and while it runs no job can start.
 *
 * <p>{@link #leave(String)} must be called by the thread that entered, in a {@code finally}.
 */
public interface JobGuard {

    /**
     * @param jobName logical name of the job
     * @return true if the caller may run, false if the same job, or a job running alone, is
     *         already running
     */
    boolean tryEnter(String jobName) throws JobGuardException;

    /**
     * Like {@link #tryEnter(String)}, for a heavy run: it starts only if no other job is running,
     * and while it runs no other job can start.
     *
     * @param jobName logical name of the job
     * @return true if the caller may run alone, false if any job is running
     */
    boolean tryEnterAlone(String jobName) throws JobGuardException;

    /**
     * Ends the run of the job started by the same thread with a successful {@code tryEnter} or
     * {@code tryEnterAlone}. It does nothing if this thread did not enter.
     *
     * @param jobName logical name of the job
     */
    void leave(String jobName) throws JobGuardException;
}
