package com.ashcastle.duckyslicer

import android.content.Context
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal const val MESH_CHECK_LIMIT = 262_144

internal class MeshAudit(json: JSONObject) {
    val faces = json.getInt("triangles")
    val flat = json.getInt("flat")
    val repeated = json.getInt("repeated")
    val opposed = json.getInt("opposed")
    val open = json.getInt("open")
    val crowded = json.getInt("crowded")
    val reversed = json.getInt("reversed")
    val components = json.getInt("components")
    val inconsistent = json.getBoolean("conflicts")
    val flip = json.getInt("flip")
    val volume = if (json.isNull("volume_mm3")) null else json.getDouble("volume_mm3")
    val area = json.getDouble("area_mm2")
    val canFix = json.getBoolean("can_fix")
    val clear = flat + repeated + open + crowded + reversed + flip == 0 && !inconsistent
    val marks = List(5) { kind ->
        val group = json.getJSONArray("marks").getJSONArray(kind)
        require(group.length() <= 128)
        FloatArray(group.length() * 6) { i -> group.getJSONArray(i / 6).getDouble(i % 6).toFloat() }
    }
    init {
        require(faces in 1..MESH_CHECK_LIMIT && area.isFinite() && area > 0)
    }
}

internal val ProjectObject.canCleanMesh: Boolean
    get() = volumes.singleOrNull()?.let { v ->
        v.role == ProjectVolumeRole.MODEL_PART && v.orcaFacetAnnotations.isEmpty &&
            v.multiColorPaint.facets.isEmpty() && v.seamPaint.facets.isEmpty() && v.supportPaint.facets.isEmpty()
    } == true

private val meshLock = Mutex()

private fun scanMesh(path: String, count: Int, destination: String = ""): MeshAudit {
    val raw = JSONObject(NativeEngine.checkMesh(path, destination, count))
    check(raw.optBoolean("ok"))
    return MeshAudit(raw).also { require(it.faces == count) }
}

internal suspend fun readMeshAudit(model: ModelInfo): MeshAudit = meshLock.withLock {
    withContext(Dispatchers.IO) { scanMesh(model.localPath, model.triangles) }
}

/** A cleanup has exactly one undo step. Preserve every other part, edit, option and event
 * on the duplicate. Its source plate and original model bytes remain available. */
internal fun ProjectHistoryState.withCleanCopy(source: ProjectObject, model: ModelInfo): ProjectHistoryState? {
    val snapshot = current
    val index = snapshot.objects.indexOf(source)
    if (index < 0 || !source.canCleanMesh || snapshot.plates.size >= MAX_PROJECT_PLATES ||
        snapshot.allObjects.size + snapshot.objects.size > ProjectStore.MAX_PROJECT_OBJECTS ||
        snapshot.allObjects.sumOf { it.volumes.size } + snapshot.objects.sumOf { it.volumes.size } >
            ProjectStore.MAX_PROJECT_VOLUMES
    ) return null
    val old = source.volumes.single().model
    if (old.localPath == model.localPath || old.minMm != model.minMm || old.maxMm != model.maxMm) return null
    val copy = duplicateSelectedPlate(UUID.randomUUID().toString(), List(snapshot.objects.size) { UUID.randomUUID().toString() })
    val objects = copy.current.objects.toMutableList()
    val next = objects[index]
    objects[index] = next.copy(volumes = listOf(next.volumes.single().copy(model = model)))
    return copy.copy(current = copy.current.updateActivePlate(objects, next.id))
}

internal suspend fun cleanMeshOnCopy(
    context: Context,
    source: ProjectObject,
    audit: MeshAudit,
    commit: (ProjectObject, ModelInfo) -> Boolean,
): Boolean = meshLock.withLock {
    if (!source.canCleanMesh || !audit.canFix) return@withLock false
    val model = source.volumes.single().model
    withContext(Dispatchers.IO) {
        val store = ProjectStore(context.applicationContext)
        val staging = store.createModelImportStaging()
        var installed: File? = null
        var committed = false
        try {
            val file = File(staging, "clean.stl")
            val change = scanMesh(model.localPath, model.triangles, file.absolutePath)
            require(change.canFix && change.repeated == audit.repeated && change.flat == audit.flat &&
                change.flip == audit.flip && change.volume == audit.volume)
            ensureActive()
            val count = change.faces - change.repeated - change.flat
            val cleaned = scanMesh(file.absolutePath, count)
            require(cleaned.clear && cleaned.components == 1 && cleaned.volume != null)
            ensureActive()
            val name = model.fileName.substringBeforeLast('.').take(145) + "-clean.stl"
            val ready = store.installImportedModel(file, name)
            installed = File(ready.localPath)
            require(ready.triangles == count && ready.minMm == model.minMm && ready.maxMm == model.maxMm)
            withContext(Dispatchers.Main.immediate) { committed = commit(source, ready) }
            committed
        } finally {
            if (!committed) installed?.delete()
            staging.deleteRecursively()
        }
    }
}
