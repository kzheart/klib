package me.kzheart.klib.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kzheart.klib.scope.observeOperation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resumeWithException

/** Awaits provider I/O without moving a blocking transaction onto a server thread. */
suspend fun StorageProvider.openAwait(): StorageSession = suspendCancellableCoroutine { continuation ->
    // Do not cancel acquisition: its eventual resource must be observed and disposed.
    open().whenComplete { session, failure ->
        if (failure != null) continuation.resumeWithException(failure)
        else continuation.resume(session) { _, acquired, context ->
            // Acquisition can win just before cancellation. Never block the cancelling thread,
            // and do not attach resource cleanup to the already cancelled owner Job.
            CoroutineScope(context.minusKey(Job) + Dispatchers.IO).launch { acquired.dispose() }
        }
    }
}
suspend fun StorageSession.getAwait(namespace: String, key: String): ByteArray? =
    get(namespace, key).observeOperation().orElse(null)
suspend fun StorageSession.putAwait(namespace: String, key: String, value: ByteArray) {
    put(namespace, key, value).observeOperation()
}
suspend fun StorageSession.deleteAwait(namespace: String, key: String) { delete(namespace, key).observeOperation() }
suspend fun StorageSession.entriesAwait(namespace: String): Map<String, ByteArray> = entries(namespace).observeOperation()

/** The transaction body is deliberately NON-suspending and stays on the provider executor. */
suspend fun <T> StorageSession.transactionAwait(block: TransactionContext.() -> T): T =
    transaction { it.block() }.observeOperation()

/** Owns an async session for a suspending block, closing it on success, failure or cancellation.
 * The block may suspend between operations; transactionAwait bodies remain non-suspending.
 */
suspend fun <T> StorageProvider.withSession(block: suspend StorageSession.() -> T): T {
    val session = openAwait()
    var failure: Throwable? = null
    try {
        return session.block()
    } catch (cause: Throwable) {
        failure = cause
        throw cause
    } finally {
        // Return the exception as a value so coroutine stack-trace recovery does not copy it
        // before attaching it to the original business failure.
        val closeFailure = withContext(NonCancellable + Dispatchers.IO) {
            try { session.dispose(); null } catch (cause: Throwable) { cause }
        }
        if (closeFailure != null) {
            if (failure == null) throw closeFailure
            if (failure !== closeFailure) failure.addSuppressed(closeFailure)
        }
    }
}
