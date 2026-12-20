package com.ashcastle.duckyslicer

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import javax.net.ssl.SSLException
import org.json.JSONException
import org.json.JSONObject

/** Stable, localizable failures. Never display a response, an exception message, or a printer URL. */
internal enum class PrinterProblem(val text: Int) {
    ADDRESS(R.string.printer_address_problem),
    REDIRECT(R.string.printer_redirect),
    KEY_UNAVAILABLE(R.string.printer_key_unavailable),
    TLS(R.string.printer_tls),
    DNS(R.string.printer_dns),
    UNREACHABLE(R.string.printer_unreachable),
    TIMEOUT(R.string.printer_timeout),
    ENDPOINT(R.string.printer_endpoint),
    SERVICE(R.string.printer_service),
    RATE_LIMIT(R.string.printer_rate_limit),
    BUSY(R.string.printer_busy),
    JOB_CHANGED(R.string.printer_job_changed),
    STATE_UNKNOWN(R.string.printer_state_unknown),
    FILE_CHANGED(R.string.printer_file_changed),
    FILE_UNVERIFIED(R.string.printer_file_unverified),
    FILE_ACCESS(R.string.printer_file_access),
    LOCAL_FILE(R.string.printer_file_missing),
    BAD_RECEIPT(R.string.printer_upload_unconfirmed),
    UPLOAD_UNCERTAIN(R.string.printer_upload_uncertain),
    COMMAND_UNCERTAIN(R.string.printer_command_uncertain),
    CHECKSUM(R.string.printer_checksum),
    FILE_TOO_LARGE(R.string.printer_file_too_large),
    STORAGE(R.string.printer_storage),
    UNEXPECTED_PRINT(R.string.printer_unexpected_print),
    ;

    val invalidatesUpload: Boolean
        get() = this == FILE_CHANGED || this == LOCAL_FILE || this == COMMAND_UNCERTAIN ||
            this == BAD_RECEIPT || this == UNEXPECTED_PRINT
}

internal class PrinterRequestFailure(val problem: PrinterProblem) : IllegalArgumentException(problem.name)

internal fun printerFailure(failure: Exception, commandSent: Boolean): PrinterProblem? {
    if (failure is PrinterRequestFailure) return failure.problem
    if (failure is RemoteDeviceException) {
        return when (failure.statusCode) {
            in 300..399 -> PrinterProblem.REDIRECT
            400, 404, 405, 415 -> PrinterProblem.ENDPOINT
            409, 423 -> PrinterProblem.BUSY
            413 -> PrinterProblem.FILE_TOO_LARGE
            422 -> PrinterProblem.CHECKSUM
            429 -> PrinterProblem.RATE_LIMIT
            507 -> PrinterProblem.STORAGE
            in 500..599 -> if (commandSent) PrinterProblem.COMMAND_UNCERTAIN else PrinterProblem.SERVICE
            else -> null
        }
    }
    if (commandSent) return PrinterProblem.COMMAND_UNCERTAIN
    return when {
        failure is SSLException -> PrinterProblem.TLS
        failure is UnknownHostException || failure.cause is UnknownHostException -> PrinterProblem.DNS
        failure is NoRouteToHostException || failure is ConnectException -> PrinterProblem.UNREACHABLE
        failure is SocketTimeoutException -> PrinterProblem.TIMEOUT
        failure.message == "cleartext_not_local" || failure.message == "address_invalid" -> PrinterProblem.ADDRESS
        failure.message == "gcode_missing" || failure.message == "gcode_size_invalid" -> PrinterProblem.LOCAL_FILE
        failure.message == "remote_path_invalid" -> PrinterProblem.BAD_RECEIPT
        failure is JSONException || failure is IllegalArgumentException -> PrinterProblem.ENDPOINT
        else -> null
    }
}

internal enum class PrinterCommand { START, PAUSE, RESUME, CANCEL }

internal fun RemoteDeviceStatus.restartedSince(previous: RemoteDeviceStatus): Boolean =
    elapsedSeconds != null && previous.elapsedSeconds != null && elapsedSeconds + 2 < previous.elapsedSeconds

/** The display may have been left open while a job finished or was replaced by another operator. */
internal fun RemoteDeviceStatus.requireCurrentJob(action: PrinterCommand, displayed: RemoteDeviceStatus?) {
    if (action == PrinterCommand.START) {
        if (!phase.canStart) {
            throw PrinterRequestFailure(
                if (phase.canControl || phase == PrinterPhase.TRANSITION) PrinterProblem.BUSY
                else PrinterProblem.STATE_UNKNOWN,
            )
        }
        return
    }
    val allowed = when (action) {
        PrinterCommand.PAUSE -> phase == PrinterPhase.PRINTING
        PrinterCommand.RESUME -> phase == PrinterPhase.PAUSED
        PrinterCommand.CANCEL -> phase.canControl
        PrinterCommand.START -> false
    }
    if (!allowed || displayed == null || phase != displayed.phase ||
        jobPath == null || displayed.jobPath != jobPath || displayed.jobOrigin != jobOrigin ||
        restartedSince(displayed)
    ) throw PrinterRequestFailure(PrinterProblem.JOB_CHANGED)
}

/** Resending even the very same slice must never overwrite an active printer file. */
internal fun stagedGcodeName(displayName: String): String {
    val suffix = UUID.randomUUID().toString().substringAfterLast('-')
    return displayName.removeSuffix(".gcode") + "-$suffix.gcode"
}

internal data class RemoteFileInfo(
    val path: String,
    val size: Long?,
    val modified: Double?,
    val serverHash: String?,
)

private fun JSONObject.optionalFileInfo(path: String, octo: Boolean): RemoteFileInfo {
    val size = (opt("size") as? Number)?.toDouble()
    if (!isNull("size") && (size == null || size !in 1.0..2_147_483_648.0 || size % 1.0 != 0.0)) {
        throw PrinterRequestFailure(PrinterProblem.FILE_UNVERIFIED)
    }
    val modified = (opt(if (octo) "date" else "modified") as? Number)?.toDouble()
        ?.takeIf { it.isFinite() && it > 0 }
    val hash = (opt("hash") as? String)?.takeIf { it.length in 1..128 && it.none(Char::isISOControl) }
    return RemoteFileInfo(path, size?.toLong(), modified, hash)
}

internal fun uploadReceipt(kind: RemoteDeviceKind, response: JSONObject): RemoteFileInfo {
    val octo = kind == RemoteDeviceKind.OCTOPRINT
    val payload = if (octo) response else response.optJSONObject("result") ?: response
    if (payload.optBoolean("effectivePrint") || payload.optBoolean("print_started") ||
        payload.optBoolean("print_queued")
    ) throw PrinterRequestFailure(PrinterProblem.UNEXPECTED_PRINT)
    // OctoPrint v1 returns files.local, v2 returns file. Moonraker's multipart response is
    // top-level item on current servers, while some bridges wrap it in result.
    val entry = if (octo) {
        payload.optJSONObject("file") ?: payload.optJSONObject("files")?.optJSONObject("local")
    } else {
        payload.optJSONObject("item")
    } ?: throw PrinterRequestFailure(PrinterProblem.BAD_RECEIPT)
    val storage = if (octo) "origin" else "root"
    if (entry.has(storage) && entry.opt(storage) != (if (octo) "local" else "gcodes")) {
        throw PrinterRequestFailure(PrinterProblem.BAD_RECEIPT)
    }
    val path = entry.opt("path") as? String ?: (entry.opt("name") as? String)
        ?.takeIf { octo && !entry.has("path") && '/' !in it && '\\' !in it }
        ?: throw PrinterRequestFailure(PrinterProblem.BAD_RECEIPT)
    if (!path.endsWith(".gcode", ignoreCase = true)) throw PrinterRequestFailure(PrinterProblem.BAD_RECEIPT)
    return entry.optionalFileInfo(safeRemotePath(path), octo)
}

internal fun remoteFileInfo(
    kind: RemoteDeviceKind,
    path: String,
    response: JSONObject,
): RemoteFileInfo {
    val octo = kind == RemoteDeviceKind.OCTOPRINT
    val file = if (octo) response else response.optJSONObject("result") ?: response
    if (octo) {
        if (file.has("origin") && file.opt("origin") != "local" ||
            file.has("path") && file.opt("path") != path ||
            file.has("name") && file.opt("name") != path.substringAfterLast('/')
        ) throw PrinterRequestFailure(PrinterProblem.FILE_CHANGED)
    } else if (file.has("filename") && file.opt("filename") != path) {
        throw PrinterRequestFailure(PrinterProblem.FILE_CHANGED)
    }
    return file.optionalFileInfo(path, octo).also {
        if (it.size == null || (it.modified == null && it.serverHash == null)) {
            throw PrinterRequestFailure(PrinterProblem.FILE_UNVERIFIED)
        }
    }
}
