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
    private val activeStack: HashMap<Thread, MutableList<ScopeImpl>> = parent?.activeStack ?: HashMap()
    private var callbacks = 0
    private var pendingDrain: NodeDrain? = null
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

    // Only executing frames count as reentry. A reserved child may still be closed by
    // its parent's disposer. The parent chain survives detachment, including skipped levels.
    private fun isSelfOrAncestorOf(active: ScopeImpl): Boolean {
        var node: ScopeImpl? = active
        while (node != null) {
            if (node === this) return true
            node = node.parent
        }
        return false
    }

    private fun enter() {
        activeStack.getOrPut(Thread.currentThread()) { mutableListOf() }.add(this)
    }

    private fun leave() {
        val thread = Thread.currentThread()
        val stack = activeStack.getValue(thread)
        check(stack.removeAt(stack.lastIndex) === this)
        if (stack.isEmpty()) activeStack.remove(thread)
        changed.signalAll()
    }

    private fun busy(): Boolean = state != State.OPEN || callbacks != 0 || children.values.any { it.busy() }

    internal fun transition(rebuilding: Boolean, expected: ScopeGeneration? = null) {
        val thread = Thread.currentThread()
        stateLock.withLock {
            while (true) {
                if (expected != null && generation !== expected) {
                    check(!rebuilding) { "Scope generation is no longer active: $name" }
                    return
                }
                if (state == State.CLOSED) {
                    check(!rebuilding) { "Scope is closed: $name" }
                    return
                }
                check(activeStack[thread]?.any(::isSelfOrAncestorOf) != true) {
                    "Reentrant lifecycle transition: $name"
                }
                if (pendingDrain?.ownerThread === thread) {
                    check(!rebuilding) { "Scope lifecycle is already changing: $name" }
                    break
                }
                if (!busy()) {
                    snapshot(rebuilding)
                    break
                }
                changed.awaitUninterruptibly()
            }
        }
        drainPending()
    }

    private fun initialize() {
        stateLock.withLock { enter() }
        try {
            rebuildAction?.accept(this)
        } catch (setupFailure: Throwable) {
            stateLock.withLock {
                leave()
                while (callbacks != 0 || children.values.any { it.busy() }) changed.awaitUninterruptibly()
                snapshot(false)
            }
            try { drainPending("Failed to clean up scope $name") }
            catch (cleanup: ScopeLifecycleException) { setupFailure.addSuppressed(cleanup) }
            throw propagate(setupFailure)
        }
        stateLock.withLock {
            state = State.OPEN
            leave()
        }
    }

    private class NodeDrain(
        val rebuilding: Boolean,
        val attachments: ArrayDeque<Disposable>
    ) {
        val ownerThread: Thread = Thread.currentThread()
        val items = mutableListOf<Disposable>()
    }

    // Reserve the subtree atomically. Each child keeps its own reverse-order resource list.
    private fun snapshot(rebuilding: Boolean, attachments: ArrayDeque<Disposable> = ArrayDeque()) {
        state = if (rebuilding) State.REBUILDING else State.CLOSING
        generation.invalidate()
        generation.detachInto(attachments)
        val drain = NodeDrain(rebuilding, attachments)
        pendingDrain = drain
        fun reserve(child: ScopeImpl) {
            child.snapshot(false, attachments)
            drain.items.add(Disposable { child.drainPending() })
        }
        for (resource in resources.asReversed()) {
            if (resource is ScopeImpl && resource.parent === this && children.remove(resource.name, resource))
                reserve(resource)
            else drain.items.add(resource)
        }
        // A removed child still belongs to this generation, but no longer owns a resource slot.
        children.values.forEach(::reserve)
        resources.clear()
        children.clear()
    }

    private fun drainPending(message: String? = null) {
        val drain = stateLock.withLock {
            val reserved = pendingDrain ?: return // already drained by an earlier disposer
            check(reserved.ownerThread === Thread.currentThread())
            pendingDrain = null
            enter()
            reserved
        }
        var failure: ScopeLifecycleException? = null
        fun release(resource: Disposable) {
            try { resource.dispose() } catch (cause: Throwable) {
                val errors = failure ?: ScopeLifecycleException(message ?:
                    if (drain.rebuilding) "Failed to rebuild scope $name" else "Failed to close scope $name"
                ).also { failure = it }
                errors.addFailure(cause)
            }
        }
        try {
            // Shared only by this drain thread. Even a close from cancellation cleanup
            // must exhaust the subtree's attachments before touching ordinary resources.
            while (drain.attachments.isNotEmpty()) release(drain.attachments.removeFirst())
            drain.items.forEach(::release)
        } finally {
            stateLock.withLock {
                capabilities.clear()
                if (drain.rebuilding && failure == null) {
                    generation = ScopeGeneration(this, parent?.generation)
                    state = State.BUILDING
                } else {
                    state = State.CLOSED
                    parent?.resources?.remove(this)
                    parent?.children?.remove(name)
                }
                leave()
            }
        }
        failure?.let { throw it }
        if (drain.rebuilding) initialize()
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
        stateLock.withLock {
            if (generation !== expected || !expected.isActive() || state != State.OPEN && state != State.BUILDING) return false
            callbacks++
            enter()
        }
        try {
            action.run()
            return true
        } finally {
            stateLock.withLock {
                callbacks--
                leave()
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
