package club.touchtech.openmemeband.protocol.household

import kotlin.math.abs
import kotlin.math.max

public enum class WeighingStage { WAITING, WEIGHING, COMPOSITION, READY, TIMED_OUT, INTERRUPTED }

/** Stages are real protocol milestones, not a sensor percentage. */
public data class ScaleWeighingSession(
    public val id: Long,
    public val stage: WeighingStage,
    public val startedAtMs: Long,
    public val reading: ScaleReading? = null,
    public val observedAtMs: Long? = null,
)

/**
 * The selected scale may continuously replay the last result. Open automatically on a new live
 * body-sized load (or a truly fresh timestamp), never on a stale or unknown-clock stable-only
 * broadcast. Unstable packets are display-only. The caller must confirm ownership before saving.
 */
public class ScaleWeighingMachine {
    public var session: ScaleWeighingSession? = null
        private set
    private var nextId = 0L
    private var lastPacketAt: Long? = null
    private var blocked = false
    private var releaseObserved = false
    private var lastSettledClock: Long? = null
    private var watchStartedAt = 0L

    public fun watchStarted(nowMs: Long) {
        watchStartedAt = nowMs
    }

    public fun startManual(nowMs: Long) {
        session = ScaleWeighingSession(++nextId, WeighingStage.WAITING, nowMs)
    }

    public fun dismiss() {
        session = null
        // A second popup for the same person standing on the scale is not a new weigh-in.
        blocked = !releaseObserved
    }

    public fun interrupt() {
        val current = session ?: return
        if (current.stage in setOf(WeighingStage.WAITING, WeighingStage.WEIGHING, WeighingStage.COMPOSITION)) {
            session = current.copy(stage = WeighingStage.INTERRUPTED, reading = null)
            blocked = true
        }
    }

    public fun tick(nowMs: Long) {
        val current = session ?: return
        when (current.stage) {
            WeighingStage.COMPOSITION -> if (nowMs - requireNotNull(current.observedAtMs) >= 12_000) {
                session = current.copy(stage = WeighingStage.READY)
            }
            WeighingStage.WAITING, WeighingStage.WEIGHING -> if (nowMs - current.startedAtMs >= 45_000) {
                session = current.copy(stage = WeighingStage.TIMED_OUT, reading = null)
            }
            else -> Unit
        }
    }

    /** Device clock is converted in the Android adapter; null means unknown or unusable. */
    public fun accept(frame: ScaleFrame, nowMs: Long, deviceEpochMs: Long?) {
        val silence = lastPacketAt?.let { nowMs - it >= 5_000 } ?: true
        lastPacketAt = nowMs
        tick(nowMs)
        val current = session
        if (frame.phase == ScaleFramePhase.REMOVED) {
            releaseObserved = true
            blocked = false
            if (current?.stage == WeighingStage.COMPOSITION) session = current.copy(stage = WeighingStage.READY)
            else if (current?.stage == WeighingStage.WEIGHING) {
                session = current.copy(stage = WeighingStage.WAITING, reading = null, startedAtMs = nowMs)
            }
            return
        }
        val reading = frame.reading ?: return
        if (current?.stage in setOf(WeighingStage.READY, WeighingStage.TIMED_OUT, WeighingStage.INTERRUPTED)) return
        val clock = deviceEpochMs?.takeIf { abs(it - nowMs) <= 300_000 }
        val fresh = clock != null && clock >= watchStartedAt - 1_000 && abs(nowMs - clock) <= 5_000 &&
            (lastSettledClock == null || clock > requireNotNull(lastSettledClock))
        if (blocked) {
            if (!(silence && frame.phase == ScaleFramePhase.MEASURING) && !fresh) return
            blocked = false
        }
        if (current?.stage == WeighingStage.COMPOSITION) {
            val stable = requireNotNull(current.reading)
            if (frame.phase == ScaleFramePhase.MEASURING) {
                if (abs(stable.weightKg - reading.weightKg) >= 0.1) session = current.copy(stage = WeighingStage.READY)
                return
            }
            if (frame.phase != ScaleFramePhase.STABLE) return
            val sameClock = stable.deviceTime == null || reading.deviceTime == null ||
                abs(java.time.Duration.between(stable.deviceTime, reading.deviceTime).seconds) <= 20
            if (sameClock && abs(stable.weightKg - reading.weightKg) < 0.1 && reading.impedanceOhms != null) {
                session = current.copy(stage = WeighingStage.READY, reading = reading)
                clock?.let { lastSettledClock = it }
            }
            return
        }
        if (frame.phase == ScaleFramePhase.MEASURING) {
            // Avoid waking the body measurement UI for an incidental light object or foot tap.
            if (current == null && reading.weightKg < 10.0) return
            releaseObserved = false
            session = (current ?: ScaleWeighingSession(++nextId, WeighingStage.WEIGHING, nowMs))
                .copy(stage = WeighingStage.WEIGHING, reading = reading)
            return
        }
        if (frame.phase != ScaleFramePhase.STABLE) return
        val live = current?.takeIf { it.stage == WeighingStage.WEIGHING }?.reading
        val matchesLive = live != null && abs(live.weightKg - reading.weightKg) <= max(2.0, reading.weightKg * .05)
        if (clock != null && (clock < watchStartedAt - 1_000 || lastSettledClock?.let { clock <= it } == true)) return
        // With an unset clock require the preceding live reading, rather than replaying leftovers.
        if (!fresh && !matchesLive) return
        if (current == null && reading.weightKg < 10.0) return
        releaseObserved = false
        clock?.let { lastSettledClock = it }
        session = (current ?: ScaleWeighingSession(++nextId, WeighingStage.WEIGHING, nowMs)).copy(
            stage = if (reading.impedanceOhms == null) WeighingStage.COMPOSITION else WeighingStage.READY,
            reading = reading, observedAtMs = nowMs,
        )
    }
}
