# SQL recovery

MCQQSpigot 2.0.1 retains the configured SQL URL and credentials in memory and recreates a closed or disconnected connection on its storage worker. A connection error (SQLState class 08 or JDBC connection exception) retries the current operation once. A failed reconnection leaves the next request able to reconnect. Other SQL errors propagate without automatic retry.

Reads and key replacement/deletion can safely repeat after an uncertain commit. Rollback failures preserve the original exception. YAML and MongoDB paths retain their existing behavior. Schema validation is repeated on a fresh connection before any data operation.

Build with `mvn -o clean package`. The artifact is `target/mcqq-spigot-2.0.1.jar`, compiled for Java 8.

`src/test/java/top/luotiany1/mcqq/StorageRecoveryProbe.java` is an executable test using only a new disposable SQLite directory. Compile with Maven, then run its main class with target/test-classes, the shaded plugin, and the local Spigot core on the classpath. Pass a nonexistent temporary directory as its first argument. It covers closed connections, SQLState 08006 during a read, uncertain successful commit, deletion after disconnect, SQLState 42000 without retry, failed reconnection, and successful recovery on a later request.

Verified on Java 8 against the local 1.12.2 API and on Java 25 after recompiling all plugin sources against the local 26.2 libraries. No live MySQL database was used. Actual MySQL restart and SSH-tunnel interruption require a disposable integration database.
