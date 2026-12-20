package com.ashcastle.duckyslicer

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class RemoteOperationMessage(val isError: Boolean = false) {
    CONNECTED,
    UPLOADED,
    STARTED,
    PAUSED,
    RESUMED,
    CANCELED,
    UPLOAD_CANCELED,
    REQUEST_CANCELED,
    PROFILE_SAVED,
    PROFILE_DELETED,
    SETUP_APPLIED,
    SETUP_UNSUPPORTED(isError = true),
    ACCESS_DENIED(isError = true),
    CONNECTION_FAILED(isError = true),
    COMMAND_FAILED(isError = true),
    PROFILE_SAVE_FAILED(isError = true),
    STORAGE_UNAVAILABLE(isError = true),
}

internal enum class RemoteNetworkOperationKind {
    REFRESH,
    SETUP,
    UPLOAD,
    COMMAND,
}

internal data class RemoteStatusSnapshot(
    val profileId: String,
    val status: RemoteDeviceStatus,
)

internal data class RemoteOperationState(
    val operationId: Long = 0,
    val busy: Boolean = false,
    val activeProfileId: String? = null,
    val activeNetworkOperation: RemoteNetworkOperationKind? = null,
    val activeCommand: PrinterCommand? = null,
    val monitorRevision: Long = 0,
    val artifactRevision: Long = 0,
    val activeArtifactRevision: Long? = null,
    val cancellationRequested: Boolean = false,
    val profiles: List<RemoteDeviceProfile> = emptyList(),
    val profilesLoaded: Boolean = false,
    val storageUnavailable: Boolean = false,
    val selectedProfileId: String? = null,
    val status: RemoteStatusSnapshot? = null,
    val autoSetup: RemoteAutoSetup? = null,
    val upload: RemoteUpload? = null,
    val uploadProgress: Int? = null,
    val messageProfileId: String? = null,
    val message: RemoteOperationMessage? = null,
    val problem: PrinterProblem? = null,
) {
    fun statusFor(profileId: String?): RemoteDeviceStatus? = status
        ?.takeIf { remoteResultBelongsToSelection(it.profileId, profileId) }
        ?.status

    fun uploadFor(profileId: String?): RemoteUpload? = upload
        ?.takeIf { remoteResultBelongsToSelection(it.profileId, profileId) }

    fun progressFor(profileId: String?): Int? = uploadProgress.takeIf {
        uploadActiveFor(profileId)
    }

    fun networkRequestActiveFor(profileId: String?): Boolean =
        busy && activeNetworkOperation != null &&
            remoteResultBelongsToSelection(activeProfileId.orEmpty(), profileId)

    fun uploadActiveFor(profileId: String?): Boolean =
        networkRequestActiveFor(profileId) &&
            activeNetworkOperation == RemoteNetworkOperationKind.UPLOAD &&
            activeArtifactRevision != null

    fun requestCancellationRequestedFor(profileId: String?): Boolean =
        cancellationRequested && networkRequestActiveFor(profileId)

    fun messageFor(profileId: String?): RemoteOperationMessage? = message.takeIf {
        messageProfileId == null ||
            remoteResultBelongsToSelection(messageProfileId.orEmpty(), profileId)
    }

    fun problemFor(profileId: String?): Int? = problem?.text?.takeIf {
        messageFor(profileId) != null
    }

    fun selectedProfile(): RemoteDeviceProfile? = profiles.firstOrNull {
        it.id == selectedProfileId
    }
}

internal sealed interface RemoteOperationOutcome {
    data class Refreshed(val status: RemoteDeviceStatus) : RemoteOperationOutcome
    data class SetupRead(val setup: RemoteAutoSetup) : RemoteOperationOutcome
    data class Uploaded(val upload: RemoteUpload) : RemoteOperationOutcome
    data class RequestCanceled(
        val kind: RemoteNetworkOperationKind,
        val problem: PrinterProblem? = null,
    ) : RemoteOperationOutcome
    data class Commanded(
        val state: String,
        val message: RemoteOperationMessage,
    ) : RemoteOperationOutcome

    data class ProfileSaved(
        val saved: RemoteDeviceProfile,
        val profiles: List<RemoteDeviceProfile>,
    ) : RemoteOperationOutcome

    data class ProfileDeleted(
        val deletedProfileId: String,
        val profiles: List<RemoteDeviceProfile>,
    ) : RemoteOperationOutcome

    data class Failed(
        val message: RemoteOperationMessage,
        val clearStatus: Boolean,
        val problem: PrinterProblem? = null,
    ) : RemoteOperationOutcome
}

internal sealed interface RemoteBackgroundRefreshOutcome {
    data class Refreshed(val status: RemoteDeviceStatus) : RemoteBackgroundRefreshOutcome
    data class Failed(
        val message: RemoteOperationMessage,
        val problem: PrinterProblem? = null,
    ) : RemoteBackgroundRefreshOutcome
}

internal fun RemoteOperationState.beginRemoteOperation(
    nextOperationId: Long,
    profileId: String,
    networkOperation: RemoteNetworkOperationKind? = null,
    command: PrinterCommand? = null,
): RemoteOperationState {
    require(!busy) { "remote_operation_busy" }
    return copy(
        operationId = nextOperationId,
        busy = true,
        activeProfileId = profileId,
        activeNetworkOperation = networkOperation,
        activeCommand = command,
        autoSetup = null,
        activeArtifactRevision = artifactRevision.takeIf {
            networkOperation == RemoteNetworkOperationKind.UPLOAD || command == PrinterCommand.START
        },
        cancellationRequested = false,
        uploadProgress = 0.takeIf { networkOperation == RemoteNetworkOperationKind.UPLOAD },
        upload = upload.takeUnless { networkOperation == RemoteNetworkOperationKind.UPLOAD },
        messageProfileId = null,
        message = null,
        problem = null,
    )
}

internal fun RemoteOperationState.withRemoteUploadProgress(
    expectedOperationId: Long,
    profileId: String,
    progress: Int,
): RemoteOperationState {
    if (
        !busy || operationId != expectedOperationId || activeProfileId != profileId ||
        activeNetworkOperation != RemoteNetworkOperationKind.UPLOAD ||
        activeArtifactRevision == null || activeArtifactRevision != artifactRevision ||
        cancellationRequested
    ) {
        return this
    }
    return copy(uploadProgress = maxOf(uploadProgress ?: 0, progress.coerceIn(0, 100)))
}

internal fun RemoteOperationState.withRemoteRequestCancellationRequested(
    expectedOperationId: Long,
    profileId: String,
): RemoteOperationState {
    if (
        !busy || operationId != expectedOperationId || activeProfileId != profileId ||
        activeNetworkOperation == null || cancellationRequested
    ) {
        return this
    }
    return copy(cancellationRequested = true, uploadProgress = null)
}

internal fun RemoteOperationState.finishRemoteOperation(
    expectedOperationId: Long,
    profileId: String,
    outcome: RemoteOperationOutcome,
): RemoteOperationState {
    if (!busy || operationId != expectedOperationId || activeProfileId != profileId) return this
    val operationKind = activeNetworkOperation
    val uploadBecameStale = operationKind == RemoteNetworkOperationKind.UPLOAD &&
        activeArtifactRevision != null &&
        activeArtifactRevision != artifactRevision
    val effectiveOutcome = if (
        cancellationRequested && operationKind != null &&
        outcome !is RemoteOperationOutcome.RequestCanceled
    ) {
        RemoteOperationOutcome.RequestCanceled(operationKind)
    } else {
        outcome
    }
    val explicitCancellation = effectiveOutcome is RemoteOperationOutcome.RequestCanceled &&
        effectiveOutcome.kind == operationKind && cancellationRequested && !uploadBecameStale
    val settled = copy(
        busy = false,
        activeProfileId = null,
        activeNetworkOperation = null,
        activeCommand = null,
        activeArtifactRevision = null,
        monitorRevision = if (operationKind == RemoteNetworkOperationKind.COMMAND ||
            operationKind == RemoteNetworkOperationKind.UPLOAD || effectiveOutcome is RemoteOperationOutcome.ProfileSaved
        ) monitorRevision + 1 else monitorRevision,
        cancellationRequested = false,
        uploadProgress = null,
        messageProfileId = profileId.takeUnless {
            uploadBecameStale || effectiveOutcome is RemoteOperationOutcome.RequestCanceled &&
                !explicitCancellation
        },
        message = null,
        problem = null,
    )
    if (uploadBecameStale) return settled
    return when (effectiveOutcome) {
        is RemoteOperationOutcome.SetupRead -> {
            val setup = effectiveOutcome.setup
            if (
                operationKind == RemoteNetworkOperationKind.SETUP &&
                profileId == selectedProfileId && profileId == setup.profileId &&
                selectedProfile()?.kind == setup.kind
            ) settled.copy(autoSetup = setup) else settled
        }
        is RemoteOperationOutcome.Refreshed -> settled.copy(
            status = RemoteStatusSnapshot(profileId, effectiveOutcome.status),
            message = RemoteOperationMessage.CONNECTED,
        )
        is RemoteOperationOutcome.Uploaded -> if (effectiveOutcome.upload.profileId == profileId) {
            settled.copy(upload = effectiveOutcome.upload, message = RemoteOperationMessage.UPLOADED)
        } else settled.copy(message = RemoteOperationMessage.COMMAND_FAILED, problem = PrinterProblem.BAD_RECEIPT)
        is RemoteOperationOutcome.RequestCanceled -> settled.copy(
            status = status.takeUnless { effectiveOutcome.problem == PrinterProblem.COMMAND_UNCERTAIN },
            upload = upload.takeUnless { effectiveOutcome.problem?.invalidatesUpload == true },
            problem = effectiveOutcome.problem,
            message = if (!explicitCancellation) {
                null
            } else if (effectiveOutcome.problem != null) {
                RemoteOperationMessage.COMMAND_FAILED
            } else if (effectiveOutcome.kind == RemoteNetworkOperationKind.UPLOAD) {
                RemoteOperationMessage.UPLOAD_CANCELED
            } else {
                RemoteOperationMessage.REQUEST_CANCELED
            },
        )
        is RemoteOperationOutcome.Commanded -> {
            val previous = status?.takeIf { it.profileId == profileId }?.status
            val started = effectiveOutcome.message == RemoteOperationMessage.STARTED
            // A server accepting a command is not yet a live status sample.
            val next = if (started) {
                RemoteDeviceStatus(effectiveOutcome.state, fileName = upload?.remotePath, awaitingRefresh = true)
            } else {
                (previous ?: RemoteDeviceStatus(effectiveOutcome.state)).copy(
                    state = effectiveOutcome.state,
                    awaitingRefresh = true,
                )
            }
            settled.copy(
                status = RemoteStatusSnapshot(profileId, next),
                upload = upload.takeUnless { started },
                message = effectiveOutcome.message,
            )
        }
        is RemoteOperationOutcome.ProfileSaved -> settled.copy(
            profiles = effectiveOutcome.profiles,
            profilesLoaded = true,
            storageUnavailable = false,
            selectedProfileId = effectiveOutcome.saved.id,
            status = null,
            upload = null,
            messageProfileId = null,
            message = RemoteOperationMessage.PROFILE_SAVED,
        )
        is RemoteOperationOutcome.ProfileDeleted -> {
            val nextSelected = selectedProfileId
                ?.takeUnless { it == effectiveOutcome.deletedProfileId }
                ?.takeIf { selected -> effectiveOutcome.profiles.any { it.id == selected } }
                ?: effectiveOutcome.profiles.firstOrNull()?.id
            settled.copy(
                profiles = effectiveOutcome.profiles,
                profilesLoaded = true,
                storageUnavailable = false,
                selectedProfileId = nextSelected,
                status = status?.takeUnless {
                    it.profileId == effectiveOutcome.deletedProfileId
                },
                upload = upload?.takeUnless {
                    it.profileId == effectiveOutcome.deletedProfileId
                },
                messageProfileId = null,
                message = RemoteOperationMessage.PROFILE_DELETED,
            )
        }
        is RemoteOperationOutcome.Failed -> settled.copy(
            status = status?.takeUnless {
                effectiveOutcome.clearStatus && it.profileId == profileId
            },
            message = effectiveOutcome.message,
            problem = effectiveOutcome.problem,
            upload = upload.takeUnless { effectiveOutcome.problem?.invalidatesUpload == true },
        )
    }
}

internal fun RemoteOperationState.invalidateRemoteUpload(): RemoteOperationState {
    val uploadMessage = message == RemoteOperationMessage.UPLOADED ||
        message == RemoteOperationMessage.UPLOAD_CANCELED
    return copy(
        artifactRevision = artifactRevision + 1,
        cancellationRequested = cancellationRequested ||
            (busy && (activeNetworkOperation == RemoteNetworkOperationKind.UPLOAD ||
                activeCommand == PrinterCommand.START)),
        upload = null,
        uploadProgress = null,
        messageProfileId = messageProfileId.takeUnless { uploadMessage },
        message = message.takeUnless { uploadMessage },
    )
}

internal fun RemoteOperationState.withBackgroundRefreshOutcome(
    profileId: String,
    outcome: RemoteBackgroundRefreshOutcome,
): RemoteOperationState {
    if (busy || selectedProfileId != profileId) return this
    return when (outcome) {
        is RemoteBackgroundRefreshOutcome.Refreshed -> {
            val dismissMessage = messageProfileId == profileId && (
                statusFor(profileId)?.awaitingRefresh == true ||
                    message == RemoteOperationMessage.ACCESS_DENIED ||
                    message == RemoteOperationMessage.CONNECTION_FAILED
                )
            copy(
                status = RemoteStatusSnapshot(profileId, outcome.status),
                messageProfileId = messageProfileId.takeUnless { dismissMessage },
                message = message.takeUnless { dismissMessage },
                problem = problem.takeUnless { dismissMessage },
            )
        }
        is RemoteBackgroundRefreshOutcome.Failed -> {
            // A failed background poll must not immediately replace an urgent warning
            // with a generic network error after a possibly successful command or upload.
            val keepWarning = messageProfileId == profileId &&
                (problem == PrinterProblem.COMMAND_UNCERTAIN || problem == PrinterProblem.UPLOAD_UNCERTAIN ||
                    problem == PrinterProblem.UNEXPECTED_PRINT)
            copy(
                status = status?.takeUnless { it.profileId == profileId },
                messageProfileId = profileId,
                message = outcome.message,
                problem = if (keepWarning) problem else outcome.problem,
            )
        }
    }
}

private data class ActiveRemoteRequest(
    val operationId: Long,
    val kind: RemoteNetworkOperationKind,
    val cancellation: RemoteRequestCancellation,
)

private data class ActiveBackgroundRemoteRefresh(
    val requestId: Long,
    val profileId: String,
    val cancellation: RemoteRequestCancellation,
)

internal fun RemoteOperationState.changeRemoteSelection(profileId: String): RemoteOperationState {
    if (busy || selectedProfileId == profileId || profiles.none { it.id == profileId }) return this
    return copy(
        selectedProfileId = profileId,
        autoSetup = null,
        status = null,
        upload = upload?.takeIf { it.profileId == profileId },
        uploadProgress = null,
        messageProfileId = null,
        message = null,
        problem = null,
    )
}

internal class RemoteOperationViewModel(application: Application) : AndroidViewModel(application) {
    private val remoteDeviceStore = RemoteDeviceStore(application)
    // The address and key stay in their existing stores. Remember only the chosen profile ID.
    private val selection = application.getSharedPreferences("printer_selection", Context.MODE_PRIVATE)
    private val supportEvents = SupportEventJournal(application)
    private val mutableState = MutableStateFlow(
        RemoteOperationState().beginRemoteOperation(
            nextOperationId = 1,
            profileId = PROFILE_STORAGE_OPERATION,
        ),
    )
    val state: StateFlow<RemoteOperationState> = mutableState.asStateFlow()
    private var nextOperationId = 1L
    private val activeRemoteRequest = AtomicReference<ActiveRemoteRequest?>(null)
    private var nextBackgroundRefreshId = 0L
    private val activeBackgroundRefresh = AtomicReference<ActiveBackgroundRemoteRefresh?>(null)

    init {
        loadProfiles(operationId = 1L)
    }

    fun saveProfile(draft: RemoteDeviceDraft): Boolean = launchProfileOperation(
        profileId = draft.id ?: NEW_PROFILE_OPERATION,
    ) {
        val saved = remoteDeviceStore.save(draft)
        RemoteOperationOutcome.ProfileSaved(saved, remoteDeviceStore.load())
    }

    fun deleteProfile(profileId: String): Boolean = launchProfileOperation(profileId) {
        remoteDeviceStore.delete(profileId)
        RemoteOperationOutcome.ProfileDeleted(profileId, remoteDeviceStore.load())
    }

    fun refresh(profile: RemoteDeviceProfile, timeoutSeconds: Int): Boolean = launchOperation(
        profile = profile,
        timeoutSeconds = timeoutSeconds,
        kind = RemoteNetworkOperationKind.REFRESH,
        clearStatusOnFailure = true,
    ) { client, credential, _, cancellation ->
        RemoteOperationOutcome.Refreshed(client.status(profile, credential, cancellation))
    }

    @Synchronized
    fun readAutoSetup(profileId: String, timeoutSeconds: Int): Boolean {
        val selected = mutableState.value.selectedProfile()?.takeIf { it.id == profileId } ?: return false
        return launchOperation(selected, timeoutSeconds, RemoteNetworkOperationKind.SETUP) {
                client, credential, _, cancellation ->
            val setup = client.readAutoSetup(selected, credential, cancellation)
            if (setup != null) RemoteOperationOutcome.SetupRead(setup)
            else RemoteOperationOutcome.Failed(RemoteOperationMessage.SETUP_UNSUPPORTED, false)
        }
    }

    fun closeAutoSetup(setup: RemoteAutoSetup, applied: Boolean) {
        mutableState.update { current ->
            if (current.autoSetup !== setup || current.selectedProfileId != setup.profileId) current
            else current.copy(
                autoSetup = null,
                messageProfileId = setup.profileId,
                message = RemoteOperationMessage.SETUP_APPLIED.takeIf { applied },
                problem = null,
            )
        }
    }

    @Synchronized
    fun refreshInBackground(profileId: String, timeoutSeconds: Int): Boolean {
        val current = mutableState.value
        val profile = current.selectedProfile()?.takeIf { it.id == profileId } ?: return false
        if (current.busy || activeBackgroundRefresh.get() != null) return false
        val active = ActiveBackgroundRemoteRefresh(
            requestId = ++nextBackgroundRefreshId,
            profileId = profile.id,
            cancellation = RemoteRequestCancellation(),
        )
        check(activeBackgroundRefresh.compareAndSet(null, active)) {
            "remote_background_request_lifecycle_invalid"
        }
        viewModelScope.launch {
            val outcome = try {
                withContext(Dispatchers.IO) {
                    val client = RemoteDeviceClient(timeoutSeconds.coerceIn(5, 60) * 1_000)
                    val credential = remoteDeviceStore.credential(profile)
                    try {
                        RemoteBackgroundRefreshOutcome.Refreshed(
                            client.status(profile, credential, active.cancellation),
                        )
                    } finally {
                        active.cancellation.close()
                    }
                }
            } catch (_: RemoteRequestCancelledException) {
                null
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                val unauthorized = failure is RemoteDeviceException &&
                    failure.statusCode in setOf(401, 403)
                supportEvents.record(
                    if (unauthorized) {
                        SupportEvent.REMOTE_AUTH_FAILED
                    } else {
                        SupportEvent.REMOTE_CONNECTION_FAILED
                    },
                )
                RemoteBackgroundRefreshOutcome.Failed(
                    if (unauthorized) {
                        RemoteOperationMessage.ACCESS_DENIED
                    } else {
                        RemoteOperationMessage.CONNECTION_FAILED
                    },
                    problem = printerFailure(failure, commandSent = false),
                )
            }
            finishBackgroundRefresh(active, outcome)
        }
        return true
    }

    @Synchronized
    fun stopBackgroundRefresh(profileId: String? = null): Boolean {
        val active = activeBackgroundRefresh.get() ?: return false
        if (profileId != null && active.profileId != profileId) return false
        if (!activeBackgroundRefresh.compareAndSet(active, null)) return false
        active.cancellation.cancel()
        return true
    }

    fun upload(
        profile: RemoteDeviceProfile,
        output: File,
        displayName: String = output.name,
        timeoutSeconds: Int,
    ): Boolean = launchOperation(
        profile = profile,
        timeoutSeconds = timeoutSeconds,
        kind = RemoteNetworkOperationKind.UPLOAD,
    ) { client, credential, onProgress, cancellation ->
        RemoteOperationOutcome.Uploaded(
            client.upload(
                profile,
                credential,
                output,
                displayName,
                onProgress,
                cancellation,
                stageForPrint = true,
            ),
        )
    }

    @Synchronized
    fun start(
        profile: RemoteDeviceProfile,
        upload: RemoteUpload,
        timeoutSeconds: Int,
    ): Boolean {
        val current = mutableState.value
        if (profile != current.selectedProfile() || upload !== current.uploadFor(profile.id)) return false
        return command(
            profile,
            timeoutSeconds,
            PrinterCommand.START,
            current.statusFor(profile.id),
            resultingState = "printing",
            message = RemoteOperationMessage.STARTED,
        ) { client, credential, cancellation ->
            client.start(profile, credential, upload, cancellation)
        }
    }

    fun pause(
        profile: RemoteDeviceProfile,
        timeoutSeconds: Int,
        displayed: RemoteDeviceStatus? = mutableState.value.statusFor(profile.id),
    ): Boolean = command(
        profile,
        timeoutSeconds,
        PrinterCommand.PAUSE,
        displayed,
        resultingState = "paused",
        message = RemoteOperationMessage.PAUSED,
    ) { client, credential, cancellation -> client.pause(profile, credential, cancellation) }

    fun resume(
        profile: RemoteDeviceProfile,
        timeoutSeconds: Int,
        displayed: RemoteDeviceStatus? = mutableState.value.statusFor(profile.id),
    ): Boolean = command(
        profile,
        timeoutSeconds,
        PrinterCommand.RESUME,
        displayed,
        resultingState = "printing",
        message = RemoteOperationMessage.RESUMED,
    ) { client, credential, cancellation -> client.resume(profile, credential, cancellation) }

    fun cancel(
        profile: RemoteDeviceProfile,
        timeoutSeconds: Int,
        displayed: RemoteDeviceStatus? = mutableState.value.statusFor(profile.id),
    ): Boolean = command(
        profile,
        timeoutSeconds,
        PrinterCommand.CANCEL,
        displayed,
        resultingState = "canceled",
        message = RemoteOperationMessage.CANCELED,
    ) { client, credential, cancellation -> client.cancel(profile, credential, cancellation) }

    @Synchronized
    fun cancelActiveRequest(): Boolean {
        val current = mutableState.value
        val active = activeRemoteRequest.get()
        if (
            !current.busy || current.activeNetworkOperation == null ||
            current.cancellationRequested || active?.operationId != current.operationId ||
            active.kind != current.activeNetworkOperation ||
            !active.cancellation.cancel()
        ) {
            return false
        }
        mutableState.value = current.withRemoteRequestCancellationRequested(
            current.operationId,
            current.activeProfileId.orEmpty(),
        )
        return true
    }

    @Synchronized
    fun invalidateUpload() {
        val current = mutableState.value
        mutableState.value = current.invalidateRemoteUpload()
        activeRemoteRequest.get()
            ?.takeIf {
                it.operationId == current.operationId &&
                    (it.kind == RemoteNetworkOperationKind.UPLOAD || current.activeCommand == PrinterCommand.START)
            }
            ?.cancellation
            ?.cancel()
    }

    @Synchronized
    fun selectionChanged(profileId: String) {
        val current = mutableState.value
        val next = current.changeRemoteSelection(profileId)
        if (next === current) return
        stopBackgroundRefresh()
        mutableState.value = next
        rememberSelection(next.selectedProfileId)
    }

    private fun rememberSelection(profileId: String?) {
        selection.edit().putString(SELECTED_PRINTER, profileId).apply()
    }

    @Synchronized
    private fun command(
        profile: RemoteDeviceProfile,
        timeoutSeconds: Int,
        command: PrinterCommand,
        displayed: RemoteDeviceStatus?,
        resultingState: String,
        message: RemoteOperationMessage,
        operation: (RemoteDeviceClient, String, RemoteRequestCancellation) -> Unit,
    ): Boolean {
        val upload = mutableState.value.uploadFor(profile.id)
        return launchOperation(
            profile = profile,
            timeoutSeconds = timeoutSeconds,
            kind = RemoteNetworkOperationKind.COMMAND,
            command = command,
        ) { client, credential, _, cancellation ->
            if (command == PrinterCommand.START) {
                val staged = upload ?: throw PrinterRequestFailure(PrinterProblem.FILE_CHANGED)
                client.verifyStagedFile(profile, credential, staged, cancellation)
            }
            client.verifyCurrentJob(profile, credential, command, displayed, cancellation)
            cancellation.throwIfRequested()
            operation(client, credential, cancellation)
            RemoteOperationOutcome.Commanded(resultingState, message)
        }
    }

    private fun loadProfiles(operationId: Long) {
        viewModelScope.launch {
            val (loaded, unavailable, lastSelected) = try {
                withContext(Dispatchers.IO) {
                    val profiles = remoteDeviceStore.load()
                    val last = runCatching { selection.getString(SELECTED_PRINTER, null) }.getOrNull()
                    Triple(profiles, remoteDeviceStore.storageUnavailable, last)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                Triple(emptyList<RemoteDeviceProfile>(), true, null)
            }
            if (unavailable) supportEvents.record(SupportEvent.REMOTE_STORAGE_UNAVAILABLE)
            mutableState.update { current ->
                if (
                    !current.busy || current.operationId != operationId ||
                    current.activeProfileId != PROFILE_STORAGE_OPERATION
                ) {
                    current
                } else {
                    current.copy(
                        busy = false,
                        activeProfileId = null,
                        profiles = loaded,
                        profilesLoaded = true,
                        storageUnavailable = unavailable,
                        selectedProfileId = (current.selectedProfileId ?: lastSelected)
                            ?.takeIf { selected -> loaded.any { it.id == selected } }
                            ?: loaded.firstOrNull()?.id,
                        messageProfileId = null,
                        message = RemoteOperationMessage.STORAGE_UNAVAILABLE.takeIf {
                            unavailable
                        },
                    )
                }
            }
        }
    }

    @Synchronized
    private fun launchProfileOperation(
        profileId: String,
        operation: () -> RemoteOperationOutcome,
    ): Boolean {
        if (mutableState.value.busy) return false
        stopBackgroundRefresh()
        val operationId = ++nextOperationId
        mutableState.value = mutableState.value.beginRemoteOperation(operationId, profileId)
        viewModelScope.launch {
            val outcome = try {
                withContext(Dispatchers.IO) { operation() }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                supportEvents.record(SupportEvent.REMOTE_PROFILE_SAVE_FAILED)
                RemoteOperationOutcome.Failed(
                    message = RemoteOperationMessage.PROFILE_SAVE_FAILED,
                    clearStatus = false,
                )
            }
            mutableState.update {
                it.finishRemoteOperation(operationId, profileId, outcome).let { settled ->
                    if (outcome is RemoteOperationOutcome.Failed) {
                        settled.copy(messageProfileId = null)
                    } else {
                        settled
                    }
                }
            }
            if (outcome is RemoteOperationOutcome.ProfileSaved || outcome is RemoteOperationOutcome.ProfileDeleted) {
                rememberSelection(mutableState.value.selectedProfileId)
            }
        }
        return true
    }

    @Synchronized
    private fun launchOperation(
        profile: RemoteDeviceProfile,
        timeoutSeconds: Int,
        kind: RemoteNetworkOperationKind,
        clearStatusOnFailure: Boolean = false,
        command: PrinterCommand? = null,
        operation: (
            RemoteDeviceClient,
            String,
            (Int) -> Unit,
            RemoteRequestCancellation,
        ) -> RemoteOperationOutcome,
    ): Boolean {
        val current = mutableState.value
        if (current.busy || current.selectedProfile()?.let { it != profile } == true) return false
        stopBackgroundRefresh()
        val operationId = ++nextOperationId
        val activeRequest = ActiveRemoteRequest(
            operationId,
            kind,
            RemoteRequestCancellation(),
        ).also {
            check(activeRemoteRequest.compareAndSet(null, it)) {
                "remote_request_lifecycle_invalid"
            }
        }
        mutableState.value = mutableState.value.beginRemoteOperation(
            operationId,
            profile.id,
            kind,
            command,
        )
        viewModelScope.launch {
            val outcome = try {
                withContext(Dispatchers.IO) {
                    val client = RemoteDeviceClient(timeoutSeconds.coerceIn(5, 60) * 1_000)
                    val credential = remoteDeviceStore.credential(profile)
                    try {
                        operation(client, credential, { progress ->
                            mutableState.update {
                                it.withRemoteUploadProgress(operationId, profile.id, progress)
                            }
                        }, activeRequest.cancellation)
                    } finally {
                        activeRequest.cancellation.close()
                    }
                }
            } catch (cancellation: RemoteRequestCancelledException) {
                RemoteOperationOutcome.RequestCanceled(
                    kind,
                    when {
                        activeRequest.cancellation.commandSent -> PrinterProblem.COMMAND_UNCERTAIN
                        activeRequest.cancellation.uploadSent -> PrinterProblem.UPLOAD_UNCERTAIN
                        else -> null
                    },
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                val unauthorized = failure is RemoteDeviceException &&
                    failure.statusCode in setOf(401, 403)
                supportEvents.record(
                    when {
                        unauthorized -> SupportEvent.REMOTE_AUTH_FAILED
                        kind == RemoteNetworkOperationKind.COMMAND -> {
                            SupportEvent.REMOTE_COMMAND_FAILED
                        }
                        else -> SupportEvent.REMOTE_CONNECTION_FAILED
                    },
                )
                RemoteOperationOutcome.Failed(
                    message = when {
                        unauthorized -> RemoteOperationMessage.ACCESS_DENIED
                        kind != RemoteNetworkOperationKind.REFRESH -> RemoteOperationMessage.COMMAND_FAILED
                        else -> RemoteOperationMessage.CONNECTION_FAILED
                    },
                    clearStatus = clearStatusOnFailure || kind == RemoteNetworkOperationKind.COMMAND,
                    problem = if (activeRequest.cancellation.uploadSent && failure !is RemoteDeviceException &&
                        failure !is PrinterRequestFailure
                    ) PrinterProblem.UPLOAD_UNCERTAIN else printerFailure(failure, activeRequest.cancellation.commandSent),
                )
            }
            finishOperation(operationId, profile.id, outcome, activeRequest)
        }
        return true
    }

    @Synchronized
    private fun finishOperation(
        operationId: Long,
        profileId: String,
        outcome: RemoteOperationOutcome,
        activeRequest: ActiveRemoteRequest,
    ) {
        activeRemoteRequest.compareAndSet(activeRequest, null)
        val current = mutableState.value
        val result = if (current.cancellationRequested && activeRequest.cancellation.commandSent) {
            RemoteOperationOutcome.RequestCanceled(activeRequest.kind, PrinterProblem.COMMAND_UNCERTAIN)
        } else outcome
        mutableState.value = current.finishRemoteOperation(
            operationId,
            profileId,
            result,
        )
    }

    @Synchronized
    private fun finishBackgroundRefresh(
        active: ActiveBackgroundRemoteRefresh,
        outcome: RemoteBackgroundRefreshOutcome?,
    ) {
        if (!activeBackgroundRefresh.compareAndSet(active, null) || outcome == null) return
        mutableState.value = mutableState.value.withBackgroundRefreshOutcome(
            active.profileId,
            outcome,
        )
    }

    override fun onCleared() {
        activeBackgroundRefresh.getAndSet(null)?.cancellation?.cancel()
        activeRemoteRequest.getAndSet(null)?.cancellation?.cancel()
        super.onCleared()
    }

    private companion object {
        const val SELECTED_PRINTER = "selected_printer_id"
        const val PROFILE_STORAGE_OPERATION = "profile-storage"
        const val NEW_PROFILE_OPERATION = "new-profile"
    }
}
