package io.github.andreabattaglia.jobguard;

import java.util.concurrent.ThreadFactory;

/**
 * Creates the daemon thread that renews the leases, so it never keeps the application alive.
 */
class DaemonThreadFactory implements ThreadFactory {

    @Override
    public Thread newThread(Runnable runnable) {
        Thread thread = new Thread(runnable, "job-guard-lease-renewer");
        thread.setDaemon(true);
        return thread;
    }
}
