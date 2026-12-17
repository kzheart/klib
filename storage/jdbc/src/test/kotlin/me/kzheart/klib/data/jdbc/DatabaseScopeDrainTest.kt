package me.kzheart.klib.data.jdbc

import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Logger
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.kzheart.klib.KLogger
import me.kzheart.klib.data.StorageException
import me.kzheart.klib.scheduler.ExecutorScheduler
import me.kzheart.klib.scheduler.SchedulerFactory
import me.kzheart.klib.scope.Disposable
import me.kzheart.klib.scope.ScopeImpl
import me.kzheart.klib.scope.coroutines
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DatabaseScopeDrainTest {
    @Test fun cancelledObserversDrainRunningAndQueuedTransactions(@TempDir directory: Path): Unit = runBlocking {
        val source = JdbcTestDataSource(directory.resolve("drain.db"))
        val warnings = AtomicInteger()
        val logger = Logger.getAnonymousLogger().apply {
            useParentHandlers = false
            setFilter { if (it.message.contains("Database operation failed")) warnings.incrementAndGet(); true }
        }
        val timer = Executors.newSingleThreadScheduledExecutor()
        val root = ScopeImpl("database")
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val resumed = AtomicBoolean()
        try {
            root.registerCapability(SchedulerFactory::class.java, SchedulerFactory { ExecutorScheduler(it, timer, timer, Runnable::run) })
            val database = Databases.openAwait(root, DatabaseConfig.external(source).workers(1).queueCapacity(1)
                .logger(KLogger(logger)).closeTimeout(Duration.ofSeconds(2)).build())
            database.read { execute("CREATE TABLE writes (id INTEGER PRIMARY KEY)") }
            val jobs = (1..2).map { id ->
                root.coroutines.launch {
                    database.transaction {
                        if (id == 1) { started.countDown(); check(release.await(5, SECONDS)) }
                        execute("INSERT INTO writes VALUES (?)", id)
                    }
                    resumed.set(true)
                }.also { assertTrue(started.await(2, SECONDS)) }
            }
            root.install(Disposable { release.countDown() })
            root.close()
            withTimeout(2000) { jobs.forEach { it.join() } }
            assertTrue(jobs.all { it.isCancelled })
            assertFalse(resumed.get())
            assertEquals(0, warnings.get())
            assertEquals(2, source.commits.get())
            source.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT COUNT(*) FROM writes").use { rows ->
                        assertTrue(rows.next())
                        assertEquals(2, rows.getInt(1))
                    }
                }
            }
            val rejected = assertThrows(ExecutionException::class.java) { database.readAsync { 1 }.toCompletableFuture().get() }
            assertInstanceOf(RejectedExecutionException::class.java, rejected.cause)
        } finally { release.countDown(); timer.shutdownNow(); root.close() }
    }

    @Test fun committedWorkerCanFinishCallbacksWhileScopeWaits(@TempDir directory: Path) {
        val source = JdbcTestDataSource(directory.resolve("committed.db"))
        val root = ScopeImpl("commit")
        val timer = Executors.newSingleThreadScheduledExecutor()
        val allowCommit = CountDownLatch(1)
        val committed = CountDownLatch(1)
        val draining = CountDownLatch(1)
        try {
            root.registerCapability(SchedulerFactory::class.java, SchedulerFactory { ExecutorScheduler(it, timer, timer, Runnable::run) })
            val dispatcher = root.coroutines.mainDispatcher
            val observer = Job()
            val sync = root.syncExecutor()
            val database = Databases.open(root, DatabaseConfig.external(source).workers(1)
                .closeTimeout(Duration.ofSeconds(2)).build()).toCompletableFuture().get(2, SECONDS)
            val work = database.transactionAsync { sql ->
                check(allowCommit.await(5, SECONDS))
                sql.execute("CREATE TABLE committed (id INTEGER PRIMARY KEY)")
            }
            val callback = work.thenRun {
                committed.countDown()
                check(draining.await(5, SECONDS))
                assertEquals(1, source.commits.get())
                dispatcher.dispatch(observer) {}
                assertTrue(observer.isCancelled)
                root.remove(Disposable {})
                assertThrows(RejectedExecutionException::class.java) { sync.execute { error("stale callback") } }
            }
            val stale = root.submitSync(callback) { error("stale result") }
            root.install(Disposable { draining.countDown() })
            allowCommit.countDown()
            assertTrue(committed.await(2, SECONDS))
            root.close()
            callback.toCompletableFuture().get(2, SECONDS)
            assertTrue(stale.isCancelled)
        } finally {
            allowCommit.countDown()
            draining.countDown()
            timer.shutdownNow()
            root.close()
        }
    }

    @Test fun realSqlLockStillReportsCloseTimeout(@TempDir directory: Path) {
        val source = JdbcTestDataSource(directory.resolve("locked.db"))
        val root = ScopeImpl("locked")
        val database = Databases.open(root, DatabaseConfig.external(source)
            .closeTimeout(Duration.ofMillis(40)).build()).toCompletableFuture().get(2, SECONDS)
        val entered = CountDownLatch(1)
        source.connection.use { lock ->
            lock.createStatement().use { it.execute("CREATE TABLE writes (id INTEGER PRIMARY KEY)") }
            lock.autoCommit = false
            lock.createStatement().use { it.execute("INSERT INTO writes VALUES (1)") }
            val work = database.transactionAsync { sql ->
                entered.countDown()
                sql.execute("INSERT INTO writes VALUES (2)")
            }
            try {
                assertTrue(entered.await(2, SECONDS))
                val failure = assertThrows(StorageException::class.java) { database.dispose() }
                assertInstanceOf(TimeoutException::class.java, failure.cause)
                assertFalse(database.closeAsync().toCompletableFuture().isDone)
            } finally { lock.rollback() }
            assertEquals(1, work.toCompletableFuture().get(2, SECONDS))
        }
        root.close()
    }
}
