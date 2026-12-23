package club.touchtech.openmemeband.backup

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreFilesTest {
    private fun fixture(block: (File) -> Unit) {
        val root = Files.createTempDirectory("safe-restore-test").toFile()
        try { block(root) } finally { root.deleteRecursively() }
    }

    private fun zip(file: File, vararg entries: Pair<String, String>) {
        ZipOutputStream(file.outputStream()).use { out ->
            for ((name, value) in entries) {
                out.putNextEntry(ZipEntry(name)); out.write(value.toByteArray()); out.closeEntry()
            }
        }
    }

    @Test fun archiveChecksCentralDirectoryAndPaths() = fixture { root ->
        val file = File(root, "backup.zip")
        val fresh = File(root, "fresh")
        val manifest = "manifest.json"
        fun extract(): Int {
            fresh.deleteRecursively(); fresh.mkdirs()
            return RestoreArchive.extract(file, fresh, manifest) { it == "health.db" }
        }
        zip(file, manifest to "{}", "health.db" to "data")
        assertEquals(1, extract())
        assertEquals("data", File(fresh, "health.db").readText())
        val bytes = file.readBytes()
        file.writeBytes(bytes.copyOf(bytes.size - 15))
        assertTrue(runCatching { extract() }.isFailure)
        zip(file, manifest to "{}", "../escape" to "x")
        assertTrue(runCatching { extract() }.isFailure)
        assertFalse(File(root, "escape").exists())
        zip(file, manifest to "{}", "health.db" to "data", "health.xx" to "other")
        val duplicate = file.readBytes()
        val needle = "health.xx".toByteArray()
        val replacement = "health.db".toByteArray()
        for (i in 0..duplicate.size - needle.size) if (duplicate.copyOfRange(i, i + needle.size).contentEquals(needle)) {
            replacement.copyInto(duplicate, i)
        }
        file.writeBytes(duplicate)
        assertTrue(runCatching { extract() }.isFailure)
    }

    @Test fun limitedStreamingRejectsOversizeWithoutWritingFullPayload() = fixture { root ->
        val target = File(root, "x")
        assertTrue(runCatching { RestoreArchive.copy(ByteArray(1024).inputStream(), target, 100) }.isFailure)
        assertTrue(target.length() <= 100)
    }

    @Test fun startupRejectsChangedOrMissingStagedDatabase() = fixture { root ->
        val base = File(root, "base").apply { mkdir() }
        val stage = File(root, "stage").apply { mkdir() }
        val fresh = File(stage, "new/databases").apply { mkdirs() }
        File(base, "databases").mkdir()
        File(base, "databases/health.db").writeText("old")
        File(fresh, "health.db").writeText("new")
        val verified = File(stage, ".verified")
        RestoreArchive.seal(File(stage, "new"), verified)
        assertTrue(RestoreArchive.verify(File(stage, "new"), verified))
        File(fresh, "health.db").writeText("bad")
        assertFalse(RestoreArchive.verify(File(stage, "new"), verified))
        val transaction = RestoreTransaction(base, stage, listOf("databases/health.db"))
        transaction.ready()
        assertEquals(RestoreTransaction.Outcome.ROLLED_BACK, transaction.apply(validateFresh = {
            RestoreArchive.verify(File(stage, "new"), verified)
        }) { error("pairing reset") })
        assertEquals("old", File(base, "databases/health.db").readText())
        val missing = File(root, "missing").apply { mkdir() }
        assertTrue(runCatching { RestoreArchive.seal(missing, File(root, "missing.verified")) }.isFailure)
    }

    private class SimulatedDeath : Error()

    @Test fun processDeathAtEachReplacementRollsBackBeforePairingReset() = fixture { root ->
        for (interruptAt in 1..3) {
            val base = File(root, "base$interruptAt").apply { mkdir() }
            val stage = File(root, "stage$interruptAt").apply { mkdir() }
            val fresh = File(stage, "new").apply { mkdir() }
            val paths = listOf("health.db", "settings", "previews")
            File(base, "health.db").writeText("old")
            File(base, "settings").writeText("old config")
            File(base, "previews").mkdir()
            File(base, "previews/a").writeText("old preview")
            File(fresh, "health.db").writeText("new")
            // An absent settings file in the backup should replace it on successful restore only.
            File(fresh, "previews").mkdir()
            File(fresh, "previews/b").writeText("new preview")
            val txn = RestoreTransaction(base, stage, paths)
            txn.ready()
            var calls = 0
            assertTrue(runCatching { txn.apply(afterEach = { if (++calls == interruptAt) throw SimulatedDeath() }) { error("pairing reset too early") } }.exceptionOrNull() is SimulatedDeath)
            assertEquals(RestoreTransaction.Outcome.ROLLED_BACK, RestoreTransaction(base, stage, paths).apply { error("pairing reset on rollback") })
            assertEquals("old", File(base, "health.db").readText())
            assertEquals("old config", File(base, "settings").readText())
            assertEquals("old preview", File(base, "previews/a").readText())
            assertFalse(File(base, "previews/b").exists())
        }
    }

    @Test fun committedPairingResetIsRetriedAfterProcessDeath() = fixture { root ->
        val base = File(root, "base").apply { mkdir() }
        val stage = File(root, "stage").apply { mkdir() }
        val fresh = File(stage, "new").apply { mkdir() }
        File(base, "health.db").writeText("old")
        File(base, "settings").writeText("old config")
        File(fresh, "health.db").writeText("new")
        val txn = RestoreTransaction(base, stage, listOf("health.db", "settings"))
        txn.ready()
        assertTrue(runCatching { txn.apply { throw SimulatedDeath() } }.exceptionOrNull() is SimulatedDeath)
        assertEquals("new", File(base, "health.db").readText())
        assertFalse(File(base, "settings").exists())
        var cleared = false
        assertEquals(RestoreTransaction.Outcome.APPLIED, RestoreTransaction(base, stage, listOf("health.db", "settings")).apply { cleared = true })
        assertTrue(cleared)
        assertFalse(stage.exists())
    }

    @Test fun writeFailureRollsBackAndKeepsPairing() = fixture { root ->
        val base = File(root, "base").apply { mkdir() }
        val stage = File(root, "stage").apply { mkdir() }
        val fresh = File(stage, "new").apply { mkdir() }
        File(base, "health.db").writeText("old")
        File(fresh, "health.db").writeText("new")
        val txn = RestoreTransaction(base, stage, listOf("health.db"))
        txn.ready()
        assertEquals(RestoreTransaction.Outcome.ROLLED_BACK, txn.apply(afterEach = { throw java.io.IOException("disk failure") }) { error("pairing reset") })
        assertEquals("old", File(base, "health.db").readText())
    }
}
