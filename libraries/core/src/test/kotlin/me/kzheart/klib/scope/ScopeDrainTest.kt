package me.kzheart.klib.scope

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit.SECONDS
import me.kzheart.klib.scheduler.ExecutorScheduler
import me.kzheart.klib.scheduler.SchedulerFactory
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ScopeDrainTest {
    private val workers = Executors.newScheduledThreadPool(3)
    private val root = ScopeImpl.create("root") { scope ->
        scope.registerCapability(SchedulerFactory::class.java, SchedulerFactory { ExecutorScheduler(it, workers, workers, Runnable::run) })
    }

    @AfterEach fun shutdown() { workers.shutdownNow() }

    @Test fun completionsCanReenterMetadataDuringDrain() {
        val source = CompletableFuture<Int>()
        val result = root.submitSync(source) { error("stale callback") }
        val executor = root.syncExecutor()
        val view = root.coroutines.scope
        root.install(Disposable {
            workers.submit {
                assertFalse(root.isClosed)
                assertTrue(view.isClosed)
                assertThrows(IllegalStateException::class.java) { view.requireCapability(SchedulerFactory::class.java) }
                assertTrue(root.findCapability(SchedulerFactory::class.java).isPresent)
                root.remove(Disposable { })
                source.complete(42)
                assertTrue(result.isCancelled)
                assertTrue(root.submitSync { 1 }.isCancelled)
                assertThrows(RejectedExecutionException::class.java) { executor.execute { error("ran") } }
            }.get(2, SECONDS)
        })
        root.rebuild()
        view.close()
        assertEquals(1, root.submitSync { 1 }.get())
        root.close()
    }

    @Test fun nestedSetupFailureDisposesWithoutHoldingTreeLock() {
        assertThrows(IllegalArgumentException::class.java) {
            root.coroutines.scope.scope("outer") { outer ->
                outer.scope("inner") { inner ->
                    inner.install(Disposable { workers.submit { root.remove(Disposable { }) }.get(2, SECONDS) })
                    throw IllegalArgumentException("setup")
                }
            }
        }.also { assertEquals(0, it.suppressed.size) }
        assertEquals(0, root.resourceCount())
        root.close()
    }

    @Test fun directCallbackAndDisposerRejectSelfAndAncestorTransitions() {
        val child = root.scope("child") {}
        fun checkReentry() {
            workers.submit { assertFalse(root.isClosed) }.get(2, SECONDS)
            for (scope in listOf(child, root)) {
                assertThrows(IllegalStateException::class.java) { scope.close() }
                assertThrows(IllegalStateException::class.java) { scope.rebuild() }
            }
        }
        child.submitSync { checkReentry() }.get(2, SECONDS)
        child.install(Disposable { checkReentry() })
        child.close()
        root.close()
    }

    @Test fun parentAndConcurrentClosersWaitUntilChildFinished() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val order = mutableListOf<String>()
        root.install(Disposable { order.add("parent") })
        val child = root.scope("child") { scope ->
            scope.install(Disposable { entered.countDown(); check(release.await(5, SECONDS)); order.add("child") })
        }
        val first = workers.submit { child.close() }
        assertTrue(entered.await(2, SECONDS))
        val started = CountDownLatch(2)
        val others = listOf(child, root).map { scope -> workers.submit { started.countDown(); scope.close() } }
        try {
            assertTrue(started.await(2, SECONDS))
            assertTrue(others.none { it.isDone })
        } finally { release.countDown() }
        (others + first).forEach { it.get(2, SECONDS) }
        assertEquals(listOf("child", "parent"), order)
    }
}
