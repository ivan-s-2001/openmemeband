package club.touchtech.openmemeband.ui.nutrition

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class FoodLookupFlightsTest {
    @Test fun concurrentIdenticalRequestsShareTheFlight() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val flights = FoodLookupFlights<String, Int>(scope)
        val calls = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val loader: suspend () -> Int = {
            calls.incrementAndGet()
            started.complete(Unit)
            release.await()
            42
        }
        try {
            val a = async { flights.load("same", loader) }
            withTimeout(2_000L) { started.await() }
            val b = async(start = CoroutineStart.UNDISPATCHED) { flights.load("same", loader) }
            release.complete(Unit)
            assertEquals(42, a.await())
            assertEquals(42, b.await())
            assertEquals(1, calls.get())
        } finally { scope.cancel() }
    }

    @Test fun cancellingOneWaiterDoesNotCancelAnother() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val flights = FoodLookupFlights<String, Int>(scope)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val loader: suspend () -> Int = {
            calls.incrementAndGet()
            started.complete(Unit)
            release.await()
            17
        }
        try {
            val old = async { flights.load("same", loader) }
            withTimeout(2_000L) { started.await() }
            val current = async(start = CoroutineStart.UNDISPATCHED) { flights.load("same", loader) }
            old.cancelAndJoin()
            release.complete(Unit)
            assertEquals(17, current.await())
            assertEquals(1, calls.get())
        } finally { scope.cancel() }
    }

    @Test fun lastWaiterCancelsTheQueuedWork() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val flights = FoodLookupFlights<String, Int>(scope)
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        try {
            val old = async {
                flights.load("old") {
                    try {
                        started.complete(Unit)
                        awaitCancellation()
                    } finally { stopped.complete(Unit) }
                }
            }
            withTimeout(2_000L) { started.await() }
            old.cancelAndJoin()
            withTimeout(2_000L) { stopped.await() }
            assertEquals(4, flights.load("new") { 4 })
        } finally { scope.cancel() }
    }
}
