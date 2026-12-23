package club.touchtech.openmemeband.backup

import java.io.File

/** Invoked by scripts/test_restore_sqlite.py with an actual SQLite fixture, not a user backup. */
fun main(args: Array<String>) {
    val root = File(args[0])
    val base = File(root, "base")
    val stage = File(root, "stage")
    val transaction = RestoreTransaction(base, stage, listOf("health.db"))
    when (args[1]) {
        "interrupt" -> {
            transaction.ready()
            transaction.apply(afterEach = { Runtime.getRuntime().halt(29) }) { error("unexpected commit") }
        }
        "recover" -> check(transaction.apply { error("unexpected commit") } == RestoreTransaction.Outcome.ROLLED_BACK)
        else -> {
            transaction.ready()
            check(transaction.apply {} == RestoreTransaction.Outcome.APPLIED)
        }
    }
}
