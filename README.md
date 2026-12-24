# Job Guard

Dependency-free guard for Java 21 that keeps jobs apart, on one instance of an application or on many. It uses PostgreSQL advisory locks.

## Model

- A job has a **name**. The same job cannot run twice at the same time.
- A heavy job can ask to **run alone**: it starts only if no job is running, and while it runs no job can start. Use it for the first full read of a source, for example.
- The lock is held by an open transaction. When the job leaves, or the application dies and the connection drops, PostgreSQL releases it: it cannot stay taken by mistake.
- Jobs with different names do not block each other.

## Maven

```xml
<dependency>
    <groupId>io.github.andreabattaglia</groupId>
    <artifactId>job-guard</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

The library needs a `javax.sql.DataSource` on PostgreSQL 11 or later. It brings no other dependency.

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

`leave` must be called by the thread that entered. Each entered job keeps one connection of the data source until it leaves.

## Tests

The tests use PostgreSQL in a Testcontainers container, so Docker must be running:

```bash
mvn test
```

## License

MIT
