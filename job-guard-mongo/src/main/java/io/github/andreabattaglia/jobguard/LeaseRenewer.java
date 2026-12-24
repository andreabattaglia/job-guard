package io.github.andreabattaglia.jobguard;

/**
 * Renews, at regular intervals, the leases of the jobs a {@link MongoJobGuard} holds.
 */
class LeaseRenewer implements Runnable {

    private final MongoJobGuard guard;

    LeaseRenewer(MongoJobGuard guard) {
        this.guard = guard;
    }

    @Override
    public void run() {
        guard.renewHeldLeases();
    }
}
