package com.ashcastle.duckyslicer

import android.content.Context
import android.os.Build
import android.util.AtomicFile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Lives with the slice operation through configuration changes. Saved-instance bundles
 * cannot establish whether a result still belongs to the restored project after process death. */
internal class PlateResultMemory {
    val results = mutableStateOf(PlateSliceResults())
    var restored by mutableStateOf(false)
}

/**
 * An optional index into app-private, immutable files, never a second copy of the model
 * or G-code. An update, a replaced file, a different transform/profile/paint/event or a
 * pruned output is a cache miss. Never persist credentials, upload state or UI commands.
 */
private class PlateResultCache(private val context: Context) {
    private val file = AtomicFile(File(context.cacheDir, "last-plate-results.json"))
    private val projectStore = ProjectStore(context)
    @Suppress("DEPRECATION")
    private val install by lazy {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    }

    private fun signature(
        draft: String,
        input: PlateSliceInput,
        result: SliceOutcome,
        serialized: JSONObject,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(value: String) {
            digest.update(value.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
        }
        add(draft)
        add(projectStore.sliceMetadata(input).toString())
        val models = input.objects.flatMap { obj -> obj.volumes.map { it.model.localPath } }.distinct()
        for (path in models) add(requireNotNull(PreviewFileStamp.read(path)).identity())
        add(requireNotNull(PreviewFileStamp.read(result.output.absolutePath)).identity())
        add(serialized.toString())
        return android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP)
    }

    fun read(state: ProjectTransferState): PlateSliceResults = synchronized(lock) {
        val snapshot = state.history.current
        val root = file.openRead().use { input ->
            require(input.channel.size() in 1..MAX_BYTES)
            JSONObject(input.reader(Charsets.UTF_8).readText())
        }
        require(root.getInt("format") == 1 && root.getLong("install") == install)
        val values = root.getJSONArray("plates")
        require(values.length() <= MAX_PROJECT_PLATES)
        PlateSliceResults(buildList {
            for (index in 0 until values.length()) {
                val result = runCatching {
                    val entry = values.getJSONObject(index)
                    val id = entry.getString("id")
                    val input = requireNotNull(snapshot.sliceInput(id, state.plateOptions))
                    val serialized = entry.getJSONObject("output")
                    val outcome = ForegroundSliceStore.readOutcome(context, serialized)
                    require(entry.getString("input") == signature(snapshot.draftIdentity, input, outcome, serialized))
                    PlateSliceResult(id, outcome)
                }.getOrNull()
                if (result != null) add(result)
            }
        })
    }

    fun write(state: ProjectTransferState, results: PlateSliceResults) = synchronized(lock) {
        val snapshot = state.history.current
        val entries = JSONArray()
        results.values.forEach { result ->
            val input = snapshot.sliceInput(result.plateId, state.plateOptions) ?: return@forEach
            val entry = runCatching {
                require(result.outcome.isRestorableFrom(context.filesDir))
                val data = JSONObject().also { ForegroundSliceStore.writeOutcome(it, result.outcome) }
                JSONObject().put("id", result.plateId).put("output", data)
                    .put("input", signature(snapshot.draftIdentity, input, result.outcome, data))
            }.getOrNull()
            if (entry != null) entries.put(entry)
        }
        val bytes = JSONObject().put("format", 1).put("install", install).put("plates", entries)
            .toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES)
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (failure: Exception) {
            file.failWrite(out)
            throw failure
        }
    }

    companion object {
        private const val MAX_BYTES = 512L * 1024
        private val lock = Any()
    }
}

@Composable
internal fun BindPlateResultCache(
    project: ProjectTransferState,
    memory: PlateResultMemory,
    slicing: Boolean,
) {
    // The file identity uses nanosecond timestamps available from Android 8.1.
    if (Build.VERSION.SDK_INT < 27 || !project.restored || project.persistenceBlocked) return
    val context = LocalContext.current.applicationContext
    val cache = remember(context) { PlateResultCache(context) }
    val currentProject by rememberUpdatedState(project)
    val currentBusy by rememberUpdatedState(slicing)
    LaunchedEffect(memory, cache) {
        if (memory.restored) return@LaunchedEffect
        val saved = withContext(Dispatchers.IO) { runCatching { cache.read(project) }.getOrNull() }
        val now = currentProject
        if (saved != null && !currentBusy && !now.busy && !slicing &&
            now.sessionRevision == project.sessionRevision && now.history.current == project.history.current &&
            now.plateOptions == project.plateOptions && memory.results.value.values.isEmpty()
        ) {
            memory.results.value = saved
        }
        memory.restored = true
    }
    if (!memory.restored) return
    val results = memory.results.value
    LaunchedEffect(cache, results, project.history.current.draftIdentity) {
        withContext(Dispatchers.IO) {
            ensureActive()
            runCatching { cache.write(project, results) }
        }
    }
}
