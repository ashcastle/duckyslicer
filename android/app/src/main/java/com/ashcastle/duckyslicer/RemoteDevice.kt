package com.ashcastle.duckyslicer

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.roundToLong

private const val MAX_REMOTE_CREDENTIAL_BYTES = 8 * 1_024
private const val MAX_REMOTE_RESPONSE_BYTES = 1 * 1_024 * 1_024
private const val MAX_REMOTE_GCODE_BYTES = 2L * 1_024 * 1_024 * 1_024
private const val MAX_REMOTE_PATH_LENGTH = 1_024
private const val MAX_REMOTE_DURATION_SECONDS = 365L * 24 * 60 * 60
private const val MIN_REMOTE_TEMPERATURE_C = -100.0
private const val MAX_REMOTE_TEMPERATURE_C = 1_000.0

enum class RemoteDeviceKind {
    OCTOPRINT,
    KLIPPER,
}

data class RemoteDeviceProfile(
    val id: String,
    val name: String,
    val kind: RemoteDeviceKind,
    val baseUrl: String,
    val hasCredential: Boolean = false,
    val credentialKey: String? = null,
) {
    fun normalized(): RemoteDeviceProfile = copy(
        name = name.trim(),
        baseUrl = normalizeRemoteBaseUrl(baseUrl),
    )

    fun validate(): String? = validationError(checkPort = true)

    // Older releases let a mistyped port be saved. Keep those rows editable instead of
    // rejecting the entire profile store. Every new save and network request calls validate().
    internal fun canRestore(): Boolean = validationError(checkPort = false) == null

    private fun validationError(checkPort: Boolean): String? {
        if (id.length !in 1..128) return "address_invalid"
        if (name.trim().isEmpty()) return "name_required"
        if (name.length > 200 || baseUrl.length > 2_048) return "address_invalid"
        val uri = runCatching { URI(normalizeRemoteBaseUrl(baseUrl)) }.getOrNull()
            ?: return "address_invalid"
        if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank()) {
            return "address_invalid"
        }
        if (uri.userInfo != null || uri.query != null || uri.fragment != null ||
            checkPort && (uri.port != -1 && uri.port !in 1..65535 || uri.rawAuthority.endsWith(':'))
        ) {
            return "address_invalid"
        }
        if (uri.scheme == "http" && !isPrivateOrLocalHost(uri.host)) {
            return "cleartext_not_local"
        }
        return null
    }
}

data class RemoteDeviceDraft(
    val id: String? = null,
    val name: String = "",
    val kind: RemoteDeviceKind = RemoteDeviceKind.OCTOPRINT,
    val baseUrl: String = "http://",
    val credential: String = "",
    val hasSavedCredential: Boolean = false,
    val removeSavedCredential: Boolean = false,
)

data class RemoteDeviceStatus(
    val state: String,
    val fileName: String? = null,
    val progressPercent: Int? = null,
    val nozzleTemperatureC: Double? = null,
    val nozzleTargetC: Double? = null,
    val bedTemperatureC: Double? = null,
    val bedTargetC: Double? = null,
    val elapsedSeconds: Long? = null,
    val remainingSeconds: Long? = null,
    val jobPath: String? = fileName,
    val jobOrigin: String? = null,
    val currentLayer: Int? = null,
    val totalLayers: Int? = null,
    val consumedFilamentMm: Double? = null,
    val sampledAtMillis: Long? = null,
    val awaitingRefresh: Boolean = false,
)

private fun JSONObject.text(key: String, max: Int = MAX_REMOTE_PATH_LENGTH): String? =
    (opt(key) as? String)?.takeIf {
        it.length in 1..max && it.isNotBlank() && it.none(Char::isISOControl)
    }

internal fun parseOctoPrintStatus(
    jobResponse: JSONObject,
    printerResponse: JSONObject? = null,
    sampledAtMillis: Long = System.currentTimeMillis(),
): RemoteDeviceStatus {
    val progress = jobResponse.optJSONObject("progress")
    val temperatures = printerResponse?.optJSONObject("temperature")
    val nozzle = temperatures?.optJSONObject("tool0")
    val bed = temperatures?.optJSONObject("bed")
    val file = jobResponse.optJSONObject("job")?.optJSONObject("file")
    val path = file?.text("path") ?: file?.text("name")
    return RemoteDeviceStatus(
        state = jobResponse.text("state", 200) ?: throw PrinterRequestFailure(PrinterProblem.ENDPOINT),
        fileName = file?.text("name") ?: path?.substringAfterLast('/'),
        jobPath = path,
        jobOrigin = file?.text("origin", 64),
        progressPercent = progress?.finiteDouble("completion")?.toInt()?.coerceIn(0, 100),
        nozzleTemperatureC = nozzle?.boundedTemperature("actual"),
        nozzleTargetC = nozzle?.boundedTemperature("target"),
        bedTemperatureC = bed?.boundedTemperature("actual"),
        bedTargetC = bed?.boundedTemperature("target"),
        elapsedSeconds = progress?.boundedDuration("printTime"),
        remainingSeconds = progress?.boundedDuration("printTimeLeft"),
        sampledAtMillis = sampledAtMillis,
    )
}

internal fun parseMoonrakerStatus(response: JSONObject): RemoteDeviceStatus {
    val status = (response.optJSONObject("result") ?: response).optJSONObject("status")
    val printStats = status?.optJSONObject("print_stats")
    val virtualSdCard = status?.optJSONObject("virtual_sdcard")
    val progress = virtualSdCard?.finiteDouble("progress")?.coerceIn(0.0, 1.0)
    val elapsedSeconds = printStats?.boundedDuration("print_duration")
    val nozzle = status?.optJSONObject("extruder")
    val bed = status?.optJSONObject("heater_bed")
    val info = printStats?.optJSONObject("info")
    val total = info?.optInt("total_layer", 0)?.takeIf { it in 1..1_000_000 }
    val current = total?.let { count -> info.optInt("current_layer", 0).takeIf { it in 1..count } }
    val firmwareState = status?.optJSONObject("webhooks")?.text("state", 100)
    val moving = status?.optJSONObject("idle_timeout")?.text("state", 100) == "Printing"
    val paused = status?.optJSONObject("pause_resume")?.optBoolean("is_paused") == true
    val jobState = printStats?.text("state", 200) ?: throw PrinterRequestFailure(PrinterProblem.ENDPOINT)
    val state = when {
        firmwareState != null && firmwareState != "ready" -> "offline"
        virtualSdCard?.optBoolean("is_active") == true && jobState != "printing" -> "busy"
        paused && jobState != "paused" -> "busy"
        moving && jobState != "printing" && jobState != "paused" -> "busy"
        else -> jobState
    }
    return RemoteDeviceStatus(
        state = state,
        fileName = printStats.text("filename"),
        currentLayer = current,
        totalLayers = total,
        consumedFilamentMm = printStats.finiteDouble("filament_used")?.takeIf { it in 0.0..1_000_000_000.0 },
        progressPercent = progress?.times(100)?.toInt()?.coerceIn(0, 100),
        nozzleTemperatureC = nozzle?.boundedTemperature("temperature"),
        nozzleTargetC = nozzle?.boundedTemperature("target"),
        bedTemperatureC = bed?.boundedTemperature("temperature"),
        bedTargetC = bed?.boundedTemperature("target"),
        elapsedSeconds = elapsedSeconds,
        remainingSeconds = estimateRemainingSeconds(elapsedSeconds, progress),
        sampledAtMillis = System.currentTimeMillis(),
    )
}

private fun JSONObject.finiteDouble(key: String): Double? =
    optDouble(key, Double.NaN).takeIf(Double::isFinite)

private fun JSONObject.boundedTemperature(key: String): Double? =
    finiteDouble(key)?.takeIf { it in MIN_REMOTE_TEMPERATURE_C..MAX_REMOTE_TEMPERATURE_C }

private fun JSONObject.boundedDuration(key: String): Long? = finiteDouble(key)
    ?.takeIf { it in 0.0..MAX_REMOTE_DURATION_SECONDS.toDouble() }
    ?.toLong()

private fun estimateRemainingSeconds(elapsedSeconds: Long?, progress: Double?): Long? {
    if (elapsedSeconds == null || progress == null || progress <= 0.0) return null
    val estimate = elapsedSeconds.toDouble() * (1.0 / progress - 1.0)
    return estimate.takeIf(Double::isFinite)
        ?.takeIf { it in 0.0..MAX_REMOTE_DURATION_SECONDS.toDouble() }
        ?.roundToLong()
}

data class RemoteUpload(
    val profileId: String,
    val remotePath: String,
    val displayName: String,
    val localFile: File? = null,
    val localModifiedMillis: Long? = null,
    val bytes: Long? = null,
    val remoteModified: Double? = null,
    val serverHash: String? = null,
) {
    /** Each persisted slice has its own immutable path. Keep UI comparisons free of disk I/O. */
    fun matches(slice: SliceOutcome?): Boolean =
        slice != null && localFile == slice.output && displayName == slice.suggestedName
}

internal class RemoteRequestCancelledException : Exception("remote_request_canceled")

internal class RemoteRequestCancellation {
    private val lock = Any()

    @Volatile
    private var cancellationRequested = false
    private var activeConnection: HttpURLConnection? = null
    private var completed = false
    @Volatile
    var commandSent = false
        private set
    @Volatile
    var uploadSent = false
        private set

    fun markCommandSent() = synchronized(lock) {
        throwIfRequested()
        commandSent = true
    }

    fun markUploadSent() = synchronized(lock) {
        throwIfRequested()
        uploadSent = true
    }

    fun cancel(): Boolean {
        val connection = synchronized(lock) {
            if (completed || cancellationRequested) return false
            cancellationRequested = true
            activeConnection
        }
        connection?.disconnect()
        return true
    }

    fun throwIfRequested() {
        if (cancellationRequested) throw RemoteRequestCancelledException()
    }

    fun attach(connection: HttpURLConnection) {
        synchronized(lock) {
            if (cancellationRequested) {
                connection.disconnect()
                throw RemoteRequestCancelledException()
            }
            check(!completed && activeConnection == null) { "remote_request_lifecycle_invalid" }
            activeConnection = connection
        }
    }

    fun detach(connection: HttpURLConnection) {
        synchronized(lock) {
            if (activeConnection === connection) activeConnection = null
        }
    }

    fun complete() {
        synchronized(lock) {
            if (cancellationRequested) throw RemoteRequestCancelledException()
            check(!completed) { "remote_request_lifecycle_invalid" }
            completed = true
            activeConnection = null
        }
    }

    fun close() {
        synchronized(lock) {
            completed = true
            activeConnection = null
        }
    }

    fun wasRequested(): Boolean = cancellationRequested
}

internal fun remoteResultBelongsToSelection(
    operationProfileId: String,
    selectedProfileId: String?,
): Boolean = operationProfileId == selectedProfileId

internal fun normalizeRemoteBaseUrl(raw: String): String {
    val trimmed = raw.trim()
    val delimiter = trimmed.indexOf("://")
    if (delimiter < 0) return "http://" + trimmed.trimEnd('/')
    return trimmed.take(delimiter).lowercase() + "://" + trimmed.drop(delimiter + 3).trimEnd('/')
}

internal fun String.validPrinterKey(): Boolean =
    toByteArray(StandardCharsets.UTF_8).size <= MAX_REMOTE_CREDENTIAL_BYTES &&
        trim().none(Char::isISOControl)

internal fun isPrivateOrLocalHost(host: String): Boolean {
    val normalized = host.lowercase().trimEnd('.').removePrefix("[").removeSuffix("]")
    if (normalized == "localhost" || normalized.endsWith(".local")) return true
    val isAddressLiteral = normalized.contains(':') || normalized.all { it.isDigit() || it == '.' }
    if (!isAddressLiteral) return false
    val address = runCatching { InetAddress.getByName(normalized) }.getOrNull() ?: return false
    return isPrivateOrLocalAddress(address)
}

private fun isPrivateOrLocalAddress(address: InetAddress): Boolean =
    !address.isMulticastAddress && (
        address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || isCarrierGradeNat(address.address) ||
            isUniqueLocalIpv6(address.address)
        )

private fun isCarrierGradeNat(bytes: ByteArray): Boolean =
    bytes.size == 4 && bytes[0].toInt() and 0xff == 100 && bytes[1].toInt() and 0xc0 == 0x40

private fun isUniqueLocalIpv6(bytes: ByteArray): Boolean =
    bytes.size == 16 && bytes[0].toInt() and 0xfe == 0xfc

internal data class ResolvedRemoteEndpoint(
    val uri: URI,
    val hostHeader: String?,
)

internal fun resolveRemoteEndpoint(
    endpoint: URI,
    addressResolver: (String) -> List<InetAddress>,
): ResolvedRemoteEndpoint {
    if (!endpoint.scheme.equals("http", ignoreCase = true)) {
        return ResolvedRemoteEndpoint(endpoint, null)
    }
    val originalHost = endpoint.host?.removePrefix("[")?.removeSuffix("]")
        ?.takeIf(String::isNotBlank)
        ?: throw IllegalArgumentException("cleartext_not_local")
    val addresses = try {
        addressResolver(originalHost)
    } catch (failure: Exception) {
        throw IllegalArgumentException("cleartext_not_local", failure)
    }
    require(addresses.isNotEmpty() && addresses.all(::isPrivateOrLocalAddress)) {
        "cleartext_not_local"
    }
    val pinnedAddress = addresses.first()
    val pinnedHost = requireNotNull(pinnedAddress.hostAddress)
        .replace("%", "%25")
        .asAuthorityHost()
    val port = endpoint.port.takeIf { it >= 0 }?.let { ":$it" }.orEmpty()
    val query = endpoint.rawQuery?.let { "?$it" }.orEmpty()
    val pinnedUri = URI.create(
        "${endpoint.scheme.lowercase()}://$pinnedHost$port${endpoint.rawPath.orEmpty()}$query",
    )
    val hostHeader = originalHost.asAuthorityHost() + port
    return ResolvedRemoteEndpoint(pinnedUri, hostHeader)
}

private fun String.asAuthorityHost(): String =
    if (contains(':') && !(startsWith('[') && endsWith(']'))) "[$this]" else this

private fun resolveRemoteAddresses(host: String): List<InetAddress> =
    InetAddress.getAllByName(host).toList()

internal interface RemoteCredentialStore {
    fun contains(key: String): Boolean
    fun put(key: String, value: String)
    fun get(key: String): String?
    fun remove(key: String)
    fun prune(allowedKeys: Set<String>)
}

class RemoteDeviceStore internal constructor(
    private val file: File,
    private val secrets: RemoteCredentialStore,
) {
    private val durableDevices = DurableJsonFile(file, MAX_REMOTE_DEVICE_BYTES)

    constructor(context: Context) : this(
        File(context.filesDir, "remote_devices.json"),
        SecureCredentialStore(context.applicationContext),
    )

    @Volatile
    var storageUnavailable: Boolean = false
        private set

    @Volatile
    var credentialCleanupPending: Boolean = false
        private set

    @Synchronized
    fun load(): List<RemoteDeviceProfile> {
        val stored = durableDevices.read(::parseProfiles, ::isCompatibleRoot)
        storageUnavailable = !stored.status.mutationSafe
        val profiles = stored.value.orEmpty()
        credentialCleanupPending = false
        if (!storageUnavailable) {
            try {
                secrets.prune(profiles.mapNotNullTo(HashSet(), RemoteDeviceProfile::credentialKey))
            } catch (_: Exception) {
                // Metadata remains usable and every referenced credential is intact.
                // Retry orphan cleanup on the next successful load.
                credentialCleanupPending = true
            }
        }
        return profiles
    }

    @Synchronized
    fun save(draft: RemoteDeviceDraft): RemoteDeviceProfile {
        require(draft.credential.validPrinterKey()) {
            "credential_too_large"
        }
        require(draft.credential.isBlank() || !draft.removeSavedCredential) {
            "credential_update_conflict"
        }
        val candidate = RemoteDeviceProfile(
            id = draft.id ?: UUID.randomUUID().toString(),
            name = draft.name,
            kind = draft.kind,
            baseUrl = draft.baseUrl,
        ).normalized()
        candidate.validate()?.let { throw IllegalArgumentException(it) }

        val existing = load()
        check(!storageUnavailable) { "saved_data_unreadable" }
        val previous = existing.firstOrNull { it.id == candidate.id }
        val endpointChanged = previous != null && (
            previous.kind != candidate.kind || previous.baseUrl != candidate.baseUrl
        )
        val suppliedCredential = draft.credential.trim().takeIf(String::isNotEmpty)
        val stagedCredential = suppliedCredential?.let { newCredentialKey() to it }
        val stagedCredentialKey = stagedCredential?.first
        val retainedCredentialKey = previous?.credentialKey
            ?.takeIf {
                !endpointChanged && !draft.removeSavedCredential && secrets.contains(it)
            }
        val credentialKey = stagedCredentialKey ?: retainedCredentialKey
        val profile = candidate.copy(
            hasCredential = credentialKey != null,
            credentialKey = credentialKey,
        )
        val profiles = existing.filterNot { it.id == profile.id } + profile
        require(profiles.size <= MAX_REMOTE_DEVICES) { "too_many_remote_devices" }
        stagedCredential?.let { (key, value) -> secrets.put(key, value) }
        try {
            write(profiles.sortedBy { it.name.lowercase() })
        } catch (failure: Exception) {
            if (stagedCredentialKey != null) {
                try {
                    secrets.remove(stagedCredentialKey)
                } catch (rollbackFailure: Exception) {
                    failure.addSuppressed(rollbackFailure)
                }
            }
            throw failure
        }
        return load().first { it.id == profile.id }
    }

    @Synchronized
    fun delete(profileId: String) {
        val existing = load()
        check(!storageUnavailable) { "saved_data_unreadable" }
        val removedCredentialKey = existing.firstOrNull { it.id == profileId }?.credentialKey
        write(existing.filterNot { it.id == profileId })
        // Refresh the metadata backup before pruning the deleted profile's key.
        // A crash on either side therefore leaves one complete generation.
        load()
        check(!storageUnavailable) { "saved_data_unreadable" }
        removedCredentialKey?.let(secrets::remove)
    }

    fun credential(profile: RemoteDeviceProfile): String {
        val key = profile.credentialKey ?: return ""
        return secrets.get(key)?.takeIf { it.isNotBlank() && it.validPrinterKey() }
            ?: throw PrinterRequestFailure(PrinterProblem.KEY_UNAVAILABLE)
    }

    private fun write(profiles: List<RemoteDeviceProfile>) {
        val values = JSONArray()
        profiles.forEach { profile ->
            values.put(
                JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("kind", profile.kind.name)
                    .put("baseUrl", profile.baseUrl)
                    .apply {
                        profile.credentialKey?.let { put("credentialKey", it) }
                    },
            )
        }
        durableDevices.write(
            JSONObject().put("version", REMOTE_DEVICE_SCHEMA_VERSION).put("devices", values),
            ::parseProfiles,
            ::isCompatibleRoot,
        )
        storageUnavailable = false
    }

    private fun parseProfiles(root: JSONObject): List<RemoteDeviceProfile>? {
        val schemaVersion = root.optInt("version", 0)
        if (schemaVersion !in 1..REMOTE_DEVICE_SCHEMA_VERSION) return null
        val values = root.optJSONArray("devices") ?: return null
        if (values.length() > MAX_REMOTE_DEVICES) return null
        val ids = HashSet<String>()
        val credentialKeys = HashSet<String>()
        val profiles = ArrayList<RemoteDeviceProfile>(values.length())
        for (index in 0 until values.length()) {
            val value = values.optJSONObject(index) ?: return null
            val id = value.optString("id")
            val kind = runCatching {
                RemoteDeviceKind.valueOf(value.optString("kind"))
            }.getOrNull() ?: return null
            val candidate = RemoteDeviceProfile(
                id = id,
                name = value.optString("name"),
                kind = kind,
                baseUrl = value.optString("baseUrl"),
            ).normalized()
            if (!ids.add(id) || !candidate.canRestore()) return null
            val credentialKey = if (schemaVersion == 1) {
                id.takeIf(secrets::contains)
            } else if (!value.has("credentialKey") || value.isNull("credentialKey")) {
                null
            } else {
                value.optString("credentialKey")
                    .takeIf { it == id || GENERATED_CREDENTIAL_KEY.matches(it) }
                    ?: return null
            }
            if (credentialKey != null && !credentialKeys.add(credentialKey)) return null
            profiles += candidate.copy(
                hasCredential = credentialKey?.let(secrets::contains) == true,
                credentialKey = credentialKey,
            )
        }
        return profiles
    }

    private fun isCompatibleRoot(root: JSONObject): Boolean =
        root.optInt("version", 0) <= REMOTE_DEVICE_SCHEMA_VERSION

    private fun newCredentialKey(): String = "credential-${UUID.randomUUID()}"

    private companion object {
        const val REMOTE_DEVICE_SCHEMA_VERSION = 2
        const val MAX_REMOTE_DEVICE_BYTES = 256 * 1_024
        const val MAX_REMOTE_DEVICES = 128
        val GENERATED_CREDENTIAL_KEY = Regex(
            "credential-[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}",
        )
    }
}

private class SecureCredentialStore(context: Context) : RemoteCredentialStore {
    private val preferences = context.getSharedPreferences("remote_device_credentials", Context.MODE_PRIVATE)

    override fun contains(key: String): Boolean {
        requireCredentialKey(key)
        return preferences.contains(key)
    }

    override fun put(key: String, value: String) {
        requireCredentialKey(key)
        require(value.toByteArray(StandardCharsets.UTF_8).size <= MAX_REMOTE_CREDENTIAL_BYTES) {
            "credential_too_large"
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val payload = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.encodeToString(
            byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + payload,
            Base64.NO_WRAP,
        )
        check(preferences.edit().putString(key, encoded).commit()) { "credential_write_failed" }
    }

    override fun get(key: String): String? {
        requireCredentialKey(key)
        val encoded = preferences.getString(key, null) ?: return null
        if (encoded.length > MAX_REMOTE_CREDENTIAL_BYTES * 4) return null
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            require(combined.isNotEmpty())
            val ivLength = combined[0].toInt() and 0xff
            require(ivLength in 12..32 && combined.size > ivLength + 1)
            val payloadOffset = ivLength + 1
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(TAG_BITS, combined.copyOfRange(1, payloadOffset)),
            )
            val plaintext = cipher.doFinal(combined.copyOfRange(payloadOffset, combined.size))
            require(plaintext.size <= MAX_REMOTE_CREDENTIAL_BYTES)
            String(plaintext, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    override fun remove(key: String) {
        requireCredentialKey(key)
        check(preferences.edit().remove(key).commit()) { "credential_delete_failed" }
    }

    override fun prune(allowedKeys: Set<String>) {
        val stale = preferences.all.keys - allowedKeys
        if (stale.isEmpty()) return
        val editor = preferences.edit()
        stale.forEach(editor::remove)
        check(editor.commit()) { "credential_delete_failed" }
    }

    private fun requireCredentialKey(key: String) {
        require(key.length in 1..MAX_REMOTE_CREDENTIAL_KEY_LENGTH && key.none(Char::isISOControl)) {
            "credential_key_invalid"
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    companion object {
        private const val KEY_ALIAS = "duckyslicer.remote-device.v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val MAX_REMOTE_CREDENTIAL_KEY_LENGTH = 200
    }
}

class RemoteDeviceClient(
    private val timeoutMillis: Int,
    private val addressResolver: (String) -> List<InetAddress> = ::resolveRemoteAddresses,
) {
    fun status(profile: RemoteDeviceProfile, credential: String): RemoteDeviceStatus = status(
        profile,
        credential,
        RemoteRequestCancellation(),
    )

    internal fun status(
        profile: RemoteDeviceProfile,
        credential: String,
        cancellation: RemoteRequestCancellation,
    ): RemoteDeviceStatus {
        cancellation.throwIfRequested()
        profile.validate()?.let { throw IllegalArgumentException(it) }
        val status = when (profile.kind) {
            RemoteDeviceKind.OCTOPRINT -> octoPrintStatus(profile, credential, cancellation)
            RemoteDeviceKind.KLIPPER -> moonrakerStatus(profile, credential, cancellation)
        }
        cancellation.complete()
        return status
    }

    internal fun readAutoSetup(
        profile: RemoteDeviceProfile,
        credential: String,
        cancellation: RemoteRequestCancellation,
    ): RemoteAutoSetup? {
        val path = when (profile.kind) {
            RemoteDeviceKind.OCTOPRINT -> "/api/printerprofiles"
            RemoteDeviceKind.KLIPPER ->
                "/printer/objects/query?configfile=settings&toolhead=axis_minimum,axis_maximum"
        }
        val response = request(profile, credential, "GET", path, cancellation = cancellation)
        val setup = parseRemoteAutoSetup(profile, response)
        cancellation.complete()
        return setup
    }

    fun upload(
        profile: RemoteDeviceProfile,
        credential: String,
        gcode: File,
        onProgress: (Int) -> Unit = {},
    ): RemoteUpload = upload(
        profile,
        credential,
        gcode,
        onProgress,
        RemoteRequestCancellation(),
    )

    internal fun upload(
        profile: RemoteDeviceProfile,
        credential: String,
        gcode: File,
        onProgress: (Int) -> Unit,
        cancellation: RemoteRequestCancellation,
    ): RemoteUpload = upload(
        profile,
        credential,
        gcode,
        gcode.name,
        onProgress,
        cancellation,
    )

    internal fun upload(
        profile: RemoteDeviceProfile,
        credential: String,
        gcode: File,
        displayName: String,
        onProgress: (Int) -> Unit,
        cancellation: RemoteRequestCancellation,
        stageForPrint: Boolean = false,
    ): RemoteUpload {
        cancellation.throwIfRequested()
        require(gcode.isFile) { "gcode_missing" }
        val bytes = gcode.length()
        val modified = gcode.lastModified()
        require(bytes in 1..MAX_REMOTE_GCODE_BYTES) { "gcode_size_invalid" }
        require(displayName == safeGcodeFileName(displayName)) { "gcode_name_invalid" }
        val targetName = if (stageForPrint) stagedGcodeName(displayName) else displayName
        val endpoint = when (profile.kind) {
            RemoteDeviceKind.OCTOPRINT -> "/api/files/local"
            RemoteDeviceKind.KLIPPER -> "/server/files/upload"
        }
        val fields = when (profile.kind) {
            // App uploads are staged only. Do not replace the job selected at the machine.
            RemoteDeviceKind.OCTOPRINT -> mapOf("select" to (!stageForPrint).toString(), "print" to "false")
            RemoteDeviceKind.KLIPPER -> mapOf("root" to "gcodes", "path" to "", "print" to "false")
        }
        val response = SliceArtifactLease.acquire(gcode).use {
            cancellation.throwIfRequested()
            multipart(
                profile,
                credential,
                endpoint,
                fields,
                gcode,
                bytes,
                targetName,
                onProgress,
                cancellation,
            ).also {
                if (gcode.length() != bytes || gcode.lastModified() != modified) {
                    throw PrinterRequestFailure(PrinterProblem.LOCAL_FILE)
                }
            }
        }
        val receipt = uploadReceipt(profile.kind, response)
        if (stageForPrint && !receipt.path.endsWith(targetName.substringAfterLast('-'), ignoreCase = true)) {
            throw PrinterRequestFailure(PrinterProblem.BAD_RECEIPT)
        }
        if (receipt.size != null && receipt.size != bytes) throw PrinterRequestFailure(PrinterProblem.FILE_CHANGED)
        // OctoPrint generally returns only a path. Record size and modification date now, not
        // for the first time after the user has confirmed Start. Moonraker usually includes both.
        val confirmed = if (stageForPrint && (receipt.size == null || receipt.modified == null)) {
            readFileInfo(profile, credential, receipt.path, cancellation).also {
                if (it.size != bytes || receipt.modified != null && receipt.modified != it.modified ||
                    receipt.serverHash != null && receipt.serverHash != it.serverHash
                ) throw PrinterRequestFailure(PrinterProblem.FILE_CHANGED)
            }
        } else receipt
        cancellation.complete()
        return RemoteUpload(
            profile.id, confirmed.path, displayName, gcode, modified, bytes, confirmed.modified, confirmed.serverHash,
        )
    }

    private fun readFileInfo(
        profile: RemoteDeviceProfile,
        credential: String,
        remotePath: String,
        cancellation: RemoteRequestCancellation,
    ): RemoteFileInfo {
        val path = when (profile.kind) {
            RemoteDeviceKind.OCTOPRINT -> "/api/files/local/" + encodePath(remotePath)
            RemoteDeviceKind.KLIPPER -> "/server/files/metadata?filename=" + encodeQuery(remotePath)
        }
        val result = try {
            request(profile, credential, "GET", path, cancellation = cancellation)
        } catch (failure: RemoteDeviceException) {
            when (failure.statusCode) {
                401, 403 -> throw PrinterRequestFailure(PrinterProblem.FILE_ACCESS)
                404 -> throw PrinterRequestFailure(PrinterProblem.FILE_UNVERIFIED)
                else -> throw failure
            }
        }
        return remoteFileInfo(profile.kind, remotePath, result)
    }

    internal fun verifyStagedFile(
        profile: RemoteDeviceProfile,
        credential: String,
        upload: RemoteUpload,
        cancellation: RemoteRequestCancellation,
    ) {
        cancellation.throwIfRequested()
        val file = upload.localFile
        if (file == null || !file.isFile || file.length() != upload.bytes ||
            file.lastModified() != upload.localModifiedMillis
        ) throw PrinterRequestFailure(PrinterProblem.LOCAL_FILE)
        if (profile.id != upload.profileId || (upload.remoteModified == null && upload.serverHash == null)) {
            throw PrinterRequestFailure(PrinterProblem.FILE_UNVERIFIED)
        }
        val current = readFileInfo(profile, credential, safeRemotePath(upload.remotePath), cancellation)
        if (current.size != upload.bytes ||
            upload.remoteModified != null && upload.remoteModified != current.modified ||
            upload.serverHash != null && upload.serverHash != current.serverHash
        ) throw PrinterRequestFailure(PrinterProblem.FILE_CHANGED)
    }

    /** Read only job state here. Waiting for optional temperature information widens the race. */
    internal fun verifyCurrentJob(
        profile: RemoteDeviceProfile,
        credential: String,
        command: PrinterCommand,
        displayed: RemoteDeviceStatus?,
        cancellation: RemoteRequestCancellation,
    ) {
        val live = when (profile.kind) {
            RemoteDeviceKind.OCTOPRINT -> parseOctoPrintStatus(
                request(profile, credential, "GET", "/api/job", cancellation = cancellation),
            )
            RemoteDeviceKind.KLIPPER -> parseMoonrakerStatus(
                request(
                    profile, credential, "GET",
                    "/printer/objects/query?print_stats&virtual_sdcard&webhooks&idle_timeout&pause_resume",
                    cancellation = cancellation,
                ),
            )
        }
        live.requireCurrentJob(command, displayed)
    }

    fun start(profile: RemoteDeviceProfile, credential: String, upload: RemoteUpload) = start(
        profile,
        credential,
        upload,
        RemoteRequestCancellation(),
    )

    internal fun start(
        profile: RemoteDeviceProfile,
        credential: String,
        upload: RemoteUpload,
        cancellation: RemoteRequestCancellation,
    ) {
        cancellation.throwIfRequested()
        require(upload.profileId == profile.id) { "upload_device_mismatch" }
        val remotePath = safeRemotePath(upload.remotePath)
        when (profile.kind) {
            RemoteDeviceKind.OCTOPRINT -> request(
                profile,
                credential,
                "POST",
                "/api/files/local/${encodePath(remotePath)}",
                "{\"command\":\"select\",\"print\":true}",
                cancellation,
            )
            RemoteDeviceKind.KLIPPER -> request(
                profile,
                credential,
                "POST",
                "/printer/print/start?filename=${encodeQuery(remotePath)}",
                cancellation = cancellation,
            )
        }
        cancellation.complete()
    }

    fun pause(profile: RemoteDeviceProfile, credential: String) = pause(
        profile,
        credential,
        RemoteRequestCancellation(),
    )

    internal fun pause(
        profile: RemoteDeviceProfile,
        credential: String,
        cancellation: RemoteRequestCancellation,
    ) = command(profile, credential, "pause", cancellation)

    fun resume(profile: RemoteDeviceProfile, credential: String) = resume(
        profile,
        credential,
        RemoteRequestCancellation(),
    )

    internal fun resume(
        profile: RemoteDeviceProfile,
        credential: String,
        cancellation: RemoteRequestCancellation,
    ) = command(profile, credential, "resume", cancellation)

    fun cancel(profile: RemoteDeviceProfile, credential: String) = cancel(
        profile,
        credential,
        RemoteRequestCancellation(),
    )

    internal fun cancel(
        profile: RemoteDeviceProfile,
        credential: String,
        cancellation: RemoteRequestCancellation,
    ) = command(profile, credential, "cancel", cancellation)

    private fun command(
        profile: RemoteDeviceProfile,
        credential: String,
        command: String,
        cancellation: RemoteRequestCancellation,
    ) {
        cancellation.throwIfRequested()
        when (profile.kind) {
            RemoteDeviceKind.OCTOPRINT -> {
                val octoCommand = if (command == "cancel") {
                    "{\"command\":\"cancel\"}"
                } else {
                    "{\"command\":\"pause\",\"action\":\"$command\"}"
                }
                request(profile, credential, "POST", "/api/job", octoCommand, cancellation)
            }
            RemoteDeviceKind.KLIPPER -> request(
                profile,
                credential,
                "POST",
                "/printer/print/$command",
                cancellation = cancellation,
            )
        }
        cancellation.complete()
    }

    private fun octoPrintStatus(
        profile: RemoteDeviceProfile,
        credential: String,
        cancellation: RemoteRequestCancellation,
    ): RemoteDeviceStatus {
        val jobResponse = request(
            profile,
            credential,
            "GET",
            "/api/job",
            cancellation = cancellation,
        )
        // Reading temperatures may time out. It must not make an old job sample look fresh.
        val sampledAt = System.currentTimeMillis()
        val printerResponse = try {
            request(
                profile,
                credential,
                "GET",
                "/api/printer?exclude=sd,state",
                cancellation = cancellation,
            )
        } catch (canceled: RemoteRequestCancelledException) {
            throw canceled
        } catch (_: Exception) {
            null
        }
        return parseOctoPrintStatus(jobResponse, printerResponse, sampledAt)
    }

    private fun moonrakerStatus(
        profile: RemoteDeviceProfile,
        credential: String,
        cancellation: RemoteRequestCancellation,
    ): RemoteDeviceStatus {
        val response = request(
            profile,
            credential,
            "GET",
            "/printer/objects/query?print_stats&virtual_sdcard&extruder&heater_bed",
            cancellation = cancellation,
        )
        return parseMoonrakerStatus(response)
    }

    private fun request(
        profile: RemoteDeviceProfile,
        credential: String,
        method: String,
        path: String,
        body: String? = null,
        cancellation: RemoteRequestCancellation,
    ): JSONObject {
        cancellation.throwIfRequested()
        val connection = open(profile, credential, path)
        return try {
            cancellation.attach(connection)
            cancellation.throwIfRequested()
            connection.requestMethod = method
            if (method == "POST") cancellation.markCommandSent()
            if (body != null) {
                cancellation.throwIfRequested()
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.bufferedWriter().use { it.write(body) }
            }
            cancellation.throwIfRequested()
            connection.readJsonResponse().also { cancellation.throwIfRequested() }
        } catch (failure: Exception) {
            if (cancellation.wasRequested() && failure !is RemoteRequestCancelledException) {
                throw RemoteRequestCancelledException()
            }
            throw failure
        } finally {
            cancellation.detach(connection)
            connection.disconnect()
        }
    }

    private fun multipart(
        profile: RemoteDeviceProfile,
        credential: String,
        path: String,
        fields: Map<String, String>,
        file: File,
        bytes: Long,
        displayName: String,
        onProgress: (Int) -> Unit,
        cancellation: RemoteRequestCancellation,
    ): JSONObject {
        val boundary = "DuckySlicer-${UUID.randomUUID()}"
        val preamble = buildString {
            fields.forEach { (name, value) ->
                append("--$boundary\r\n")
                append("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                append(value)
                append("\r\n")
            }
            append("--$boundary\r\n")
            append(
                "Content-Disposition: form-data; name=\"file\"; " +
                    "filename=\"${safeHeaderFileName(displayName)}\"\r\n",
            )
            append("Content-Type: text/x-gcode\r\n\r\n")
        }.toByteArray(StandardCharsets.UTF_8)
        // Moonraker supports a checksum form part. Append it after streaming the file so the
        // phone need not perform a second full read or allocate a file-sized buffer.
        val checksum = if (profile.kind == RemoteDeviceKind.KLIPPER) MessageDigest.getInstance("SHA-256") else null
        val checksumField = "\r\n--$boundary\r\nContent-Disposition: form-data; name=\"checksum\"\r\n\r\n"
            .toByteArray(StandardCharsets.UTF_8)
        val checksumBytes = if (checksum == null) 0 else checksumField.size + 64
        val closing = "\r\n--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8)
        val connection = open(profile, credential, path).apply {
            requestMethod = "POST"
            doOutput = true
            setFixedLengthStreamingMode(preamble.size + bytes + checksumBytes + closing.size)
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        return try {
            cancellation.attach(connection)
            cancellation.throwIfRequested()
            BufferedOutputStream(connection.outputStream).use { output ->
                output.write(preamble)
                var sent = 0L
                var lastProgress = -1
                file.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        cancellation.throwIfRequested()
                        val count = input.read(buffer)
                        if (count < 0) break
                        cancellation.throwIfRequested()
                        if (sent + count > bytes) throw PrinterRequestFailure(PrinterProblem.LOCAL_FILE)
                        output.write(buffer, 0, count)
                        checksum?.update(buffer, 0, count)
                        sent += count
                        val progress = ((sent * 100) / bytes).toInt().coerceIn(0, 99)
                        if (progress != lastProgress) {
                            lastProgress = progress
                            onProgress(progress)
                        }
                    }
                }
                cancellation.throwIfRequested()
                if (sent != bytes) throw PrinterRequestFailure(PrinterProblem.LOCAL_FILE)
                if (checksum != null) {
                    output.write(checksumField)
                    val hex = "0123456789abcdef"
                    for (byte in checksum.digest()) {
                        output.write(hex[byte.toInt() ushr 4 and 15].code)
                        output.write(hex[byte.toInt() and 15].code)
                    }
                }
                cancellation.markUploadSent()
                output.write(closing)
            }
            cancellation.throwIfRequested()
            onProgress(100)
            connection.readJsonResponse()
        } catch (failure: Exception) {
            if (cancellation.wasRequested() && failure !is RemoteRequestCancelledException) {
                throw RemoteRequestCancelledException()
            }
            throw failure
        } finally {
            cancellation.detach(connection)
            connection.disconnect()
        }
    }

    private fun open(
        profile: RemoteDeviceProfile,
        credential: String,
        path: String,
    ): HttpURLConnection {
        profile.validate()?.let { throw IllegalArgumentException(it) }
        require(credential.validPrinterKey()) {
            "credential_too_large"
        }
        val endpoint = resolveRemoteEndpoint(URI(normalizeRemoteBaseUrl(profile.baseUrl) + path), addressResolver)
        val url = endpoint.uri.toURL()
        val connection = if (endpoint.hostHeader != null) {
            url.openConnection(Proxy.NO_PROXY)
        } else {
            url.openConnection()
        } as HttpURLConnection
        connection.connectTimeout = timeoutMillis
        connection.readTimeout = timeoutMillis
        connection.useCaches = false
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        endpoint.hostHeader?.let { connection.setRequestProperty("Host", it) }
        if (credential.isNotBlank()) {
            when (profile.kind) {
                RemoteDeviceKind.OCTOPRINT -> connection.setRequestProperty("X-Api-Key", credential)
                RemoteDeviceKind.KLIPPER -> {
                    if (credential.count { it == '.' } == 2) {
                        connection.setRequestProperty("Authorization", "Bearer $credential")
                    } else {
                        connection.setRequestProperty("X-Api-Key", credential)
                    }
                }
            }
        }
        return connection
    }
}

private fun HttpURLConnection.readJsonResponse(): JSONObject {
    return try {
        val code = responseCode
        if (code !in 200..299) throw RemoteDeviceException(code)
        val reportedLength = contentLengthLong
        require(reportedLength < 0 || reportedLength <= MAX_REMOTE_RESPONSE_BYTES) {
            "remote_response_too_large"
        }
        val bytes = inputStream?.use { it.readBoundedBytes(MAX_REMOTE_RESPONSE_BYTES) }
            ?: ByteArray(0)
        if (bytes.isEmpty()) JSONObject() else {
            parseBoundedJsonObject(bytes, MAX_REMOTE_RESPONSE_BYTES).also {
                if (!it.isNull("error")) throw PrinterRequestFailure(PrinterProblem.SERVICE)
            }
        }
    } finally {
        disconnect()
    }
}

private fun InputStream.readBoundedBytes(maximumBytes: Int): ByteArray {
    val output = ByteArrayOutputStream(minOf(maximumBytes, 16 * 1_024))
    val buffer = ByteArray(16 * 1_024)
    var total = 0
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        total += count
        require(total <= maximumBytes) { "remote_response_too_large" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

class RemoteDeviceException(val statusCode: Int) : Exception("remote_request_failed_$statusCode")

private fun safeHeaderFileName(value: String): String =
    value.replace(Regex("[\\r\\n\\\"]"), "_")

internal fun safeRemotePath(value: String): String {
    val normalized = value.trim()
    require(value == normalized && '\\' !in value && value.none {
        Character.getType(it) == Character.FORMAT.toInt() ||
            Character.getType(it) == Character.LINE_SEPARATOR.toInt() ||
            Character.getType(it) == Character.PARAGRAPH_SEPARATOR.toInt()
    }) { "remote_path_invalid" }
    require(normalized.length in 1..MAX_REMOTE_PATH_LENGTH) { "remote_path_invalid" }
    require(!normalized.startsWith('/') && normalized.none(Char::isISOControl)) {
        "remote_path_invalid"
    }
    require(normalized.split('/').none { it.isBlank() || it == "." || it == ".." }) {
        "remote_path_invalid"
    }
    return normalized
}

private fun encodeQuery(value: String): String =
    URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

private fun encodePath(value: String): String = value.split('/').joinToString("/") { encodeQuery(it) }
