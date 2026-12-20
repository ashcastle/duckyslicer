package com.ashcastle.duckyslicer

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal enum class AdvisorTask { DOWNLOAD, IMPORT, REMOVE, DIAGNOSE }

/** Keeps a transfer alive through rotation, but never persists the symptom or a diagnosis. */
internal class AdvisorViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = AdvisorStorage(application.noBackupFilesDir)
    private var job: Job? = null
    private var verification: Job? = null
    var status by mutableStateOf(storage.state())
        private set
    var task by mutableStateOf<AdvisorTask?>(null)
        private set
    var bytes by mutableLongStateOf(0)
        private set
    var error by mutableIntStateOf(0)
        private set
    var query by mutableStateOf("")
        private set
    var warning by mutableIntStateOf(0)
        private set
    var ranking by mutableStateOf<AdvisorRanking?>(null)
        private set
    var selected by mutableStateOf<AdvisorIssue?>(null)
        private set
    var manual by mutableStateOf(false)
        private set
    var managing by mutableStateOf(false)
        private set
    var picking by mutableStateOf(false)
        private set
    var damaged by mutableStateOf(false)
        private set

    // Start only after opening the sheet. Overlap the cold checksum with typing
    // without loading llama.cpp or keeping its weights in the UI process.
    fun open() {
        if (task != null || verification?.isActive == true) return
        status = storage.state()
        if (!status.installed || damaged) return
        verification = viewModelScope.launch {
            try {
                storage.verifyWhileEditing()
            } catch (e: CancellationException) {
                throw e
            } catch (_: AdvisorIntegrityError) {
                damaged = true
                error = R.string.advisor_failed_integrity
            } catch (_: Exception) {
                // A transient I/O error will be checked again in the private service.
            }
        }
    }

    fun edit(value: String) {
        if (task != null) return
        // Allow an overlong paste to be edited. It cannot be submitted while over the limit.
        query = value.take(2048)
        resetResult()
    }

    private fun resetResult() {
        ranking = null
        selected = null
        warning = 0
        error = 0
        manual = false
        picking = false
    }

    fun close() {
        cancel()
        verification?.cancel()
        verification = null
        query = ""
        managing = false
        resetResult()
    }

    fun cancel() {
        job?.cancel()
    }

    fun manage(visible: Boolean) {
        if (task != null) return
        managing = visible
        error = 0
        status = storage.state()
    }

    fun choose(visible: Boolean) {
        picking = visible
        error = 0
    }

    fun select(issue: AdvisorIssue, manually: Boolean) {
        selected = issue
        manual = manually
        picking = false
        error = 0
        managing = false
    }

    private fun start(kind: AdvisorTask, operation: suspend () -> Unit) {
        if (task != null) return
        if (kind != AdvisorTask.DIAGNOSE) verification?.cancel()
        task = kind
        bytes = if (kind == AdvisorTask.DOWNLOAD) status.received else 0
        error = 0
        // Enter the try block before returning, even if the owner immediately dismisses.
        job = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                operation()
                currentCoroutineContext().ensureActive()
            } catch (e: CancellationException) {
                throw e
            } catch (_: AdvisorIntegrityError) {
                error = R.string.advisor_failed_integrity
            } catch (_: AdvisorSpaceError) {
                error = R.string.advisor_failed_space
            } catch (_: Exception) {
                error = when (kind) {
                    AdvisorTask.DOWNLOAD -> R.string.advisor_failed_install
                    AdvisorTask.IMPORT -> R.string.advisor_failed_file
                    AdvisorTask.REMOVE -> R.string.advisor_failed_remove
                    AdvisorTask.DIAGNOSE -> R.string.advisor_failed_run
                }
            } finally {
                status = storage.state()
                task = null
            }
        }
    }

    private fun installed() {
        damaged = false
        managing = false
        resetResult()
    }

    fun download() = start(AdvisorTask.DOWNLOAD) {
        storage.download { bytes = it }
        installed()
    }

    fun importModel(uri: Uri) = start(AdvisorTask.IMPORT) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw AdvisorIntegrityError()
        storage.importFile({ getApplication<Application>().contentResolver.openInputStream(uri) }) { bytes = it }
        installed()
    }

    fun remove() = start(AdvisorTask.REMOVE) {
        storage.remove()
        installed()
        query = ""
    }

    fun diagnose() {
        if (task != null || query.length > ADVISOR_QUERY_LIMIT) return
        resetResult()
        val text = normalizeAdvisorQuery(query)
        if (text.isEmpty()) return
        warning = advisorWarning(text)
        if (warning != 0) return
        if (text.none(Char::isLetter) || text.count(Char::isLetter) < 2) {
            ranking = AdvisorRanking(AdvisorIssue.OTHER, null, true)
            return
        }
        start(AdvisorTask.DIAGNOSE) {
            verification?.join()
            if (damaged) throw AdvisorIntegrityError()
            val result = getApplication<Application>().classifySymptom(text)
            if (result.damaged) {
                damaged = true
                throw AdvisorIntegrityError()
            }
            val prediction = result.scores?.let(::rankAdvisorScores)
            if (prediction == null) {
                error = R.string.advisor_failed_run
            } else {
                ranking = prediction
                if (!prediction.needsConfirmation) select(prediction.first, false)
            }
        }
    }
}
