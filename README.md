# Job Guard

Guard for Java 21 that keeps jobs apart, on one instance of an application or on many. It uses the database you already have: PostgreSQL, MySQL or MongoDB.

## Model

- A job has a **name**. The same job cannot run twice at the same time.
- A heavy job can ask to **run alone**: it starts only if no job is running, and while it runs no job can start. Use it for the first full read of a source, for example.
- Jobs with different names do not block each other.
- The guard never waits: `tryEnter` answers true or false at once.

## Modules

| Artifact | Database | How the lock works |
|---|---|---|
| `job-guard-core` | none | Interface `JobGuard`, `JobGuardException`, base class for SQL databases. No dependencies. |
| `job-guard-postgres` | PostgreSQL 11+ | Advisory locks held by an open transaction. No table. |
| `job-guard-mysql` | MySQL 8.0.1+ | Row locks (`NOWAIT`) held by an open transaction, on the table `job_guard_lock`. |
| `job-guard-mongo` | MongoDB 4.2+ | A document with a lease, renewed while the job runs. |

On PostgreSQL and MySQL the lock lives in an open transaction: when the job leaves, or the application dies and the connection drops, the database releases it. It cannot stay taken by mistake.

On MongoDB there is no lock tied to a connection, so each lock is a lease that expires. A daemon thread renews it every third of the lease time. If the application dies, the lock stays taken until the lease expires: choose a lease long enough to survive a pause and short enough to wait for.

## Maven

```xml
<dependency>
    <groupId>io.github.andreabattaglia</groupId>
    <artifactId>job-guard-postgres</artifactId> <!-- or job-guard-mysql, job-guard-mongo -->
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

## Usage

```java
JobGuard guard = new PostgresJobGuard(dataSource);

if (!guard.tryEnter("read")) {
    return; // the same job is already running
}
try {
    // ... the work
} finally {
    guard.leave("read");
}
```

For a heavy run use `tryEnterAlone("read")` instead of `tryEnter("read")`.

On SQL databases `leave` must be called by the thread that entered, and each entered job keeps one connection of the data source until it leaves.

### MySQL

Create the table once, with `new MySqlJobGuard(dataSource).createSchema()` or with:

```sql
create table if not exists job_guard_lock (name varchar(190) not null primary key) engine=InnoDB;
```

### MongoDB

```java
MongoCollection<Document> locks = database.getCollection("job_guard_lock");
try (MongoJobGuard guard = new MongoJobGuard(locks, Duration.ofSeconds(60))) {
    // ...
}
```

Use a collection only for the locks. `close()` stops the renewal and does not release the locks.

## Tests

The tests use the real databases in Testcontainers containers, so Docker must be running:

```bash
mvn test
```

All the guards must pass the same contract tests (`JobGuardContractTest` in `job-guard-core`).

## License

MIT
