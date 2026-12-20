package com.ashcastle.duckyslicer

import android.os.Build
import android.system.Os
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The picker accepts only this exact model. Paths and URLs never come from a prompt or project. */
internal object AdvisorPackage {
    const val NAME = "Qwen3-0.6B-Q4_K_M.gguf"
    const val URL = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/" +
        "50968a4468ef4233ed78cd7c3de230dd1d61a56b/$NAME"
    const val BYTES = 396_705_472L
    const val DIGEST = "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a"
    const val ADAPTER = "advisor/advisor.gguf"
    const val SIGNALS = "advisor/korean.bin"
    const val SIGNALS_DIGEST = "49d6125b561dd54ce1ed59fda5658268c97ecf63f13e1ed4912ac604bb81be58"
    const val ADAPTER_DIGEST = "6f13f4418dc589ebb8af0f846a7001b850836955e164a64dc7636bffb76a0e41"
    const val PROMPT_DIGEST = "9d5b7d0aa7573e56765da1fb15ef8081f5350975b1778c1e9efeac40599bd863"
}

internal data class AdvisorInstallState(
    val installed: Boolean = false,
    val received: Long = 0,
    val damaged: Boolean = false,
)

internal class AdvisorIntegrityError : IOException()
internal class AdvisorSpaceError : IOException()

internal fun ByteArray.advisorHex(): String = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal suspend fun File.advisorDigest(): String {
    val md = MessageDigest.getInstance("SHA-256")
    val context = currentCoroutineContext()
    inputStream().use { data ->
        val buffer = ByteArray(256 * 1024)
        while (true) {
            context.ensureActive()
            val size = data.read(buffer)
            if (size < 0) break
            md.update(buffer, 0, size)
        }
    }
    return md.digest().advisorHex()
}

internal fun trustedAdvisorUrl(url: URL): Boolean =
    url.protocol == "https" && url.port in listOf(-1, 443) && url.userInfo == null &&
        (url.host == "huggingface.co" || url.host == "hf.co" || url.host.endsWith(".hf.co"))

/** A server ignoring Range returns a complete body. Never append it to a partial file. */
internal fun advisorResponseOffset(
    code: Int,
    range: String?,
    length: Long,
    requested: Long,
    expected: Long,
): Long {
    val offset = when (code) {
        200 -> 0L
        206 -> {
            if (range != "bytes $requested-${expected - 1}/$expected") throw IOException()
            requested
        }
        else -> throw IOException()
    }
    if (offset !in 0 until expected || (length != -1L && length != expected - offset)) throw IOException()
    return offset
}

internal class AdvisorStorage(
    noBackupDirectory: File,
    private val bytes: Long = AdvisorPackage.BYTES,
    private val digest: String = AdvisorPackage.DIGEST,
) {
    private val dir = File(noBackupDirectory, "print-advisor")
    val model = File(dir, AdvisorPackage.NAME)
    val adapter = File(dir, "advisor.gguf")
    private val partial = File(dir, "model.part")
    private val imported = File(dir, "import.part")
    private val preparing = File(dir, "adapter.part")

    fun state(): AdvisorInstallState {
        val installed = model.isFile && model.length() == bytes
        val count = partial.length()
        return AdvisorInstallState(
            installed, if (installed) bytes else count.coerceIn(0, bytes),
            !installed && (model.exists() || count > bytes || imported.exists()),
        )
    }

    private fun discard(file: File) {
        if (file.exists() && !file.delete()) throw IOException()
    }

    suspend fun remove() = withContext(Dispatchers.IO) {
        changes.withLock {
            verifiedIdentity = null
            listOf(model, partial, imported, adapter, preparing).forEach(::discard)
        }
    }

    private fun reserve(required: Long) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException()
        if (dir.usableSpace < required + 16L * 1024 * 1024) throw AdvisorSpaceError()
    }

    // A stamp is only kept in memory by the installing process and the private service.
    // Replacements, changes and process restarts cause a fresh full-file check. API 26
    // doesn't expose sub-second changes, so it always checks the entire base.
    private fun identity(): String? {
        if (Build.VERSION.SDK_INT < 27) return null
        val stat = Os.stat(model.path)
        return listOf(digest, stat.st_dev, stat.st_ino, stat.st_size, stat.st_mtim.tv_sec,
            stat.st_mtim.tv_nsec, stat.st_ctim.tv_sec, stat.st_ctim.tv_nsec).joinToString("/")
    }

    private suspend fun verifyBase(installation: String?) {
        if (!model.isFile || model.length() != bytes) throw AdvisorIntegrityError()
        val id = identity()
        if (id == null || (id != verifiedIdentity && id != installation)) {
            if (model.advisorDigest() != digest || id != identity()) throw AdvisorIntegrityError()
        }
        verifiedIdentity = id
    }

    /** Only while the user has opened AI. The private service rechecks the file identity. */
    suspend fun verifyWhileEditing() = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 27) changes.withLock { verifyBase(null) }
    }

    suspend fun prepareVerified(installation: String? = null, openAdapter: () -> InputStream) {
        verifyBase(installation)
        if (adapter.isFile && adapter.advisorDigest() == AdvisorPackage.ADAPTER_DIGEST) return
        openAdapter().use { input ->
            preparing.outputStream().use { output -> input.copyTo(output) }
        }
        if (preparing.advisorDigest() != AdvisorPackage.ADAPTER_DIGEST) {
            discard(preparing)
            throw AdvisorIntegrityError()
        }
        if (!preparing.renameTo(adapter)) throw IOException()
    }

    private suspend fun receive(
        source: InputStream,
        stage: File,
        offset: Long,
        progress: (Long) -> Unit,
    ) {
        val context = currentCoroutineContext()
        if (offset > 0 && stage.length() != offset) throw IOException()
        FileOutputStream(stage, offset != 0L).use { out ->
            val buf = ByteArray(128 * 1024)
            var total = offset
            var shown = offset
            progress(total)
            while (true) {
                context.ensureActive()
                val count = source.read(buf)
                if (count < 0) break
                if (total + count > bytes) throw AdvisorIntegrityError()
                out.write(buf, 0, count)
                total += count
                if (total - shown >= 1024 * 1024 || total == bytes) {
                    progress(total)
                    shown = total
                }
            }
            if (total != bytes) throw EOFException()
            out.fd.sync()
        }
    }

    private suspend fun install(stage: File, progress: (Long) -> Unit) {
        progress(bytes)
        if (stage.length() != bytes || stage.advisorDigest() != digest) throw AdvisorIntegrityError()
        currentCoroutineContext().ensureActive()
        if (!stage.renameTo(model)) throw IOException()
        verifiedIdentity = identity()
    }

    /** Import and network staging are separate. Picking the wrong file must not destroy a download. */
    suspend fun importFile(open: () -> InputStream?, progress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        changes.withLock {
            discard(imported)
            reserve(bytes)
            try {
                val source = open() ?: throw IOException()
                source.use { receive(it, imported, 0L, progress) }
                install(imported, progress)
                discard(partial)
            } catch (_: EOFException) {
                throw AdvisorIntegrityError()
            } finally {
                discard(imported)
            }
        }
    }

    suspend fun download(progress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        changes.withLock {
            discard(imported)
            if (partial.length() > bytes) discard(partial)
            val offset = partial.length()
            reserve(bytes - offset)
            try {
                if (offset != bytes) fetch(offset, progress)
                install(partial, progress)
            } catch (error: AdvisorIntegrityError) {
                discard(partial)
                throw error
            }
        }
    }

    private suspend fun fetch(offset: Long, progress: (Long) -> Unit) {
        var url = URL(AdvisorPackage.URL)
        repeat(6) {
            currentCoroutineContext().ensureActive()
            if (!trustedAdvisorUrl(url)) throw IOException()
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("User-Agent", "DuckySlicer/Advisor")
                if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
                when (val code = connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        url = URL(url, connection.getHeaderField("Location") ?: throw IOException())
                    }
                    200, 206 -> {
                        val start = advisorResponseOffset(
                            code, connection.getHeaderField("Content-Range"), connection.contentLengthLong, offset, bytes,
                        )
                        connection.inputStream.use { input -> receive(input, partial, start, progress) }
                        return
                    }
                    else -> throw IOException()
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException()
    }

    companion object {
        private val changes = Mutex()
        @Volatile var verifiedIdentity: String? = null
            private set
    }
}
