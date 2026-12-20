package com.ashcastle.duckyslicer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive

@Composable
internal fun RemoteMonitoringEffect(
    lifecycleOwner: LifecycleOwner,
    selectedTab: WorkspaceTab,
    profileId: String?,
    connectionTimeoutSeconds: Int,
    model: RemoteOperationViewModel,
) {
    LaunchedEffect(lifecycleOwner, selectedTab, profileId, connectionTimeoutSeconds) {
        if (selectedTab != WorkspaceTab.DEVICE || profileId == null) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // A completed command, transfer, or changed connection should not wait up to
            // thirty seconds for the next idle poll. Progress updates never restart this loop.
            model.state.map { it.monitorRevision }.distinctUntilChanged().collectLatest {
                try {
                    while (currentCoroutineContext().isActive) {
                        val current = model.state.value
                        val message = current.messageFor(profileId)
                        if (message != RemoteOperationMessage.ACCESS_DENIED &&
                            current.problem != PrinterProblem.KEY_UNAVAILABLE
                        ) {
                            model.refreshInBackground(profileId, connectionTimeoutSeconds)
                        }
                        delay(remoteMonitoringIntervalMillis(current.statusFor(profileId), message))
                    }
                } finally {
                    model.stopBackgroundRefresh(profileId)
                }
            }
        }
    }
}
