package com.ashcastle.duckyslicer

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.AssetManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import java.lang.ref.WeakReference
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal object LocalClassifier {
    init { System.loadLibrary("duck_assist") }
    external fun classify(path: String, adapterPath: String, input: ByteArray, id: Long): FloatArray?
    external fun stop(id: Long)
}

private const val ANALYZE = 1
private const val CANCEL = 2
private const val RESULT = 3
private const val INVALID_FILE = 4
private const val ERROR = 5
private const val TASK_ID = "job"
private const val QUERY = "symptom"
private const val LOGITS = "scores"
private const val INSTALLATION = "verifiedInstall"

internal data class AdvisorReply(val scores: FloatArray? = null, val damaged: Boolean = false)

private fun command(what: Int, id: Long, data: Bundle = Bundle()): Message =
    Message.obtain(null, what).apply {
        data.putLong(TASK_ID, id)
        this.data = data
    }

/**
 * Private, bound only while diagnosing. Memory pressure or a native backend failure in
 * this process must leave the plate, the editor and an existing slice intact.
 */
class AdvisorService : Service() {
    // A bind/unbind cycle can create a new Service for each question. Binder may
    // still retain older service instances. Keep exactly one immutable table in
    // the private process, and never retain a Service, AssetManager or query here.
    private companion object {
        val inference = Mutex()
        @Volatile private var signals: KoreanAdvisorSignals? = null

        fun korean(assets: AssetManager): KoreanAdvisorSignals {
            return signals ?: synchronized(this) {
                signals ?: KoreanAdvisorSignals(assets.open(AdvisorPackage.SIGNALS).use { it.readBytes() })
                    .also { signals = it }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null
    private var current = 0L
    @Volatile private var loaded = false
    // An OS binder can outlive its bound service, including after a rapid cancel and retry.
    private class Requests(service: AdvisorService) : Handler(Looper.getMainLooper()) {
        private val owner = WeakReference(service)
        override fun handleMessage(msg: Message) {
            owner.get()?.accept(msg)
        }
    }

    private val messenger = Messenger(Requests(this))

    private fun accept(message: Message) {
        val id = message.data.getLong(TASK_ID)
        if (message.what == CANCEL && id == current) stopWork()
        if (message.what != ANALYZE || id <= 0L) return
        val reply = message.replyTo ?: return
        val query = message.data.getString(QUERY).orEmpty()
        val installation = message.data.getString(INSTALLATION)
        if (work?.isCompleted == false || query.isBlank() || query.length > ADVISOR_QUERY_LIMIT) {
            sendResult(reply, command(ERROR, id))
            return
        }
        current = id
        work = scope.launch {
            val result = try {
                val scores = withContext(Dispatchers.IO) {
                    // Only one memory-mapped context may be live across service instances.
                    inference.withLock { evaluate(query, id, installation) }
                }
                if (scores == null) command(ERROR, id)
                else command(RESULT, id, Bundle().apply { putFloatArray(LOGITS, scores) })
            } catch (e: CancellationException) {
                throw e
            } catch (_: AdvisorIntegrityError) {
                command(INVALID_FILE, id)
            } catch (_: LinkageError) {
                command(ERROR, id)
            } catch (_: Exception) {
                command(ERROR, id)
            }
            if (current == id) sendResult(reply, result)
        }
    }

    private fun sendResult(reply: Messenger, message: Message) {
        try { reply.send(message) } catch (_: RemoteException) { /* The UI went away. */ }
    }

    private suspend fun evaluate(query: String, id: Long, installation: String?): FloatArray? {
        val storage = AdvisorStorage(noBackupFilesDir)
        storage.prepareVerified(installation) { assets.open(AdvisorPackage.ADAPTER) }
        val pattern = resources.openRawResource(R.raw.diagnosis).bufferedReader().use { it.readText().trimEnd() }
        if (MessageDigest.getInstance("SHA-256").digest(pattern.toByteArray()).advisorHex() != AdvisorPackage.PROMPT_DIGEST) {
            throw AdvisorIntegrityError()
        }
        val prompt = pattern.replace("{{symptom}}", normalizeAdvisorQuery(query)).toByteArray()
        val native = LocalClassifier
        loaded = true
        currentCoroutineContext().ensureActive()
        val scores = native.classify(storage.model.absolutePath, storage.adapter.absolutePath, prompt, id) ?: return null
        currentCoroutineContext().ensureActive()
        return if (KoreanAdvisorSignals.supports(query)) korean(assets).refine(query, scores) else scores
    }

    private fun stopWork() {
        val id = current
        current = 0L
        work?.cancel()
        if (loaded && id != 0L) LocalClassifier.stop(id)
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onUnbind(intent: Intent): Boolean {
        stopWork()
        return false
    }

    override fun onDestroy() {
        stopWork()
        scope.cancel()
        super.onDestroy()
    }
}

internal suspend fun Context.classifySymptom(query: String): AdvisorReply = withContext(Dispatchers.Main.immediate) {
    val context = applicationContext
    val id = SystemClock.elapsedRealtimeNanos().coerceAtLeast(1)
    val response = CompletableDeferred<AdvisorReply>()
    val receiver = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.data.getLong(TASK_ID) == id) {
            response.complete(
                AdvisorReply(
                    scores = if (message.what == RESULT) message.data.getFloatArray(LOGITS) else null,
                    damaged = message.what == INVALID_FILE,
                ),
            )
        }
        true
    })
    var peer: Messenger? = null
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (response.isCompleted) return
            val endpoint = Messenger(service)
            peer = endpoint
            try {
                endpoint.send(command(ANALYZE, id, Bundle().apply {
                    putString(QUERY, query)
                    putString(INSTALLATION, AdvisorStorage.verifiedIdentity)
                }).apply {
                    replyTo = receiver
                })
            } catch (_: RemoteException) {
                response.complete(AdvisorReply())
            }
        }
        override fun onServiceDisconnected(name: ComponentName) { response.complete(AdvisorReply()) }
        override fun onBindingDied(name: ComponentName) { response.complete(AdvisorReply()) }
        override fun onNullBinding(name: ComponentName) { response.complete(AdvisorReply()) }
    }
    var bound = false
    try {
        bound = context.bindService(Intent(context, AdvisorService::class.java), connection, Context.BIND_AUTO_CREATE)
        if (bound) withTimeoutOrNull(55_000) { response.await() } ?: AdvisorReply() else AdvisorReply()
    } finally {
        if (!response.isCompleted) {
            response.cancel()
            try { peer?.send(command(CANCEL, id)) } catch (_: RemoteException) { /* Process gone. */ }
        }
        if (bound) context.unbindService(connection)
    }
}
