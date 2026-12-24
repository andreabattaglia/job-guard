package io.github.andreabattaglia.jobguard;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.mongodb.MongoDBContainer;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;

class MongoJobGuardTest extends JobGuardContractTest {

    private static MongoDBContainer mongo;
    private static MongoClient client;
    private static MongoCollection<Document> locks;
    private static MongoJobGuard guard;

    @BeforeAll
    static void startDatabase() {
        mongo = new MongoDBContainer("mongo:7.0");
        mongo.start();
        client = MongoClients.create("mongodb://" + mongo.getHost() + ":" + mongo.getMappedPort(27017) + "/?directConnection=true");
        locks = client.getDatabase("test").getCollection("job_guard_lock");
        guard = new MongoJobGuard(locks, Duration.ofSeconds(30));
    }

    @AfterAll
    static void stopDatabase() {
        guard.close();
        client.close();
        mongo.stop();
    }

    @BeforeEach
    void cleanLocks() {
        locks.deleteMany(new Document());
    }

    @Override
    protected JobGuard guard() {
        return guard;
    }

    @Test
    void anotherInstanceIsKeptOutUntilTheJobLeaves() throws JobGuardException {
        try (MongoJobGuard other = new MongoJobGuard(locks, Duration.ofSeconds(30))) {
            assertTrue(guard.tryEnter("job-a"));
            try {
                assertFalse(other.tryEnter("job-a"));
                assertTrue(other.tryEnter("job-b"));
                other.leave("job-b");
                assertFalse(other.tryEnterAlone("job-c"));
            } finally {
                guard.leave("job-a");
            }

            assertTrue(other.tryEnterAlone("job-c"));
            try {
                assertFalse(guard.tryEnter("job-a"));
            } finally {
                other.leave("job-c");
            }
        }
    }

    @Test
    void theLockIsFreeAgainWhenTheLeaseExpires() throws JobGuardException, InterruptedException {
        MongoJobGuard crashing = new MongoJobGuard(locks, Duration.ofMillis(600));
        assertTrue(crashing.tryEnter("job-x"));
        crashing.close();
        assertFalse(guard.tryEnter("job-x"));

        Thread.sleep(900);

        assertTrue(guard.tryEnter("job-x"));
        guard.leave("job-x");
    }

    @Test
    void theLeaseIsRenewedWhileTheJobRuns() throws JobGuardException, InterruptedException {
        try (MongoJobGuard running = new MongoJobGuard(locks, Duration.ofMillis(600))) {
            assertTrue(running.tryEnter("job-y"));
            try {
                Thread.sleep(1800);

                assertFalse(guard.tryEnter("job-y"));
            } finally {
                running.leave("job-y");
            }
        }
    }
}
