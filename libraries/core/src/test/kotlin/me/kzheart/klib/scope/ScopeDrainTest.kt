package me.kzheart.klib.scope

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.TimeoutException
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

    @Test fun parentDisposerCanDrainChildOrGenerationViewBeforeItsSlot() {
        for (useView in listOf(false, true)) {
            val parent = if (useView) root.coroutines.scope else root
            val events = mutableListOf<String>()
            val child = parent.scope("child") { it.install(Disposable { events.add("child") }) }
            val sibling = parent.scope("sibling") {}
            val job = sibling.coroutines.job
            parent.install(Disposable {
                assertTrue(job.isCancelled)
                assertThrows(IllegalStateException::class.java) { child.rebuild() }
                child.close()
                assertTrue(child.isClosed)
                child.close()
                assertThrows(IllegalStateException::class.java) { child.rebuild() }
                events.add("after-child-close")
            })
            root.rebuild()
            assertEquals(listOf("child", "after-child-close"), events)
        }
        root.close()
    }

    @Test fun grandchildCannotCloseSkippedAncestorDuringEarlyDrain() {
        val child = root.scope("child") {}
        val grandchild = child.scope("grandchild") {
            it.install(Disposable {
                assertThrows(IllegalStateException::class.java) { child.close() }
                assertThrows(IllegalStateException::class.java) { child.rebuild() }
            })
        }
        root.install(Disposable { grandchild.close(); assertTrue(grandchild.isClosed) })
        root.close()
    }

    @Test fun concurrentChildCloseWaitsForEarlyDrain() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val child = root.scope("child") {
            it.install(Disposable { entered.countDown(); check(release.await(5, SECONDS)) })
        }
        root.install(Disposable { child.close(); assertTrue(child.isClosed) })
        val parent = workers.submit { root.close() }
        assertTrue(entered.await(2, SECONDS))
        val started = CountDownLatch(1)
        val other = workers.submit { started.countDown(); child.close(); assertTrue(child.isClosed) }
        try {
            assertTrue(started.await(2, SECONDS))
            assertThrows(TimeoutException::class.java) { other.get(100, MILLISECONDS) }
        } finally { release.countDown() }
        parent.get(2, SECONDS)
        other.get(2, SECONDS)
    }

    @Test fun staleSlotCannotDetachAReplacementWithTheSameName() {
        val stale = root.scope("child") {}
        stale.close()
        root.install(stale)
        val events = mutableListOf<String>()
        val replacement = root.scope("child") { it.install(Disposable { events.add("child") }) }
        root.remove(replacement)
        root.install(Disposable { events.add("parent") })
        root.close()
        assertTrue(replacement.isClosed)
        assertEquals(listOf("parent", "child"), events)
    }

    @Test fun earlyFailureIsReportedOnceAndRemainingResourcesStillDrain() {
        val events = mutableListOf<String>()
        root.install(Disposable { events.add("last") })
        val child = root.scope("child") {
            it.install(Disposable { events.add("child"); error("failed") })
        }
        root.install(Disposable { child.close() })
        val failure = assertThrows(ScopeLifecycleException::class.java) { root.close() }
        assertEquals("failed", failure.suppressed.single().suppressed.single().message)
        assertEquals(listOf("child", "last"), events)
        assertTrue(child.isClosed)
    }
}
