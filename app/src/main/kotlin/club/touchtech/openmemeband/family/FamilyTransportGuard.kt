package club.touchtech.openmemeband.family

import java.io.Closeable
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Whole-connection deadlines also cover blocking writes and a peer that drips bytes slowly. */
internal object FamilyTransportDeadline {
    private val timer = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "family-socket-deadline").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }

    fun <T> bounded(socket: Closeable, millis: Long, work: () -> T): T {
        require(millis > 0)
        val timeout = timer.schedule({ runCatching { socket.close() } }, millis, TimeUnit.MILLISECONDS)
        return try { work() } finally { timeout.cancel(false) }
    }
}

/** Limit unauthenticated TCP sessions globally and per remote address. No pending task queue:
 * rejected connections are closed immediately. Epoch invalidation closes blocking operations. */
internal class FamilyTransportSessions(private val limit: Int = 4, private val addressLimit: Int = 2) {
    private data class Session(val epoch: Int, val address: String)
    private val active = mutableMapOf<Closeable, Session>()

    @Synchronized fun admit(socket: Closeable, epoch: Int, address: String): Boolean {
        if (active.size >= limit || active.values.count { it.address == address } >= addressLimit || socket in active) {
            runCatching { socket.close() }
            return false
        }
        active[socket] = Session(epoch, address)
        return true
    }

    @Synchronized fun release(socket: Closeable) {
        active.remove(socket)
        runCatching { socket.close() }
    }

    @Synchronized fun closeEpoch(epoch: Int) {
        active.filterValues { it.epoch == epoch }.keys.toList().forEach(::release)
    }

    @Synchronized fun closeAll() {
        active.keys.toList().forEach(::release)
    }
}
