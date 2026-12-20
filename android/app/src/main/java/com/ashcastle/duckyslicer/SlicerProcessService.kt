package com.ashcastle.duckyslicer

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log
import com.u1.slicer.NativeLibrary
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject

// Each Intent or Messenger delivery can deserialize the same id into a different String.
// CAS must use the instance we read, and must never clear a newer job.
internal fun AtomicReference<String?>.clearMatchingSliceRequest(requestId: String): Boolean {
    val stored = get() ?: return false
    return stored == requestId && compareAndSet(stored, null)
}

internal object SlicerProcessClient {
    @Volatile
    private var latestWorkerPid = 0

    private val activeRequestId = AtomicReference<String?>(null)
    private val cancelledRequestId = AtomicReference<String?>(null)
    private val cancelledProjectRequestIds = ConcurrentHashMap.newKeySet<String>()

    private val replyThread by lazy {
        HandlerThread("DuckySlicer replies").apply { start() }
    }

    fun slice(
        transformedModels: List<File>,
        options: SliceOptions,
        inputFilenameBase: String = "model",
        objectVolumeCounts: IntArray = IntArray(transformedModels.size) { 1 },
        filamentSlots: IntArray = IntArray(transformedModels.size),
        volumeRoles: IntArray = IntArray(transformedModels.size) {
            ProjectVolumeRole.MODEL_PART.nativeValue
        },
        layerPauseEvents: LayerPauseEvents = LayerPauseEvents(),
        layerFilamentChanges: LayerFilamentChanges = LayerFilamentChanges(),
        layerCustomGCodeEvents: LayerCustomGCodeEvents = LayerCustomGCodeEvents(),
        foregroundSession: ForegroundSliceSession? = null,
        cancellationRequested: () -> Boolean = { false },
        onProgress: (Int) -> Unit,
    ): SliceOutcome = sliceInternal(
        transformedModels,
        List(transformedModels.size) { null },
        List(transformedModels.size) { null },
        List(transformedModels.size) { null },
        List(transformedModels.size) { null },
        List(transformedModels.size) { null },
        List(transformedModels.size) { null },
        List(objectVolumeCounts.size) { null },
        List(objectVolumeCounts.size) { null },
        List(objectVolumeCounts.size) { null },
        List(objectVolumeCounts.size) { null },
        options,
        inputFilenameBase,
        objectVolumeCounts,
        filamentSlots,
        volumeRoles,
        List(transformedModels.size) { null },
        layerPauseEvents,
        layerFilamentChanges,
        layerCustomGCodeEvents,
        foregroundSession,
        cancellationRequested,
        null,
        onProgress,
    )

    fun slice(
        transformedModels: List<File>,
        supportPaintFiles: List<File?>,
        seamPaintFiles: List<File?>,
        multiColorPaintFiles: List<File?>,
        variableLayerHeightFiles: List<File?>,
        processOverrideFiles: List<File?>,
        heightRangeModifierFiles: List<File?>,
        brimPointFiles: List<File?>,
        options: SliceOptions,
        inputFilenameBase: String = "model",
        objectVolumeCounts: IntArray = IntArray(transformedModels.size) { 1 },
        filamentSlots: IntArray = IntArray(transformedModels.size),
        volumeRoles: IntArray = IntArray(transformedModels.size) {
            ProjectVolumeRole.MODEL_PART.nativeValue
        },
        volumeConfigFiles: List<File?> = List(transformedModels.size) { null },
        orcaSupportAnnotationFiles: List<File?> = List(transformedModels.size) { null },
        orcaSeamAnnotationFiles: List<File?> = List(transformedModels.size) { null },
        orcaMultiColorAnnotationFiles: List<File?> = List(transformedModels.size) { null },
        nonPlanarTop: Boolean = false,
        layerPauseEvents: LayerPauseEvents = LayerPauseEvents(),
        layerFilamentChanges: LayerFilamentChanges = LayerFilamentChanges(),
        layerCustomGCodeEvents: LayerCustomGCodeEvents = LayerCustomGCodeEvents(),
        foregroundSession: ForegroundSliceSession? = null,
        cancellationRequested: () -> Boolean = { false },
        onProgress: (Int) -> Unit,
    ): SliceOutcome = sliceInternal(
        transformedModels,
        supportPaintFiles,
        seamPaintFiles,
        multiColorPaintFiles,
        orcaSupportAnnotationFiles,
        orcaSeamAnnotationFiles,
        orcaMultiColorAnnotationFiles,
        variableLayerHeightFiles,
        processOverrideFiles,
        heightRangeModifierFiles,
        brimPointFiles,
        options,
        inputFilenameBase,
        objectVolumeCounts,
        filamentSlots,
        volumeRoles,
        volumeConfigFiles,
        layerPauseEvents,
        layerFilamentChanges,
        layerCustomGCodeEvents,
        foregroundSession,
        cancellationRequested,
        null,
        onProgress,
        nonPlanarTop,
    )

    internal fun sliceWithOutputLimitForTest(
        transformedModels: List<File>,
        options: SliceOptions,
        maximumGcodeBytes: Int,
        onProgress: (Int) -> Unit = {},
    ): SliceOutcome {
        check(BuildConfig.DEBUG) { "G-code output overrides are available only in debug builds" }
        require(maximumGcodeBytes in TEST_MINIMUM_GCODE_BYTES..PRODUCTION_MAXIMUM_GCODE_BYTES) {
            "Invalid test G-code output limit"
        }
        return sliceInternal(
            transformedModels,
            List(transformedModels.size) { null },
            List(transformedModels.size) { null },
            List(transformedModels.size) { null },
            List(transformedModels.size) { null },
            List(transformedModels.size) { null },
            List(transformedModels.size) { null },
            List(transformedModels.size) { null },
            List(transformedModels.size) { null },
            List(transformedModels.size) { null },
            List(transformedModels.size) { null },
            options,
            "model",
            IntArray(transformedModels.size) { 1 },
            IntArray(transformedModels.size),
            IntArray(transformedModels.size) { ProjectVolumeRole.MODEL_PART.nativeValue },
            List(transformedModels.size) { null },
            LayerPauseEvents(),
            LayerFilamentChanges(),
            LayerCustomGCodeEvents(),
            null,
            { false },
            maximumGcodeBytes,
            onProgress,
        )
    }

    /** Reuses the inherited slicer's color-aware purge calculator in the isolated worker. */
    fun calculatePurgeVolumes(options: SliceOptions): List<Float> {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Purge-volume calculation must run outside the application main thread"
        }
        val filaments = options.resolvedFilamentSlots()
        require(filaments.size in 2..MAX_FILAMENT_SLOTS) {
            "Purge-volume calculation requires multiple filaments"
        }
        val retractions = filaments.map { it.resolveRetraction(options.printerProfile) }
        val requestId = UUID.randomUUID().toString()
        check(activeRequestId.compareAndSet(null, requestId)) {
            "Another slicer operation is already running"
        }
        return try {
            val response = withWorker(DuckySlicerApplication.context()) { worker ->
                worker.request(
                    what = SlicerProcessContract.MESSAGE_CALCULATE_PURGE_VOLUMES,
                    data = Bundle().apply {
                        putString(SlicerProcessContract.KEY_REQUEST_ID, requestId)
                        putIntArray(
                            SlicerProcessContract.KEY_FILAMENT_COLORS,
                            options.previewFilamentColors().take(filaments.size).toIntArray(),
                        )
                        putFloat(SlicerProcessContract.KEY_NOZZLE_VOLUME, options.printerProfile.nozzleVolume)
                        putIntArray(
                            SlicerProcessContract.KEY_LONG_RETRACTIONS,
                            retractions.map { if (it.longRetractionWhenCut) 1 else 0 }.toIntArray(),
                        )
                        putFloatArray(
                            SlicerProcessContract.KEY_RETRACTION_DISTANCES,
                            retractions.map(RetractionSettings::retractionDistanceWhenCut).toFloatArray(),
                        )
                        putIntArray(
                            SlicerProcessContract.KEY_SUPPORT_FILAMENTS,
                            filaments.map { if (it.supportMaterial) 1 else 0 }.toIntArray(),
                        )
                    },
                    timeoutSeconds = PURGE_CALCULATION_TIMEOUT_SECONDS,
                )
            }
            check(response.getBoolean(SlicerProcessContract.KEY_OK)) {
                response.getString(SlicerProcessContract.KEY_ERROR)
                    ?: "Purge volumes could not be calculated"
            }
            val volumes = requireNotNull(
                response.getFloatArray(SlicerProcessContract.KEY_PURGE_VOLUMES),
            ) { "Slicer returned no purge volumes" }
            require(
                volumes.size == filaments.size * filaments.size &&
                    volumes.all { it.isFinite() && it in MIN_PURGE_VOLUME..MAX_PURGE_VOLUME },
            ) { "Slicer returned invalid purge volumes" }
            volumes.toList()
        } finally {
            activeRequestId.compareAndSet(requestId, null)
        }
    }

    /** Runs automatic orientation in the isolated native worker. */
    fun autoOrient(
        models: List<File>,
        requestId: String = UUID.randomUUID().toString(),
    ): OrcaOrientation {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Automatic orientation must run outside the application main thread"
        }
        require(models.size in 1..MAX_PROJECT_VOLUMES_PER_OBJECT) {
            "Automatic orientation requires at least one model volume"
        }
        requireValidRequestId(requestId)
        throwIfProjectRequestCanceled(requestId)
        check(activeRequestId.compareAndSet(null, requestId)) {
            "Another slicer operation is already running"
        }
        return try {
            throwIfProjectRequestCanceled(requestId)
            val response = withWorker(DuckySlicerApplication.context()) { worker ->
                worker.request(
                    what = SlicerProcessContract.MESSAGE_AUTO_ORIENT,
                    data = Bundle().apply {
                        putString(SlicerProcessContract.KEY_REQUEST_ID, requestId)
                        putStringArrayList(
                            SlicerProcessContract.KEY_MODEL_PATHS,
                            ArrayList(models.map(File::getAbsolutePath)),
                        )
                    },
                    timeoutSeconds = ORIENTATION_TIMEOUT_SECONDS,
                )
            }
            throwIfProjectRequestCanceled(requestId)
            check(response.getBoolean(SlicerProcessContract.KEY_OK)) {
                response.getString(SlicerProcessContract.KEY_ERROR)
                    ?: "Slicer could not orient the model"
            }
            latestWorkerPid = response.getInt(SlicerProcessContract.KEY_PID)
            OrcaOrientation(
                requireNotNull(response.getDoubleArray(SlicerProcessContract.KEY_ROTATION_RADIANS)) {
                    "Slicer returned no orientation"
                },
            )
        } catch (failure: Exception) {
            if (projectRequestCancellationRequested(requestId)) {
                throw ProjectEditCancelledException()
            }
            throw failure
        } finally {
            activeRequestId.compareAndSet(requestId, null)
            cancelledRequestId.clearMatchingSliceRequest(requestId)
        }
    }

    fun autoOrient(
        model: File,
        requestId: String = UUID.randomUUID().toString(),
    ): OrcaOrientation = autoOrient(listOf(model), requestId)

    /** Loads STL, 3MF, or OBJ through the native slicer and exports bounded project-owned STL objects. */
    fun normalizeModel(
        model: File,
        stagingDirectory: File,
        requestId: String = UUID.randomUUID().toString(),
    ): List<OrcaImportedProjectObject> =
        parseProjectModelRecords(
            response = requestModelOperation(
                message = SlicerProcessContract.MESSAGE_NORMALIZE_MODEL,
                model = model,
                stagingDirectory = stagingDirectory,
                fallbackError = "Slicer could not import the model",
                requestId = requestId,
            ),
            stagingDirectory = stagingDirectory,
        )

    /** Splits a model object in the native worker and exports each result. */
    fun splitModel(
        model: File,
        stagingDirectory: File,
        requestId: String = UUID.randomUUID().toString(),
    ): List<OrcaImportedObject> =
        runModelOperation(
            message = SlicerProcessContract.MESSAGE_SPLIT_MODEL,
            model = model,
            stagingDirectory = stagingDirectory,
            fallbackError = "Slicer could not split the model",
            requestId = requestId,
        )

    /** Splits one selected model-part volume inside a reconstructed native model object. */
    fun splitModelVolume(
        models: List<File>,
        sourceVolumeIndex: Int,
        stagingDirectory: File,
        requestId: String = UUID.randomUUID().toString(),
    ): List<OrcaImportedObject> {
        require(models.size in 1..MAX_PROJECT_VOLUMES_PER_OBJECT) {
            "Project object volume count is invalid"
        }
        require(sourceVolumeIndex in models.indices) { "Source volume is unavailable" }
        require(encodedRequestBytes(models.map(File::getAbsolutePath), "") <=
            SlicerProcessContract.MAX_REQUEST_BYTES) {
            "Split request is too large"
        }
        return runModelOperation(
            message = SlicerProcessContract.MESSAGE_SPLIT_MODEL_VOLUME,
            model = null,
            stagingDirectory = stagingDirectory,
            fallbackError = "Slicer could not split the part",
            requestId = requestId,
        ) {
            putStringArrayList(
                SlicerProcessContract.KEY_MODEL_PATHS,
                ArrayList(models.map(File::getAbsolutePath)),
            )
            putInt(SlicerProcessContract.KEY_VOLUME_INDEX, sourceVolumeIndex)
        }
    }

    /** Runs a planar cut in the native worker and exports the two resulting solids. */
    fun cutModel(
        model: File,
        stagingDirectory: File,
        heightRatio: Float,
        placeOnCut: Boolean,
        requestId: String = UUID.randomUUID().toString(),
    ): List<OrcaImportedObject> = runModelOperation(
        message = SlicerProcessContract.MESSAGE_CUT_MODEL,
        model = model,
        stagingDirectory = stagingDirectory,
        fallbackError = "Slicer could not cut the model",
        requestId = requestId,
    ) {
        putFloat(SlicerProcessContract.KEY_CUT_HEIGHT_RATIO, heightRatio)
        putBoolean(SlicerProcessContract.KEY_PLACE_ON_CUT, placeOnCut)
    }

    /** Runs the native mesh simplifier in the isolated worker. */
    fun simplifyModel(
        model: File,
        stagingDirectory: File,
        targetTriangles: Int,
        requestId: String = UUID.randomUUID().toString(),
    ): OrcaImportedObject {
        require(targetTriangles in MINIMUM_SIMPLIFIED_TRIANGLES..MAXIMUM_SIMPLIFIED_TRIANGLES) {
            "Simplified model detail is invalid"
        }
        return runModelOperation(
            message = SlicerProcessContract.MESSAGE_SIMPLIFY_MODEL,
            model = model,
            stagingDirectory = stagingDirectory,
            fallbackError = "Slicer could not simplify the model",
            requestId = requestId,
        ) {
            putInt(SlicerProcessContract.KEY_TARGET_TRIANGLES, targetTriangles)
        }.single()
    }

    /** Creates a bounded STL with the native primitive mesh generators. */
    fun createPrimitive(
        primitive: OrcaPrimitive,
        sizeMm: Float,
        stagingDirectory: File,
        requestId: String = UUID.randomUUID().toString(),
    ): OrcaImportedObject {
        require(sizeMm.isFinite() && sizeMm in MIN_PRIMITIVE_SIZE_MM..MAX_PRIMITIVE_SIZE_MM) {
            "Shape size is invalid"
        }
        return runModelOperation(
            message = SlicerProcessContract.MESSAGE_CREATE_PRIMITIVE,
            model = null,
            stagingDirectory = stagingDirectory,
            fallbackError = "Slicer could not create the shape",
            requestId = requestId,
        ) {
            putInt(SlicerProcessContract.KEY_PRIMITIVE_TYPE, primitive.nativeId)
            putFloat(SlicerProcessContract.KEY_PRIMITIVE_SIZE_MM, sizeMm)
        }.single()
    }

    /** Merges one transformed object's printable parts into a single binary STL. */
    fun exportStl(
        transformedModelParts: List<File>,
        stagingDirectory: File,
        requestId: String = UUID.randomUUID().toString(),
    ): OrcaImportedObject {
        require(transformedModelParts.size in 1..MAX_PROJECT_VOLUMES_PER_OBJECT) {
            "Printable model-part count is invalid"
        }
        require(
            encodedRequestBytes(
                transformedModelParts.map(File::getAbsolutePath),
                stagingDirectory.absolutePath,
            ) <= SlicerProcessContract.MAX_REQUEST_BYTES,
        ) { "STL export request is too large" }
        return runModelOperation(
            message = SlicerProcessContract.MESSAGE_EXPORT_STL,
            model = null,
            stagingDirectory = stagingDirectory,
            fallbackError = "Slicer could not export the STL",
            requestId = requestId,
        ) {
            putStringArrayList(
                SlicerProcessContract.KEY_MODEL_PATHS,
                ArrayList(transformedModelParts.map(File::getAbsolutePath)),
            )
        }.single()
    }

    /** Writes one selected plate as an interoperable 3MF through Orca's native writer. */
    fun exportThreeMf(
        processOverrideFiles: List<File?>,
        heightRangeModifierFiles: List<File?>,
        transformedModels: List<File>,
        objectVolumeCounts: IntArray,
        filamentSlots: IntArray,
        volumeRoles: IntArray,
        volumeConfigFiles: List<File?>,
        supportPaintFiles: List<File?>,
        seamPaintFiles: List<File?>,
        multiColorPaintFiles: List<File?>,
        orcaSupportAnnotationFiles: List<File?>,
        orcaSeamAnnotationFiles: List<File?>,
        orcaMultiColorAnnotationFiles: List<File?>,
        objectNames: List<String>,
        volumeNames: List<String>,
        output: File,
        requestId: String = UUID.randomUUID().toString(),
    ): File {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "3MF export must run outside the application main thread"
        }
        requireValidRequestId(requestId)
        require(processOverrideFiles.size == objectVolumeCounts.size &&
            heightRangeModifierFiles.size == objectVolumeCounts.size) {
            "3MF object settings do not match the project"
        }
        val processPaths = processOverrideFiles.map { it?.absolutePath.orEmpty() }
        val rangePaths = heightRangeModifierFiles.map { it?.absolutePath.orEmpty() }
        require(
            transformedModels.isNotEmpty() &&
                objectVolumeCounts.all { it in 1..MAX_PROJECT_VOLUMES_PER_OBJECT } &&
                objectVolumeCounts.sum() == transformedModels.size &&
                objectNames.size == objectVolumeCounts.size &&
                volumeNames.size == transformedModels.size,
        ) { "3MF model metadata does not match the project" }
        val perVolumeLists = listOf(
            volumeConfigFiles,
            supportPaintFiles,
            seamPaintFiles,
            multiColorPaintFiles,
            orcaSupportAnnotationFiles,
            orcaSeamAnnotationFiles,
            orcaMultiColorAnnotationFiles,
        )
        require(
            filamentSlots.size == transformedModels.size &&
                volumeRoles.size == transformedModels.size &&
                perVolumeLists.all { it.size == transformedModels.size },
        ) { "3MF volume metadata does not match the project" }
        require(
            (objectNames + volumeNames).all { name ->
                name.length in 1..200 && name.none(Char::isISOControl)
            },
        ) { "3MF names are invalid" }
        val modelPaths = transformedModels.map(File::getAbsolutePath)
        val sidecarPaths = perVolumeLists.map { files ->
            files.map { it?.absolutePath.orEmpty() }
        }
        require(
            encodedRequestBytes(
                modelPaths + sidecarPaths.flatten() + processPaths + rangePaths +
                    objectNames + volumeNames + output.absolutePath,
                "",
            ) <= SlicerProcessContract.MAX_REQUEST_BYTES,
        ) { "3MF export request is too large" }
        throwIfProjectRequestCanceled(requestId)
        check(activeRequestId.compareAndSet(null, requestId)) {
            "Another slicer operation is already running"
        }
        return try {
            val response = withWorker(DuckySlicerApplication.context()) { worker ->
                worker.request(
                    what = SlicerProcessContract.MESSAGE_EXPORT_THREE_MF,
                    data = Bundle().apply {
                        putStringArrayList(SlicerProcessContract.KEY_PROCESS_OVERRIDE_PATHS, ArrayList(processPaths))
                        putStringArrayList(SlicerProcessContract.KEY_HEIGHT_RANGE_MODIFIER_PATHS, ArrayList(rangePaths))
                        putString(SlicerProcessContract.KEY_REQUEST_ID, requestId)
                        putStringArrayList(SlicerProcessContract.KEY_MODEL_PATHS, ArrayList(modelPaths))
                        putIntArray(SlicerProcessContract.KEY_OBJECT_VOLUME_COUNTS, objectVolumeCounts)
                        putIntArray(SlicerProcessContract.KEY_FILAMENT_SLOTS, filamentSlots)
                        putIntArray(SlicerProcessContract.KEY_VOLUME_ROLES, volumeRoles)
                        putStringArrayList(
                            SlicerProcessContract.KEY_VOLUME_CONFIG_PATHS,
                            ArrayList(sidecarPaths[0]),
                        )
                        putStringArrayList(
                            SlicerProcessContract.KEY_SUPPORT_PAINT_PATHS,
                            ArrayList(sidecarPaths[1]),
                        )
                        putStringArrayList(
                            SlicerProcessContract.KEY_SEAM_PAINT_PATHS,
                            ArrayList(sidecarPaths[2]),
                        )
                        putStringArrayList(
                            SlicerProcessContract.KEY_MULTI_COLOR_PAINT_PATHS,
                            ArrayList(sidecarPaths[3]),
                        )
                        putStringArrayList(
                            SlicerProcessContract.KEY_ORCA_SUPPORT_ANNOTATION_PATHS,
                            ArrayList(sidecarPaths[4]),
                        )
                        putStringArrayList(
                            SlicerProcessContract.KEY_ORCA_SEAM_ANNOTATION_PATHS,
                            ArrayList(sidecarPaths[5]),
                        )
                        putStringArrayList(
                            SlicerProcessContract.KEY_ORCA_MULTI_COLOR_ANNOTATION_PATHS,
                            ArrayList(sidecarPaths[6]),
                        )
                        putStringArrayList(SlicerProcessContract.KEY_OBJECT_NAMES, ArrayList(objectNames))
                        putStringArrayList(SlicerProcessContract.KEY_VOLUME_NAMES, ArrayList(volumeNames))
                        putString(SlicerProcessContract.KEY_OUTPUT_PATH, output.absolutePath)
                    },
                    timeoutSeconds = MODEL_NORMALIZATION_TIMEOUT_SECONDS,
                )
            }
            throwIfProjectRequestCanceled(requestId)
            check(response.getBoolean(SlicerProcessContract.KEY_OK)) {
                response.getString(SlicerProcessContract.KEY_ERROR) ?: "3MF could not be exported"
            }
            latestWorkerPid = response.getInt(SlicerProcessContract.KEY_PID)
            val returned = File(
                requireNotNull(response.getString(SlicerProcessContract.KEY_OUTPUT_PATH)) {
                    "Slicer returned no 3MF"
                },
            ).canonicalFile
            require(returned == output.canonicalFile && returned.isFile) {
                "Slicer returned an invalid 3MF"
            }
            returned
        } catch (failure: Exception) {
            if (projectRequestCancellationRequested(requestId)) {
                throw ProjectEditCancelledException()
            }
            throw failure
        } finally {
            activeRequestId.compareAndSet(requestId, null)
            cancelledRequestId.clearMatchingSliceRequest(requestId)
        }
    }

    private fun runModelOperation(
        message: Int,
        model: File?,
        stagingDirectory: File,
        fallbackError: String,
        requestId: String,
        configureRequest: Bundle.() -> Unit = {},
    ): List<OrcaImportedObject> = parseFlatModelRecords(
        response = requestModelOperation(
            message = message,
            model = model,
            stagingDirectory = stagingDirectory,
            fallbackError = fallbackError,
            requestId = requestId,
            configureRequest = configureRequest,
        ),
        stagingDirectory = stagingDirectory,
    )

    private fun requestModelOperation(
        message: Int,
        model: File?,
        stagingDirectory: File,
        fallbackError: String,
        requestId: String,
        configureRequest: Bundle.() -> Unit = {},
    ): Bundle {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Model operations must run outside the application main thread"
        }
        requireValidRequestId(requestId)
        throwIfProjectRequestCanceled(requestId)
        check(activeRequestId.compareAndSet(null, requestId)) {
            "Another slicer operation is already running"
        }
        return try {
            throwIfProjectRequestCanceled(requestId)
            val response = withWorker(DuckySlicerApplication.context()) { worker ->
                worker.request(
                    what = message,
                    data = Bundle().apply {
                        putString(SlicerProcessContract.KEY_REQUEST_ID, requestId)
                        model?.let {
                            putString(SlicerProcessContract.KEY_MODEL_PATH, it.absolutePath)
                        }
                        putString(
                            SlicerProcessContract.KEY_MODEL_OUTPUT_DIRECTORY,
                            stagingDirectory.absolutePath,
                        )
                        configureRequest()
                    },
                    timeoutSeconds = MODEL_NORMALIZATION_TIMEOUT_SECONDS,
                )
            }
            throwIfProjectRequestCanceled(requestId)
            if (response.getBoolean(SlicerProcessContract.KEY_MODEL_NOT_SPLITTABLE)) {
                throw ModelNotSplittableException()
            }
            if (response.getBoolean(SlicerProcessContract.KEY_MODEL_NOT_CUTTABLE)) {
                throw ModelNotCuttableException()
            }
            check(response.getBoolean(SlicerProcessContract.KEY_OK)) {
                response.getString(SlicerProcessContract.KEY_ERROR) ?: fallbackError
            }
            latestWorkerPid = response.getInt(SlicerProcessContract.KEY_PID)
            response
        } catch (failure: Exception) {
            if (projectRequestCancellationRequested(requestId)) {
                throw ProjectEditCancelledException()
            }
            throw failure
        } finally {
            activeRequestId.compareAndSet(requestId, null)
            cancelledRequestId.clearMatchingSliceRequest(requestId)
        }
    }

    private fun parseFlatModelRecords(
        response: Bundle,
        stagingDirectory: File,
    ): List<OrcaImportedObject> {
        val records = requireNotNull(
            response.getStringArrayList(SlicerProcessContract.KEY_NORMALIZED_MODELS),
        ) { "Slicer returned no model objects" }
        val canonicalStaging = stagingDirectory.canonicalFile
        val seen = HashSet<File>()
        return records.map { record ->
            val values = record.split('\t', limit = 4)
            require(values.size == 4) { "Slicer returned invalid model metadata" }
            val output = checkedImportedModelFile(values[0], canonicalStaging, seen)
            val name = values[1].trim().takeIf { it.length in 1..200 } ?: "model.stl"
            val centerX = checkedImportedCoordinate(values[2])
            val centerY = checkedImportedCoordinate(values[3])
            OrcaImportedObject(output, name, centerX, centerY)
        }.also { imported ->
            require(imported.size in 1..SlicerProcessService.MAX_OBJECTS) {
                "Slicer returned an invalid model count"
            }
        }
    }

    private fun parseProjectModelRecords(
        response: Bundle,
        stagingDirectory: File,
    ): List<OrcaImportedProjectObject> {
        val records = requireNotNull(
            response.getStringArrayList(SlicerProcessContract.KEY_NORMALIZED_MODELS),
        ) { "Slicer returned no model volumes" }
        require(records.size in 1..ProjectStore.MAX_PROJECT_VOLUMES) {
            "Slicer returned an invalid model volume count"
        }
        val canonicalStaging = stagingDirectory.canonicalFile
        val seen = HashSet<File>()
        val seenConfigs = HashSet<File>()
        val seenAnnotations = HashSet<File>()
        val grouped = ArrayList<MutableList<OrcaImportedProjectVolumeRecord>>()
        val objectSettings = mutableMapOf<Int, Pair<ProjectVolumeConfig, List<OrcaImportedHeightRange>>>()
        val objectSettingSources = mutableMapOf<Int, Pair<String, String>>()
        fun readObjectConfig(path: String): ProjectVolumeConfig {
            if (path.isEmpty()) return ProjectVolumeConfig()
            val file = File(path).canonicalFile
            require(file.parentFile == canonicalStaging && file.isFile &&
                file.length() in 8..ProjectVolumeConfig.MAX_SIDECAR_BYTES.toLong()) {
                "Slicer returned an unsafe object setting file"
            }
            return ProjectVolumeConfig.readSidecar(file)
        }
        records.forEach { record ->
            val values = record.split('\t', limit = 14)
            require(values.size == 14) { "Slicer returned invalid project model metadata" }
            val output = checkedImportedModelFile(values[0], canonicalStaging, seen)
            val objectName = values[1].trim().takeIf { it.length in 1..200 } ?: "model"
            val volumeName = values[2].trim().takeIf { it.length in 1..200 } ?: "part.stl"
            val centerX = checkedImportedCoordinate(values[3])
            val centerY = checkedImportedCoordinate(values[4])
            val filamentSlot = requireNotNull(values[5].toIntOrNull()) {
                "Slicer returned invalid volume filament metadata"
            }
            val objectOrdinal = requireNotNull(values[6].toIntOrNull()) {
                "Slicer returned invalid object grouping metadata"
            }
            val role = ProjectVolumeRole.fromNative(
                requireNotNull(values[7].toIntOrNull()) {
                    "Slicer returned invalid volume role metadata"
                },
            )
            val config = values[8].takeIf(String::isNotEmpty)?.let { path ->
                val file = File(path).canonicalFile
                require(
                    file.parentFile == canonicalStaging && seenConfigs.add(file) && file.isFile &&
                        file.length() in 8..ProjectVolumeConfig.MAX_SIDECAR_BYTES.toLong(),
                ) { "Slicer returned an unsafe volume setting file" }
                ProjectVolumeConfig.readSidecar(file)
            } ?: ProjectVolumeConfig()
            fun annotationAt(index: Int): OrcaFacetAnnotation =
                values[index].takeIf(String::isNotEmpty)?.let { path ->
                    val file = File(path).canonicalFile
                    require(
                        file.parentFile == canonicalStaging && seenAnnotations.add(file) &&
                            file.isFile && file.length() in
                            8..OrcaFacetAnnotation.MAX_SIDECAR_BYTES.toLong(),
                    ) { "Slicer returned an unsafe facet annotation file" }
                    OrcaFacetAnnotation.readSidecar(file)
                } ?: OrcaFacetAnnotation()
            val annotations = OrcaFacetAnnotations(
                support = annotationAt(9),
                seam = annotationAt(10),
                multiColor = annotationAt(11),
            )
            require(filamentSlot in 0 until MAX_FILAMENT_SLOTS) {
                "Slicer returned an invalid volume filament"
            }
            require(objectOrdinal in 0 until SlicerProcessService.MAX_OBJECTS) {
                "Slicer returned an invalid object group"
            }
            if (objectOrdinal !in objectSettings) {
                objectSettingSources[objectOrdinal] = values[12] to values[13]
                val ranges = if (values[13].isEmpty()) emptyList() else values[13].split('\n').also {
                    require(it.size <= HeightRangeModifiers.MAX_RANGES) { "Too many imported height ranges" }
                }.map { line ->
                    val parts = line.split('\t', limit = 3)
                    require(parts.size == 3) { "Invalid imported height range" }
                    OrcaImportedHeightRange(checkedImportedCoordinate(parts[0]),
                        checkedImportedCoordinate(parts[1]), readObjectConfig(parts[2]))
                }
                objectSettings[objectOrdinal] = readObjectConfig(values[12]) to ranges
            }
            require(objectSettingSources[objectOrdinal] == (values[12] to values[13])) {
                "Slicer returned inconsistent object settings"
            }
            if (objectOrdinal == grouped.size) grouped.add(ArrayList())
            require(objectOrdinal == grouped.lastIndex) {
                "Slicer returned non-contiguous object groups"
            }
            val group = grouped.last()
            require(group.size < MAX_PROJECT_VOLUMES_PER_OBJECT) {
                "Slicer returned too many volumes for one object"
            }
            group += OrcaImportedProjectVolumeRecord(
                volume = OrcaImportedProjectVolume(
                    output,
                    volumeName,
                    if (role.acceptsFilament) filamentSlot else 0,
                    role,
                    config,
                    annotations,
                ),
                objectName = objectName,
                centerXmm = centerX,
                centerYmm = centerY,
            )
        }
        require(grouped.size in 1..SlicerProcessService.MAX_OBJECTS) {
            "Slicer returned an invalid object count"
        }
        return grouped.mapIndexed { ordinal, group ->
            val first = group.first()
            require(group.any { it.volume.role == ProjectVolumeRole.MODEL_PART }) {
                "Slicer returned an object without a printable model part"
            }
            require(group.all { record ->
                record.objectName == first.objectName &&
                    kotlin.math.abs(record.centerXmm - first.centerXmm) <= 0.001f &&
                    kotlin.math.abs(record.centerYmm - first.centerYmm) <= 0.001f
            }) { "Slicer returned inconsistent object metadata" }
            OrcaImportedProjectObject(
                volumes = group.map(OrcaImportedProjectVolumeRecord::volume),
                displayName = first.objectName,
                centerXmm = first.centerXmm,
                centerYmm = first.centerYmm,
                objectConfig = objectSettings.getValue(ordinal).first,
                heightRanges = objectSettings.getValue(ordinal).second,
            )
        }
    }

    private fun checkedImportedModelFile(
        path: String,
        canonicalStaging: File,
        seen: MutableSet<File>,
    ): File = File(path).canonicalFile.also { output ->
        require(
            output.parentFile == canonicalStaging && seen.add(output) &&
                output.isFile && output.length() in 1..MAX_MODEL_IMPORT_BYTES
        ) { "Slicer returned an unsafe model object" }
    }

    private fun checkedImportedCoordinate(value: String): Float =
        requireNotNull(value.toFloatOrNull()) {
            "Slicer returned invalid model placement"
        }.also { coordinate ->
            require(
                coordinate.isFinite() && kotlin.math.abs(coordinate) <= MAX_MODEL_COORDINATE_MM
            ) { "Slicer returned an unsafe model placement" }
        }

    /** Uses the silhouette-aware arrangement engine in the isolated worker. */
    fun autoArrange(
        transformedModels: List<File>,
        bedSizeX: Float,
        bedSizeY: Float,
        bedOriginX: Float,
        bedOriginY: Float,
        bedPolygon: List<Float>,
        bedExcludeArea: List<Float>,
        bestObjectPositionX: Float = 0.5f,
        bestObjectPositionY: Float = 0.5f,
        objectVolumeCounts: IntArray = IntArray(transformedModels.size) { 1 },
        minimumGap: Float = 6f,
        requestId: String = UUID.randomUUID().toString(),
    ): OrcaArrangement {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Automatic arrangement must run outside the application main thread"
        }
        require(transformedModels.size >= 2) { "At least two models are required" }
        require(
            objectVolumeCounts.size >= 2 &&
                objectVolumeCounts.all { it in 1..MAX_PROJECT_VOLUMES_PER_OBJECT } &&
                objectVolumeCounts.sum() == transformedModels.size,
        ) { "Object volume counts do not match models" }
        requireValidRequestId(requestId)
        throwIfProjectRequestCanceled(requestId)
        val modelPaths = transformedModels.map(File::getAbsolutePath)
        require(encodedRequestBytes(modelPaths, "") <= SlicerProcessContract.MAX_REQUEST_BYTES) {
            "Arrange request is too large"
        }
        check(activeRequestId.compareAndSet(null, requestId)) {
            "Another slicer operation is already running"
        }
        return try {
            throwIfProjectRequestCanceled(requestId)
            val response = withWorker(DuckySlicerApplication.context()) { worker ->
                worker.request(
                    what = SlicerProcessContract.MESSAGE_AUTO_ARRANGE,
                    data = Bundle().apply {
                        putString(SlicerProcessContract.KEY_REQUEST_ID, requestId)
                        putStringArrayList(SlicerProcessContract.KEY_MODEL_PATHS, ArrayList(modelPaths))
                        putIntArray(
                            SlicerProcessContract.KEY_OBJECT_VOLUME_COUNTS,
                            objectVolumeCounts,
                        )
                        putFloat(SlicerProcessContract.KEY_BED_SIZE_X, bedSizeX)
                        putFloat(SlicerProcessContract.KEY_BED_SIZE_Y, bedSizeY)
                        putFloat(SlicerProcessContract.KEY_BED_ORIGIN_X, bedOriginX)
                        putFloat(SlicerProcessContract.KEY_BED_ORIGIN_Y, bedOriginY)
                        putFloatArray(SlicerProcessContract.KEY_BED_POLYGON, bedPolygon.toFloatArray())
                        putFloatArray(
                            SlicerProcessContract.KEY_BED_EXCLUDE_AREA,
                            bedExcludeArea.toFloatArray(),
                        )
                        putFloat(
                            SlicerProcessContract.KEY_BEST_OBJECT_POSITION_X,
                            bestObjectPositionX,
                        )
                        putFloat(
                            SlicerProcessContract.KEY_BEST_OBJECT_POSITION_Y,
                            bestObjectPositionY,
                        )
                        putFloat(SlicerProcessContract.KEY_MINIMUM_GAP, minimumGap)
                    },
                    timeoutSeconds = ARRANGEMENT_TIMEOUT_SECONDS,
                )
            }
            throwIfProjectRequestCanceled(requestId)
            check(response.getBoolean(SlicerProcessContract.KEY_OK)) {
                response.getString(SlicerProcessContract.KEY_ERROR)
                    ?: "The objects could not be arranged"
            }
            latestWorkerPid = response.getInt(SlicerProcessContract.KEY_PID)
            OrcaArrangement(
                lowerLeftMm = requireNotNull(
                    response.getFloatArray(SlicerProcessContract.KEY_ARRANGED_LOWER_LEFT),
                ) { "Slicer returned no arrangement" },
                sizesMm = requireNotNull(
                    response.getFloatArray(SlicerProcessContract.KEY_OBJECT_SIZES),
                ) { "Slicer returned no object sizes" },
                centersMm = requireNotNull(
                    response.getFloatArray(SlicerProcessContract.KEY_OBJECT_CENTERS),
                ) { "Slicer returned no object centers" },
                rotationZRadians = requireNotNull(
                    response.getFloatArray(SlicerProcessContract.KEY_ARRANGED_ROTATIONS),
                ) { "Slicer returned no object rotations" },
            )
        } catch (failure: Exception) {
            if (projectRequestCancellationRequested(requestId)) {
                throw ProjectEditCancelledException()
            }
            throw failure
        } finally {
            activeRequestId.compareAndSet(requestId, null)
            cancelledRequestId.clearMatchingSliceRequest(requestId)
        }
    }

    private fun sliceInternal(
        transformedModels: List<File>,
        supportPaintFiles: List<File?>,
        seamPaintFiles: List<File?>,
        multiColorPaintFiles: List<File?>,
        orcaSupportAnnotationFiles: List<File?>,
        orcaSeamAnnotationFiles: List<File?>,
        orcaMultiColorAnnotationFiles: List<File?>,
        variableLayerHeightFiles: List<File?>,
        processOverrideFiles: List<File?>,
        heightRangeModifierFiles: List<File?>,
        brimPointFiles: List<File?>,
        options: SliceOptions,
        inputFilenameBase: String,
        objectVolumeCounts: IntArray,
        filamentSlots: IntArray,
        volumeRoles: IntArray,
        volumeConfigFiles: List<File?>,
        layerPauseEvents: LayerPauseEvents,
        layerFilamentChanges: LayerFilamentChanges,
        layerCustomGCodeEvents: LayerCustomGCodeEvents,
        foregroundSession: ForegroundSliceSession?,
        cancellationRequested: () -> Boolean,
        maximumGcodeBytesForTest: Int?,
        onProgress: (Int) -> Unit,
        nonPlanarTop: Boolean = false,
    ): SliceOutcome {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Slicing must run outside the application main thread"
        }
        val context = DuckySlicerApplication.context()
        val requestId = foregroundSession?.requestId ?: UUID.randomUUID().toString()
        val modelPaths = transformedModels.map(File::getAbsolutePath)
        require(supportPaintFiles.size == transformedModels.size) { "Support paint count does not match models" }
        require(seamPaintFiles.size == transformedModels.size) { "Seam paint count does not match models" }
        require(multiColorPaintFiles.size == transformedModels.size) {
            "Multi-color paint count does not match models"
        }
        require(orcaSupportAnnotationFiles.size == transformedModels.size) {
            "Support annotation count does not match models"
        }
        require(orcaSeamAnnotationFiles.size == transformedModels.size) {
            "Seam annotation count does not match models"
        }
        require(orcaMultiColorAnnotationFiles.size == transformedModels.size) {
            "Multi-color annotation count does not match models"
        }
        require(
            objectVolumeCounts.isNotEmpty() &&
                objectVolumeCounts.all { it in 1..MAX_PROJECT_VOLUMES_PER_OBJECT } &&
                objectVolumeCounts.sum() == transformedModels.size,
        ) { "Object volume counts do not match models" }
        require(variableLayerHeightFiles.size == objectVolumeCounts.size) {
            "Variable layer height count does not match objects"
        }
        require(processOverrideFiles.size == objectVolumeCounts.size) {
            "Object settings count does not match objects"
        }
        require(heightRangeModifierFiles.size == objectVolumeCounts.size) {
            "Height range setting count does not match objects"
        }
        require(brimPointFiles.size == objectVolumeCounts.size) {
            "Brim point count does not match objects"
        }
        require(filamentSlots.size == transformedModels.size) { "Filament slot count does not match models" }
        require(volumeRoles.size == transformedModels.size) { "Volume role count does not match models" }
        require(volumeConfigFiles.size == transformedModels.size) {
            "Volume setting count does not match models"
        }
        val supportPaintPaths = supportPaintFiles.map { it?.absolutePath.orEmpty() }
        val seamPaintPaths = seamPaintFiles.map { it?.absolutePath.orEmpty() }
        val multiColorPaintPaths = multiColorPaintFiles.map { it?.absolutePath.orEmpty() }
        val orcaSupportAnnotationPaths = orcaSupportAnnotationFiles.map { it?.absolutePath.orEmpty() }
        val orcaSeamAnnotationPaths = orcaSeamAnnotationFiles.map { it?.absolutePath.orEmpty() }
        val orcaMultiColorAnnotationPaths = orcaMultiColorAnnotationFiles.map { it?.absolutePath.orEmpty() }
        val variableLayerHeightPaths = variableLayerHeightFiles.map { it?.absolutePath.orEmpty() }
        val processOverridePaths = processOverrideFiles.map { it?.absolutePath.orEmpty() }
        val heightRangeModifierPaths = heightRangeModifierFiles.map { it?.absolutePath.orEmpty() }
        val brimPointPaths = brimPointFiles.map { it?.absolutePath.orEmpty() }
        val volumeConfigPaths = volumeConfigFiles.map { it?.absolutePath.orEmpty() }
        val pausePrintZValues = layerPauseEvents.values.map(LayerPauseEvent::printZMm).toFloatArray()
        val pauseMessages = layerPauseEvents.values.map(LayerPauseEvent::message)
        val filamentChangePrintZValues = layerFilamentChanges.values
            .map(LayerFilamentChange::printZMm)
            .toFloatArray()
        val filamentChangeSlots = layerFilamentChanges.values
            .map(LayerFilamentChange::filamentSlot)
            .toIntArray()
        val customGCodePrintZValues = layerCustomGCodeEvents.values
            .map(LayerCustomGCodeEvent::printZMm)
            .toFloatArray()
        val customGCodeTypes = layerCustomGCodeEvents.values
            .map { it.kind.nativeValue }
            .toIntArray()
        val customGCodes = layerCustomGCodeEvents.values.map(LayerCustomGCodeEvent::gcode)
        require(
            filamentChangeSlots.all { it in options.resolvedFilamentSlots().indices },
        ) { "Layer filament change is unavailable" }
        require(
            safeGcodeFileName(inputFilenameBase).removeSuffix(".gcode") == inputFilenameBase
        ) { "Invalid input filename" }
        val optionsText = options.toProjectJson().toString()
        require(
            encodedRequestBytes(
                modelPaths + supportPaintPaths + seamPaintPaths + multiColorPaintPaths +
                    orcaSupportAnnotationPaths + orcaSeamAnnotationPaths +
                    orcaMultiColorAnnotationPaths +
                    variableLayerHeightPaths + processOverridePaths +
                    heightRangeModifierPaths + brimPointPaths +
                    volumeConfigPaths + pauseMessages + customGCodes + inputFilenameBase,
                optionsText,
            ) <=
                SlicerProcessContract.MAX_REQUEST_BYTES,
        ) {
            "Slice request is too large"
        }
        val request = Bundle().apply {
            putString(SlicerProcessContract.KEY_REQUEST_ID, requestId)
            putStringArrayList(
                SlicerProcessContract.KEY_MODEL_PATHS,
                ArrayList(modelPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_SUPPORT_PAINT_PATHS,
                ArrayList(supportPaintPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_SEAM_PAINT_PATHS,
                ArrayList(seamPaintPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_MULTI_COLOR_PAINT_PATHS,
                ArrayList(multiColorPaintPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_ORCA_SUPPORT_ANNOTATION_PATHS,
                ArrayList(orcaSupportAnnotationPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_ORCA_SEAM_ANNOTATION_PATHS,
                ArrayList(orcaSeamAnnotationPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_ORCA_MULTI_COLOR_ANNOTATION_PATHS,
                ArrayList(orcaMultiColorAnnotationPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_VARIABLE_LAYER_HEIGHT_PATHS,
                ArrayList(variableLayerHeightPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_PROCESS_OVERRIDE_PATHS,
                ArrayList(processOverridePaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_HEIGHT_RANGE_MODIFIER_PATHS,
                ArrayList(heightRangeModifierPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_BRIM_POINT_PATHS,
                ArrayList(brimPointPaths),
            )
            putStringArrayList(
                SlicerProcessContract.KEY_VOLUME_CONFIG_PATHS,
                ArrayList(volumeConfigPaths),
            )
            putFloatArray(SlicerProcessContract.KEY_LAYER_PAUSE_Z_VALUES, pausePrintZValues)
            putStringArrayList(SlicerProcessContract.KEY_LAYER_PAUSE_MESSAGES, ArrayList(pauseMessages))
            putFloatArray(
                SlicerProcessContract.KEY_LAYER_FILAMENT_CHANGE_Z_VALUES,
                filamentChangePrintZValues,
            )
            putIntArray(
                SlicerProcessContract.KEY_LAYER_FILAMENT_CHANGE_SLOTS,
                filamentChangeSlots,
            )
            putFloatArray(
                SlicerProcessContract.KEY_LAYER_CUSTOM_GCODE_Z_VALUES,
                customGCodePrintZValues,
            )
            putIntArray(
                SlicerProcessContract.KEY_LAYER_CUSTOM_GCODE_TYPES,
                customGCodeTypes,
            )
            putStringArrayList(
                SlicerProcessContract.KEY_LAYER_CUSTOM_GCODES,
                ArrayList(customGCodes),
            )
            putString(SlicerProcessContract.KEY_OPTIONS, optionsText)
            putBoolean(SlicerProcessContract.KEY_NONPLANAR_TOP, nonPlanarTop)
            putString(SlicerProcessContract.KEY_INPUT_FILENAME_BASE, inputFilenameBase)
            putIntArray(SlicerProcessContract.KEY_OBJECT_VOLUME_COUNTS, objectVolumeCounts)
            putIntArray(SlicerProcessContract.KEY_FILAMENT_SLOTS, filamentSlots)
            putIntArray(SlicerProcessContract.KEY_VOLUME_ROLES, volumeRoles)
            maximumGcodeBytesForTest?.let {
                putInt(SlicerProcessContract.KEY_MAXIMUM_GCODE_BYTES_FOR_TEST, it)
            }
        }
        if (foregroundSession == null) {
            check(activeRequestId.compareAndSet(null, requestId)) {
                "Another slice is already running"
            }
        } else {
            check(activeRequestId.get() == requestId) {
                "Foreground slice session is no longer active"
            }
        }
        try {
            if (cancellationRequested()) {
                cancelledRequestId.set(requestId)
                throw SlicingCancelledException()
            }
            val response = withWorker(context) { worker ->
                worker.request(
                    what = SlicerProcessContract.MESSAGE_SLICE,
                    data = request,
                    timeoutSeconds = SLICE_TIMEOUT_SECONDS,
                    onProgress = onProgress,
                )
            }
            if (response.getBoolean(SlicerProcessContract.KEY_CANCELED)) {
                throw SlicingCancelledException()
            }
            check(response.getBoolean(SlicerProcessContract.KEY_OK)) {
                response.getString(SlicerProcessContract.KEY_ERROR)
                    ?: "Slicer process returned no result"
            }
            latestWorkerPid = response.getInt(SlicerProcessContract.KEY_PID)
            return outcomeFromResponse(context, response)
        } catch (failure: Exception) {
            if (cancelledRequestId.get() == requestId) throw SlicingCancelledException()
            throw failure
        } finally {
            activeRequestId.compareAndSet(requestId, null)
            cancelledRequestId.clearMatchingSliceRequest(requestId)
        }
    }

    fun beginUserSlice(plateId: String): ForegroundSliceSession {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "A foreground slice must begin from visible UI"
        }
        require(plateId.length in 1..ProjectStore.MAX_ID_LENGTH) { "Invalid slice plate id" }
        val context = DuckySlicerApplication.context()
        val requestId = UUID.randomUUID().toString()
        check(activeRequestId.compareAndSet(null, requestId)) {
            "Another slicer operation is already running"
        }
        val session = try {
            ForegroundSliceSession.prepare(context, requestId, plateId)
        } catch (failure: Exception) {
            activeRequestId.compareAndSet(requestId, null)
            throw failure
        }
        return try {
            context.startForegroundService(SlicerProcessService.startSliceIntent(context, requestId))
            session
        } catch (failure: Exception) {
            activeRequestId.compareAndSet(requestId, null)
            session.abandon()
            throw failure
        }
    }

    fun recoverUserSlice(): ForegroundSliceSession? {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "A foreground slice must be recovered by the UI"
        }
        val session = ForegroundSliceSession.recover(DuckySlicerApplication.context()) ?: return null
        check(activeRequestId.compareAndSet(null, session.requestId)) {
            "Another slicer operation is already running"
        }
        return session
    }

    fun awaitRecoveredSlice(
        session: ForegroundSliceSession,
        onProgress: (Int) -> Unit,
    ): SliceOutcome {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Slice recovery must run outside the application main thread"
        }
        check(activeRequestId.get() == session.requestId) {
            "Foreground slice session is no longer active"
        }
        val context = session.context
        try {
            when (val record = ForegroundSliceStore.load(context)) {
                null -> error("Foreground slice checkpoint is unavailable")
                else -> when (record.phase) {
                    ForegroundSlicePhase.CANCELED -> throw SlicingCancelledException()
                    ForegroundSlicePhase.FAILED -> error("Foreground slice failed while the app was closed")
                    ForegroundSlicePhase.COMPLETED -> return requireNotNull(record.outcome)
                    ForegroundSlicePhase.ACTIVE -> Unit
                }
            }
            val response = withWorker(context) { worker ->
                worker.request(
                    what = SlicerProcessContract.MESSAGE_ATTACH,
                    data = Bundle().apply {
                        putString(SlicerProcessContract.KEY_REQUEST_ID, session.requestId)
                    },
                    timeoutSeconds = SLICE_TIMEOUT_SECONDS,
                    onProgress = onProgress,
                )
            }
            if (response.getBoolean(SlicerProcessContract.KEY_CANCELED)) {
                throw SlicingCancelledException()
            }
            check(response.getBoolean(SlicerProcessContract.KEY_OK)) {
                response.getString(SlicerProcessContract.KEY_ERROR)
                    ?: "Foreground slice could not be recovered"
            }
            latestWorkerPid = response.getInt(SlicerProcessContract.KEY_PID)
            return outcomeFromResponse(context, response)
        } catch (failure: Exception) {
            if (cancelledRequestId.get() == session.requestId) throw SlicingCancelledException()
            throw failure
        } finally {
            activeRequestId.compareAndSet(session.requestId, null)
            cancelledRequestId.clearMatchingSliceRequest(session.requestId)
        }
    }

    internal fun finishUserSlice(session: ForegroundSliceSession) {
        activeRequestId.compareAndSet(session.requestId, null)
        cancelledRequestId.clearMatchingSliceRequest(session.requestId)
        runCatching {
            session.context.startService(
                SlicerProcessService.finishSliceIntent(session.context, session.requestId),
            )
        }.onFailure {
            session.context.stopService(Intent(session.context, SlicerProcessService::class.java))
        }
    }

    /** Marks and cancels only the project-edit request with this exact identifier. */
    fun cancelProjectRequestAsync(requestId: String): Boolean {
        if (!isValidRequestId(requestId)) return false
        cancelledProjectRequestIds.add(requestId)
        if (activeRequestId.get() != requestId) return true
        Thread(
            { cancelProjectRequest(requestId) },
            "DuckySlicer project cancellation",
        ).apply {
            isDaemon = true
            start()
        }
        return true
    }

    internal fun projectRequestCancellationRequested(requestId: String): Boolean =
        requestId in cancelledProjectRequestIds

    internal fun releaseProjectRequest(requestId: String) {
        cancelledProjectRequestIds.remove(requestId)
        if (activeRequestId.get() != requestId) {
            cancelledRequestId.clearMatchingSliceRequest(requestId)
        }
    }

    private fun cancelProjectRequest(requestId: String): Boolean {
        if (activeRequestId.get() != requestId) return false
        cancelledRequestId.set(requestId)
        return cancelMatchingRequest(requestId)
    }

    private fun cancelMatchingRequest(requestId: String): Boolean {
        return runCatching {
            withWorker(DuckySlicerApplication.context()) { worker ->
                repeat(REQUEST_CANCEL_BIND_RETRIES) {
                    if (activeRequestId.get() != requestId) return@withWorker true
                    val response = worker.request(
                        what = SlicerProcessContract.MESSAGE_CANCEL,
                        data = Bundle().apply {
                            putString(SlicerProcessContract.KEY_REQUEST_ID, requestId)
                        },
                        timeoutSeconds = CONNECTION_TIMEOUT_SECONDS,
                    )
                    if (response.getBoolean(SlicerProcessContract.KEY_OK)) {
                        return@withWorker true
                    }
                    Thread.sleep(REQUEST_CANCEL_RETRY_MILLIS)
                }
                activeRequestId.get() != requestId
            }
        }.getOrDefault(activeRequestId.get() != requestId)
    }

    private fun throwIfProjectRequestCanceled(requestId: String) {
        if (projectRequestCancellationRequested(requestId)) {
            throw ProjectEditCancelledException()
        }
    }

    private fun requireValidRequestId(requestId: String) {
        require(isValidRequestId(requestId)) { "Slicer request id is invalid" }
    }

    private fun isValidRequestId(requestId: String): Boolean =
        requestId.length in 1..SlicerProcessService.MAX_REQUEST_ID_LENGTH &&
            requestId.none(Char::isISOControl)

    /** Cancels only the retained foreground slice represented by this exact session. */
    fun cancelUserSliceAsync(session: ForegroundSliceSession): Boolean {
        val requestId = session.requestId
        val active = activeRequestId.get() == requestId
        val checkpointed = runCatching(session::requestCancellation).getOrDefault(false)
        if (!active && !checkpointed) return false
        runCatching {
            session.context.startService(
                SlicerProcessService.cancelSliceIntent(session.context, requestId),
            )
        }
        if (activeRequestId.get() != requestId) return true
        cancelledRequestId.set(requestId)
        Thread({ cancelMatchingRequest(requestId) }, "DuckySlicer cancellation").apply {
            isDaemon = true
            start()
        }
        return true
    }

    internal fun lastWorkerPid(): Int = latestWorkerPid

    @Suppress("DEPRECATION")
    internal fun workerIsForegroundForTest(context: Context): Boolean {
        check(BuildConfig.DEBUG) { "Foreground service inspection is available only in debug builds" }
        val manager = context.getSystemService(ActivityManager::class.java)
        return manager.getRunningServices(32).any { running ->
            running.service.className == SlicerProcessService::class.java.name && running.foreground
        }
    }

    internal fun cancelFromNotificationForTest(session: ForegroundSliceSession): Boolean {
        check(BuildConfig.DEBUG) { "Notification cancellation is available only in debug builds" }
        if (!session.isCurrent()) return false
        return session.context.startService(
            SlicerProcessService.cancelSliceIntent(session.context, session.requestId),
        ) != null
    }

    internal fun cancelRequestForTest(requestId: String): Boolean {
        check(BuildConfig.DEBUG) { "Exact request cancellation is available only in debug builds" }
        if (!isValidRequestId(requestId) || activeRequestId.get() != requestId) return false
        cancelledRequestId.set(requestId)
        return cancelMatchingRequest(requestId)
    }

    internal fun terminateWorkerForTest(context: Context): Int {
        check(BuildConfig.DEBUG) { "Worker termination is available only in debug builds" }
        val worker = BoundWorker(context.applicationContext)
        try {
            worker.connect()
            val response = worker.request(
                what = SlicerProcessContract.MESSAGE_TERMINATE_FOR_TEST,
                timeoutSeconds = CONNECTION_TIMEOUT_SECONDS,
            )
            val pid = response.getInt(SlicerProcessContract.KEY_PID)
            check(pid > 0 && pid != Process.myPid()) { "Invalid worker process" }
            check(worker.awaitDeath(CONNECTION_TIMEOUT_SECONDS)) { "Slicer worker did not stop" }
            return pid
        } finally {
            worker.close()
        }
    }

    internal fun cancellationProbeForTest(
        onStarted: () -> Unit,
        requestId: String = UUID.randomUUID().toString(),
    ) {
        check(BuildConfig.DEBUG) { "Cancellation probe is available only in debug builds" }
        requireValidRequestId(requestId)
        throwIfProjectRequestCanceled(requestId)
        check(activeRequestId.compareAndSet(null, requestId)) {
            "Another slice is already running"
        }
        try {
            throwIfProjectRequestCanceled(requestId)
            withWorker(DuckySlicerApplication.context()) { worker ->
                worker.request(
                    what = SlicerProcessContract.MESSAGE_BLOCK_FOR_TEST,
                    data = Bundle().apply {
                        putString(SlicerProcessContract.KEY_REQUEST_ID, requestId)
                    },
                    timeoutSeconds = TEST_PROBE_TIMEOUT_SECONDS,
                    onProgress = { progress -> if (progress > 0) onStarted() },
                )
            }
            error("Cancellation probe completed unexpectedly")
        } catch (failure: Exception) {
            if (projectRequestCancellationRequested(requestId)) {
                throw ProjectEditCancelledException()
            }
            if (cancelledRequestId.get() == requestId) throw SlicingCancelledException()
            throw failure
        } finally {
            activeRequestId.compareAndSet(requestId, null)
            cancelledRequestId.clearMatchingSliceRequest(requestId)
        }
    }

    internal fun workerHealthForTest(context: Context): Int {
        check(BuildConfig.DEBUG) { "Worker health is available only in debug builds" }
        val response = withWorker(context.applicationContext) { worker ->
            worker.request(
                what = SlicerProcessContract.MESSAGE_HEALTH,
                timeoutSeconds = CONNECTION_TIMEOUT_SECONDS,
            )
        }
        check(response.getBoolean(SlicerProcessContract.KEY_OK)) { "Slicer worker is unhealthy" }
        return response.getInt(SlicerProcessContract.KEY_PID)
    }

    private inline fun <T> withWorker(context: Context, block: (BoundWorker) -> T): T {
        var lastConnectionFailure: SlicerServiceConnectionException? = null
        repeat(WORKER_CONNECTION_ATTEMPTS) { attempt ->
            val worker = BoundWorker(context.applicationContext)
            try {
                worker.connect()
                return block(worker)
            } catch (failure: SlicerServiceConnectionException) {
                lastConnectionFailure = failure
                if (attempt == WORKER_CONNECTION_ATTEMPTS - 1) throw failure
            } finally {
                worker.close()
            }
            try {
                Thread.sleep(WORKER_CONNECTION_RETRY_MILLIS)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException(
                    "Slicer service connection retry was interrupted",
                    interrupted,
                )
            }
        }
        throw checkNotNull(lastConnectionFailure)
    }

    private fun validateOutput(context: Context, path: String?): File {
        val output = File(requireNotNull(path) { "Slicer output path is unavailable" }).canonicalFile
        val outputRoot = File(context.filesDir, SlicerProcessContract.OUTPUT_DIRECTORY).canonicalFile
        check(output.isFile && output.length() > 0L && output.isInside(outputRoot)) {
            "Slicer output is unavailable"
        }
        return output
    }

    private fun outcomeFromResponse(context: Context, response: Bundle): SliceOutcome =
        SliceOutcome(
            output = validateOutput(
                context,
                response.getString(SlicerProcessContract.KEY_OUTPUT_PATH),
            ),
            layers = response.getInt(SlicerProcessContract.KEY_LAYERS),
            estimatedSeconds = response.getFloat(SlicerProcessContract.KEY_ESTIMATED_SECONDS),
            filamentMm = response.getFloat(SlicerProcessContract.KEY_FILAMENT_MM),
            filamentGrams = response.getFloat(SlicerProcessContract.KEY_FILAMENT_GRAMS),
            suggestedName = safeGcodeFileName(
                response.getString(SlicerProcessContract.KEY_SUGGESTED_FILENAME).orEmpty(),
                "model",
            ),
            warnings = parseSliceWarningCodes(
                response.getStringArrayList(SlicerProcessContract.KEY_WARNING_CODES).orEmpty(),
            ),
            topCorrection = response.topCorrection(),
        ).also {
            check(it.isRestorableFrom(context.filesDir)) { "Slicer result is invalid" }
        }

    private class BoundWorker(
        private val context: Context,
    ) : ServiceConnection {
        private val connected = CountDownLatch(1)
        private val died = CountDownLatch(1)
        private var bound = false

        @Volatile
        private var binder: IBinder? = null

        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
            connected.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
            died.countDown()
        }

        override fun onBindingDied(name: ComponentName?) {
            binder = null
            died.countDown()
            connected.countDown()
        }

        override fun onNullBinding(name: ComponentName?) {
            binder = null
            connected.countDown()
        }

        fun connect() {
            bound = context.bindService(
                Intent(context, SlicerProcessService::class.java),
                this,
                Context.BIND_AUTO_CREATE,
            )
            if (!bound) {
                throw SlicerServiceConnectionException("Slicer service could not be started")
            }
            if (!connected.await(CONNECTION_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw SlicerServiceConnectionException("Slicer service connection timed out")
            }
            if (binder == null) {
                throw SlicerServiceConnectionException("Slicer service connection failed")
            }
        }

        fun request(
            what: Int,
            data: Bundle = Bundle.EMPTY,
            timeoutSeconds: Long,
            onProgress: (Int) -> Unit = {},
        ): Bundle {
            val activeBinder = checkNotNull(binder) { "Slicer service is disconnected" }
            val completed = CountDownLatch(1)
            val binderDied = AtomicBoolean(false)
            var response: Bundle? = null
            val deathRecipient = IBinder.DeathRecipient {
                binderDied.set(true)
                died.countDown()
                completed.countDown()
            }
            activeBinder.linkToDeath(deathRecipient, 0)
            val reply = Messenger(
                Handler(replyThread.looper) { message ->
                    when (message.what) {
                        SlicerProcessContract.MESSAGE_PROGRESS -> {
                            onProgress(message.arg1.coerceIn(0, 100))
                            true
                        }
                        SlicerProcessContract.MESSAGE_RESULT -> {
                            response = message.data
                            completed.countDown()
                            true
                        }
                        else -> false
                    }
                },
            )
            try {
                Messenger(activeBinder).send(
                    Message.obtain(null, what).apply {
                        this.data = data
                        replyTo = reply
                    },
                )
                val finished = try {
                    completed.await(timeoutSeconds, TimeUnit.SECONDS)
                } catch (interrupted: InterruptedException) {
                    cancelAbandonedWork(activeBinder, what, data)
                    Thread.currentThread().interrupt()
                    throw IllegalStateException("Slicer service request was interrupted", interrupted)
                }
                if (!finished) {
                    cancelAbandonedWork(activeBinder, what, data)
                    error("Slicer service request timed out")
                }
                check(!binderDied.get()) { "Slicer process stopped unexpectedly" }
                return requireNotNull(response) { "Slicer service returned no result" }
            } catch (error: RemoteException) {
                throw IllegalStateException("Slicer process stopped unexpectedly", error)
            } finally {
                if (activeBinder.isBinderAlive) {
                    activeBinder.unlinkToDeath(deathRecipient, 0)
                }
            }
        }

        private fun cancelAbandonedWork(activeBinder: IBinder, what: Int, data: Bundle) {
            val cancellable = what == SlicerProcessContract.MESSAGE_SLICE ||
                what == SlicerProcessContract.MESSAGE_AUTO_ORIENT ||
                what == SlicerProcessContract.MESSAGE_AUTO_ARRANGE ||
                what == SlicerProcessContract.MESSAGE_NORMALIZE_MODEL ||
                what == SlicerProcessContract.MESSAGE_SPLIT_MODEL ||
                what == SlicerProcessContract.MESSAGE_SPLIT_MODEL_VOLUME ||
                what == SlicerProcessContract.MESSAGE_CUT_MODEL ||
                what == SlicerProcessContract.MESSAGE_SIMPLIFY_MODEL ||
                what == SlicerProcessContract.MESSAGE_CREATE_PRIMITIVE ||
                what == SlicerProcessContract.MESSAGE_EXPORT_THREE_MF ||
                what == SlicerProcessContract.MESSAGE_EXPORT_STL ||
                what == SlicerProcessContract.MESSAGE_CALCULATE_PURGE_VOLUMES ||
                what == SlicerProcessContract.MESSAGE_BLOCK_FOR_TEST
            if (!cancellable) return
            val requestId = data.getString(SlicerProcessContract.KEY_REQUEST_ID) ?: return
            runCatching {
                Messenger(activeBinder).send(
                    Message.obtain(null, SlicerProcessContract.MESSAGE_CANCEL).apply {
                        this.data = Bundle().apply {
                            putString(SlicerProcessContract.KEY_REQUEST_ID, requestId)
                        }
                    },
                )
            }
        }

        fun awaitDeath(timeoutSeconds: Long): Boolean =
            died.await(timeoutSeconds, TimeUnit.SECONDS)

        fun close() {
            if (!bound) return
            bound = false
            try {
                context.unbindService(this)
            } catch (_: IllegalArgumentException) {
                // A crashed remote process may already have removed the binding.
            }
        }
    }

    private class SlicerServiceConnectionException(message: String) :
        IllegalStateException(message)

    private const val CONNECTION_TIMEOUT_SECONDS = 10L
    private const val WORKER_CONNECTION_ATTEMPTS = 2
    private const val WORKER_CONNECTION_RETRY_MILLIS = 100L
    private const val REQUEST_CANCEL_BIND_RETRIES = 100
    private const val REQUEST_CANCEL_RETRY_MILLIS = 10L
    private const val ARRANGEMENT_TIMEOUT_SECONDS = 5L * 60L
    private const val MODEL_NORMALIZATION_TIMEOUT_SECONDS = 5L * 60L
    private const val ORIENTATION_TIMEOUT_SECONDS = 5L * 60L
    private const val PURGE_CALCULATION_TIMEOUT_SECONDS = 30L
    private const val SLICE_TIMEOUT_SECONDS = 30L * 60L
    private const val TEST_PROBE_TIMEOUT_SECONDS = 60L
    private const val TEST_MINIMUM_GCODE_BYTES = 16 * 1_024
    private const val PRODUCTION_MAXIMUM_GCODE_BYTES = 1_073_741_824
    private const val MINIMUM_SIMPLIFIED_TRIANGLES = 4
    private const val MAXIMUM_SIMPLIFIED_TRIANGLES = 10_000_000
}

internal class ForegroundSliceSession internal constructor(
    internal val context: Context,
    internal val requestId: String,
    internal val plateId: String? = null,
) : AutoCloseable {
    private val cancellationFile = File(context.filesDir, CANCELLATION_FILE)

    internal fun cancellationRequested(): Boolean = wasCanceled(context, requestId)

    internal fun isCurrent(): Boolean =
        ForegroundSliceStore.load(context)?.requestId == requestId

    internal fun requestCancellation(): Boolean = markCanceled(context, requestId)

    override fun close() {
        SlicerProcessClient.finishUserSlice(this)
        if (cancellationRequested()) cancellationFile.delete()
        ForegroundSliceStore.remove(context, requestId)
    }

    internal fun abandon() {
        if (cancellationRequested()) cancellationFile.delete()
        ForegroundSliceStore.remove(context, requestId)
    }

    internal companion object {
        private const val CANCELLATION_FILE = "foreground-slice.cancel"
        private const val MAX_CANCELLATION_BYTES = 128L

        fun prepare(
            context: Context,
            requestId: String,
            plateId: String,
        ): ForegroundSliceSession =
            ForegroundSliceSession(context, requestId, plateId).also { session ->
                check(!session.cancellationFile.exists() || session.cancellationFile.delete()) {
                    "Slice cancellation state is unavailable"
                }
                ForegroundSliceStore.begin(context, requestId, plateId)
            }

        fun recover(context: Context): ForegroundSliceSession? =
            ForegroundSliceStore.load(context)?.let { record ->
                ForegroundSliceSession(context, record.requestId, record.plateId)
            }

        fun markCanceled(context: Context, requestId: String): Boolean {
            if (ForegroundSliceStore.load(context)?.requestId != requestId) return false
            FileOutputStream(File(context.filesDir, CANCELLATION_FILE)).use { output ->
                output.write(requestId.toByteArray(Charsets.UTF_8))
                output.flush()
                output.fd.sync()
            }
            ForegroundSliceStore.mark(context, requestId, ForegroundSlicePhase.CANCELED)
            return true
        }

        fun wasCanceled(context: Context, requestId: String): Boolean = runCatching {
            val cancellationFile = File(context.filesDir, CANCELLATION_FILE)
            val fileCanceled = cancellationFile.isFile &&
                cancellationFile.length() in 1..MAX_CANCELLATION_BYTES &&
                cancellationFile.readText(Charsets.UTF_8).trim() == requestId
            val checkpointCanceled = ForegroundSliceStore.load(context)?.let { record ->
                record.requestId == requestId && record.phase == ForegroundSlicePhase.CANCELED
            } == true
            fileCanceled || checkpointCanceled
        }.getOrDefault(false)
    }
}

internal class SlicingCancelledException : Exception("Slicing was cancelled")
internal class ProjectEditCancelledException : Exception("Project edit was cancelled")

internal class ModelNotSplittableException : Exception("model_not_splittable")
internal class ModelNotCuttableException : Exception("model_not_cuttable")

internal data class OrcaImportedObject(
    val file: File,
    val displayName: String,
    val centerXmm: Float,
    val centerYmm: Float,
)

internal data class OrcaImportedProjectVolume(
    val file: File,
    val displayName: String,
    val filamentSlot: Int,
    val role: ProjectVolumeRole = ProjectVolumeRole.MODEL_PART,
    val config: ProjectVolumeConfig = ProjectVolumeConfig(),
    val orcaFacetAnnotations: OrcaFacetAnnotations = OrcaFacetAnnotations(),
)

internal data class OrcaImportedProjectObject(
    val volumes: List<OrcaImportedProjectVolume>,
    val displayName: String,
    val centerXmm: Float,
    val centerYmm: Float,
    val objectConfig: ProjectVolumeConfig = ProjectVolumeConfig(),
    val heightRanges: List<OrcaImportedHeightRange> = emptyList(),
)

internal data class OrcaImportedHeightRange(
    val start: Float,
    val end: Float,
    val config: ProjectVolumeConfig,
)

private data class OrcaImportedProjectVolumeRecord(
    val volume: OrcaImportedProjectVolume,
    val objectName: String,
    val centerXmm: Float,
    val centerYmm: Float,
)

private const val MAX_MODEL_COORDINATE_MM = 1_000_000f
internal const val THREE_MF_EXPORT_DIRECTORY_PREFIX = "three-mf-export-"
internal const val THREE_MF_EXPORT_FILE_NAME = "project.3mf"
internal const val STL_EXPORT_DIRECTORY_PREFIX = "stl-export-"

class SlicerProcessService : Service() {
    private val activeRequestId = AtomicReference<String?>(null)
    private val cancelledRequestId = AtomicReference<String?>(null)
    private val activeReply = AtomicReference<Messenger?>(null)
    private val foregroundRequestId = AtomicReference<String?>(null)
    private val completedForegroundResult = AtomicReference<Bundle?>(null)
    @Volatile
    private var foregroundProgress = 0
    private val sliceThreadDelegate = lazy {
        HandlerThread("DuckySlicer native work").apply { start() }
    }
    private val sliceThread by sliceThreadDelegate
    private val sliceHandler by lazy { Handler(sliceThread.looper) }
    private val mainHandler = Handler(Looper.getMainLooper()) { message ->
        handleMessage(message)
        true
    }
    private val messenger = Messenger(mainHandler)
    private val artifactStore by lazy {
        SliceArtifactStore(
            filesDir,
            transientRoots = listOf(
                filesDir,
                cacheDir,
                ProjectStore.modelStorageRoot(filesDir),
            ),
        )
    }

    override fun onCreate() {
        super.onCreate()
        runCatching { artifactStore.recover() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requestId = intent?.getStringExtra(EXTRA_REQUEST_ID)
        if (requestId != null && requestId.length in 1..MAX_REQUEST_ID_LENGTH) {
            when (intent.action) {
                ACTION_START_SLICE -> beginForegroundSlice(requestId)
                ACTION_CANCEL_SLICE -> cancelFromNotification(requestId)
                ACTION_FINISH_SLICE -> finishForegroundSlice(requestId)
            }
        }
        // A delayed cancel or finish for an older job must not stop the current one.
        if (foregroundRequestId.get() == null) stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        val abandonedRequestId = activeRequestId.get()
        if (
            abandonedRequestId != null &&
            foregroundRequestId.get() != abandonedRequestId
        ) {
            mainHandler.post {
                if (
                    activeRequestId.get() == abandonedRequestId &&
                    foregroundRequestId.get() != abandonedRequestId
                ) {
                    Process.killProcess(Process.myPid())
                }
            }
        }
        return false
    }

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
        if (activeRequestId.get() != null) {
            Process.killProcess(Process.myPid())
        } else if (sliceThreadDelegate.isInitialized()) {
            sliceThread.quitSafely()
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val requestId = foregroundRequestId.get()
        if (requestId != null) {
            activeReply.getAndSet(null)?.let { reply ->
                send(
                    reply,
                    SlicerProcessContract.MESSAGE_RESULT,
                    data = failure("Slicing timed out"),
                )
            }
            cancelledRequestId.set(requestId)
            runCatching {
                ForegroundSliceStore.mark(this, requestId, ForegroundSlicePhase.FAILED)
            }
            finishForegroundSlice(requestId)
        }
        stopSelf(startId)
        if (activeRequestId.get() != null) Process.killProcess(Process.myPid())
    }

    private fun beginForegroundSlice(requestId: String) {
        val current = foregroundRequestId.get()
        if (current != null && current != requestId) return
        if (current == null && !foregroundRequestId.compareAndSet(null, requestId)) return
        foregroundProgress = 0
        completedForegroundResult.set(null)
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.slice_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.slice_notification_channel_summary)
                setShowBadge(false)
            },
        )
        val notification = sliceNotification(requestId, progress = 0, canceling = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun sliceNotification(
        requestId: String,
        progress: Int,
        canceling: Boolean,
    ): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            OPEN_APP_REQUEST_CODE,
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = PendingIntent.getService(
            this,
            CANCEL_REQUEST_CODE,
            cancelSliceIntent(this, requestId),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when {
            canceling -> getString(R.string.slice_notification_canceling)
            progress <= 0 -> getString(R.string.slice_notification_preparing)
            else -> getString(R.string.slice_notification_progress, progress.coerceIn(0, 100))
        }
        return Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_slice_notification)
            .setContentTitle(getString(R.string.slice_notification_title))
            .setContentText(text)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(!canceling)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0 && !canceling)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_slice_notification),
                    getString(R.string.cancel),
                    cancelIntent,
                ).build(),
            )
            .build()
    }

    private fun updateForegroundSlice(requestId: String, progress: Int, canceling: Boolean = false) {
        if (foregroundRequestId.get() != requestId) return
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_ID,
            sliceNotification(requestId, progress, canceling),
        )
    }

    private fun finishForegroundSlice(requestId: String) {
        if (!foregroundRequestId.clearMatchingSliceRequest(requestId)) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cancelFromNotification(requestId: String) {
        if (foregroundRequestId.get() != requestId) return
        runCatching { ForegroundSliceSession.markCanceled(this, requestId) }
        if (activeRequestId.get() != requestId) {
            finishForegroundSlice(requestId)
            return
        }
        cancelledRequestId.set(requestId)
        updateForegroundSlice(requestId, progress = 0, canceling = true)
        activeReply.getAndSet(null)?.let { reply ->
            send(
                reply,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Slicing was canceled").apply {
                    putBoolean(SlicerProcessContract.KEY_CANCELED, true)
                },
            )
        }
        mainHandler.postDelayed(
            {
                if (cancelledRequestId.get() == requestId) {
                    Process.killProcess(Process.myPid())
                }
            },
            CANCEL_PROCESS_DELAY_MILLIS,
        )
    }

    private fun handleMessage(message: Message) {
        when (message.what) {
            SlicerProcessContract.MESSAGE_SLICE -> startWork(message, WorkOperation.SLICE)
            SlicerProcessContract.MESSAGE_AUTO_ORIENT -> startWork(message, WorkOperation.AUTO_ORIENT)
            SlicerProcessContract.MESSAGE_AUTO_ARRANGE -> startWork(message, WorkOperation.AUTO_ARRANGE)
            SlicerProcessContract.MESSAGE_NORMALIZE_MODEL ->
                startWork(message, WorkOperation.NORMALIZE_MODEL)
            SlicerProcessContract.MESSAGE_SPLIT_MODEL ->
                startWork(message, WorkOperation.SPLIT_MODEL)
            SlicerProcessContract.MESSAGE_SPLIT_MODEL_VOLUME ->
                startWork(message, WorkOperation.SPLIT_MODEL_VOLUME)
            SlicerProcessContract.MESSAGE_CUT_MODEL ->
                startWork(message, WorkOperation.CUT_MODEL)
            SlicerProcessContract.MESSAGE_SIMPLIFY_MODEL ->
                startWork(message, WorkOperation.SIMPLIFY_MODEL)
            SlicerProcessContract.MESSAGE_CREATE_PRIMITIVE ->
                startWork(message, WorkOperation.CREATE_PRIMITIVE)
            SlicerProcessContract.MESSAGE_EXPORT_THREE_MF ->
                startWork(message, WorkOperation.EXPORT_THREE_MF)
            SlicerProcessContract.MESSAGE_EXPORT_STL ->
                startWork(message, WorkOperation.EXPORT_STL)
            SlicerProcessContract.MESSAGE_CALCULATE_PURGE_VOLUMES ->
                startWork(message, WorkOperation.CALCULATE_PURGE_VOLUMES)
            SlicerProcessContract.MESSAGE_ATTACH -> attachToForegroundSlice(message)
            SlicerProcessContract.MESSAGE_CANCEL -> cancelWork(message)
            SlicerProcessContract.MESSAGE_HEALTH -> send(
                message.replyTo,
                SlicerProcessContract.MESSAGE_RESULT,
                data = Bundle().apply {
                    putBoolean(SlicerProcessContract.KEY_OK, true)
                    putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                },
            )
            SlicerProcessContract.MESSAGE_TERMINATE_FOR_TEST -> {
                val result = if (BuildConfig.DEBUG) {
                    Bundle().apply {
                        putBoolean(SlicerProcessContract.KEY_OK, true)
                        putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                    }
                } else {
                    failure("Worker termination is unavailable")
                }
                send(message.replyTo, SlicerProcessContract.MESSAGE_RESULT, data = result)
                if (BuildConfig.DEBUG) {
                    Handler(Looper.getMainLooper()).post { Process.killProcess(Process.myPid()) }
                }
            }
            SlicerProcessContract.MESSAGE_BLOCK_FOR_TEST -> {
                if (BuildConfig.DEBUG) {
                    startWork(message, WorkOperation.TEST_PROBE)
                } else {
                    send(
                        message.replyTo,
                        SlicerProcessContract.MESSAGE_RESULT,
                        data = failure("Cancellation probe is unavailable"),
                    )
                }
            }
            else -> send(
                message.replyTo,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Unsupported slicer operation"),
            )
        }
    }

    private fun attachToForegroundSlice(message: Message) {
        val requestId = message.data.getString(SlicerProcessContract.KEY_REQUEST_ID)
        if (requestId == null || requestId.length !in 1..MAX_REQUEST_ID_LENGTH) {
            send(
                message.replyTo,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Foreground slice request id is invalid"),
            )
            return
        }
        val record = ForegroundSliceStore.load(this)
        if (record == null || record.requestId != requestId) {
            send(
                message.replyTo,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Foreground slice checkpoint is unavailable"),
            )
            return
        }
        when (record.phase) {
            ForegroundSlicePhase.COMPLETED -> {
                send(
                    message.replyTo,
                    SlicerProcessContract.MESSAGE_RESULT,
                    data = success(requireNotNull(record.outcome)),
                )
                return
            }
            ForegroundSlicePhase.CANCELED -> {
                send(
                    message.replyTo,
                    SlicerProcessContract.MESSAGE_RESULT,
                    data = failure("Slicing was canceled").apply {
                        putBoolean(SlicerProcessContract.KEY_CANCELED, true)
                    },
                )
                return
            }
            ForegroundSlicePhase.FAILED -> {
                send(
                    message.replyTo,
                    SlicerProcessContract.MESSAGE_RESULT,
                    data = failure("Foreground slice failed while the app was closed"),
                )
                return
            }
            ForegroundSlicePhase.ACTIVE -> Unit
        }
        completedForegroundResult.get()?.let { result ->
            send(message.replyTo, SlicerProcessContract.MESSAGE_RESULT, data = Bundle(result))
            return
        }
        if (
            foregroundRequestId.get() != requestId ||
            activeRequestId.get() != requestId
        ) {
            send(
                message.replyTo,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Foreground slice worker is unavailable"),
            )
            return
        }
        activeReply.set(message.replyTo)
        send(
            message.replyTo,
            SlicerProcessContract.MESSAGE_PROGRESS,
            foregroundProgress.coerceIn(0, 100),
        )
        completedForegroundResult.get()?.let { result ->
            if (activeReply.compareAndSet(message.replyTo, null)) {
                send(message.replyTo, SlicerProcessContract.MESSAGE_RESULT, data = Bundle(result))
            }
        }
    }

    private fun startWork(message: Message, operation: WorkOperation) {
        val requestId = message.data.getString(SlicerProcessContract.KEY_REQUEST_ID)
        if (requestId == null || requestId.length !in 1..MAX_REQUEST_ID_LENGTH) {
            send(
                message.replyTo,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Slicer request id is invalid"),
            )
            return
        }
        if (
            operation == WorkOperation.SLICE &&
            ForegroundSliceSession.wasCanceled(this, requestId)
        ) {
            send(
                message.replyTo,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Slicing was canceled").apply {
                    putBoolean(SlicerProcessContract.KEY_CANCELED, true)
                },
            )
            return
        }
        if (!activeRequestId.compareAndSet(null, requestId)) {
            send(
                message.replyTo,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Another slicer operation is already running"),
            )
            return
        }
        cancelledRequestId.set(null)
        val requestData = Bundle(message.data)
        val reply = message.replyTo
        if (operation == WorkOperation.SLICE) activeReply.set(reply)
        val accepted = sliceHandler.post {
            val result = when (operation) {
                WorkOperation.TEST_PROBE -> runCancellationProbe(reply)
                WorkOperation.AUTO_ORIENT -> runAutoOrient(requestData)
                WorkOperation.AUTO_ARRANGE -> runAutoArrange(requestData)
                WorkOperation.NORMALIZE_MODEL -> runNormalizeModel(requestData)
                WorkOperation.SPLIT_MODEL -> runSplitModel(requestData)
                WorkOperation.SPLIT_MODEL_VOLUME -> runSplitModelVolume(requestData)
                WorkOperation.CUT_MODEL -> runCutModel(requestData)
                WorkOperation.SIMPLIFY_MODEL -> runSimplifyModel(requestData)
                WorkOperation.CREATE_PRIMITIVE -> runCreatePrimitive(requestData)
                WorkOperation.EXPORT_THREE_MF -> runExportThreeMf(requestData)
                WorkOperation.EXPORT_STL -> runExportStl(requestData)
                WorkOperation.CALCULATE_PURGE_VOLUMES -> runCalculatePurgeVolumes(requestData)
                WorkOperation.SLICE -> runSlice(requestData) { percent ->
                    foregroundProgress = maxOf(foregroundProgress, percent.coerceIn(0, 100))
                    mainHandler.post { updateForegroundSlice(requestId, percent) }
                    send(
                        activeReply.get() ?: reply,
                        SlicerProcessContract.MESSAGE_PROGRESS,
                        percent,
                    )
                }
            }
            if (cancelledRequestId.get() == requestId) return@post
            if (
                operation == WorkOperation.SLICE &&
                foregroundRequestId.get() == requestId
            ) {
                checkpointForegroundResult(requestId, result)
                completedForegroundResult.set(Bundle(result))
            }
            if (activeRequestId.compareAndSet(requestId, null)) {
                val resultReply = if (operation == WorkOperation.SLICE) {
                    activeReply.getAndSet(null) ?: reply
                } else {
                    reply
                }
                send(resultReply, SlicerProcessContract.MESSAGE_RESULT, data = result)
                if (operation == WorkOperation.SLICE) {
                    mainHandler.post {
                        updateForegroundSlice(requestId, progress = 100)
                        scheduleForegroundCompletionGuard(requestId)
                    }
                }
            }
        }
        if (accepted && operation == WorkOperation.SLICE) scheduleStorageGuard(requestId)
        if (!accepted) {
            activeRequestId.compareAndSet(requestId, null)
            activeReply.compareAndSet(reply, null)
            val rejected = failure("Slicer worker thread is unavailable")
            if (
                operation == WorkOperation.SLICE &&
                foregroundRequestId.get() == requestId
            ) {
                runCatching {
                    ForegroundSliceStore.mark(this, requestId, ForegroundSlicePhase.FAILED)
                }
                completedForegroundResult.set(Bundle(rejected))
            }
            send(
                reply,
                SlicerProcessContract.MESSAGE_RESULT,
                data = rejected,
            )
            if (operation == WorkOperation.SLICE) finishForegroundSlice(requestId)
        }
    }

    private fun scheduleStorageGuard(requestId: String) {
        mainHandler.postDelayed(
            object : Runnable {
                override fun run() {
                    if (activeRequestId.get() != requestId || cancelledRequestId.get() == requestId) {
                        return
                    }
                    if (artifactStore.activeOutputIsUnsafe()) {
                        Process.killProcess(Process.myPid())
                        return
                    }
                    mainHandler.postDelayed(this, STORAGE_GUARD_INTERVAL_MILLIS)
                }
            },
            STORAGE_GUARD_INTERVAL_MILLIS,
        )
    }

    private fun checkpointForegroundResult(requestId: String, result: Bundle) {
        runCatching {
            if (result.getBoolean(SlicerProcessContract.KEY_OK)) {
                ForegroundSliceStore.complete(
                    this,
                    requestId,
                    SliceOutcome(
                        output = File(
                            requireNotNull(
                                result.getString(SlicerProcessContract.KEY_OUTPUT_PATH),
                            ) { "Foreground slice output is unavailable" },
                        ),
                        layers = result.getInt(SlicerProcessContract.KEY_LAYERS),
                        estimatedSeconds = result.getFloat(
                            SlicerProcessContract.KEY_ESTIMATED_SECONDS,
                        ),
                        filamentMm = result.getFloat(SlicerProcessContract.KEY_FILAMENT_MM),
                        filamentGrams = result.getFloat(
                            SlicerProcessContract.KEY_FILAMENT_GRAMS,
                        ),
                        suggestedName = safeGcodeFileName(
                            result.getString(SlicerProcessContract.KEY_SUGGESTED_FILENAME).orEmpty(),
                        ),
                        warnings = parseSliceWarningCodes(
                            result.getStringArrayList(
                                SlicerProcessContract.KEY_WARNING_CODES,
                            ).orEmpty(),
                        ),
                        topCorrection = result.topCorrection(),
                    ),
                )
            } else {
                ForegroundSliceStore.mark(this, requestId, ForegroundSlicePhase.FAILED)
            }
        }.onFailure { failure ->
            if (BuildConfig.DEBUG) {
                Log.e(LOG_TAG, "Foreground slice checkpoint failed", failure)
            }
        }
    }

    private fun scheduleForegroundCompletionGuard(requestId: String) {
        mainHandler.postDelayed(
            {
                if (
                    foregroundRequestId.get() == requestId &&
                    activeRequestId.get() == null
                ) {
                    finishForegroundSlice(requestId)
                }
            },
            FOREGROUND_COMPLETION_GRACE_MILLIS,
        )
    }

    private fun cancelWork(message: Message) {
        val requestId = message.data.getString(SlicerProcessContract.KEY_REQUEST_ID)
        if (requestId == null || activeRequestId.get() != requestId) {
            send(
                message.replyTo,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Slice request is no longer active"),
            )
            return
        }
        cancelledRequestId.set(requestId)
        if (foregroundRequestId.get() == requestId) {
            runCatching { ForegroundSliceSession.markCanceled(this, requestId) }
        }
        updateForegroundSlice(requestId, progress = 0, canceling = true)
        activeReply.getAndSet(null)?.let { active ->
            send(
                active,
                SlicerProcessContract.MESSAGE_RESULT,
                data = failure("Slicing was canceled").apply {
                    putBoolean(SlicerProcessContract.KEY_CANCELED, true)
                },
            )
        }
        send(
            message.replyTo,
            SlicerProcessContract.MESSAGE_RESULT,
            data = Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
            },
        )
        mainHandler.postDelayed(
            {
                if (cancelledRequestId.get() == requestId) {
                    Process.killProcess(Process.myPid())
                }
            },
            CANCEL_PROCESS_DELAY_MILLIS,
        )
    }

    private fun runCancellationProbe(reply: Messenger?): Bundle {
        send(reply, SlicerProcessContract.MESSAGE_PROGRESS, 1)
        Thread.sleep(TEST_PROBE_DURATION_MILLIS)
        return failure("Cancellation probe was not cancelled")
    }

    private fun runCalculatePurgeVolumes(extras: Bundle): Bundle = try {
        val colors = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_FILAMENT_COLORS),
        ) { "Filament colors are unavailable" }
        val longRetractions = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_LONG_RETRACTIONS),
        ) { "Retraction modes are unavailable" }
        val retractionDistances = requireNotNull(
            extras.getFloatArray(SlicerProcessContract.KEY_RETRACTION_DISTANCES),
        ) { "Retraction distances are unavailable" }
        val supportFilaments = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_SUPPORT_FILAMENTS),
        ) { "Support-filament flags are unavailable" }
        require(
            colors.size in 2..MAX_FILAMENT_SLOTS &&
                longRetractions.size == colors.size &&
                retractionDistances.size == colors.size &&
                supportFilaments.size == colors.size &&
                colors.all { it in MIN_FILAMENT_RGB..MAX_FILAMENT_RGB } &&
                longRetractions.all { it in 0..1 } &&
                retractionDistances.all { it.isFinite() && it in 0f..1_000f } &&
                supportFilaments.all { it in 0..1 },
        ) { "Purge-volume request is invalid" }
        val nozzleVolume = extras.getFloat(SlicerProcessContract.KEY_NOZZLE_VOLUME, Float.NaN)
        require(nozzleVolume.isFinite() && nozzleVolume in 0f..1_000f) {
            "Nozzle volume is invalid"
        }
        val volumes = requireNotNull(
            createNativeRuntime().nativeCalculateFlushVolumes(
                colors,
                nozzleVolume,
                longRetractions,
                retractionDistances,
                supportFilaments,
            ),
        ) { "Native purge-volume calculation failed" }
        require(
            volumes.size == colors.size * colors.size &&
                volumes.all { it.isFinite() && it in MIN_PURGE_VOLUME..MAX_PURGE_VOLUME },
        ) { "Native purge-volume result is invalid" }
        Bundle().apply {
            putBoolean(SlicerProcessContract.KEY_OK, true)
            putInt(SlicerProcessContract.KEY_PID, Process.myPid())
            putFloatArray(SlicerProcessContract.KEY_PURGE_VOLUMES, volumes)
        }
    } catch (error: Exception) {
        failure(error.message ?: "Purge volumes could not be calculated")
    }

    private fun runSlice(extras: Bundle, onProgress: (Int) -> Unit): Bundle = try {
        val paths = requireNotNull(extras.getStringArrayList(SlicerProcessContract.KEY_MODEL_PATHS)) {
            "Model paths are unavailable"
        }
        require(paths.size in 1..MAX_OBJECTS) { "Invalid model count" }
        val models = paths.map(::validateModel)
        val objectVolumeCounts = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_OBJECT_VOLUME_COUNTS),
        ) { "Object volume counts are unavailable" }
        require(
            objectVolumeCounts.size in 1..MAX_OBJECTS &&
                objectVolumeCounts.all { it in 1..MAX_PROJECT_VOLUMES_PER_OBJECT } &&
                objectVolumeCounts.sum() == models.size,
        ) { "Object volume counts do not match models" }
        val supportPaintPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_SUPPORT_PAINT_PATHS),
        ) { "Support paint paths are unavailable" }
        require(supportPaintPaths.size == models.size) { "Support paint count does not match models" }
        val supportPaintFiles = supportPaintPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateSupportPaint)
        }
        val seamPaintPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_SEAM_PAINT_PATHS),
        ) { "Seam paint paths are unavailable" }
        require(seamPaintPaths.size == models.size) { "Seam paint count does not match models" }
        val seamPaintFiles = seamPaintPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateSeamPaint)
        }
        val multiColorPaintPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_MULTI_COLOR_PAINT_PATHS),
        ) { "Multi-color paint paths are unavailable" }
        require(multiColorPaintPaths.size == models.size) {
            "Multi-color paint count does not match models"
        }
        val multiColorPaintFiles = multiColorPaintPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateMultiColorPaint)
        }
        val orcaSupportAnnotationPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_ORCA_SUPPORT_ANNOTATION_PATHS),
        ) { "Support annotation paths are unavailable" }
        require(orcaSupportAnnotationPaths.size == models.size) {
            "Support annotation count does not match models"
        }
        val orcaSupportAnnotations = orcaSupportAnnotationPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let { validateOrcaFacetAnnotation(it, 2) }
        }
        val orcaSeamAnnotationPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_ORCA_SEAM_ANNOTATION_PATHS),
        ) { "Seam annotation paths are unavailable" }
        require(orcaSeamAnnotationPaths.size == models.size) {
            "Seam annotation count does not match models"
        }
        val orcaSeamAnnotations = orcaSeamAnnotationPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let { validateOrcaFacetAnnotation(it, 2) }
        }
        val orcaMultiColorAnnotationPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_ORCA_MULTI_COLOR_ANNOTATION_PATHS),
        ) { "Multi-color annotation paths are unavailable" }
        require(orcaMultiColorAnnotationPaths.size == models.size) {
            "Multi-color annotation count does not match models"
        }
        val orcaMultiColorAnnotations = orcaMultiColorAnnotationPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let {
                validateOrcaFacetAnnotation(it, MAX_FILAMENT_SLOTS)
            }
        }
        val variableLayerHeightPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_VARIABLE_LAYER_HEIGHT_PATHS),
        ) { "Variable layer height paths are unavailable" }
        require(variableLayerHeightPaths.size == objectVolumeCounts.size) {
            "Variable layer height count does not match objects"
        }
        val variableLayerHeightFiles = variableLayerHeightPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateVariableLayerHeights)
        }
        val processOverridePaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_PROCESS_OVERRIDE_PATHS),
        ) { "Object setting paths are unavailable" }
        require(processOverridePaths.size == objectVolumeCounts.size) {
            "Object settings count does not match objects"
        }
        val processOverrideFiles = processOverridePaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateObjectProcessOverrides)
        }
        val heightRangeModifierPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_HEIGHT_RANGE_MODIFIER_PATHS),
        ) { "Height range setting paths are unavailable" }
        require(heightRangeModifierPaths.size == objectVolumeCounts.size) {
            "Height range setting count does not match objects"
        }
        val heightRangeModifierFiles = heightRangeModifierPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateHeightRangeModifiers)
        }
        val brimPointPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_BRIM_POINT_PATHS),
        ) { "Brim point paths are unavailable" }
        require(brimPointPaths.size == objectVolumeCounts.size) {
            "Brim point count does not match objects"
        }
        val brimPointFiles = brimPointPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateBrimPoints)
        }
        val volumeConfigPaths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_VOLUME_CONFIG_PATHS),
        ) { "Volume setting paths are unavailable" }
        require(volumeConfigPaths.size == models.size) {
            "Volume setting count does not match models"
        }
        val volumeConfigFiles = volumeConfigPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateVolumeConfig)
        }
        val pausePrintZValues = requireNotNull(
            extras.getFloatArray(SlicerProcessContract.KEY_LAYER_PAUSE_Z_VALUES),
        ) { "Layer pause heights are unavailable" }
        val pauseMessages = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_LAYER_PAUSE_MESSAGES),
        ) { "Layer pause messages are unavailable" }
        require(pausePrintZValues.size == pauseMessages.size) {
            "Layer pause events are invalid"
        }
        val layerPauseEvents = LayerPauseEvents(
            pausePrintZValues.indices.map { index ->
                LayerPauseEvent(pausePrintZValues[index], pauseMessages[index])
            },
        )
        val filamentChangePrintZValues = requireNotNull(
            extras.getFloatArray(SlicerProcessContract.KEY_LAYER_FILAMENT_CHANGE_Z_VALUES),
        ) { "Layer filament change heights are unavailable" }
        val filamentChangeSlots = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_LAYER_FILAMENT_CHANGE_SLOTS),
        ) { "Layer filament change slots are unavailable" }
        require(filamentChangePrintZValues.size == filamentChangeSlots.size) {
            "Layer filament changes are invalid"
        }
        val layerFilamentChanges = LayerFilamentChanges(
            filamentChangePrintZValues.indices.map { index ->
                LayerFilamentChange(
                    filamentChangePrintZValues[index],
                    filamentChangeSlots[index],
                )
            },
        )
        val customGCodePrintZValues = requireNotNull(
            extras.getFloatArray(SlicerProcessContract.KEY_LAYER_CUSTOM_GCODE_Z_VALUES),
        ) { "Layer G-code heights are unavailable" }
        val customGCodeTypes = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_LAYER_CUSTOM_GCODE_TYPES),
        ) { "Layer G-code types are unavailable" }
        val customGCodes = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_LAYER_CUSTOM_GCODES),
        ) { "Layer G-codes are unavailable" }
        require(
            customGCodePrintZValues.size == customGCodeTypes.size &&
                customGCodePrintZValues.size == customGCodes.size,
        ) {
            "Layer G-code events are invalid"
        }
        val layerCustomGCodeEvents = LayerCustomGCodeEvents(
            customGCodePrintZValues.indices.map { index ->
                LayerCustomGCodeEvent(
                    customGCodePrintZValues[index],
                    customGCodes[index],
                    requireNotNull(LayerCustomGCodeKind.fromNative(customGCodeTypes[index])) {
                        "Layer G-code type is invalid"
                    },
                )
            },
        )
        val optionsText = requireNotNull(extras.getString(SlicerProcessContract.KEY_OPTIONS)) {
            "Slice settings are unavailable"
        }
        val inputFilenameBase = requireNotNull(
            extras.getString(SlicerProcessContract.KEY_INPUT_FILENAME_BASE),
        ) { "Input filename is unavailable" }
        require(
            safeGcodeFileName(inputFilenameBase).removeSuffix(".gcode") == inputFilenameBase
        ) { "Invalid input filename" }
        require(optionsText.toByteArray(Charsets.UTF_8).size <= SlicerProcessContract.MAX_OPTIONS_BYTES) {
            "Slice settings are too large"
        }
        require(
            encodedRequestBytes(
                paths + supportPaintPaths + seamPaintPaths + multiColorPaintPaths +
                    orcaSupportAnnotationPaths + orcaSeamAnnotationPaths +
                    orcaMultiColorAnnotationPaths +
                    variableLayerHeightPaths + processOverridePaths +
                    heightRangeModifierPaths + brimPointPaths +
                    volumeConfigPaths + pauseMessages + customGCodes + inputFilenameBase,
                optionsText,
            ) <=
                SlicerProcessContract.MAX_REQUEST_BYTES,
        ) {
            "Slice request is too large"
        }
        val options = requireNotNull(JSONObject(optionsText).toProjectSliceOptionsOrNull()) {
            "Slice settings are invalid"
        }
        val volumeRoleValues = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_VOLUME_ROLES),
        ) { "Volume roles are unavailable" }
        require(volumeRoleValues.size == models.size) { "Volume roles are invalid" }
        val volumeRoles = volumeRoleValues.map(ProjectVolumeRole::fromNative)
        var roleOffset = 0
        objectVolumeCounts.forEach { count ->
            require(
                volumeRoles.subList(roleOffset, roleOffset + count)
                    .any { it == ProjectVolumeRole.MODEL_PART },
            ) { "Project object has no printable model part" }
            roleOffset += count
        }
        require(volumeRoles.indices.all { index ->
            volumeRoles[index].acceptsFacetPaint || (
                supportPaintFiles[index] == null && seamPaintFiles[index] == null &&
                    multiColorPaintFiles[index] == null &&
                    orcaSupportAnnotations[index] == null && orcaSeamAnnotations[index] == null &&
                    orcaMultiColorAnnotations[index] == null
            )
        }) { "Auxiliary project volumes cannot carry facet paint" }
        val filamentSlots = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_FILAMENT_SLOTS),
        ) { "Filament assignments are unavailable" }
        val availableFilaments = options.resolvedFilamentSlots()
        require(
            layerFilamentChanges.values.all { it.filamentSlot in availableFilaments.indices },
        ) { "Layer filament change is unavailable" }
        require(
            filamentSlots.size == models.size &&
                filamentSlots.indices.all { index ->
                    if (volumeRoles[index].acceptsFilament) {
                        filamentSlots[index] in availableFilaments.indices
                    } else {
                        filamentSlots[index] == 0
                    }
                } &&
                multiColorPaintFiles.filterNotNull().all { paint ->
                    paint.filamentSlots.all { it in availableFilaments.indices }
                } && orcaMultiColorAnnotations.filterNotNull().all { annotation ->
                    annotation.annotation.maximumState <= availableFilaments.size
                },
        ) { "Filament assignments are invalid" }
        if (layerFilamentChanges.values.isNotEmpty()) {
            val objectFilaments = buildSet {
                filamentSlots.indices.forEach { index ->
                    if (volumeRoles[index].acceptsFilament) add(filamentSlots[index])
                    multiColorPaintFiles[index]?.filamentSlots?.let(::addAll)
                }
            }
            require(
                availableFilaments.size > 1 && objectFilaments.size <= 1 &&
                    orcaMultiColorAnnotations.filterNotNull().all {
                        it.annotation.maximumState == 0
                    }
            ) {
                "Layer filament changes require one object filament and multiple available filaments"
            }
        }
        val maximumGcodeBytes = if (
            BuildConfig.DEBUG &&
            extras.containsKey(SlicerProcessContract.KEY_MAXIMUM_GCODE_BYTES_FOR_TEST)
        ) {
            extras.getInt(SlicerProcessContract.KEY_MAXIMUM_GCODE_BYTES_FOR_TEST).also {
                require(it in TEST_MINIMUM_GCODE_BYTES..PRODUCTION_MAXIMUM_GCODE_BYTES) {
                    "Invalid test G-code output limit"
                }
            }
        } else {
            PRODUCTION_MAXIMUM_GCODE_BYTES
        }
        success(
            runNativeSlice(
                models,
                supportPaintFiles,
                seamPaintFiles,
                multiColorPaintFiles,
                orcaSupportAnnotations,
                orcaSeamAnnotations,
                orcaMultiColorAnnotations,
                variableLayerHeightFiles,
                processOverrideFiles,
                heightRangeModifierFiles,
                brimPointFiles,
                objectVolumeCounts,
                filamentSlots,
                volumeRoles,
                volumeConfigFiles,
                layerPauseEvents,
                layerFilamentChanges,
                layerCustomGCodeEvents,
                options,
                inputFilenameBase,
                maximumGcodeBytes,
                extras.getBoolean(SlicerProcessContract.KEY_NONPLANAR_TOP),
                onProgress,
            ),
        )
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "On-device slicing failed", error)
        failure(error.message ?: "Slicer operation failed")
    }

    private fun runAutoOrient(extras: Bundle): Bundle = try {
        val paths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_MODEL_PATHS),
        ) {
            "Model paths are unavailable"
        }
        require(paths.size in 1..MAX_PROJECT_VOLUMES_PER_OBJECT) {
            "Automatic orientation requires at least one model volume"
        }
        val models = paths.map(::validateModel)
        val runtime = createNativeRuntime()
        try {
            loadNativeObjects(runtime, models, intArrayOf(models.size))
            val rotation = requireNotNull(runtime.nativeAutoOrientObject(0)) {
                "Slicer could not orient the model"
            }
            require(rotation.size == 3 && rotation.all { it.isFinite() }) {
                "Slicer returned an invalid orientation"
            }
            Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                putDoubleArray(SlicerProcessContract.KEY_ROTATION_RADIANS, rotation)
            }
        } finally {
            runtime.clearModel()
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "Automatic orientation failed", error)
        failure(error.message ?: "Slicer could not orient the model")
    }

    private fun runNormalizeModel(extras: Bundle): Bundle = try {
        val sourcePath = requireNotNull(extras.getString(SlicerProcessContract.KEY_MODEL_PATH)) {
            "Model path is unavailable"
        }
        val outputPath = requireNotNull(
            extras.getString(SlicerProcessContract.KEY_MODEL_OUTPUT_DIRECTORY),
        ) { "Model output is unavailable" }
        val source = validateModel(sourcePath)
        val outputDirectory = validateModelImportDirectory(outputPath)
        val runtime = createNativeRuntime()
        try {
            check(runtime.loadModel(source.absolutePath)) { "Model could not be prepared" }
            check(runtime.nativeGetUnsupportedProjectSemanticCount() == 0) {
                "Model contains unsupported fuzzy-skin facet paint"
            }
            val records = requireNotNull(
                runtime.nativeExportLoadedProjectVolumes(outputDirectory.absolutePath),
            ) { "Model objects and parts could not be exported" }
            require(encodedRequestBytes(records.toList(), "") <= SlicerProcessContract.MAX_REQUEST_BYTES) {
                "Imported model metadata is too large"
            }
            require(records.size in 1..ProjectStore.MAX_PROJECT_VOLUMES) {
                "Invalid imported model volume count"
            }
            Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                putStringArrayList(
                    SlicerProcessContract.KEY_NORMALIZED_MODELS,
                    ArrayList(records.toList()),
                )
            }
        } finally {
            runtime.clearModel()
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "Model normalization failed", error)
        failure(error.message ?: "Slicer could not import the model")
    }

    private fun runExportThreeMf(extras: Bundle): Bundle = try {
        val paths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_MODEL_PATHS),
        ) { "Model paths are unavailable" }
        require(paths.size in 1..ProjectStore.MAX_PROJECT_VOLUMES) {
            "Invalid 3MF model count"
        }
        val models = paths.map(::validateModel)
        val objectVolumeCounts = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_OBJECT_VOLUME_COUNTS),
        ) { "Object volume counts are unavailable" }
        require(
            objectVolumeCounts.size in 1..MAX_OBJECTS &&
                objectVolumeCounts.all { it in 1..MAX_PROJECT_VOLUMES_PER_OBJECT } &&
                objectVolumeCounts.sum() == models.size,
        ) { "Object volume counts do not match models" }
        val objectNames = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_OBJECT_NAMES),
        ) { "Object names are unavailable" }
        val volumeNames = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_VOLUME_NAMES),
        ) { "Volume names are unavailable" }
        require(
            objectNames.size == objectVolumeCounts.size && volumeNames.size == models.size &&
                (objectNames + volumeNames).all(::validThreeMfName),
        ) { "3MF names are invalid" }
        val volumeRoles = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_VOLUME_ROLES),
        ).map(ProjectVolumeRole::fromNative)
        val filamentSlots = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_FILAMENT_SLOTS),
        ) { "Filament assignments are unavailable" }
        require(
            volumeRoles.size == models.size && filamentSlots.size == models.size &&
                volumeRoles.indices.all { index ->
                    if (volumeRoles[index].acceptsFilament) {
                        filamentSlots[index] in 0 until MAX_FILAMENT_SLOTS
                    } else {
                        filamentSlots[index] == 0
                    }
                },
        ) { "3MF volume assignments are invalid" }

        fun requestedPaths(key: String, label: String): List<String> = requireNotNull(
            extras.getStringArrayList(key),
        ) { "$label paths are unavailable" }.also { values ->
            require(values.size == models.size) { "$label count does not match models" }
        }

        fun objectPaths(key: String): List<String> = requireNotNull(extras.getStringArrayList(key)) {
            "3MF object setting paths are unavailable"
        }.also { require(it.size == objectVolumeCounts.size) { "3MF object setting count is invalid" } }
        val processPaths = objectPaths(SlicerProcessContract.KEY_PROCESS_OVERRIDE_PATHS)
        val rangePaths = objectPaths(SlicerProcessContract.KEY_HEIGHT_RANGE_MODIFIER_PATHS)

        val volumeConfigPaths = requestedPaths(
            SlicerProcessContract.KEY_VOLUME_CONFIG_PATHS,
            "Volume setting",
        )
        val supportPaintPaths = requestedPaths(
            SlicerProcessContract.KEY_SUPPORT_PAINT_PATHS,
            "Support paint",
        )
        val seamPaintPaths = requestedPaths(
            SlicerProcessContract.KEY_SEAM_PAINT_PATHS,
            "Seam paint",
        )
        val multiColorPaintPaths = requestedPaths(
            SlicerProcessContract.KEY_MULTI_COLOR_PAINT_PATHS,
            "Multi-color paint",
        )
        val orcaSupportPaths = requestedPaths(
            SlicerProcessContract.KEY_ORCA_SUPPORT_ANNOTATION_PATHS,
            "Support annotation",
        )
        val orcaSeamPaths = requestedPaths(
            SlicerProcessContract.KEY_ORCA_SEAM_ANNOTATION_PATHS,
            "Seam annotation",
        )
        val orcaMultiColorPaths = requestedPaths(
            SlicerProcessContract.KEY_ORCA_MULTI_COLOR_ANNOTATION_PATHS,
            "Multi-color annotation",
        )
        val outputPath = requireNotNull(extras.getString(SlicerProcessContract.KEY_OUTPUT_PATH)) {
            "3MF output is unavailable"
        }
        require(
            encodedRequestBytes(
                paths + objectNames + volumeNames + volumeConfigPaths + supportPaintPaths +
                    seamPaintPaths + multiColorPaintPaths + orcaSupportPaths + orcaSeamPaths +
                    orcaMultiColorPaths + processPaths + rangePaths + outputPath,
                "",
            ) <= SlicerProcessContract.MAX_REQUEST_BYTES,
        ) { "3MF export request is too large" }
        val volumeConfigs = volumeConfigPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateVolumeConfig)
        }
        val supportPaint = supportPaintPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateSupportPaint)
        }
        val seamPaint = seamPaintPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateSeamPaint)
        }
        val multiColorPaint = multiColorPaintPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let(::validateMultiColorPaint)
        }
        val orcaSupport = orcaSupportPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let { validateOrcaFacetAnnotation(it, 2) }
        }
        val orcaSeam = orcaSeamPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let { validateOrcaFacetAnnotation(it, 2) }
        }
        val orcaMultiColor = orcaMultiColorPaths.map { path ->
            path.takeIf(String::isNotEmpty)?.let {
                validateOrcaFacetAnnotation(it, MAX_FILAMENT_SLOTS)
            }
        }
        require(volumeRoles.indices.all { index ->
            volumeRoles[index].acceptsFacetPaint || (
                supportPaint[index] == null && seamPaint[index] == null &&
                    multiColorPaint[index] == null && orcaSupport[index] == null &&
                    orcaSeam[index] == null && orcaMultiColor[index] == null
            )
        }) { "Auxiliary project volumes cannot carry facet paint" }
        require(
            multiColorPaint.filterNotNull().all { paint ->
                paint.filamentSlots.all { it in 0 until MAX_FILAMENT_SLOTS }
            } && orcaMultiColor.filterNotNull().all { annotation ->
                annotation.annotation.maximumState <= MAX_FILAMENT_SLOTS
            },
        ) { "Multi-color paint uses an unavailable filament" }
        val output = validateThreeMfExportOutput(outputPath)
        val processOverrides = processPaths.map { it.takeIf(String::isNotEmpty)?.let(::validateObjectProcessOverrides) }
        val heightRanges = rangePaths.map { it.takeIf(String::isNotEmpty)?.let(::validateHeightRangeModifiers) }
        val runtime = createNativeRuntime()
        try {
            val mapping = loadNativeObjects(runtime, models, objectVolumeCounts)
            processOverrides.forEachIndexed { index, settings ->
                if (settings != null) check(runtime.applyObjectProcessOverrides(index, settings.file.absolutePath)) {
                    "3MF object settings could not be applied"
                }
            }
            heightRanges.forEachIndexed { index, settings ->
                if (settings != null) check(runtime.applyHeightRangeModifiers(index, settings.file.absolutePath)) {
                    "3MF height settings could not be applied"
                }
            }
            objectNames.forEachIndexed { objectIndex, name ->
                check(runtime.nativeSetProjectObjectName(objectIndex, name)) {
                    "3MF object name could not be applied"
                }
            }
            models.indices.forEach { volumeIndex ->
                val nativeObjectIndex = mapping.objectIndices[volumeIndex]
                val nativeVolumeIndex = mapping.volumeIndices[volumeIndex]
                check(
                    runtime.nativeSetProjectVolumeName(
                        nativeObjectIndex,
                        nativeVolumeIndex,
                        volumeNames[volumeIndex],
                    ),
                ) { "3MF volume name could not be applied" }
                check(
                    runtime.nativeSetVolumeSemantics(
                        nativeObjectIndex,
                        nativeVolumeIndex,
                        volumeRoles[volumeIndex].nativeValue,
                        volumeConfigs[volumeIndex]?.absolutePath.orEmpty(),
                    ),
                ) { "3MF volume role or settings could not be applied" }
                if (volumeRoles[volumeIndex].acceptsFilament) {
                    check(
                        runtime.nativeSetVolumeExtruder(
                            nativeObjectIndex,
                            nativeVolumeIndex,
                            filamentSlots[volumeIndex] + 1,
                        ),
                    ) { "3MF filament assignment could not be applied" }
                }
                val importedSupport = orcaSupport[volumeIndex]
                val importedSeam = orcaSeam[volumeIndex]
                val importedColor = orcaMultiColor[volumeIndex]
                if (importedSupport != null || importedSeam != null || importedColor != null) {
                    check(
                        runtime.nativeApplyOrcaFacetAnnotations(
                            nativeObjectIndex,
                            nativeVolumeIndex,
                            importedSupport?.file?.absolutePath.orEmpty(),
                            importedSeam?.file?.absolutePath.orEmpty(),
                            importedColor?.file?.absolutePath.orEmpty(),
                        ),
                    ) { "Imported 3MF facet annotations could not be applied" }
                }
                supportPaint[volumeIndex]?.let { paint ->
                    check(
                        runtime.applySupportPaint(
                            nativeObjectIndex,
                            nativeVolumeIndex,
                            paint.file.absolutePath,
                        ),
                    ) { "3MF support paint could not be applied" }
                }
                seamPaint[volumeIndex]?.let { paint ->
                    check(
                        runtime.applySeamPaint(
                            nativeObjectIndex,
                            nativeVolumeIndex,
                            paint.file.absolutePath,
                        ),
                    ) { "3MF seam paint could not be applied" }
                }
                multiColorPaint[volumeIndex]?.let { paint ->
                    check(
                        runtime.applyMultiColorPaint(
                            nativeObjectIndex,
                            nativeVolumeIndex,
                            paint.file.absolutePath,
                        ),
                    ) { "3MF multi-color paint could not be applied" }
                }
            }
            check(runtime.nativeExportLoadedProject3mf(output.absolutePath)) {
                "Orca could not write the 3MF"
            }
            require(
                output.isFile && !Files.isSymbolicLink(output.toPath()) &&
                    output.length() in 1..MAX_MODEL_BYTES && output.hasZipLocalHeader(),
            ) { "Orca returned an invalid 3MF" }
            Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                putString(SlicerProcessContract.KEY_OUTPUT_PATH, output.absolutePath)
            }
        } finally {
            runtime.clearModel()
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "3MF export failed", error)
        failure(error.message ?: "3MF could not be exported")
    }

    private fun runExportStl(extras: Bundle): Bundle = try {
        val paths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_MODEL_PATHS),
        ) { "Model paths are unavailable" }
        require(paths.size in 1..MAX_PROJECT_VOLUMES_PER_OBJECT) {
            "Printable model-part count is invalid"
        }
        val models = paths.map(::validateModel)
        val outputPath = requireNotNull(
            extras.getString(SlicerProcessContract.KEY_MODEL_OUTPUT_DIRECTORY),
        ) { "STL output is unavailable" }
        require(
            encodedRequestBytes(paths, outputPath) <= SlicerProcessContract.MAX_REQUEST_BYTES,
        ) { "STL export request is too large" }
        val outputDirectory = validateStlExportDirectory(outputPath)
        val runtime = createNativeRuntime()
        try {
            loadNativeObjects(runtime, models, intArrayOf(models.size))
            val records = requireNotNull(
                runtime.nativeExportLoadedObjects(outputDirectory.absolutePath),
            ) { "Orca could not write the STL" }
            require(records.size == 1) { "STL export produced an invalid object count" }
            Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                putStringArrayList(
                    SlicerProcessContract.KEY_NORMALIZED_MODELS,
                    ArrayList(records.toList()),
                )
            }
        } finally {
            runtime.clearModel()
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "STL export failed", error)
        failure(error.message ?: "STL could not be exported")
    }

    private fun runSplitModel(extras: Bundle): Bundle = try {
        val sourcePath = requireNotNull(extras.getString(SlicerProcessContract.KEY_MODEL_PATH)) {
            "Model path is unavailable"
        }
        val outputPath = requireNotNull(
            extras.getString(SlicerProcessContract.KEY_MODEL_OUTPUT_DIRECTORY),
        ) { "Model output is unavailable" }
        val source = validateModel(sourcePath)
        val outputDirectory = validateModelImportDirectory(outputPath)
        val runtime = createNativeRuntime()
        try {
            check(runtime.loadModel(source.absolutePath)) { "Model could not be prepared" }
            if (!runtime.nativeIsObjectSplittable(0)) {
                return failure("Model has no separate objects").apply {
                    putBoolean(SlicerProcessContract.KEY_MODEL_NOT_SPLITTABLE, true)
                }
            }
            val split = requireNotNull(runtime.nativeSplitObject(0)) {
                "Model has no separate objects"
            }
            require(split.size == 2 && split[0] == 0 && split[1] in 2..MAX_OBJECTS) {
                "Invalid split object count"
            }
            val records = requireNotNull(
                runtime.nativeExportLoadedObjects(outputDirectory.absolutePath),
            ) { "Split objects could not be exported" }
            require(records.size == split[1]) { "Split object export count changed" }
            Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                putStringArrayList(
                    SlicerProcessContract.KEY_NORMALIZED_MODELS,
                    ArrayList(records.toList()),
                )
            }
        } finally {
            runtime.clearModel()
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "Model split failed", error)
        failure(error.message ?: "Slicer could not split the model")
    }

    private fun runSplitModelVolume(extras: Bundle): Bundle = try {
        val paths = requireNotNull(
            extras.getStringArrayList(SlicerProcessContract.KEY_MODEL_PATHS),
        ) { "Model paths are unavailable" }
        require(paths.size in 1..MAX_PROJECT_VOLUMES_PER_OBJECT) {
            "Invalid model volume count"
        }
        require(encodedRequestBytes(paths, "") <= SlicerProcessContract.MAX_REQUEST_BYTES) {
            "Split request is too large"
        }
        val models = paths.map(::validateModel)
        val sourceVolumeIndex = extras.getInt(SlicerProcessContract.KEY_VOLUME_INDEX, -1)
        require(sourceVolumeIndex in models.indices) { "Source volume is unavailable" }
        val outputPath = requireNotNull(
            extras.getString(SlicerProcessContract.KEY_MODEL_OUTPUT_DIRECTORY),
        ) { "Model output is unavailable" }
        val outputDirectory = validateModelImportDirectory(outputPath)
        val runtime = createNativeRuntime()
        try {
            loadNativeObjects(runtime, models, intArrayOf(models.size))
            if (!runtime.nativeIsVolumeSplittable(0, sourceVolumeIndex)) {
                return failure("Part has no separate pieces").apply {
                    putBoolean(SlicerProcessContract.KEY_MODEL_NOT_SPLITTABLE, true)
                }
            }
            val resultingVolumeCount = runtime.nativeSplitVolume(0, sourceVolumeIndex)
            require(
                resultingVolumeCount in (models.size + 1)..MAX_PROJECT_VOLUMES_PER_OBJECT,
            ) { "Invalid split part count" }
            val createdPartCount = resultingVolumeCount - models.size + 1
            val records = requireNotNull(
                runtime.nativeExportObjectVolumeRange(
                    outputDirectory.absolutePath,
                    objectIndex = 0,
                    startVolumeIndex = sourceVolumeIndex,
                    volumeCount = createdPartCount,
                ),
            ) { "Split parts could not be exported" }
            require(records.size == createdPartCount) { "Split part export count changed" }
            Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                putStringArrayList(
                    SlicerProcessContract.KEY_NORMALIZED_MODELS,
                    ArrayList(records.toList()),
                )
            }
        } finally {
            runtime.clearModel()
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "Model part split failed", error)
        failure(error.message ?: "Slicer could not split the part")
    }

    private fun runCutModel(extras: Bundle): Bundle = try {
        val sourcePath = requireNotNull(extras.getString(SlicerProcessContract.KEY_MODEL_PATH)) {
            "Model path is unavailable"
        }
        val outputPath = requireNotNull(
            extras.getString(SlicerProcessContract.KEY_MODEL_OUTPUT_DIRECTORY),
        ) { "Model output is unavailable" }
        val heightRatio = extras.getFloat(SlicerProcessContract.KEY_CUT_HEIGHT_RATIO, Float.NaN)
        require(heightRatio.isFinite() && heightRatio in 0.02f..0.98f) {
            "Cut height is invalid"
        }
        val placeOnCut = extras.getBoolean(SlicerProcessContract.KEY_PLACE_ON_CUT, true)
        val source = validateModel(sourcePath)
        val outputDirectory = validateModelImportDirectory(outputPath)
        val runtime = createNativeRuntime()
        try {
            check(runtime.loadModel(source.absolutePath)) { "Model could not be prepared" }
            val cut = runtime.nativeCutObject(0, heightRatio, placeOnCut)
            if (cut == null) {
                return failure("The cut plane does not divide this model").apply {
                    putBoolean(SlicerProcessContract.KEY_MODEL_NOT_CUTTABLE, true)
                }
            }
            require(cut.size == 2 && cut[0] == 0 && cut[1] == 2) {
                "Invalid cut object count"
            }
            val records = requireNotNull(
                runtime.nativeExportLoadedObjects(outputDirectory.absolutePath),
            ) { "Cut objects could not be exported" }
            require(records.size == 2) { "Cut object export count changed" }
            Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                putStringArrayList(
                    SlicerProcessContract.KEY_NORMALIZED_MODELS,
                    ArrayList(records.toList()),
                )
            }
        } finally {
            runtime.clearModel()
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "Model cut failed", error)
        failure(error.message ?: "Slicer could not cut the model")
    }

    private fun runSimplifyModel(extras: Bundle): Bundle = try {
        val sourcePath = requireNotNull(extras.getString(SlicerProcessContract.KEY_MODEL_PATH)) {
            "Model path is unavailable"
        }
        val outputPath = requireNotNull(
            extras.getString(SlicerProcessContract.KEY_MODEL_OUTPUT_DIRECTORY),
        ) { "Model output is unavailable" }
        val targetTriangles = extras.getInt(SlicerProcessContract.KEY_TARGET_TRIANGLES, -1)
        require(targetTriangles in MINIMUM_SIMPLIFIED_TRIANGLES..MAXIMUM_SIMPLIFIED_TRIANGLES) {
            "Simplified model detail is invalid"
        }
        val source = validateModel(sourcePath)
        val outputDirectory = validateModelImportDirectory(outputPath)
        val runtime = createNativeRuntime()
        try {
            check(runtime.loadModel(source.absolutePath)) { "Model could not be prepared" }
            val actualTriangles = runtime.nativeSimplifyObject(0, targetTriangles)
            check(actualTriangles in MINIMUM_SIMPLIFIED_TRIANGLES until Int.MAX_VALUE) {
                "Model could not be simplified"
            }
            val records = requireNotNull(
                runtime.nativeExportLoadedObjects(outputDirectory.absolutePath),
            ) { "Simplified model could not be exported" }
            require(records.size == 1) { "Simplified model export count changed" }
            Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                putStringArrayList(
                    SlicerProcessContract.KEY_NORMALIZED_MODELS,
                    ArrayList(records.toList()),
                )
            }
        } finally {
            runtime.clearModel()
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "Model simplification failed", error)
        failure(error.message ?: "Slicer could not simplify the model")
    }

    private fun runCreatePrimitive(extras: Bundle): Bundle = try {
        val outputPath = requireNotNull(
            extras.getString(SlicerProcessContract.KEY_MODEL_OUTPUT_DIRECTORY),
        ) { "Shape output is unavailable" }
        val primitiveType = extras.getInt(SlicerProcessContract.KEY_PRIMITIVE_TYPE, -1)
        val primitive = OrcaPrimitive.entries.firstOrNull { it.nativeId == primitiveType }
        requireNotNull(primitive) { "Shape type is invalid" }
        val sizeMm = extras.getFloat(SlicerProcessContract.KEY_PRIMITIVE_SIZE_MM, Float.NaN)
        require(sizeMm.isFinite() && sizeMm in MIN_PRIMITIVE_SIZE_MM..MAX_PRIMITIVE_SIZE_MM) {
            "Shape size is invalid"
        }
        val outputDirectory = validateModelImportDirectory(outputPath)
        val output = File(outputDirectory, "primitive.stl")
        require(!output.exists()) { "Shape output already exists" }
        val runtime = createNativeRuntime()
        check(runtime.nativeCreatePrimitive(primitiveType, sizeMm, output.absolutePath)) {
            "Shape could not be generated"
        }
        require(output.isFile && output.length() in 1..MAX_MODEL_BYTES) {
            "Generated shape is invalid"
        }
        Bundle().apply {
            putBoolean(SlicerProcessContract.KEY_OK, true)
            putInt(SlicerProcessContract.KEY_PID, Process.myPid())
            putStringArrayList(
                SlicerProcessContract.KEY_NORMALIZED_MODELS,
                arrayListOf(
                    "${output.absolutePath}\t${primitive.wireName}.stl\t0\t0",
                ),
            )
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "Shape creation failed", error)
        failure(error.message ?: "Slicer could not create the shape")
    }

    private fun runAutoArrange(extras: Bundle): Bundle = try {
        val paths = requireNotNull(extras.getStringArrayList(SlicerProcessContract.KEY_MODEL_PATHS)) {
            "Model paths are unavailable"
        }
        require(paths.size in 2..MAX_OBJECTS) { "Invalid model count" }
        require(encodedRequestBytes(paths, "") <= SlicerProcessContract.MAX_REQUEST_BYTES) {
            "Arrange request is too large"
        }
        val models = paths.map(::validateModel)
        val objectVolumeCounts = requireNotNull(
            extras.getIntArray(SlicerProcessContract.KEY_OBJECT_VOLUME_COUNTS),
        ) { "Object volume counts are unavailable" }
        require(
            objectVolumeCounts.size in 2..MAX_OBJECTS &&
                objectVolumeCounts.all { it in 1..MAX_PROJECT_VOLUMES_PER_OBJECT } &&
                objectVolumeCounts.sum() == models.size,
        ) { "Object volume counts do not match models" }
        val bedSizeX = extras.getFloat(SlicerProcessContract.KEY_BED_SIZE_X)
        val bedSizeY = extras.getFloat(SlicerProcessContract.KEY_BED_SIZE_Y)
        val bedOriginX = extras.getFloat(SlicerProcessContract.KEY_BED_ORIGIN_X)
        val bedOriginY = extras.getFloat(SlicerProcessContract.KEY_BED_ORIGIN_Y)
        val bedPolygon = requireNotNull(extras.getFloatArray(SlicerProcessContract.KEY_BED_POLYGON)) {
            "Bed geometry is unavailable"
        }.toList()
        val bedExcludeArea = requireNotNull(
            extras.getFloatArray(SlicerProcessContract.KEY_BED_EXCLUDE_AREA),
        ) { "Bed exclusion geometry is unavailable" }.toList()
        val minimumGap = extras.getFloat(SlicerProcessContract.KEY_MINIMUM_GAP)
        val bestObjectPositionX = extras.getFloat(
            SlicerProcessContract.KEY_BEST_OBJECT_POSITION_X,
            0.5f,
        )
        val bestObjectPositionY = extras.getFloat(
            SlicerProcessContract.KEY_BEST_OBJECT_POSITION_Y,
            0.5f,
        )
        require(
            bedSizeX.isFinite() && bedSizeX in MINIMUM_BED_SIZE_MM..MAXIMUM_BED_SIZE_MM &&
                bedSizeY.isFinite() && bedSizeY in MINIMUM_BED_SIZE_MM..MAXIMUM_BED_SIZE_MM &&
                bedOriginX.isFinite() && bedOriginX in -MAXIMUM_BED_SIZE_MM..MAXIMUM_BED_SIZE_MM &&
                bedOriginY.isFinite() && bedOriginY in -MAXIMUM_BED_SIZE_MM..MAXIMUM_BED_SIZE_MM &&
                bedPolygonIsValid(bedPolygon, bedSizeX, bedSizeY) &&
                bedExcludeAreaIsValid(bedExcludeArea, bedSizeX, bedSizeY) &&
                bestObjectPositionX in 0f..1f &&
                bestObjectPositionY in 0f..1f &&
                minimumGap.isFinite() && minimumGap in 0f..MAXIMUM_ARRANGE_GAP_MM,
        ) { "Arrange settings are invalid" }

        val runtime = createNativeRuntime()
        try {
            loadNativeObjects(runtime, models, objectVolumeCounts)
            val machinePolygon = machineBedPolygon(bedPolygon, bedOriginX, bedOriginY)
            val machineExcludeArea = machineBedExcludeArea(
                bedExcludeArea,
                bedOriginX,
                bedOriginY,
            )
            val machinePlacements = requireNotNull(
                runtime.nativeAutoArrangeObjects(
                    machinePolygon.toFloatArray(),
                    machineExcludeArea.toFloatArray(),
                    minimumGap,
                    bestObjectPositionX,
                    bestObjectPositionY,
                ),
            ) { "The objects do not fit on this bed" }
            require(
                machinePlacements.size == objectVolumeCounts.size * 3 &&
                    machinePlacements.all { it.isFinite() },
            ) {
                "Slicer returned invalid arrangement transforms"
            }
            val machineLowerLeft = runtime.nativeGetObjectWorldAABBMins()
            require(
                machineLowerLeft.size == objectVolumeCounts.size * 2 &&
                    machineLowerLeft.all { it.isFinite() },
            ) {
                "Slicer returned an invalid arrangement"
            }
            val sizes = runtime.getObjectBoundingBoxes()
            require(
                sizes.size == objectVolumeCounts.size * 3 &&
                    sizes.all { it.isFinite() && it > 0f },
            ) {
                "Slicer returned invalid arranged object sizes"
            }
            repeat(objectVolumeCounts.size) { index ->
                val x = machineLowerLeft[index * 2]
                val y = machineLowerLeft[index * 2 + 1]
                val width = sizes[index * 3]
                val depth = sizes[index * 3 + 1]
                require(
                    x >= bedOriginX - ARRANGE_TOLERANCE_MM &&
                        y >= bedOriginY - ARRANGE_TOLERANCE_MM &&
                        x + width <= bedOriginX + bedSizeX + ARRANGE_TOLERANCE_MM &&
                        y + depth <= bedOriginY + bedSizeY + ARRANGE_TOLERANCE_MM,
                ) { "Slicer placed an object outside the bed" }
            }
            val lowerLeft = FloatArray(machineLowerLeft.size) { index ->
                machineLowerLeft[index] - if (index % 2 == 0) bedOriginX else bedOriginY
            }
            val centers = FloatArray(machineLowerLeft.size) { index ->
                val objectIndex = index / 2
                machinePlacements[objectIndex * 3 + index % 2] -
                    (if (index % 2 == 0) bedOriginX else bedOriginY)
            }
            val rotations = FloatArray(objectVolumeCounts.size) { index ->
                machinePlacements[index * 3 + 2]
            }
            Bundle().apply {
                putBoolean(SlicerProcessContract.KEY_OK, true)
                putInt(SlicerProcessContract.KEY_PID, Process.myPid())
                putFloatArray(SlicerProcessContract.KEY_ARRANGED_LOWER_LEFT, lowerLeft)
                putFloatArray(SlicerProcessContract.KEY_OBJECT_SIZES, sizes)
                putFloatArray(SlicerProcessContract.KEY_OBJECT_CENTERS, centers)
                putFloatArray(SlicerProcessContract.KEY_ARRANGED_ROTATIONS, rotations)
            }
        } finally {
            runtime.clearModel()
        }
    } catch (error: Exception) {
        if (BuildConfig.DEBUG) Log.e(LOG_TAG, "Automatic arrangement failed", error)
        failure(error.message ?: "The objects could not be arranged")
    }

    private fun runNativeSlice(
        models: List<File>,
        supportPaintFiles: List<ValidatedSupportPaint?>,
        seamPaintFiles: List<ValidatedSeamPaint?>,
        multiColorPaintFiles: List<ValidatedMultiColorPaint?>,
        orcaSupportAnnotations: List<ValidatedOrcaFacetAnnotation?>,
        orcaSeamAnnotations: List<ValidatedOrcaFacetAnnotation?>,
        orcaMultiColorAnnotations: List<ValidatedOrcaFacetAnnotation?>,
        variableLayerHeightFiles: List<ValidatedVariableLayerHeights?>,
        processOverrideFiles: List<ValidatedObjectProcessOverrides?>,
        heightRangeModifierFiles: List<ValidatedHeightRangeModifiers?>,
        brimPointFiles: List<ValidatedBrimPoints?>,
        objectVolumeCounts: IntArray,
        filamentSlots: IntArray,
        volumeRoles: List<ProjectVolumeRole>,
        volumeConfigFiles: List<File?>,
        layerPauseEvents: LayerPauseEvents,
        layerFilamentChanges: LayerFilamentChanges,
        layerCustomGCodeEvents: LayerCustomGCodeEvents,
        options: SliceOptions,
        inputFilenameBase: String,
        maximumGcodeBytes: Int,
        nonPlanarTop: Boolean,
        onProgress: (Int) -> Unit,
    ): SliceOutcome {
        artifactStore.prepareForSlice()
        val runtime = createNativeRuntime { progress ->
            onProgress(if (nonPlanarTop) progress * 9 / 10 else progress)
        }
        return try {
            val mapping = loadNativeObjects(runtime, models, objectVolumeCounts)
            val volumeObjectIndices = mapping.objectIndices
            val nativeVolumeIndices = mapping.volumeIndices
            volumeRoles.forEachIndexed { volumeIndex, role ->
                check(
                    runtime.nativeSetVolumeSemantics(
                        volumeObjectIndices[volumeIndex],
                        nativeVolumeIndices[volumeIndex],
                        role.nativeValue,
                        volumeConfigFiles[volumeIndex]?.absolutePath.orEmpty(),
                    ),
                ) { "Volume role or settings could not be applied" }
            }
            filamentSlots.forEachIndexed { volumeIndex, slot ->
                if (volumeRoles[volumeIndex].acceptsFilament) {
                    check(
                        runtime.nativeSetVolumeExtruder(
                            volumeObjectIndices[volumeIndex],
                            nativeVolumeIndices[volumeIndex],
                            options.featureFilaments.nativeVolumeSlot(slot),
                        ),
                    ) {
                        "Volume filament could not be applied"
                    }
                }
            }
            models.indices.forEach { volumeIndex ->
                val support = orcaSupportAnnotations[volumeIndex]
                val seam = orcaSeamAnnotations[volumeIndex]
                val multiColor = orcaMultiColorAnnotations[volumeIndex]
                if (support != null || seam != null || multiColor != null) {
                    check(
                        runtime.nativeApplyOrcaFacetAnnotations(
                            volumeObjectIndices[volumeIndex],
                            nativeVolumeIndices[volumeIndex],
                            support?.file?.absolutePath.orEmpty(),
                            seam?.file?.absolutePath.orEmpty(),
                            multiColor?.file?.absolutePath.orEmpty(),
                        ),
                    ) { "Imported facet annotations could not be applied" }
                }
            }
            supportPaintFiles.forEachIndexed { volumeIndex, supportPaint ->
                if (supportPaint != null) {
                    check(
                        runtime.applySupportPaint(
                            volumeObjectIndices[volumeIndex],
                            nativeVolumeIndices[volumeIndex],
                            supportPaint.file.absolutePath,
                        ),
                    ) {
                        "Support paint could not be applied"
                    }
                }
            }
            seamPaintFiles.forEachIndexed { volumeIndex, seamPaint ->
                if (seamPaint != null) {
                    check(
                        runtime.applySeamPaint(
                            volumeObjectIndices[volumeIndex],
                            nativeVolumeIndices[volumeIndex],
                            seamPaint.file.absolutePath,
                        ),
                    ) {
                        "Seam paint could not be applied"
                    }
                }
            }
            multiColorPaintFiles.forEachIndexed { volumeIndex, multiColorPaint ->
                if (multiColorPaint != null) {
                    check(
                        runtime.applyMultiColorPaint(
                            volumeObjectIndices[volumeIndex],
                            nativeVolumeIndices[volumeIndex],
                            multiColorPaint.file.absolutePath,
                        ),
                    ) { "Multi-color paint could not be applied" }
                }
            }
            variableLayerHeightFiles.forEachIndexed { objectIndex, variableLayers ->
                if (variableLayers != null) {
                    check(
                        runtime.applyVariableLayerHeights(
                            objectIndex,
                            variableLayers.file.absolutePath,
                        ),
                    ) { "Variable layer heights could not be applied" }
                }
            }
            processOverrideFiles.forEachIndexed { objectIndex, overrides ->
                if (overrides != null) {
                    check(
                        runtime.applyObjectProcessOverrides(
                            objectIndex,
                            overrides.file.absolutePath,
                        ),
                    ) { "Object settings could not be applied" }
                }
            }
            heightRangeModifierFiles.forEachIndexed { objectIndex, modifiers ->
                if (modifiers != null) {
                    check(
                        runtime.applyHeightRangeModifiers(
                            objectIndex,
                            modifiers.file.absolutePath,
                        ),
                    ) { "Height range settings could not be applied" }
                }
            }
            brimPointFiles.forEachIndexed { objectIndex, brimPoints ->
                if (brimPoints != null) {
                    check(
                        runtime.applyBrimPoints(objectIndex, brimPoints.file.absolutePath),
                    ) { "Brim points could not be applied" }
                }
            }
            check(
                runtime.nativeSetLayerEvents(
                    layerPauseEvents.values.map(LayerPauseEvent::printZMm).toFloatArray(),
                    layerPauseEvents.values.map(LayerPauseEvent::message).toTypedArray(),
                    layerFilamentChanges.values.map(LayerFilamentChange::printZMm).toFloatArray(),
                    layerFilamentChanges.values.map { it.filamentSlot + 1 }.toIntArray(),
                    layerCustomGCodeEvents.values
                        .map(LayerCustomGCodeEvent::printZMm)
                        .toFloatArray(),
                    layerCustomGCodeEvents.values
                        .map { it.kind.nativeValue }
                        .toIntArray(),
                    layerCustomGCodeEvents.values
                        .map(LayerCustomGCodeEvent::gcode)
                        .toTypedArray(),
                ),
            ) { "Layer events could not be applied" }
            val nativeConfig = options.toNativeConfig().apply {
                this.maximumGcodeBytes = maximumGcodeBytes
                this.inputFilenameBase = inputFilenameBase
                if (supportPaintFiles.any { it?.hasEnforcer == true }) {
                    this.supportEnabled = true
                    this.supportType = if (options.supportType.isTreeSupportType()) {
                        "tree(manual)"
                    } else {
                        "normal(manual)"
                    }
                }
            }
            val result = requireNotNull(runtime.slice(nativeConfig)) {
                "Slicer returned no output"
            }
            check(result.success) {
                if (result.cancelled) "Slicing was cancelled" else "Slicer could not produce output"
            }
            require(result.totalLayers > 0) { "Slicer returned an invalid layer count" }
            require(result.estimatedTimeSeconds.isFinite() && result.estimatedTimeSeconds >= 0f) {
                "Slicer returned an invalid time estimate"
            }
            require(result.estimatedFilamentMm.isFinite() && result.estimatedFilamentMm >= 0f) {
                "Slicer returned an invalid filament length estimate"
            }
            require(result.estimatedFilamentGrams.isFinite() && result.estimatedFilamentGrams >= 0f) {
                "Slicer returned an invalid filament estimate"
            }
            val output = File(result.gcodePath)
            val warnings = parseSliceWarningCodes(result.warningCodes.toList()).toMutableSet()
            var correction: TopCorrection? = null
            if (nonPlanarTop) {
                val conflict = options.topFinishingConflictCode(
                    models.size, layerPauseEvents, layerFilamentChanges, layerCustomGCodeEvents,
                ) ?: SliceWarningCode.TOP_LIMIT.takeIf { output.length() > 64L * 1024 * 1024 }
                var reason = conflict ?: SliceWarningCode.TOP_WRITE
                val applied = conflict == null && artifactStore.rewriteNativeOutput(output) { original, candidate ->
                    val checkCanceled = {
                        if (cancelledRequestId.get() != null) throw SlicingCancelledException()
                    }
                    val surface = TopSurfaceMap.read(models.single(), checkCanceled)
                    if (surface == null) {
                        reason = SliceWarningCode.TOP_LIMIT
                        return@rewriteNativeOutput false
                    }
                    val finisher = NonPlanarTop(
                        surface,
                        options.printerProfile.minLayerHeight.toDouble(),
                        options.maxSpeedZ.toDouble(),
                        options.nozzleDiameter.toDouble(),
                    )
                    val changed = finisher.rewrite(original, candidate, maximumGcodeBytes.toLong(), checkCanceled) {
                        onProgress(90 + it)
                    }
                    correction = finisher.correction?.takeIf { it.layerIndex in 1 until result.totalLayers }
                    if (!changed) reason = finisher.skipReason
                    else if (correction == null) reason = SliceWarningCode.TOP_MOTION
                    changed && correction != null
                }
                if (!applied) {
                    correction = null
                    warnings += reason
                }
                warnings += if (applied) SliceWarningCode.NONPLANAR_APPLIED else SliceWarningCode.NONPLANAR_SKIPPED
                onProgress(100)
            }
            SliceOutcome(
                output = artifactStore.persist(output),
                layers = result.totalLayers,
                estimatedSeconds = result.estimatedTimeSeconds,
                filamentMm = result.estimatedFilamentMm,
                filamentGrams = result.estimatedFilamentGrams,
                suggestedName = safeGcodeFileName(result.suggestedFilename, inputFilenameBase).let { name ->
                    if (SliceWarningCode.NONPLANAR_APPLIED in warnings) safeGcodeFileName("NP-$name") else name
                },
                warnings = warnings,
                topCorrection = correction?.takeIf { it.layerIndex in 1 until result.totalLayers },
            )
        } finally {
            runtime.clearModel()
        }
    }

    private fun loadNativeObjects(
        runtime: NativeLibrary,
        models: List<File>,
        objectVolumeCounts: IntArray,
    ): NativeVolumeMapping {
        require(
            objectVolumeCounts.isNotEmpty() &&
                objectVolumeCounts.all { it in 1..MAX_PROJECT_VOLUMES_PER_OBJECT } &&
                objectVolumeCounts.sum() == models.size,
        ) { "Object volume counts do not match models" }
        val objectIndices = IntArray(models.size)
        val volumeIndices = IntArray(models.size)
        var flatVolumeIndex = 0
        objectVolumeCounts.forEachIndexed { objectIndex, volumeCount ->
            val firstVolume = models[flatVolumeIndex]
            val loaded = if (objectIndex == 0) {
                runtime.loadModel(firstVolume.absolutePath)
            } else {
                runtime.addModel(firstVolume.absolutePath)
            }
            check(loaded) { "Model object could not be prepared" }
            objectIndices[flatVolumeIndex] = objectIndex
            volumeIndices[flatVolumeIndex] = 0
            flatVolumeIndex += 1
            repeat(volumeCount - 1) { volumeOffset ->
                objectIndices[flatVolumeIndex] = objectIndex
                val nativeVolumeIndex = runtime.nativeAddModelPartVolume(
                    objectIndex,
                    models[flatVolumeIndex].absolutePath,
                    "Part ${volumeOffset + 2}",
                )
                check(nativeVolumeIndex >= 0) { "Model volume could not be prepared" }
                volumeIndices[flatVolumeIndex] = nativeVolumeIndex
                flatVolumeIndex += 1
            }
        }
        check(flatVolumeIndex == models.size) { "Native volume count does not match the request" }
        check(runtime.getObjectBoundingBoxes().size == objectVolumeCounts.size * 3) {
            "Native model count does not match the request"
        }
        return NativeVolumeMapping(objectIndices, volumeIndices)
    }

    private fun validateModel(path: String): File {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid model path" }
        val model = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(model::isInside)) { "Model is outside private storage" }
        require(model.isFile && model.length() in 1..MAX_MODEL_BYTES) { "Model is unavailable" }
        return model
    }

    private fun validateModelImportDirectory(path: String): File {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid model output path" }
        val directory = File(path).canonicalFile
        val projectRoot = File(filesDir, ProjectStore.PROJECT_DIRECTORY).canonicalFile
        val identifier = directory.name.removePrefix(ProjectStore.MODEL_IMPORT_DIRECTORY_PREFIX)
        val expectedName = runCatching { UUID.fromString(identifier).toString() }
            .getOrNull()
            ?.let { "${ProjectStore.MODEL_IMPORT_DIRECTORY_PREFIX}$it" }
        require(
            expectedName == directory.name && directory.parentFile == projectRoot &&
                directory.isDirectory && !Files.isSymbolicLink(directory.toPath())
        ) { "Model output directory is unavailable" }
        return directory
    }

    private fun validateThreeMfExportOutput(path: String): File {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid 3MF output path" }
        val output = File(path).canonicalFile
        val directory = requireNotNull(output.parentFile) { "3MF output is unavailable" }
        val cacheRoot = cacheDir.canonicalFile
        val identifier = directory.name.removePrefix(THREE_MF_EXPORT_DIRECTORY_PREFIX)
        val expectedName = runCatching { UUID.fromString(identifier).toString() }
            .getOrNull()
            ?.let { "$THREE_MF_EXPORT_DIRECTORY_PREFIX$it" }
        require(
            output.name == THREE_MF_EXPORT_FILE_NAME && expectedName == directory.name &&
                directory.parentFile == cacheRoot && directory.isDirectory &&
                !Files.isSymbolicLink(directory.toPath()) && !output.exists() &&
                !Files.isSymbolicLink(output.toPath()),
        ) { "3MF output is unavailable" }
        return output
    }

    private fun validateStlExportDirectory(path: String): File {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid STL output path" }
        val directory = File(path).canonicalFile
        val cacheRoot = cacheDir.canonicalFile
        val identifier = directory.name.removePrefix(STL_EXPORT_DIRECTORY_PREFIX)
        val expectedName = runCatching { UUID.fromString(identifier).toString() }
            .getOrNull()
            ?.let { "$STL_EXPORT_DIRECTORY_PREFIX$it" }
        require(
            expectedName == directory.name && directory.parentFile == cacheRoot &&
                directory.isDirectory && !Files.isSymbolicLink(directory.toPath()) &&
                directory.list()?.isEmpty() == true,
        ) { "STL output directory is unavailable" }
        return directory
    }

    private fun validThreeMfName(value: String): Boolean =
        value.toByteArray(Charsets.UTF_8).size in 1..200 && value.none(Char::isISOControl)

    private fun File.hasZipLocalHeader(): Boolean = runCatching {
        DataInputStream(FileInputStream(this)).use { input -> input.readInt() == 0x504B0304 }
    }.getOrDefault(false)

    private fun createNativeRuntime(onProgress: (Int) -> Unit = {}): NativeLibrary =
        NativeLibrary(onProgress)

    private fun validateSupportPaint(path: String): ValidatedSupportPaint {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid support paint path" }
        val sidecar = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(sidecar::isInside)) { "Support paint is outside private storage" }
        require(sidecar.isFile && sidecar.length() in SupportPaint.HEADER_BYTES..SupportPaint.MAX_SIDECAR_BYTES) {
            "Support paint is unavailable"
        }
        var hasEnforcer = false
        DataInputStream(sidecar.inputStream().buffered()).use { reader ->
            val magic = ByteArray(SupportPaint.MAGIC.size)
            reader.readFully(magic)
            require(magic.contentEquals(SupportPaint.MAGIC)) { "Support paint format is invalid" }
            val count = reader.readInt()
            require(count in 0..SupportPaint.MAX_PAINTED_FACETS) { "Support paint count is invalid" }
            require(sidecar.length() == SupportPaint.HEADER_BYTES + count.toLong() * SupportPaint.ENTRY_BYTES) {
                "Support paint size is invalid"
            }
            var previousIndex = -1
            repeat(count) {
                val facetIndex = reader.readInt()
                val state = reader.readUnsignedByte()
                require(facetIndex > previousIndex && SupportPaintState.fromCode(state) != null) {
                    "Support paint entry is invalid"
                }
                if (state == SupportPaintState.ENFORCE.code) hasEnforcer = true
                previousIndex = facetIndex
            }
        }
        return ValidatedSupportPaint(sidecar, hasEnforcer)
    }

    private fun validateOrcaFacetAnnotation(
        path: String,
        maximumState: Int,
    ): ValidatedOrcaFacetAnnotation {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid facet annotation path" }
        val sidecar = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(sidecar::isInside)) {
            "Facet annotation is outside private storage"
        }
        val annotation = OrcaFacetAnnotation.readSidecar(sidecar)
        require(annotation.maximumState <= maximumState) { "Facet annotation state is invalid" }
        return ValidatedOrcaFacetAnnotation(sidecar, annotation)
    }

    private fun validateSeamPaint(path: String): ValidatedSeamPaint {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid seam paint path" }
        val sidecar = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(sidecar::isInside)) { "Seam paint is outside private storage" }
        require(sidecar.isFile && sidecar.length() in SeamPaint.HEADER_BYTES..SeamPaint.MAX_SIDECAR_BYTES) {
            "Seam paint is unavailable"
        }
        DataInputStream(sidecar.inputStream().buffered()).use { reader ->
            val magic = ByteArray(SeamPaint.MAGIC.size)
            reader.readFully(magic)
            require(magic.contentEquals(SeamPaint.MAGIC)) { "Seam paint format is invalid" }
            val count = reader.readInt()
            require(count in 0..SeamPaint.MAX_PAINTED_FACETS) { "Seam paint count is invalid" }
            require(sidecar.length() == SeamPaint.HEADER_BYTES + count.toLong() * SeamPaint.ENTRY_BYTES) {
                "Seam paint size is invalid"
            }
            var previousIndex = -1
            repeat(count) {
                val facetIndex = reader.readInt()
                val state = reader.readUnsignedByte()
                require(facetIndex > previousIndex && SeamPaintState.fromCode(state) != null) {
                    "Seam paint entry is invalid"
                }
                previousIndex = facetIndex
            }
        }
        return ValidatedSeamPaint(sidecar)
    }

    private fun validateVariableLayerHeights(path: String): ValidatedVariableLayerHeights {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid variable layer height path" }
        val sidecar = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(sidecar::isInside)) {
            "Variable layer heights are outside private storage"
        }
        require(
            sidecar.isFile &&
                sidecar.length() in VariableLayerHeights.HEADER_BYTES..
                    VariableLayerHeights.MAX_SIDECAR_BYTES,
        ) { "Variable layer heights are unavailable" }
        DataInputStream(sidecar.inputStream().buffered()).use { reader ->
            val magic = ByteArray(VariableLayerHeights.MAGIC.size)
            reader.readFully(magic)
            require(magic.contentEquals(VariableLayerHeights.MAGIC)) {
                "Variable layer height format is invalid"
            }
            val mode = reader.readInt()
            require(mode == VariableLayerHeights.MODE_MANUAL || mode == VariableLayerHeights.MODE_ADAPTIVE) {
                "Variable layer height mode is invalid"
            }
            val adaptiveQuality = reader.readFloat()
            require(adaptiveQuality.isFinite() && adaptiveQuality in 0f..1f) {
                "Adaptive layer quality is invalid"
            }
            val count = reader.readInt()
            require(count in 0..VariableLayerHeights.MAX_RANGES) {
                "Variable layer height count is invalid"
            }
            require(
                sidecar.length() ==
                    VariableLayerHeights.HEADER_BYTES + count.toLong() * VariableLayerHeights.ENTRY_BYTES,
            ) { "Variable layer height size is invalid" }
            VariableLayerHeights(
                List(count) {
                    VariableLayerRange(reader.readFloat(), reader.readFloat(), reader.readFloat())
                },
                adaptiveQuality = adaptiveQuality.takeIf {
                    mode == VariableLayerHeights.MODE_ADAPTIVE
                },
            )
        }
        return ValidatedVariableLayerHeights(sidecar)
    }

    private fun validateBrimPoints(path: String): ValidatedBrimPoints {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid Brim point path" }
        val sidecar = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(sidecar::isInside)) {
            "Brim points are outside private storage"
        }
        require(
            sidecar.isFile && sidecar.length() in BrimPoints.HEADER_BYTES..BrimPoints.MAX_SIDECAR_BYTES,
        ) { "Brim points are unavailable" }
        DataInputStream(sidecar.inputStream().buffered()).use { reader ->
            val magic = ByteArray(BrimPoints.MAGIC.size)
            reader.readFully(magic)
            require(magic.contentEquals(BrimPoints.MAGIC)) { "Brim point format is invalid" }
            val count = reader.readInt()
            require(count in 1..BrimPoints.MAX_POINTS) { "Brim point count is invalid" }
            require(sidecar.length() == BrimPoints.HEADER_BYTES + count.toLong() * BrimPoints.ENTRY_BYTES) {
                "Brim point size is invalid"
            }
            BrimPoints(
                List(count) {
                    BrimPoint(
                        xMm = reader.readFloat(),
                        yMm = reader.readFloat(),
                        zMm = reader.readFloat(),
                        radiusMm = reader.readFloat(),
                    )
                },
            )
        }
        return ValidatedBrimPoints(sidecar)
    }

    private fun validateMultiColorPaint(path: String): ValidatedMultiColorPaint {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid multi-color paint path" }
        val sidecar = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(sidecar::isInside)) {
            "Multi-color paint is outside private storage"
        }
        require(
            sidecar.isFile &&
                sidecar.length() in MultiColorPaint.HEADER_BYTES..MultiColorPaint.MAX_SIDECAR_BYTES,
        ) { "Multi-color paint is unavailable" }
        val filamentSlots = HashSet<Int>()
        DataInputStream(sidecar.inputStream().buffered()).use { reader ->
            val magic = ByteArray(MultiColorPaint.MAGIC.size)
            reader.readFully(magic)
            require(magic.contentEquals(MultiColorPaint.MAGIC)) {
                "Multi-color paint format is invalid"
            }
            val count = reader.readInt()
            require(count in 0..MultiColorPaint.MAX_PAINTED_FACETS) {
                "Multi-color paint count is invalid"
            }
            require(
                sidecar.length() ==
                    MultiColorPaint.HEADER_BYTES + count.toLong() * MultiColorPaint.ENTRY_BYTES,
            ) { "Multi-color paint size is invalid" }
            var previousIndex = -1
            repeat(count) {
                val facetIndex = reader.readInt()
                val state = reader.readUnsignedByte()
                require(
                    facetIndex > previousIndex && state in 1..MAX_FILAMENT_SLOTS,
                ) { "Multi-color paint entry is invalid" }
                filamentSlots += state - 1
                previousIndex = facetIndex
            }
        }
        return ValidatedMultiColorPaint(sidecar, filamentSlots)
    }

    private fun validateObjectProcessOverrides(path: String): ValidatedObjectProcessOverrides {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid object settings path" }
        val sidecar = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(sidecar::isInside)) { "Object settings are outside private storage" }
        require(sidecar.isFile && sidecar.length() == ObjectProcessOverrides.SIDECAR_BYTES) {
            "Object settings are unavailable"
        }
        DataInputStream(sidecar.inputStream().buffered()).use { reader ->
            val magic = ByteArray(ObjectProcessOverrides.MAGIC.size)
            reader.readFully(magic)
            require(magic.contentEquals(ObjectProcessOverrides.MAGIC)) {
                "Object settings format is invalid"
            }
            val mask = reader.readInt()
            require(mask != 0 && mask and ObjectProcessOverrides.ALL_BITS == mask) {
                "Object setting mask is invalid"
            }
            val values = ObjectProcessOverrides(
                layerHeightMm = reader.readFloat().takeIf {
                    mask and ObjectProcessOverrides.LAYER_HEIGHT_BIT != 0
                },
                wallLoops = reader.readInt().takeIf {
                    mask and ObjectProcessOverrides.WALL_LOOPS_BIT != 0
                },
                topShellLayers = reader.readInt().takeIf {
                    mask and ObjectProcessOverrides.TOP_SHELL_LAYERS_BIT != 0
                },
                bottomShellLayers = reader.readInt().takeIf {
                    mask and ObjectProcessOverrides.BOTTOM_SHELL_LAYERS_BIT != 0
                },
                sparseInfillDensityPercent = reader.readFloat().takeIf {
                    mask and ObjectProcessOverrides.INFILL_DENSITY_BIT != 0
                },
                outerWallSpeedMmS = reader.readFloat().takeIf {
                    mask and ObjectProcessOverrides.OUTER_WALL_SPEED_BIT != 0
                },
                innerWallSpeedMmS = reader.readFloat().takeIf {
                    mask and ObjectProcessOverrides.INNER_WALL_SPEED_BIT != 0
                },
                sparseInfillSpeedMmS = reader.readFloat().takeIf {
                    mask and ObjectProcessOverrides.INFILL_SPEED_BIT != 0
                },
                supportEnabled = reader.readUnsignedByte().let { enabled ->
                    require(enabled in 0..1) { "Object support setting is invalid" }
                    (enabled == 1).takeIf {
                        mask and ObjectProcessOverrides.SUPPORT_ENABLED_BIT != 0
                    }
                },
            )
            require(!values.isEmpty) { "Object settings are empty" }
        }
        return ValidatedObjectProcessOverrides(sidecar)
    }

    private fun validateHeightRangeModifiers(path: String): ValidatedHeightRangeModifiers {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid height range settings path" }
        val sidecar = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(sidecar::isInside)) {
            "Height range settings are outside private storage"
        }
        HeightRangeModifiers.readSidecar(sidecar)
        return ValidatedHeightRangeModifiers(sidecar)
    }

    private fun validateVolumeConfig(path: String): File {
        require(path.length in 1..MAX_PATH_LENGTH) { "Invalid volume setting path" }
        val sidecar = File(path).canonicalFile
        val allowedRoots = listOf(filesDir.canonicalFile, cacheDir.canonicalFile)
        require(allowedRoots.any(sidecar::isInside)) {
            "Volume settings are outside private storage"
        }
        ProjectVolumeConfig.readSidecar(sidecar)
        return sidecar
    }

    private fun success(outcome: SliceOutcome) = Bundle().apply {
        putBoolean(SlicerProcessContract.KEY_OK, true)
        putInt(SlicerProcessContract.KEY_PID, Process.myPid())
        putString(SlicerProcessContract.KEY_OUTPUT_PATH, outcome.output.absolutePath)
        putInt(SlicerProcessContract.KEY_LAYERS, outcome.layers)
        putFloat(SlicerProcessContract.KEY_ESTIMATED_SECONDS, outcome.estimatedSeconds)
        outcome.topCorrection?.let {
            putIntArray(
                SlicerProcessContract.KEY_TOP_CORRECTION,
                intArrayOf(it.layerIndex, it.maxDropMicrons, it.strokes),
            )
        }
        putFloat(SlicerProcessContract.KEY_FILAMENT_MM, outcome.filamentMm)
        putFloat(SlicerProcessContract.KEY_FILAMENT_GRAMS, outcome.filamentGrams)
        putString(SlicerProcessContract.KEY_SUGGESTED_FILENAME, outcome.suggestedName)
        putStringArrayList(
            SlicerProcessContract.KEY_WARNING_CODES,
            ArrayList(outcome.warnings.map(SliceWarningCode::storageValue)),
        )
    }

    private fun failure(message: String) = Bundle().apply {
        putBoolean(SlicerProcessContract.KEY_OK, false)
        putInt(SlicerProcessContract.KEY_PID, Process.myPid())
        putString(SlicerProcessContract.KEY_ERROR, message.take(MAX_ERROR_LENGTH))
    }

    private fun send(reply: Messenger?, what: Int, argument: Int = 0, data: Bundle = Bundle.EMPTY) {
        if (reply == null) return
        try {
            reply.send(Message.obtain(null, what, argument, 0).apply { this.data = data })
        } catch (_: RemoteException) {
            // The UI can leave while the isolated worker is completing.
        }
    }

    internal companion object {
        private const val ACTION_START_SLICE =
            "com.ashcastle.duckyslicer.action.START_FOREGROUND_SLICE"
        private const val ACTION_CANCEL_SLICE =
            "com.ashcastle.duckyslicer.action.CANCEL_FOREGROUND_SLICE"
        private const val ACTION_FINISH_SLICE =
            "com.ashcastle.duckyslicer.action.FINISH_FOREGROUND_SLICE"
        private const val EXTRA_REQUEST_ID = "foregroundRequestId"
        internal const val NOTIFICATION_CHANNEL_ID = "active_slicing"
        private const val NOTIFICATION_ID = 2_041
        private const val OPEN_APP_REQUEST_CODE = 2_042
        private const val CANCEL_REQUEST_CODE = 2_043

        fun startSliceIntent(context: Context, requestId: String): Intent =
            Intent(context, SlicerProcessService::class.java).apply {
                action = ACTION_START_SLICE
                putExtra(EXTRA_REQUEST_ID, requestId)
            }

        fun cancelSliceIntent(context: Context, requestId: String): Intent =
            Intent(context, SlicerProcessService::class.java).apply {
                action = ACTION_CANCEL_SLICE
                data = Uri.Builder()
                    .scheme("duckyslicer")
                    .authority("slice-cancel")
                    .appendPath(requestId)
                    .build()
                putExtra(EXTRA_REQUEST_ID, requestId)
            }

        fun finishSliceIntent(context: Context, requestId: String): Intent =
            Intent(context, SlicerProcessService::class.java).apply {
                action = ACTION_FINISH_SLICE
                putExtra(EXTRA_REQUEST_ID, requestId)
            }

        const val MAX_OBJECTS = 256
        const val MINIMUM_BED_SIZE_MM = 1f
        const val MAXIMUM_BED_SIZE_MM = 10_000f
        const val MAXIMUM_ARRANGE_GAP_MM = 100f
        const val ARRANGE_TOLERANCE_MM = 0.05f
        const val MAX_PATH_LENGTH = 1_024
        const val MAX_MODEL_BYTES = 512L * 1_024 * 1_024
        const val MINIMUM_SIMPLIFIED_TRIANGLES = 4
        const val MAXIMUM_SIMPLIFIED_TRIANGLES = 10_000_000
        const val MAX_ERROR_LENGTH = 500
        const val MAX_REQUEST_ID_LENGTH = 128
        // Give both the active request and cancellation bindings time to consume their
        // replies and unbind before terminating native work. Killing while a binding is
        // still registered makes Android classify the intentional stop as a crash and
        // defer the next worker connection behind its 30-second restart backoff.
        const val CANCEL_PROCESS_DELAY_MILLIS = 1_000L
        const val TEST_PROBE_DURATION_MILLIS = 30_000L
        const val STORAGE_GUARD_INTERVAL_MILLIS = 500L
        const val FOREGROUND_COMPLETION_GRACE_MILLIS = 10L * 60L * 1_000L
        const val TEST_MINIMUM_GCODE_BYTES = 16 * 1_024
        const val PRODUCTION_MAXIMUM_GCODE_BYTES = 1_073_741_824
        const val LOG_TAG = "DuckySlicer"
    }

    private enum class WorkOperation {
        SLICE,
        AUTO_ORIENT,
        AUTO_ARRANGE,
        NORMALIZE_MODEL,
        SPLIT_MODEL,
        SPLIT_MODEL_VOLUME,
        CUT_MODEL,
        SIMPLIFY_MODEL,
        CREATE_PRIMITIVE,
        EXPORT_THREE_MF,
        EXPORT_STL,
        CALCULATE_PURGE_VOLUMES,
        TEST_PROBE,
    }

    private data class ValidatedSupportPaint(
        val file: File,
        val hasEnforcer: Boolean,
    )

    private data class ValidatedSeamPaint(val file: File)

    private data class ValidatedMultiColorPaint(
        val file: File,
        val filamentSlots: Set<Int>,
    )

    private data class ValidatedOrcaFacetAnnotation(
        val file: File,
        val annotation: OrcaFacetAnnotation,
    )

    private data class ValidatedVariableLayerHeights(val file: File)

    private data class ValidatedBrimPoints(val file: File)

    private data class ValidatedObjectProcessOverrides(val file: File)
    private data class ValidatedHeightRangeModifiers(val file: File)

    private data class NativeVolumeMapping(
        val objectIndices: IntArray,
        val volumeIndices: IntArray,
    )
}

private fun Bundle.topCorrection(): TopCorrection? =
    getIntArray(SlicerProcessContract.KEY_TOP_CORRECTION)?.takeIf { it.size == 3 }?.let {
        TopCorrection(it[0], it[1], it[2])
    }

private object SlicerProcessContract {
    const val MESSAGE_SLICE = 1
    const val MESSAGE_HEALTH = 2
    const val MESSAGE_TERMINATE_FOR_TEST = 3
    const val MESSAGE_PROGRESS = 4
    const val MESSAGE_RESULT = 5
    const val MESSAGE_CANCEL = 6
    const val MESSAGE_BLOCK_FOR_TEST = 7
    const val MESSAGE_AUTO_ORIENT = 8
    const val MESSAGE_AUTO_ARRANGE = 9
    const val MESSAGE_ATTACH = 10
    const val MESSAGE_NORMALIZE_MODEL = 11
    const val MESSAGE_SPLIT_MODEL = 12
    const val MESSAGE_CUT_MODEL = 13
    const val MESSAGE_CREATE_PRIMITIVE = 14
    const val MESSAGE_SIMPLIFY_MODEL = 15
    const val MESSAGE_SPLIT_MODEL_VOLUME = 16
    const val MESSAGE_EXPORT_THREE_MF = 17
    const val MESSAGE_EXPORT_STL = 18
    const val MESSAGE_CALCULATE_PURGE_VOLUMES = 19
    const val KEY_REQUEST_ID = "requestId"
    const val KEY_MODEL_PATH = "modelPath"
    const val KEY_MODEL_PATHS = "modelPaths"
    const val KEY_MODEL_OUTPUT_DIRECTORY = "modelOutputDirectory"
    const val KEY_NORMALIZED_MODELS = "normalizedModels"
    const val KEY_OBJECT_NAMES = "objectNames"
    const val KEY_VOLUME_NAMES = "volumeNames"
    const val KEY_OBJECT_VOLUME_COUNTS = "objectVolumeCounts"
    const val KEY_FILAMENT_SLOTS = "filamentSlots"
    const val KEY_VOLUME_ROLES = "volumeRoles"
    const val KEY_VOLUME_CONFIG_PATHS = "volumeConfigPaths"
    const val KEY_MODEL_NOT_SPLITTABLE = "modelNotSplittable"
    const val KEY_MODEL_NOT_CUTTABLE = "modelNotCuttable"
    const val KEY_CUT_HEIGHT_RATIO = "cutHeightRatio"
    const val KEY_PLACE_ON_CUT = "placeOnCut"
    const val KEY_TARGET_TRIANGLES = "targetTriangles"
    const val KEY_VOLUME_INDEX = "volumeIndex"
    const val KEY_PRIMITIVE_TYPE = "primitiveType"
    const val KEY_PRIMITIVE_SIZE_MM = "primitiveSizeMm"
    const val KEY_SUPPORT_PAINT_PATHS = "supportPaintPaths"
    const val KEY_SEAM_PAINT_PATHS = "seamPaintPaths"
    const val KEY_MULTI_COLOR_PAINT_PATHS = "multiColorPaintPaths"
    const val KEY_ORCA_SUPPORT_ANNOTATION_PATHS = "orcaSupportAnnotationPaths"
    const val KEY_ORCA_SEAM_ANNOTATION_PATHS = "orcaSeamAnnotationPaths"
    const val KEY_ORCA_MULTI_COLOR_ANNOTATION_PATHS = "orcaMultiColorAnnotationPaths"
    const val KEY_VARIABLE_LAYER_HEIGHT_PATHS = "variableLayerHeightPaths"
    const val KEY_PROCESS_OVERRIDE_PATHS = "processOverridePaths"
    const val KEY_HEIGHT_RANGE_MODIFIER_PATHS = "heightRangeModifierPaths"
    const val KEY_BRIM_POINT_PATHS = "brimPointPaths"
    const val KEY_LAYER_PAUSE_Z_VALUES = "layerPauseZValues"
    const val KEY_LAYER_PAUSE_MESSAGES = "layerPauseMessages"
    const val KEY_LAYER_FILAMENT_CHANGE_Z_VALUES = "layerFilamentChangeZValues"
    const val KEY_LAYER_FILAMENT_CHANGE_SLOTS = "layerFilamentChangeSlots"
    const val KEY_LAYER_CUSTOM_GCODE_Z_VALUES = "layerCustomGCodeZValues"
    const val KEY_LAYER_CUSTOM_GCODE_TYPES = "layerCustomGCodeTypes"
    const val KEY_LAYER_CUSTOM_GCODES = "layerCustomGCodes"
    const val KEY_OPTIONS = "options"
    const val KEY_NONPLANAR_TOP = "nonPlanarTop"
    const val KEY_INPUT_FILENAME_BASE = "inputFilenameBase"
    const val KEY_MAXIMUM_GCODE_BYTES_FOR_TEST = "maximumGcodeBytesForTest"
    const val KEY_OK = "ok"
    const val KEY_CANCELED = "canceled"
    const val KEY_ERROR = "error"
    const val KEY_PID = "pid"
    const val KEY_OUTPUT_PATH = "outputPath"
    const val KEY_LAYERS = "layers"
    const val KEY_ESTIMATED_SECONDS = "estimatedSeconds"
    const val KEY_FILAMENT_MM = "filamentMm"
    const val KEY_FILAMENT_GRAMS = "filamentGrams"
    const val KEY_SUGGESTED_FILENAME = "suggestedFilename"
    const val KEY_WARNING_CODES = "warningCodes"
    const val KEY_TOP_CORRECTION = "topCorrection"
    const val KEY_FILAMENT_COLORS = "filamentColors"
    const val KEY_NOZZLE_VOLUME = "nozzleVolume"
    const val KEY_LONG_RETRACTIONS = "longRetractions"
    const val KEY_RETRACTION_DISTANCES = "retractionDistances"
    const val KEY_SUPPORT_FILAMENTS = "supportFilaments"
    const val KEY_PURGE_VOLUMES = "purgeVolumes"
    const val KEY_ROTATION_RADIANS = "rotationRadians"
    const val KEY_BED_SIZE_X = "bedSizeX"
    const val KEY_BED_SIZE_Y = "bedSizeY"
    const val KEY_BED_ORIGIN_X = "bedOriginX"
    const val KEY_BED_ORIGIN_Y = "bedOriginY"
    const val KEY_BED_POLYGON = "bedPolygon"
    const val KEY_BED_EXCLUDE_AREA = "bedExcludeArea"
    const val KEY_BEST_OBJECT_POSITION_X = "bestObjectPositionX"
    const val KEY_BEST_OBJECT_POSITION_Y = "bestObjectPositionY"
    const val KEY_MINIMUM_GAP = "minimumGap"
    const val KEY_ARRANGED_LOWER_LEFT = "arrangedLowerLeft"
    const val KEY_OBJECT_SIZES = "objectSizes"
    const val KEY_OBJECT_CENTERS = "objectCenters"
    const val KEY_ARRANGED_ROTATIONS = "arrangedRotations"
    const val OUTPUT_DIRECTORY = SliceArtifactStore.OUTPUT_DIRECTORY
    const val MAX_OPTIONS_BYTES = 384 * 1_024
    const val MAX_REQUEST_BYTES = 640 * 1_024
}

private fun File.isInside(root: File): Boolean = this == root || path.startsWith(root.path + File.separator)

private fun encodedRequestBytes(paths: List<String>, options: String): Long =
    paths.fold(options.toByteArray(Charsets.UTF_8).size.toLong()) { total, path ->
        total + path.toByteArray(Charsets.UTF_8).size
    }
