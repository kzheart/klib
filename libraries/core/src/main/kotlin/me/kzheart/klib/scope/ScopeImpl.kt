package me.kzheart.klib.scope

import java.util.Optional
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock
import java.util.function.Consumer
import java.util.function.Supplier
import kotlin.concurrent.withLock

/** Tree metadata is shared. User callbacks and resource drains run outside the lock. */
class ScopeImpl private constructor(
    name: String,
    private val parent: ScopeImpl?,
    private val rebuildAction: Consumer<in Scope>?,
    private val stateLock: ReentrantLock
) : Scope {
    private enum class State { OPEN, BUILDING, REBUILDING, CLOSING, CLOSED }
    private val name = name.trim().also { require(it.isNotEmpty()) { "Scope name must not be blank" } }
    private val resources = mutableListOf<Disposable>()
    private val children = HashMap<String, ScopeImpl>()
    private val capabilities = HashMap<Class<*>, Any>()
    private val changed: Condition = parent?.changed ?: stateLock.newCondition()
    private var state = if (rebuildAction == null) State.OPEN else State.BUILDING
    private var transitionOwner = if (state == State.BUILDING) Thread.currentThread() else null
    private val callbacks = HashMap<Thread, Int>()
    private var generation: ScopeGeneration = ScopeGeneration(this, parent?.generation)

    constructor(name: String) : this(name, null, null, ReentrantLock())

    override fun name(): String = name
    override fun isClosed(): Boolean = stateLock.withLock { state == State.CLOSED }

    override fun <T : Disposable> install(resource: T): T = stateLock.withLock {
        require(resource !== this) { "A scope cannot install itself" }
        ensureRegistrationAllowed()
        resources.add(resource)
        resource
    }

    override fun remove(resource: Disposable) = stateLock.withLock {
        if (state == State.OPEN || state == State.BUILDING) resources.remove(resource)
        Unit
    }

    override fun scope(childName: String, configure: Consumer<in Scope>): Scope =
        child(childName, configure, null)

    internal fun child(childName: String, configure: Consumer<in Scope>, expected: ScopeGeneration?): Scope {
        val normalized = childName.trim().also { require(it.isNotEmpty()) { "Scope name must not be blank" } }
        val child = stateLock.withLock {
            check(expected == null || generation === expected)
            ensureRegistrationAllowed()
            check(!children.containsKey(normalized)) { "Child scope already exists: $normalized" }
            ScopeImpl(normalized, this, configure, stateLock).also {
                children[normalized] = it
                resources.add(it)
            }
        }
        val result = if (expected == null) child else child.generation.view()
        child.initialize()
        return result
    }

    override fun <T> registerCapability(type: Class<T>, capability: T): T {
        if (capability == null) throw NullPointerException("capability")
        require(type.isInstance(capability)) { "Capability does not implement ${type.name}" }
        return stateLock.withLock {
            ensureRegistrationAllowed()
            check(!capabilities.containsKey(type)) { "Capability already registered: ${type.name}" }
            capabilities[type] = capability
            capability
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T> findCapability(type: Class<T>): Optional<T> {
        val local = stateLock.withLock { capabilities[type] }
        return if (local != null) Optional.of<Any>(type.cast(local) as Any) as Optional<T> else parent?.findCapability(type) ?: Optional.empty<Any>() as Optional<T>
    }

    override fun <T> requireCapability(type: Class<T>): T = findCapability(type).orElseThrow {
        IllegalStateException("Required capability is not installed: ${type.name}" +
            "; install the module first (e.g. ConfigModule.install / CommandModule.install)" +
            " in this scope or one of its parents before requiring it")
    }

    override fun rebuild() = transition(true)
    override fun dispose() = close()
    override fun close() = transition(false)

    // A child that is already draining must stay attached until its last resource has finished.
    // Scan every branch even if one is busy, so a self-wait in another branch always fails fast.
    private fun busy(): Boolean {
        val thread = Thread.currentThread()
        check(transitionOwner !== thread && !callbacks.containsKey(thread)) {
            "Reentrant lifecycle transition: $name"
        }
        var busy = transitionOwner != null || callbacks.isNotEmpty()
        for (child in children.values) if (child.busy()) busy = true
        return busy
    }

    internal fun transition(rebuilding: Boolean, expected: ScopeGeneration? = null) {
        val drain = stateLock.withLock {
            while (true) {
                if (expected != null && generation !== expected) {
                    check(!rebuilding) { "Scope generation is no longer active: $name" }
                    return
                }
                if (state == State.CLOSED) {
                    check(!rebuilding) { "Scope is closed: $name" }
                    return
                }
                if (!busy()) break
                changed.awaitUninterruptibly()
            }
            snapshot(rebuilding)
        }
        val failure = drain.release((if (rebuilding) "Failed to rebuild scope " else "Failed to close scope ") + name)
        finish(drain, rebuilding && failure == null)
        if (failure != null) throw failure
        if (rebuilding) initialize()
    }

    // BUILDING reserves the node while setup (including nested scopes) runs synchronously.
    // Failed setup uses the same unlocked disposal path, even when nested inside a rebuild.
    private fun initialize() {
        try {
            rebuildAction?.accept(this)
        } catch (setupFailure: Throwable) {
            val drain = stateLock.withLock {
                while (callbacks.isNotEmpty() || children.values.any { it.busy() }) changed.awaitUninterruptibly()
                snapshot(false)
            }
            val cleanup = drain.release("Failed to clean up scope $name")
            finish(drain, false)
            cleanup?.let(setupFailure::addSuppressed)
            throw propagate(setupFailure)
        }
        stateLock.withLock {
            state = State.OPEN
            transitionOwner = null
            changed.signalAll()
        }
    }

    private class Drain {
        val nodes = mutableListOf<ScopeImpl>()
        val attachments = mutableListOf<Disposable>()
        val resources = mutableListOf<Disposable>()

        fun release(message: String): ScopeLifecycleException? {
            var aggregate: ScopeLifecycleException? = null
            for (batch in listOf(attachments, resources)) for (resource in batch) {
                try { resource.dispose() } catch (failure: Throwable) {
                    val errors = aggregate ?: ScopeLifecycleException(message).also { aggregate = it }
                    errors.addFailure(failure)
                }
            }
            return aggregate
        }
    }

    private fun snapshot(rebuilding: Boolean, drain: Drain = Drain()): Drain {
        state = if (rebuilding) State.REBUILDING else State.CLOSING
        transitionOwner = Thread.currentThread()
        generation.invalidate()
        drain.nodes.add(this)
        generation.detachInto(drain.attachments)
        for (resource in resources.asReversed()) {
            if (resource is ScopeImpl && resource.parent === this && children.remove(resource.name) === resource)
                resource.snapshot(false, drain)
            else drain.resources.add(resource)
        }
        // A removed child still belongs to this generation, but no longer owns a resource slot.
        children.values.forEach { it.snapshot(false, drain) }
        resources.clear()
        children.clear()
        return drain
    }

    private fun finish(drain: Drain, rebuild: Boolean) = stateLock.withLock {
        for (node in drain.nodes) {
            node.capabilities.clear()
            node.transitionOwner = null
            node.state = State.CLOSED
        }
        if (rebuild) {
            generation = ScopeGeneration(this, parent?.generation)
            state = State.BUILDING
            transitionOwner = Thread.currentThread()
        } else {
            parent?.resources?.remove(this)
            parent?.children?.remove(name)
        }
        changed.signalAll()
    }

    @JvmName("generation")
    internal fun generation(): ScopeGeneration = stateLock.withLock { ensureRegistrationAllowed(); generation }
    @JvmName("inGeneration")
    internal fun <T> inGeneration(expected: ScopeGeneration, action: Supplier<T>): T = stateLock.withLock {
        check(generation === expected && expected.isActive()) { "Scope generation is no longer active: $name" }
        ensureRegistrationAllowed()
        action.get()
    }
    @JvmName("runInGeneration")
    internal fun runInGeneration(expected: ScopeGeneration, action: Runnable): Boolean {
        val thread = Thread.currentThread()
        stateLock.withLock {
            if (generation !== expected || !expected.isActive() || state != State.OPEN && state != State.BUILDING) return false
            callbacks[thread] = (callbacks[thread] ?: 0) + 1
        }
        try {
            action.run()
            return true
        } finally {
            stateLock.withLock {
                val depth = callbacks.getValue(thread) - 1
                if (depth == 0) callbacks.remove(thread) else callbacks[thread] = depth
                if (callbacks.isEmpty()) changed.signalAll()
            }
        }
    }
    @JvmName("removeInGeneration")
    internal fun removeInGeneration(expected: ScopeGeneration, resource: Disposable) = stateLock.withLock {
        if (generation === expected && expected.isActive()) remove(resource)
    }
    fun resourceCount(): Int = stateLock.withLock { resources.size }

    private fun ensureRegistrationAllowed() {
        check(generation.isActive() && (state == State.OPEN || state == State.BUILDING)) {
            "Cannot register resources while scope is $state: $name"
        }
    }

    companion object {
        @JvmStatic fun create(name: String, configure: Consumer<in Scope>): ScopeImpl =
            ScopeImpl(name, null, configure, ReentrantLock()).also { it.initialize() }

        private fun propagate(failure: Throwable): RuntimeException = when (failure) {
            is RuntimeException -> failure
            is Error -> throw failure
            else -> ScopeLifecycleException("Scope configuration failed: ${failure.message}", failure)
        }
    }
}
