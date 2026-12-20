package com.ashcastle.duckyslicer

internal const val ACTIVE_REMOTE_MONITORING_INTERVAL_MILLIS = 5_000L
internal const val INITIAL_REMOTE_MONITORING_INTERVAL_MILLIS = 10_000L
internal const val IDLE_REMOTE_MONITORING_INTERVAL_MILLIS = 30_000L

/** Unknown and transitional states must never unlock a print command. */
internal enum class PrinterPhase {
    READY, PRINTING, PAUSED, TRANSITION, COMPLETE, CANCELED, ERROR, OFFLINE, UNKNOWN;

    val canStart: Boolean get() = this == READY || this == COMPLETE || this == CANCELED
    val canControl: Boolean get() = this == PRINTING || this == PAUSED
}

internal val RemoteDeviceStatus.phase: PrinterPhase
    get() {
        if (awaitingRefresh) return PrinterPhase.TRANSITION
        val value = state.trim().lowercase()
        return when (value) {
            "operational", "ready", "idle", "standby" -> PrinterPhase.READY
            "printing", "printing from sd" -> PrinterPhase.PRINTING
            "paused" -> PrinterPhase.PAUSED
            "starting", "connecting", "pausing", "resuming", "finishing", "cancelling",
            "canceling", "transferring", "busy", "processing" -> PrinterPhase.TRANSITION
            "complete", "completed", "finished" -> PrinterPhase.COMPLETE
            "canceled", "cancelled" -> PrinterPhase.CANCELED
            "offline", "disconnected", "closed", "shutdown" -> PrinterPhase.OFFLINE
            else -> when {
                "error" in value || "fail" in value -> PrinterPhase.ERROR
                value.startsWith("offline") || value.startsWith("disconnected") -> PrinterPhase.OFFLINE
                else -> PrinterPhase.UNKNOWN
            }
        }
    }

internal fun RemoteDeviceStatus.isPrintActive(): Boolean = phase.canControl

internal fun remoteMonitoringIntervalMillis(
    status: RemoteDeviceStatus?,
    message: RemoteOperationMessage?,
): Long = when {
    status?.awaitingRefresh == true -> 1_500L
    message == RemoteOperationMessage.CONNECTION_FAILED ||
        message == RemoteOperationMessage.ACCESS_DENIED -> IDLE_REMOTE_MONITORING_INTERVAL_MILLIS
    status == null -> INITIAL_REMOTE_MONITORING_INTERVAL_MILLIS
    status.isPrintActive() || status.phase == PrinterPhase.TRANSITION -> ACTIVE_REMOTE_MONITORING_INTERVAL_MILLIS
    else -> IDLE_REMOTE_MONITORING_INTERVAL_MILLIS
}
