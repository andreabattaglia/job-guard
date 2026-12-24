package io.github.andreabattaglia.jobguard;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.exists;
import static com.mongodb.client.model.Filters.lte;
import static com.mongodb.client.model.Updates.combine;
import static com.mongodb.client.model.Updates.pull;
import static com.mongodb.client.model.Updates.set;
import static com.mongodb.client.model.Updates.unset;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.bson.Document;
import org.bson.conversions.Bson;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoException;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.UpdateOptions;

/**
 * A {@link JobGuard} on MongoDB, with leases. MongoDB has no lock tied to a connection, so each
 * lock is a document with an expiry. While a job runs, a daemon thread renews its leases every
 * third of the lease time. If the application dies, the lock stays taken until the lease
 * expires: choose a lease long enough to survive a pause, short enough to wait for.
 *
 * <p>Every operation is one atomic update of one document. It needs MongoDB 4.2 or later, and
 * no index besides the default one on {@code _id}. Use a collection only for the locks.
 */
public class MongoJobGuard implements JobGuard, AutoCloseable {

    private static final String ALL_JOBS = "all-jobs";
    private static final System.Logger LOGGER = System.getLogger(MongoJobGuard.class.getName());

    private final MongoCollection<Document> locks;
    private final long leaseMillis;
    private final String instanceId = UUID.randomUUID().toString();
    private final Map<String, Boolean> held = new ConcurrentHashMap<>();
    private final ScheduledExecutorService renewer;

    /**
     * @param locks collection that holds the locks
     * @param lease how long a lock lasts without being renewed
     */
    public MongoJobGuard(MongoCollection<Document> locks, Duration lease) {
        this.locks = locks;
        this.leaseMillis = lease.toMillis();
        this.renewer = Executors.newSingleThreadScheduledExecutor(new DaemonThreadFactory());
        long period = Math.max(1, leaseMillis / 3);
        this.renewer.scheduleAtFixedRate(new LeaseRenewer(this), period, period, TimeUnit.MILLISECONDS);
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
        Boolean alone = held.remove(jobName);
        if (alone == null) {
            return;
        }
        try {
            locks.deleteOne(and(eq("_id", jobName), eq("owner", token(jobName))));
            if (alone) {
                locks.updateOne(and(eq("_id", ALL_JOBS), eq("exclusiveToken", token(jobName))),
                        combine(unset("exclusiveToken"), unset("exclusiveUntil")));
            } else {
                locks.updateOne(eq("_id", ALL_JOBS), pull("shared", new Document("token", token(jobName))));
            }
        } catch (MongoException e) {
            throw new JobGuardException("Cannot release the lock of the job " + jobName, e);
        }
    }

    /**
     * Stops the renewal of the leases. It does not release the locks: they expire, as they would
     * if the application died.
     */
    @Override
    public void close() {
        renewer.shutdownNow();
    }

    void renewHeldLeases() {
        for (Map.Entry<String, Boolean> entry : held.entrySet()) {
            try {
                renew(entry.getKey(), entry.getValue());
            } catch (MongoException e) {
                LOGGER.log(System.Logger.Level.WARNING, "Cannot renew the lease of the job " + entry.getKey(), e);
            }
        }
    }

    private void renew(String jobName, boolean alone) {
        Date until = new Date(System.currentTimeMillis() + leaseMillis);
        locks.updateOne(and(eq("_id", jobName), eq("owner", token(jobName))), set("until", until));
        if (alone) {
            locks.updateOne(and(eq("_id", ALL_JOBS), eq("exclusiveToken", token(jobName))),
                    set("exclusiveUntil", until));
        } else {
            locks.updateOne(and(eq("_id", ALL_JOBS), eq("shared.token", token(jobName))),
                    set("shared.$.until", until));
        }
    }

    private boolean enter(String jobName, boolean alone) throws JobGuardException {
        try {
            Date now = new Date();
            Date until = new Date(now.getTime() + leaseMillis);
            boolean allJobs = alone ? enterAllJobsAlone(jobName, now, until) : enterAllJobsShared(jobName, now, until);
            if (!allJobs) {
                return false;
            }
            if (!enterJob(jobName, now, until)) {
                releaseAllJobs(jobName, alone);
                return false;
            }
            held.put(jobName, alone);
            return true;
        } catch (MongoException e) {
            throw new JobGuardException("Cannot take the lock of the job " + jobName, e);
        }
    }

    private boolean enterAllJobsShared(String jobName, Date now, Date until) {
        Bson filter = and(eq("_id", ALL_JOBS), noExclusiveHolder(now));
        Document alive = new Document("$filter", new Document("input", new Document("$ifNull", List.of("$shared", List.of())))
                .append("cond", new Document("$gt", List.of("$$this.until", now))));
        Document mine = new Document("token", new Document("$literal", token(jobName))).append("until", until);
        Document shared = new Document("$concatArrays", List.of(alive, List.of(mine)));
        return upsert(filter, new Document("$set", new Document("shared", shared)));
    }

    private boolean enterAllJobsAlone(String jobName, Date now, Date until) {
        Document noLiveSharedHolder = new Document("shared", new Document("$not",
                new Document("$elemMatch", new Document("until", new Document("$gt", now)))));
        Bson filter = and(eq("_id", ALL_JOBS), noExclusiveHolder(now), noLiveSharedHolder);
        Document update = new Document("$set", new Document("exclusiveToken", new Document("$literal", token(jobName)))
                .append("exclusiveUntil", until)
                .append("shared", List.of()));
        return upsert(filter, update);
    }

    private boolean enterJob(String jobName, Date now, Date until) {
        Bson filter = and(eq("_id", jobName), com.mongodb.client.model.Filters.or(exists("until", false), lte("until", now)));
        try {
            locks.updateOne(filter, combine(set("owner", token(jobName)), set("until", until)),
                    new UpdateOptions().upsert(true));
            return true;
        } catch (MongoWriteException e) {
            return refused(e);
        }
    }

    private boolean upsert(Bson filter, Document stage) {
        try {
            locks.updateOne(filter, List.of(stage), new UpdateOptions().upsert(true));
            return true;
        } catch (MongoWriteException e) {
            return refused(e);
        }
    }

    private boolean refused(MongoWriteException e) {
        if (e.getError().getCategory() == ErrorCategory.DUPLICATE_KEY) {
            return false;
        }
        throw e;
    }

    private void releaseAllJobs(String jobName, boolean alone) {
        if (alone) {
            locks.updateOne(and(eq("_id", ALL_JOBS), eq("exclusiveToken", token(jobName))),
                    combine(unset("exclusiveToken"), unset("exclusiveUntil")));
        } else {
            locks.updateOne(eq("_id", ALL_JOBS), pull("shared", new Document("token", token(jobName))));
        }
    }

    private Bson noExclusiveHolder(Date now) {
        return com.mongodb.client.model.Filters.or(exists("exclusiveUntil", false), lte("exclusiveUntil", now));
    }

    private String token(String jobName) {
        return instanceId + "/" + jobName;
    }
}
