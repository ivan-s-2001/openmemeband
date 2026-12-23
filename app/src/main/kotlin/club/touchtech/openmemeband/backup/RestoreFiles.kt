package club.touchtech.openmemeband.backup

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipFile

/** No access to live app files during validation. ZIP central directory, CRC, size and names are checked. */
internal object RestoreArchive {
    const val MAX_ARCHIVE = 1024L * 1024 * 1024
    const val MAX_UNPACKED = 2L * MAX_ARCHIVE
    const val MAX_MANIFEST = 64L * 1024
    const val MAX_ENTRIES = 4096

    fun copy(input: InputStream, target: File, max: Long, crc: CRC32? = null): Long {
        target.parentFile?.mkdirs()
        var size = 0L
        FileOutputStream(target).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                size += n
                require(size <= max) { "Backup exceeds size limit" }
                crc?.update(buffer, 0, n)
                output.write(buffer, 0, n)
            }
            output.fd.sync()
        }
        return size
    }

    private fun safePath(path: String): Boolean =
        path.isNotBlank() && !path.startsWith('/') && '\\' !in path && path.length <= 512 &&
            path.trimEnd('/').split('/').all { it.isNotBlank() && it != "." && it != ".." }

    fun extract(archive: File, fresh: File, manifestName: String, covered: (String) -> Boolean): Int {
        var count = 0
        var unpacked = 0L
        val names = mutableSetOf<String>()
        ZipFile(archive).use { zip ->
            require(zip.size() in 2..MAX_ENTRIES)
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                require(safePath(name) && names.add(name.trimEnd('/'))) { "Unsafe or duplicate ZIP path" }
                if (entry.isDirectory) {
                    require(entry.size == 0L)
                    continue
                }
                require(name == manifestName || covered(name)) { "Unrecognized backup file" }
                val allowed = minOf(MAX_UNPACKED - unpacked, if (name == manifestName) MAX_MANIFEST else MAX_ARCHIVE)
                require(entry.size in 0..allowed && entry.crc >= 0)
                val crc = CRC32()
                val size = zip.getInputStream(entry).use { copy(it, File(fresh, name), allowed, crc) }
                require(size == entry.size && crc.value == entry.crc) { "Incomplete or corrupt ZIP entry" }
                unpacked += size
                if (name != manifestName) count++
            }
        }
        require(manifestName in names)
        return count
    }

    private fun fingerprint(file: File): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest()
    }

    private fun stagedFiles(fresh: File): Map<String, File> =
        fresh.walkTopDown().filter { it.isFile }.associateBy { it.relativeTo(fresh).invariantSeparatorsPath }

    /** Local post-migration fingerprint. Recheck after restart before touching live files. */
    fun seal(fresh: File, verified: File) {
        val files = stagedFiles(fresh)
        require(files.size in 1..MAX_ENTRIES && files.containsKey("databases/health.db"))
        FileOutputStream(verified).use { stream ->
            val out = DataOutputStream(stream)
            out.writeInt(files.size)
            for ((path, file) in files.toSortedMap()) {
                require(safePath(path))
                out.writeUTF(path); out.writeLong(file.length()); out.write(fingerprint(file))
            }
            out.flush(); stream.fd.sync()
        }
    }

    fun verify(fresh: File, verified: File): Boolean = runCatching {
        val files = stagedFiles(fresh)
        require(files.containsKey("databases/health.db"))
        DataInputStream(verified.inputStream()).use { input ->
            val count = input.readInt()
            require(count in 1..MAX_ENTRIES && count == files.size)
            val seen = mutableSetOf<String>()
            repeat(count) {
                val path = input.readUTF()
                require(safePath(path) && seen.add(path))
                val file = requireNotNull(files[path])
                require(file.length() == input.readLong())
                val expected = ByteArray(32).also(input::readFully)
                require(MessageDigest.isEqual(expected, fingerprint(file)))
            }
            require(input.read() == -1)
        }
        true
    }.getOrDefault(false)
}

/** Crash-recoverable multi-file replacement. Old data stays in rollback/ until commit is durable.
 * The application must call this before any database/settings consumers start. */
internal class RestoreTransaction(private val base: File, private val staging: File, private val paths: List<String>) {
    private val fresh = File(staging, "new")
    private val rollback = File(staging, "rollback")
    private val phase = File(staging, ".phase")

    enum class Outcome { NONE, APPLIED, ROLLED_BACK }

    private fun syncDir(dir: File) {
        FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }

    private fun marker(value: String) {
        val temp = File(staging, ".phase.tmp")
        FileOutputStream(temp).use { stream -> stream.write(value.toByteArray()); stream.fd.sync() }
        Files.move(temp.toPath(), phase.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        syncDir(staging)
    }

    private fun remove(file: File) {
        if (file.exists()) {
            check(file.deleteRecursively()) { "Could not remove restore target" }
            syncDir(requireNotNull(file.parentFile))
        }
    }

    private fun copyTree(source: File, target: File) {
        if (!source.exists()) return
        if (source.isDirectory) {
            check(target.mkdirs() || target.isDirectory)
            source.listFiles()!!.forEach { copyTree(it, File(target, it.name)) }
            syncDir(target)
        } else {
            check(source.isFile)
            val parent = requireNotNull(target.parentFile)
            check(parent.mkdirs() || parent.isDirectory)
            val scratch = File(staging, "scratch")
            check(scratch.mkdirs() || scratch.isDirectory)
            val temp = File.createTempFile("restore-", ".tmp", scratch)
            try {
                source.inputStream().use { RestoreArchive.copy(it, temp, Long.MAX_VALUE) }
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                syncDir(parent)
            } finally { temp.delete() }
        }
    }

    private fun restoreFrom(source: File, afterEach: () -> Unit = {}) {
        for (path in paths) {
            val target = File(base, path)
            remove(target)
            copyTree(File(source, path), target)
            afterEach()
        }
    }

    /** Tests can interrupt at each replacement; real process death leaves APPLYING for startup rollback. */
    fun apply(afterEach: () -> Unit = {}, validateFresh: () -> Boolean = { true }, commitPairing: () -> Unit): Outcome {
        val state = phase.takeIf { it.isFile }?.readText()
        if (state == "COMMITTED") {
            commitPairing()
            discard()
            return Outcome.APPLIED
        }
        if (state == "APPLYING") {
            paths.forEach { remove(File(base, it)) }
            restoreFrom(rollback)
            discard()
            return Outcome.ROLLED_BACK
        }
        if (state == null) return Outcome.NONE
        check(state == "READY") { "Unrecognized restore phase" }
        if (!validateFresh()) {
            discard()
            return Outcome.ROLLED_BACK
        }
        // Copy originals first, with no writes to the live dataset. A failed copy is safe.
        remove(rollback)
        check(rollback.mkdir())
        try {
            for (p in paths) copyTree(File(base, p), File(rollback, p))
            syncDir(rollback)
        } catch (_: Exception) {
            discard()
            return Outcome.ROLLED_BACK
        }
        marker("APPLYING")
        try {
            restoreFrom(fresh, afterEach)
        } catch (_: Exception) {
            // If rollback itself fails, never open a mixed database: leave APPLYING for next start.
            paths.forEach { remove(File(base, it)) }
            restoreFrom(rollback)
            discard()
            return Outcome.ROLLED_BACK
        }
        marker("COMMITTED")
        commitPairing()
        discard()
        return Outcome.APPLIED
    }

    fun ready() = marker("READY")

    /** Rename the whole completed transaction first, so killing cleanup cannot expose a partial READY. */
    fun discard() {
        if (!staging.exists()) return
        val parent = requireNotNull(staging.parentFile)
        val garbage = File(parent, ".restore-trash")
        remove(garbage)
        Files.move(staging.toPath(), garbage.toPath(), StandardCopyOption.ATOMIC_MOVE)
        syncDir(parent)
        garbage.deleteRecursively()
    }
}
