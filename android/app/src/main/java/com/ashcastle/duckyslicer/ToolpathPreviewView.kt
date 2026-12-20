package com.ashcastle.duckyslicer

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Trace
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.lang.ref.WeakReference
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.viewinterop.AndroidView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class PreviewColorMode {
    FEATURE,
    FILAMENT,
}

private class SavedToolpathCamera {
    var pose = cameraPoseForPreset(WorkspaceCameraPreset.ISOMETRIC)
    var requestId: Long? = null
    var view: ToolpathSurfaceView? = null

    fun capture() {
        view?.let {
            pose = it.cameraPose()
            requestId = it.cameraRequestId()
        }
    }
}

private val ToolpathCameraSaver = listSaver<SavedToolpathCamera, Any>(
    save = { state ->
        state.capture()
        listOf(state.pose.yawDegrees, state.pose.elevationDegrees, state.pose.zoom,
            state.pose.panX, state.pose.panY, state.requestId ?: Long.MIN_VALUE)
    },
    restore = { values -> SavedToolpathCamera().apply {
        pose = WorkspaceCameraPose(values[0] as Float, values[1] as Float, values[2] as Float,
            values[3] as Float, values[4] as Float)
        requestId = (values[5] as Long).takeUnless { it == Long.MIN_VALUE }
    } },
)

private inline fun <T> traced(name: String, block: () -> T): T {
    Trace.beginSection(name)
    return try {
        block()
    } finally {
        Trace.endSection()
    }
}

@Composable
internal fun DepthTestedToolpathScene(
    preview: GcodeLayerPreview,
    bedSizeX: Float,
    bedSizeY: Float,
    bedOriginX: Float,
    bedOriginY: Float,
    bedPolygon: List<Float>,
    bedExcludeArea: List<Float>,
    opacity: Float,
    depthContrast: Float,
    visibleRoles: Set<Int>,
    colorMode: PreviewColorMode,
    filamentColors: List<Int>,
    detail: PreviewDetail,
    cameraRequest: WorkspaceCameraRequest?,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
    onPresented: (GcodeLayerPreview) -> Unit = {},
) {
    val currentOnPresented = rememberUpdatedState(onPresented)
    val currentOnUnavailable = rememberUpdatedState(onUnavailable)
    val savedCamera = rememberSaveable(saver = ToolpathCameraSaver) { SavedToolpathCamera() }
    var presented by remember { mutableStateOf<WeakReference<GcodeLayerPreview>?>(null) }
    val outstanding = presented?.get() !== preview
    var waiting by remember(preview) { mutableStateOf(false) }
    LaunchedEffect(outstanding, preview) {
        if (outstanding) {
            // Fast layer changes should not flash a spinner.
            delay(140)
            waiting = true
        } else waiting = false
    }
    Box(modifier) {
        AndroidView(
            factory = { context ->
                ToolpathSurfaceView(context) { currentOnUnavailable.value() }.also {
                    it.onPreviewDrawn = { current ->
                        presented = WeakReference(current)
                        currentOnPresented.value(current)
                    }
                    it.restoreCamera(savedCamera.pose, savedCamera.requestId)
                    savedCamera.view = it
                }
            },
            onRelease = {
                it.onPreviewDrawn = null
                savedCamera.capture()
                savedCamera.view = null
            },
            update = { view ->
                view.applyCameraRequest(cameraRequest)
                view.submit(
                    preview, bedSizeX, bedSizeY, bedOriginX, bedOriginY, bedPolygon, bedExcludeArea,
                    opacity, depthContrast, visibleRoles, colorMode, filamentColors, detail,
                )
            },
            modifier = Modifier.matchParentSize(),
        )
        if (outstanding && waiting) {
            Row(
                Modifier.align(Alignment.Center).glassSurface(DuckyRadius.control, DuckyPalette.glassPanel)
                    .padding(horizontal = 18.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(19.dp), color = DuckyPalette.accent, strokeWidth = 2.dp)
                Text(stringResource(R.string.loading_preview), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

internal fun supportsDepthTestedPreview(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    return (manager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x00030000
}

internal class ToolpathSurfaceView(
    context: Context,
    private val onUnavailable: () -> Unit,
) : GLSurfaceView(context) {
    private val applicationContext = context.applicationContext
    var onPreviewDrawn: ((GcodeLayerPreview) -> Unit)? = null
    private var rendererReady = false
    private var unavailableReported = false
    private var sceneSubmitted = false
    @Volatile
    private var latestSubmittedScene: ToolpathScene? = null
    private var startupWatchdogScheduled = false
    private val geometryGeneration = AtomicInteger()
    private val pendingGeometry = ConcurrentHashMap.newKeySet<PendingToolpathGeometry>()
    private val queuedGeometry = AtomicReference<PendingToolpathGeometry?>(null)
    private val geometryWorkerScheduled = AtomicBoolean()
    private val startupWatchdog = Runnable {
        startupWatchdogScheduled = false
        if (!rendererReady) reportUnavailableOnce()
    }
    private val toolpathRenderer = ToolpathRenderer(
        requestPrewarmFrame = { post { requestRender() } },
        requestGeometryBuild = ::requestGeometryBuild,
        reportRendererStarting = { post { markRendererStarting() } },
        reportFrameReady = { post(::markRendererReady) },
        reportPreviewDrawn = { preview ->
            post { if (latestSubmittedScene?.preview === preview) onPreviewDrawn?.invoke(preview) }
        },
        reportEffectiveDetail = { detail -> post { updateSettledSurfaceDetail(detail) } },
        reportUnavailable = { post(::reportUnavailableOnce) },
    )
    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onLowMemory() = releasePreviewMemory()

        override fun onTrimMemory(level: Int) {
            if (shouldReleaseToolpathGpuMemory(level)) releasePreviewMemory()
        }
    }
    private var memoryCallbacksRegistered = false
    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f
    private var lastCenterX = 0f
    private var lastCenterY = 0f
    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onDoubleTap(e: MotionEvent): Boolean {
            toolpathRenderer.inspectOrFit(e.x, e.y, width, height)
            requestRender()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean = performClick()
    }).also { it.setIsLongpressEnabled(false) }
    private var appliedCameraRequestId = Long.MIN_VALUE
    private var settledSurfaceDetail = PreviewDetail.PERFORMANCE
    private var activeSurfaceDetail = PreviewDetail.PERFORMANCE
    private var surfaceInteractionActive = false
    private var appliedSurfaceSize: PreviewSurfaceSize? = null
    private val restoreDetail = Runnable {
        surfaceInteractionActive = false
        toolpathRenderer.setInteractionActive(false)
        applySurfaceDetail(settledSurfaceDetail)
        requestRender()
    }

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 24, 8)
        setRenderer(toolpathRenderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        preserveEGLContextOnPause = true
    }

    fun submit(
        preview: GcodeLayerPreview,
        bedSizeX: Float,
        bedSizeY: Float,
        bedOriginX: Float,
        bedOriginY: Float,
        bedPolygon: List<Float>,
        bedExcludeArea: List<Float> = listOf(0f, 0f),
        opacity: Float,
        depthContrast: Float,
        visibleRoles: Set<Int>,
        colorMode: PreviewColorMode = PreviewColorMode.FEATURE,
        filamentColors: List<Int> = DefaultFilamentColors,
        detail: PreviewDetail,
    ) {
        val scene = ToolpathScene(
            preview = preview,
            bedSizeX = bedSizeX,
            bedSizeY = bedSizeY,
            bedOriginX = bedOriginX,
            bedOriginY = bedOriginY,
            bedPolygon = bedPolygon,
            bedExcludeArea = bedExcludeArea,
            opacity = opacity,
            depthContrast = depthContrast,
            detail = detail,
            visibleRoles = visibleRoles,
            colorMode = colorMode,
            filamentColors = filamentColors,
        )
        if (scene == latestSubmittedScene) return
        if (latestSubmittedScene?.detail != detail) {
            // Recomposition must not reset a calibrated automatic surface to
            // the startup tier, especially when dragging unrelated controls.
            updateSettledSurfaceDetail(
                if (detail == PreviewDetail.AUTOMATIC) PreviewDetail.PERFORMANCE else detail,
            )
        }
        invalidateGeometryRequests()
        latestSubmittedScene = scene
        sceneSubmitted = true
        toolpathRenderer.submit(scene)
        scheduleStartupWatchdog()
        requestRender()
    }

    internal fun rendererReadyForTest(): Boolean = rendererReady

    internal fun geometryUploadCountForTest(): Int = toolpathRenderer.geometryUploadCountForTest()

    internal fun renderBufferSizeForTest(): PreviewSurfaceSize = holder.surfaceFrame.let { frame ->
        PreviewSurfaceSize(frame.width(), frame.height())
    }

    internal fun logicalSurfaceSizeForTest(): PreviewSurfaceSize = PreviewSurfaceSize(
        width.coerceAtLeast(1),
        height.coerceAtLeast(1),
    )

    internal fun applyCameraRequest(request: WorkspaceCameraRequest?) {
        if (request == null || request.id == appliedCameraRequestId) return
        appliedCameraRequestId = request.id
        toolpathRenderer.applyCameraPreset(request.preset)
        requestRender()
    }

    internal fun cameraPose(): WorkspaceCameraPose = toolpathRenderer.cameraPose()

    internal fun cameraPoseForTest(): WorkspaceCameraPose = cameraPose()

    internal fun cameraRequestId(): Long? = appliedCameraRequestId

    internal fun restoreCamera(pose: WorkspaceCameraPose, requestId: Long?) {
        toolpathRenderer.restoreCamera(pose)
        appliedCameraRequestId = requestId ?: Long.MIN_VALUE
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        toolpathRenderer.setLogicalViewportSize(width, height)
        appliedSurfaceSize = null
        applySurfaceDetail(activeSurfaceDetail)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        taps.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(restoreDetail)
                surfaceInteractionActive = true
                toolpathRenderer.setInteractionActive(true)
                applySurfaceDetail(
                    previewDetailForInteraction(settledSurfaceDetail, interactionActive = true),
                )
                lastX = event.x
                lastY = event.y
            }

            MotionEvent.ACTION_POINTER_DOWN -> captureTwoFingerState(event)
            MotionEvent.ACTION_MOVE -> if (event.pointerCount >= 2) {
                val x0 = event.getX(0)
                val y0 = event.getY(0)
                val x1 = event.getX(1)
                val y1 = event.getY(1)
                val span = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
                val centerX = (x0 + x1) / 2f
                val centerY = (y0 + y1) / 2f
                if (lastSpan > 0f) {
                    toolpathRenderer.transformAt(
                        lastCenterX, lastCenterY,
                        centerX, centerY,
                        span / lastSpan,
                        width,
                        height,
                    )
                }
                lastSpan = span
                lastCenterX = centerX
                lastCenterY = centerY
            } else {
                val deltaX = event.x - lastX
                val deltaY = event.y - lastY
                toolpathRenderer.orbitBy(deltaX, deltaY)
                lastX = event.x
                lastY = event.y
            }

            MotionEvent.ACTION_POINTER_UP -> {
                lastSpan = 0f
                val remainingIndex = if (event.actionIndex == 0) 1 else 0
                if (remainingIndex < event.pointerCount) {
                    lastX = event.getX(remainingIndex)
                    lastY = event.getY(remainingIndex)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                lastSpan = 0f
                removeCallbacks(restoreDetail)
                postDelayed(restoreDetail, DETAIL_RESTORE_DELAY_MS)
            }
        }
        requestRender()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(restoreDetail)
        cancelStartupWatchdog()
        if (memoryCallbacksRegistered) {
            applicationContext.unregisterComponentCallbacks(memoryCallbacks)
            memoryCallbacksRegistered = false
        }
        releasePreviewMemory()
        latestSubmittedScene = null
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!memoryCallbacksRegistered) {
            applicationContext.registerComponentCallbacks(memoryCallbacks)
            memoryCallbacksRegistered = true
        }
        scheduleStartupWatchdog()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            scheduleStartupWatchdog()
            requestRender()
        } else {
            cancelStartupWatchdog()
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        rendererReady = false
        toolpathRenderer.expectFirstFrame()
        super.surfaceCreated(holder)
        scheduleStartupWatchdog()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        rendererReady = false
        cancelStartupWatchdog()
        super.surfaceDestroyed(holder)
    }

    private fun invalidateGeometryRequests() {
        geometryGeneration.incrementAndGet()
        queuedGeometry.set(null)
        pendingGeometry.clear()
    }

    private fun releasePreviewMemory() {
        invalidateGeometryRequests()
        latestSubmittedScene?.preview?.releaseDerivedMemoryForMemoryPressure()
        NativePreviewBufferPool.trimForMemoryPressure()
        queueEvent { toolpathRenderer.releaseGpuGeometryForMemoryPressure() }
    }

    internal fun releasePreviewMemoryForTest() = releasePreviewMemory()

    private fun requestGeometryBuild(scene: ToolpathScene, rendererGeneration: Int) {
        val request = PendingToolpathGeometry(scene, geometryGeneration.get(), rendererGeneration)
        if (latestSubmittedScene?.canReuseGeometryWhileBuilding(scene) != true || !pendingGeometry.add(request)) return
        // One waiting mesh per view. Scrubbing, opacity and tool changes can
        // produce many scenes while a single large geometry build is running.
        queuedGeometry.getAndSet(request)?.let(pendingGeometry::remove)
        scheduleGeometryWorker()
    }

    private fun scheduleGeometryWorker() {
        if (!geometryWorkerScheduled.compareAndSet(false, true)) return
        ToolpathGeometryBuildExecutor.execute {
            try {
                queuedGeometry.getAndSet(null)?.let(::buildGeometry)
            } finally {
                geometryWorkerScheduled.set(false)
                if (queuedGeometry.get() != null) scheduleGeometryWorker()
            }
        }
    }

    private fun buildGeometry(request: PendingToolpathGeometry) {
        val (scene, generation, rendererGeneration) = request
        if (generation != geometryGeneration.get() || !isAttachedToWindow) {
            pendingGeometry.remove(request)
            return
        }
        val result = runCatching { ToolpathMeshBuilder.build(scene) }
        if (generation != geometryGeneration.get() || !isAttachedToWindow) {
            pendingGeometry.remove(request)
            return
        }
        queueEvent {
            pendingGeometry.remove(request)
            if (generation == geometryGeneration.get()) {
                result.fold(
                    onSuccess = { payload ->
                        toolpathRenderer.submitPreparedGeometry(scene, payload, rendererGeneration)
                    },
                    onFailure = toolpathRenderer::reportGeometryBuildFailure,
                )
            }
        }
        post { requestRender() }
    }

    private fun captureTwoFingerState(event: MotionEvent) {
        if (event.pointerCount < 2) return
        val x0 = event.getX(0)
        val y0 = event.getY(0)
        val x1 = event.getX(1)
        val y1 = event.getY(1)
        lastSpan = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
        lastCenterX = (x0 + x1) / 2f
        lastCenterY = (y0 + y1) / 2f
    }

    private fun updateSettledSurfaceDetail(detail: PreviewDetail) {
        settledSurfaceDetail = detail
        if (!surfaceInteractionActive) applySurfaceDetail(detail)
    }

    private fun applySurfaceDetail(detail: PreviewDetail) {
        activeSurfaceDetail = detail
        if (width <= 0 || height <= 0) return
        val target = previewSurfaceSize(width, height, detail)
        if (target == appliedSurfaceSize) return
        appliedSurfaceSize = target
        if (target.width == width && target.height == height) {
            holder.setSizeFromLayout()
        } else {
            holder.setFixedSize(target.width, target.height)
        }
    }

    private fun scheduleStartupWatchdog() {
        if (
            rendererReady || unavailableReported || !sceneSubmitted ||
            !isAttachedToWindow || windowVisibility != View.VISIBLE || startupWatchdogScheduled
        ) {
            return
        }
        startupWatchdogScheduled = true
        postDelayed(startupWatchdog, RENDERER_STARTUP_TIMEOUT_MS)
    }

    private fun cancelStartupWatchdog() {
        removeCallbacks(startupWatchdog)
        startupWatchdogScheduled = false
    }

    private fun markRendererReady() {
        if (unavailableReported) return
        rendererReady = true
        cancelStartupWatchdog()
    }

    private fun markRendererStarting() {
        if (unavailableReported) return
        rendererReady = false
        scheduleStartupWatchdog()
    }

    private fun reportUnavailableOnce() {
        if (unavailableReported) return
        unavailableReported = true
        cancelStartupWatchdog()
        onUnavailable()
    }

    private companion object {
        const val DETAIL_RESTORE_DELAY_MS = 220L
        const val RENDERER_STARTUP_TIMEOUT_MS = 5_000L
    }
}

private data class PendingToolpathGeometry(
    val scene: ToolpathScene,
    val generation: Int,
    val rendererGeneration: Int,
)

private object ToolpathGeometryBuildExecutor {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "DuckyPreviewGeometry").apply {
            priority = Thread.NORM_PRIORITY - 1
            isDaemon = true
        }
    }

    fun execute(block: () -> Unit) {
        executor.execute(block)
    }
}

internal fun shouldReleaseToolpathGpuMemory(level: Int): Boolean =
    level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN

internal data class ToolpathScene(
    val preview: GcodeLayerPreview,
    val bedSizeX: Float,
    val bedSizeY: Float,
    val opacity: Float,
    val depthContrast: Float,
    val detail: PreviewDetail,
    val visibleRoles: Set<Int> = (0 until GcodeLayerPreview.ROLE_COUNT).toSet(),
    val colorMode: PreviewColorMode = PreviewColorMode.FEATURE,
    val filamentColors: List<Int> = DefaultFilamentColors,
    val bedPolygon: List<Float> = rectangularBedPolygon(bedSizeX, bedSizeY),
    val bedExcludeArea: List<Float> = listOf(0f, 0f),
    val bedOriginX: Float = 0f,
    val bedOriginY: Float = 0f,
    val segmentBudgetOverride: Int? = null,
    val renderAsLines: Boolean = false,
    val inspectionWindow: PreviewInspectionWindow? = null,
) {
    init {
        require(filamentColors.size == GcodeLayerPreview.MAX_TOOL_COUNT)
        require(filamentColors.all { it in 0..0xFFFFFF })
    }

    /**
     * Preview payloads are immutable renderer inputs. Cache identity must therefore follow the
     * payload object, not hash every coordinate in its large FloatArray on every camera frame.
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ToolpathScene) return false
        return preview === other.preview &&
            bedSizeX.toBits() == other.bedSizeX.toBits() &&
            bedSizeY.toBits() == other.bedSizeY.toBits() &&
            opacity.toBits() == other.opacity.toBits() &&
            depthContrast.toBits() == other.depthContrast.toBits() &&
            detail == other.detail &&
            visibleRoles == other.visibleRoles &&
            colorMode == other.colorMode &&
            filamentColors == other.filamentColors &&
            bedPolygon == other.bedPolygon &&
            bedExcludeArea == other.bedExcludeArea &&
            bedOriginX.toBits() == other.bedOriginX.toBits() &&
            bedOriginY.toBits() == other.bedOriginY.toBits() &&
            segmentBudgetOverride == other.segmentBudgetOverride &&
            renderAsLines == other.renderAsLines &&
            inspectionWindow == other.inspectionWindow
    }

    override fun hashCode(): Int {
        var result = System.identityHashCode(preview)
        result = 31 * result + bedSizeX.hashCode()
        result = 31 * result + bedSizeY.hashCode()
        result = 31 * result + opacity.hashCode()
        result = 31 * result + depthContrast.hashCode()
        result = 31 * result + detail.hashCode()
        result = 31 * result + visibleRoles.hashCode()
        result = 31 * result + colorMode.hashCode()
        result = 31 * result + filamentColors.hashCode()
        result = 31 * result + bedPolygon.hashCode()
        result = 31 * result + bedExcludeArea.hashCode()
        result = 31 * result + bedOriginX.hashCode()
        result = 31 * result + bedOriginY.hashCode()
        result = 31 * result + (segmentBudgetOverride ?: 0)
        result = 31 * result + renderAsLines.hashCode()
        result = 31 * result + (inspectionWindow?.hashCode() ?: 0)
        return result
    }
}

internal fun ToolpathScene.canReuseGeometryWhileBuilding(requested: ToolpathScene): Boolean =
    preview === requested.preview &&
        (inspectionWindow == null || inspectionWindow == requested.inspectionWindow) &&
        bedSizeX.toBits() == requested.bedSizeX.toBits() &&
        bedSizeY.toBits() == requested.bedSizeY.toBits() &&
        opacity.toBits() == requested.opacity.toBits() &&
        depthContrast.toBits() == requested.depthContrast.toBits() &&
        visibleRoles == requested.visibleRoles &&
        colorMode == requested.colorMode &&
        filamentColors == requested.filamentColors &&
        bedPolygon == requested.bedPolygon &&
        bedExcludeArea == requested.bedExcludeArea &&
        bedOriginX.toBits() == requested.bedOriginX.toBits() &&
        bedOriginY.toBits() == requested.bedOriginY.toBits()

internal data class ToolpathRendererTelemetry(
    val geometryBuildMs: Double,
    val renderPlanMs: Double,
    val geometryPackMs: Double,
    val geometryUploadMs: Double,
    val lastDrawSubmitMs: Double,
)

internal class ToolpathRenderer(
    private val requestPrewarmFrame: () -> Unit = {},
    private val requestGeometryBuild: ((ToolpathScene, Int) -> Unit)? = null,
    private val reportRendererStarting: () -> Unit = {},
    private val reportFrameReady: () -> Unit = {},
    private val reportEffectiveDetail: (PreviewDetail) -> Unit = {},
    private val reportUnavailable: () -> Unit = {},
    private val programFactory: ((String, String) -> Int)? = null,
    private val reportPreviewDrawn: (GcodeLayerPreview) -> Unit = {},
) : GLSurfaceView.Renderer {
    @Volatile
    private var latestScene: ToolpathScene? = null
    private val uploadState = ToolpathGeometryUploadState(capacity = GPU_GEOMETRY_CACHE_SIZE)
    private val gpuGeometry = HashMap<ToolpathScene, ToolpathGpuGeometry>()
    private val preparedGeometry = LinkedHashMap<ToolpathScene, ToolpathUploadPayload>()
    private val adaptivePreviewController = AdaptivePreviewDetailController()
    private var pendingPrewarmScene: ToolpathScene? = null
    private var refinementRequestedForScene: ToolpathScene? = null
    private var bedProgram = 0
    private var bedPositionLocation = 0
    private var bedColorLocation = 0
    private var bedAcrossLocation = 0
    private var bedMatrixLocation = 0
    private var pointScaleLocation = 0
    private var toolpathProgram = 0
    private var sectionProgram = 0
    private var sectionMatrixLocation = -1
    private var toolpathStartLocation = 0
    private var toolpathEndLocation = 0
    private var toolpathHalfWidthLocation = 0
    private var toolpathColorLocation = 0
    private var toolpathMatrixLocation = 0
    private var lineProgram = 0
    private var linePositionLocation = 0
    private var lineColorLocation = 0
    private var lineMatrixLocation = 0
    private var viewportWidth = 1
    private var viewportHeight = 1
    @Volatile
    private var logicalViewportWidth = 1
    @Volatile
    private var logicalViewportHeight = 1
    private var yawDegrees = -45f
    private var elevationDegrees = 52f
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var geometryUploadCount = 0
    private var geometryBuildNanos = 0L
    private var renderPlanNanos = 0L
    private var geometryPackNanos = 0L
    private var geometryUploadNanos = 0L
    private var lastDrawSubmitNanos = 0L
    private var rendererUnavailable = false
    private var lastEffectiveDetail: PreviewDetail? = null
    private var lastDrawnScene: ToolpathScene? = null
    private var fallbackFrameCount = 0
    private var geometryGeneration = 0
    @Volatile
    private var frameReadyReported = false
    @Volatile
    private var interactionActive = false

    internal fun geometryUploadCountForTest(): Int = geometryUploadCount

    internal fun telemetryForTest(): ToolpathRendererTelemetry = ToolpathRendererTelemetry(
        geometryBuildMs = geometryBuildNanos / 1_000_000.0,
        renderPlanMs = renderPlanNanos / 1_000_000.0,
        geometryPackMs = geometryPackNanos / 1_000_000.0,
        geometryUploadMs = geometryUploadNanos / 1_000_000.0,
        lastDrawSubmitMs = lastDrawSubmitNanos / 1_000_000.0,
    )

    internal fun cachedGeometryCountForTest(): Int = gpuGeometry.size

    internal fun preparedGeometryCountForTest(): Int = preparedGeometry.size

    internal fun fallbackFrameCountForTest(): Int = fallbackFrameCount

    internal fun effectiveDetailForTest(): PreviewDetail? = lastEffectiveDetail

    internal fun cameraPoseForTest(): WorkspaceCameraPose = cameraPose()

    internal fun cameraPose(): WorkspaceCameraPose = WorkspaceCameraPose(
        yawDegrees = yawDegrees,
        elevationDegrees = elevationDegrees,
        zoom = zoom,
        panX = panX,
        panY = panY,
    )

    internal fun automaticCalibrationSettledForTest(): Boolean =
        adaptivePreviewController.isSettledForTest()

    internal fun expectFirstFrame() {
        frameReadyReported = false
    }

    internal fun releaseGpuGeometryForMemoryPressure() {
        geometryGeneration += 1
        gpuGeometry.values.forEach(::deleteGeometry)
        gpuGeometry.clear()
        uploadState.invalidate()
        preparedGeometry.clear()
        pendingPrewarmScene = null
        refinementRequestedForScene = null
        lastDrawnScene = null
    }

    internal fun submitPreparedGeometry(
        scene: ToolpathScene,
        payload: ToolpathUploadPayload,
        generation: Int,
    ): Boolean {
        if (generation != geometryGeneration) return false
        preparedGeometry[scene] = payload
        while (preparedGeometry.size > PREPARED_GEOMETRY_CACHE_SIZE) {
            val iterator = preparedGeometry.entries.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        return true
    }

    internal fun reportGeometryBuildFailure(failure: Throwable) {
        failRenderer("geometry_build", failure)
    }

    fun submit(scene: ToolpathScene) {
        latestScene = scene
    }

    fun setInteractionActive(active: Boolean) {
        interactionActive = active
    }

    fun setLogicalViewportSize(width: Int, height: Int) {
        logicalViewportWidth = width.coerceAtLeast(1)
        logicalViewportHeight = height.coerceAtLeast(1)
    }

    fun orbitBy(deltaX: Float, deltaY: Float) {
        yawDegrees += deltaX * 0.28f
        elevationDegrees = (elevationDegrees - deltaY * 0.22f).coerceIn(18f, 86f)
    }

    fun zoomBy(factor: Float) {
        if (!factor.isFinite() || factor <= 0f) return
        val preview = latestScene?.preview
        val limit = if (preview != null && preview.startLayer == preview.endLayer) 14f else 5f
        zoom = (zoom * factor).coerceIn(0.45f, limit)
    }

    fun inspectOrFit(x: Float, y: Float, width: Int, height: Int) {
        if (zoom > 1.05f) {
            zoom = 1f
            panX = 0f
            panY = 0f
        } else {
            transformAt(x, y, width * 0.5f, height * 0.46f, 2.7f / zoom, width, height)
        }
    }

    fun transformAt(
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        factor: Float,
        width: Int,
        height: Int,
    ) {
        val scene = latestScene ?: return
        if (width <= 0 || height <= 0 || !fromX.isFinite() || !fromY.isFinite() ||
            !toX.isFinite() || !toY.isFinite() || !factor.isFinite() || factor <= 0f
        ) return
        val fit = fitDistance(scene, width.toFloat() / height)
        val yaw = yawDegrees * (PI.toFloat() / 180f)
        val elevation = elevationDegrees * (PI.toFloat() / 180f)
        val sy = sin(yaw)
        val cy = cos(yaw)
        val se = sin(elevation)
        val ce = cos(elevation)
        // Invert the off-centre perspective projection onto the selected
        // horizontal slice. Bound magnification near the horizon in front view.
        val units = 2f * TAN_HALF_FOV / height
        fun planePoint(x: Float, y: Float, distance: Float): Offset {
            val u = (x - width * 0.5f) * units
            val v = (height * 0.46f - y) * units
            val t = distance * se / (se - v * ce).coerceAtLeast(0.35f * se)
            return Offset(t * (-sy * u - cy * v / se), t * (cy * u - sy * v / se))
        }
        val previous = planePoint(fromX, fromY, fit / zoom)
        zoomBy(factor)
        val next = planePoint(toX, toY, fit / zoom)
        val limit = (scene.preview.frame?.span ?: max(scene.bedSizeX, scene.bedSizeY)) * 1.5f
        panX = (panX + previous.x - next.x).coerceIn(-limit, limit)
        panY = (panY + previous.y - next.y).coerceIn(-limit, limit)
    }

    fun applyCameraPreset(preset: WorkspaceCameraPreset) {
        restoreCamera(cameraPoseForPreset(preset))
    }

    fun restoreCamera(pose: WorkspaceCameraPose) {
        yawDegrees = pose.yawDegrees
        elevationDegrees = pose.elevationDegrees
        zoom = pose.zoom
        panX = pose.panX
        panY = pose.panY
    }

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        geometryGeneration += 1
        frameReadyReported = false
        reportRendererStarting()
        bedProgram = 0
        toolpathProgram = 0
        sectionProgram = 0
        sectionMatrixLocation = -1
        lineProgram = 0
        geometryUploadCount = 0
        geometryBuildNanos = 0L
        renderPlanNanos = 0L
        geometryPackNanos = 0L
        geometryUploadNanos = 0L
        lastDrawSubmitNanos = 0L
        fallbackFrameCount = 0
        lastEffectiveDetail = null
        pendingPrewarmScene = null
        refinementRequestedForScene = null
        lastDrawnScene = null
        gpuGeometry.clear()
        preparedGeometry.clear()
        uploadState.invalidate()
        if (rendererUnavailable) return
        with(DuckyPalette.canvas) { GLES30.glClearColor(red, green, blue, 1f) }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        bedProgram = createProgramSafely(BED_VERTEX_SHADER, FRAGMENT_SHADER)
        toolpathProgram = createProgramSafely(TOOLPATH_VERTEX_SHADER, STROKE_FRAGMENT_SHADER)
        // Give adjoining beads a shared rounded crown in a section, but keep early-Z
        // rejection in the full-print shader. A failed optional shader uses flat caps.
        sectionProgram = createProgramSafely(
            TOOLPATH_VERTEX_SHADER,
            STROKE_FRAGMENT_SHADER.replaceFirst("#version 300 es", "#version 300 es\n#define SECTION_DEPTH"),
        )
        if (sectionProgram != 0) sectionMatrixLocation = GLES30.glGetUniformLocation(sectionProgram, "uMvp")
        lineProgram = createProgramSafely(LINE_VERTEX_SHADER, FRAGMENT_SHADER)
        if (bedProgram == 0 || toolpathProgram == 0 || lineProgram == 0) {
            failRenderer("program_creation")
            return
        }
        bedPositionLocation = GLES30.glGetAttribLocation(bedProgram, "aPosition")
        bedColorLocation = GLES30.glGetAttribLocation(bedProgram, "aColor")
        bedAcrossLocation = GLES30.glGetAttribLocation(bedProgram, "aAcross")
        bedMatrixLocation = GLES30.glGetUniformLocation(bedProgram, "uMvp")
        pointScaleLocation = GLES30.glGetUniformLocation(bedProgram, "uPointScale")
        toolpathStartLocation = GLES30.glGetAttribLocation(toolpathProgram, "aStart")
        toolpathEndLocation = GLES30.glGetAttribLocation(toolpathProgram, "aEnd")
        toolpathHalfWidthLocation = GLES30.glGetAttribLocation(toolpathProgram, "aHalfWidth")
        toolpathColorLocation = GLES30.glGetAttribLocation(toolpathProgram, "aColor")
        toolpathMatrixLocation = GLES30.glGetUniformLocation(toolpathProgram, "uMvp")
        linePositionLocation = GLES30.glGetAttribLocation(lineProgram, "aPosition")
        lineColorLocation = GLES30.glGetAttribLocation(lineProgram, "aColor")
        lineMatrixLocation = GLES30.glGetUniformLocation(lineProgram, "uMvp")
        val requiredLocations = intArrayOf(
            bedPositionLocation,
            bedColorLocation,
            bedAcrossLocation,
            bedMatrixLocation,
            pointScaleLocation,
            toolpathStartLocation,
            toolpathEndLocation,
            toolpathHalfWidthLocation,
            toolpathColorLocation,
            toolpathMatrixLocation,
            linePositionLocation,
            lineColorLocation,
            lineMatrixLocation,
        )
        if (requiredLocations.any { it < 0 } || !glOperationSucceeded("program_locations")) {
            failRenderer("program_locations")
        }
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        if (rendererUnavailable) return
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
        glOperationSucceeded("viewport")
    }

    override fun onDrawFrame(unused: GL10?) {
        if (rendererUnavailable) return
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        if (bedProgram == 0 || toolpathProgram == 0 || lineProgram == 0) {
            failRenderer("missing_program")
            return
        }
        val requestedScene = latestScene ?: return
        val preview = requestedScene.preview
        val sourceSegmentCount = preview.segments.size / GcodeLayerPreview.SEGMENT_STRIDE
        val isSection = preview.startLayer == preview.endLayer
        val smallPrint = sourceSegmentCount <= depthPreviewInteractionSegmentBudget(PreviewDetail.PERFORMANCE)
        val smallSection = isSection && smallPrint
        val sectionDocument = preview.navigation?.takeIf { smallSection }
        // Adjacent small sections of the same print have nearly identical
        // workloads. Recalibrating on every click would wait on the GPU up to
        // fifteen times per step. Meshes still use exact scene identity.
        val adaptiveWorkload = AdaptiveToolpathWorkload(
            scene = if (sectionDocument == null) requestedScene.copy(
                detail = PreviewDetail.AUTOMATIC,
                segmentBudgetOverride = null,
            ) else null,
            section = sectionDocument,
            workloadBand = if (sectionDocument == null) 0 else sourceSegmentCount / 1_024 + 1,
            viewportWidth = logicalViewportWidth,
            viewportHeight = logicalViewportHeight,
            denseOverview = zoom <= DENSE_PREVIEW_RIBBON_ZOOM,
        )
        val effectiveDetail = adaptivePreviewController.detailFor(
            requestedScene.detail,
            adaptiveWorkload,
        )
        val resolvedScene = if (requestedScene.detail == PreviewDetail.AUTOMATIC) {
            requestedScene.copy(detail = effectiveDetail)
        } else {
            requestedScene
        }
        val overview = shouldUseDenseOverviewLines(sourceSegmentCount, zoom)
        val overviewBudget = depthPreviewOverviewSegmentBudget(
            resolvedScene.detail,
            viewportWidth,
            viewportHeight,
            zoom,
        )
        // A cross section has no layers hiding one another. Keep the selected
        // tier's paths so a coarse screen-space cutoff cannot create gaps.
        val sourceScene = if (overview && !isSection) {
            resolvedScene.copy(
                segmentBudgetOverride = minOf(
                    resolvedScene.segmentBudgetOverride
                        ?: depthPreviewSegmentBudget(resolvedScene.detail),
                    overviewBudget,
                ),
            )
        } else {
            resolvedScene
        }
        if (lastEffectiveDetail != sourceScene.detail) {
            lastEffectiveDetail = sourceScene.detail
            reportEffectiveDetail(sourceScene.detail)
        }
        val prewarmAtFrameStart = pendingPrewarmScene
        pendingPrewarmScene = null
        val prewarmDetail = previewDetailForInteraction(sourceScene.detail, interactionActive = true)
        val interactionScene = if (prewarmDetail == sourceScene.detail) {
            sourceScene.copy(
                segmentBudgetOverride = depthPreviewInteractionSegmentBudget(sourceScene.detail),
            )
        } else {
            sourceScene.copy(
                detail = prewarmDetail,
                segmentBudgetOverride = depthPreviewInteractionSegmentBudget(sourceScene.detail),
            )
        }
        // A small print or layer fits the low-tier budget. Thin one-pixel
        // lines disappear against the grid on sparse or unlabelled jobs.
        val sourceDrawsLines = !smallPrint && shouldDrawToolpathLines(
            sourceScene.detail,
            interactionActive = false,
            initialPreview = false,
            denseOverview = overview,
        )
        val window = if (isSection && !interactionActive &&
            sourceSegmentCount > depthPreviewSegmentBudget(sourceScene.detail)
        ) inspectionWindow(sourceScene) else null
        val sourceGpuScene = sourceScene.copy(renderAsLines = sourceDrawsLines, inspectionWindow = window)
        val reuseSection = smallPrint && sourceSegmentCount <= 1_000
        val interactionGpuScene = if (reuseSection) sourceGpuScene else interactionScene.copy(renderAsLines = true)
        // A dense preview should become recognizable immediately. Draw the same coherent,
        // whole-path LOD used for gestures first, then replace it with requested detail on
        // the following dirty frame. This avoids blocking the first visible frame on tens of
        // thousands of software-rasterized extrusion ribbons without turning paths into dots.
        val initialPreview = !reuseSection && !interactionActive && refinementRequestedForScene != sourceScene
        val scene = if (interactionActive || initialPreview) interactionGpuScene else sourceGpuScene
        val fallbackScene = lastDrawnScene?.takeIf { candidate ->
            // Until a requested slice has uploaded, keep a complete frame from the same
            // document on screen. Never relabel its geometry as the newly requested one.
            val sameDocument = isSection && preview.navigation != null &&
                preview.navigation === candidate.preview.navigation &&
                preview.startLayer != candidate.preview.startLayer &&
                candidate.copy(preview = preview).canReuseGeometryWhileBuilding(scene)
            (candidate.canReuseGeometryWhileBuilding(scene) || sameDocument) && gpuGeometry.containsKey(candidate)
        } ?: interactionGpuScene.takeIf { it != scene && gpuGeometry.containsKey(it) }
        releaseStaleGeometry(buildSet {
            add(sourceGpuScene)
            add(interactionGpuScene)
            fallbackScene?.let(::add)
        })
        val requestedGeometry = geometryFor(scene)
        val drawScene: ToolpathScene
        val geometry: ToolpathGpuGeometry
        if (requestedGeometry != null) {
            drawScene = scene
            geometry = requestedGeometry
        } else if (fallbackScene != null) {
            drawScene = fallbackScene
            geometry = checkNotNull(geometryFor(fallbackScene))
            fallbackFrameCount += 1
        } else {
            return
        }
        val matrix = cameraMatrix(drawScene)
        val measureAutomaticFrame = !interactionActive && !initialPreview &&
            drawScene == scene &&
            adaptivePreviewController.shouldMeasure(requestedScene.detail, adaptiveWorkload)
        val measurementStartedNanos = if (measureAutomaticFrame) System.nanoTime() else 0L
        val drawStartedNanos = System.nanoTime()
        drawBed(geometry, matrix, drawScene)
        drawToolpaths(geometry, matrix, drawScene.renderAsLines,
            drawScene.preview.startLayer == drawScene.preview.endLayer)
        lastDrawSubmitNanos = System.nanoTime() - drawStartedNanos
        if (!glOperationSucceeded("frame_draw")) return
        if (lastDrawnScene?.preview !== drawScene.preview) reportPreviewDrawn(drawScene.preview)
        lastDrawnScene = drawScene
        if (measureAutomaticFrame) {
            // Calibration is limited to a small bounded sample window per tier. glFinish gives a
            // portable GLES3 completion measurement that includes fragment work instead
            // of the tiny CPU submission time; explicit quality modes never pay this cost.
            GLES30.glFinish()
            if (!glOperationSucceeded("adaptive_gpu_completion")) return
            val completionMs = (System.nanoTime() - measurementStartedNanos) / 1_000_000.0
            if (
                adaptivePreviewController.recordCompletedFrame(
                    requested = requestedScene.detail,
                    workload = adaptiveWorkload,
                    measuredDetail = sourceScene.detail,
                    completionMs = completionMs,
                ) || adaptivePreviewController.detailFor(requestedScene.detail, adaptiveWorkload) != sourceScene.detail
            ) {
                requestPrewarmFrame()
            }
        }
        if (!frameReadyReported) {
            frameReadyReported = true
            reportFrameReady()
        }

        if (initialPreview) {
            if (drawScene == scene) refinementRequestedForScene = sourceScene
            requestPrewarmFrame()
            return
        }

        if (!interactionActive && drawScene == sourceGpuScene && interactionGpuScene != sourceGpuScene) {
            if (uploadState.needsUpload(interactionGpuScene)) {
                if (prewarmAtFrameStart == interactionGpuScene) {
                    geometryFor(interactionGpuScene)
                } else {
                    pendingPrewarmScene = interactionGpuScene
                    requestPrewarmFrame()
                }
            }
        }
    }

    private fun drawBed(geometry: ToolpathGpuGeometry, matrix: FloatArray, scene: ToolpathScene) {
        GLES30.glUseProgram(bedProgram)
        GLES30.glUniformMatrix4fv(bedMatrixLocation, 1, false, matrix, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, geometry.bedBufferId)
        GLES30.glVertexAttribPointer(
            bedPositionLocation,
            3,
            GLES30.GL_FLOAT,
            false,
            BED_STRIDE_BYTES,
            BED_POSITION_OFFSET_BYTES,
        )
        GLES30.glEnableVertexAttribArray(bedPositionLocation)
        GLES30.glVertexAttribDivisor(bedPositionLocation, 0)
        GLES30.glVertexAttribPointer(
            bedColorLocation,
            4,
            GLES30.GL_FLOAT,
            false,
            BED_STRIDE_BYTES,
            BED_COLOR_OFFSET_BYTES,
        )
        GLES30.glEnableVertexAttribArray(bedColorLocation)
        GLES30.glVertexAttribDivisor(bedColorLocation, 0)
        GLES30.glVertexAttribPointer(
            bedAcrossLocation,
            1,
            GLES30.GL_FLOAT,
            false,
            BED_STRIDE_BYTES,
            BED_ACROSS_OFFSET_BYTES,
        )
        GLES30.glEnableVertexAttribArray(bedAcrossLocation)
        GLES30.glVertexAttribDivisor(bedAcrossLocation, 0)
        GLES30.glUniform1f(pointScaleLocation, 0f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, geometry.bedVertexCount)
        val onlyPoints = geometry.instanceCount == 0 && geometry.lineVertexCount == 0
        if (geometry.pointCount > 0 && (zoom <= 2.1f || onlyPoints)) {
            // One depth-tested point per occupied cell. Project its diameter into pixels.
            val pitch = scene.preview.surface?.pitch ?: 0f
            GLES30.glUniform1f(pointScaleLocation, viewportHeight * 1.374f * pitch * 2.05f)
            GLES30.glDrawArrays(GLES30.GL_POINTS, geometry.bedVertexCount, geometry.pointCount)
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun drawToolpaths(
        geometry: ToolpathGpuGeometry,
        matrix: FloatArray,
        drawInteractionLines: Boolean,
        section: Boolean,
    ) {
        if (
            (drawInteractionLines && geometry.lineVertexCount == 0) ||
            (!drawInteractionLines && geometry.instanceCount == 0)
        ) return
        traced("DuckyPreview.drawToolpaths") {
            if (drawInteractionLines) {
                drawToolpathLines(geometry, matrix)
                return@traced
            }
            val crown = section && sectionProgram != 0 && sectionMatrixLocation >= 0
            GLES30.glUseProgram(if (crown) sectionProgram else toolpathProgram)
            GLES30.glUniformMatrix4fv(if (crown) sectionMatrixLocation else toolpathMatrixLocation, 1, false, matrix, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, geometry.instanceBufferId)
            setInstanceAttribute(
                toolpathStartLocation,
                3,
                GLES30.GL_FLOAT,
                false,
                ToolpathMeshBuilder.INSTANCE_START_OFFSET_BYTES,
            )
            setInstanceAttribute(
                toolpathEndLocation,
                3,
                GLES30.GL_FLOAT,
                false,
                ToolpathMeshBuilder.INSTANCE_END_OFFSET_BYTES,
            )
            setInstanceAttribute(
                toolpathHalfWidthLocation,
                1,
                GLES30.GL_FLOAT,
                false,
                ToolpathMeshBuilder.INSTANCE_HALF_WIDTH_OFFSET_BYTES,
            )
            setInstanceAttribute(
                toolpathColorLocation,
                4,
                GLES30.GL_UNSIGNED_BYTE,
                true,
                ToolpathMeshBuilder.INSTANCE_COLOR_OFFSET_BYTES,
            )
            GLES30.glDrawArraysInstanced(
                GLES30.GL_TRIANGLE_STRIP,
                0,
                TOOLPATH_VERTICES_PER_INSTANCE,
                geometry.instanceCount,
            )
            val instanceLocations = intArrayOf(
                toolpathStartLocation,
                toolpathEndLocation,
                toolpathHalfWidthLocation,
                toolpathColorLocation,
            )
            for (location in instanceLocations) {
                GLES30.glVertexAttribDivisor(location, 0)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        }
    }

    /**
     * Software GLES drivers pay a large per-instance cost even for two-vertex lines. The
     * interaction/overview path therefore uses one compact explicit vertex stream and one
     * non-instanced draw. Ribbons keep the smaller instanced representation for settled detail.
     */
    private fun drawToolpathLines(geometry: ToolpathGpuGeometry, matrix: FloatArray) {
        if (geometry.lineVertexCount == 0) return
        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(lineMatrixLocation, 1, false, matrix, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, geometry.lineBufferId)
        GLES30.glVertexAttribPointer(
            linePositionLocation,
            3,
            GLES30.GL_FLOAT,
            false,
            ToolpathMeshBuilder.LINE_VERTEX_STRIDE_BYTES,
            ToolpathMeshBuilder.LINE_POSITION_OFFSET_BYTES,
        )
        GLES30.glEnableVertexAttribArray(linePositionLocation)
        GLES30.glVertexAttribDivisor(linePositionLocation, 0)
        GLES30.glVertexAttribPointer(
            lineColorLocation,
            4,
            GLES30.GL_UNSIGNED_BYTE,
            true,
            ToolpathMeshBuilder.LINE_VERTEX_STRIDE_BYTES,
            ToolpathMeshBuilder.LINE_COLOR_OFFSET_BYTES,
        )
        GLES30.glEnableVertexAttribArray(lineColorLocation)
        GLES30.glVertexAttribDivisor(lineColorLocation, 0)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, geometry.lineVertexCount)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun setInstanceAttribute(
        location: Int,
        size: Int,
        type: Int,
        normalized: Boolean,
        offsetBytes: Int,
    ) {
        GLES30.glVertexAttribPointer(
            location,
            size,
            type,
            normalized,
            ToolpathMeshBuilder.INSTANCE_STRIDE_BYTES,
            offsetBytes,
        )
        GLES30.glEnableVertexAttribArray(location)
        GLES30.glVertexAttribDivisor(location, 1)
    }

    private fun releaseStaleGeometry(retainedScenes: Set<ToolpathScene>) {
        gpuGeometry.keys.filterNot { it in retainedScenes }.forEach { staleScene ->
            gpuGeometry.remove(staleScene)?.let(::deleteGeometry)
            uploadState.remove(staleScene)
        }
        preparedGeometry.keys.removeAll { scene -> scene !in retainedScenes }
    }

    private fun geometryFor(scene: ToolpathScene): ToolpathGpuGeometry? {
        if (!uploadState.needsUpload(scene)) {
            uploadState.markUsed(scene)
            return gpuGeometry[scene]
        }
        preparedGeometry.remove(scene)?.let { payload ->
            return uploadGeometry(scene, payload)
        }
        requestGeometryBuild?.let { request ->
            request(scene, geometryGeneration)
            return null
        }
        return uploadGeometry(scene)
    }

    private fun uploadGeometry(scene: ToolpathScene): ToolpathGpuGeometry? {
        val payload = try {
            traced("DuckyPreview.buildGeometry") { ToolpathMeshBuilder.build(scene) }
        } catch (failure: RuntimeException) {
            failRenderer("geometry_build", failure)
            return null
        }
        return uploadGeometry(scene, payload)
    }

    private fun uploadGeometry(
        scene: ToolpathScene,
        payload: ToolpathUploadPayload,
    ): ToolpathGpuGeometry? {
        geometryBuildNanos += payload.geometryBuildNanos
        renderPlanNanos += payload.renderPlanNanos
        geometryPackNanos += payload.geometryPackNanos
        val buffers = IntArray(3)
        GLES30.glGenBuffers(buffers.size, buffers, 0)
        if (buffers.any { it == 0 } || GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            GLES30.glDeleteBuffers(buffers.size, buffers, 0)
            failRenderer("buffer_allocation")
            return null
        }
        val geometry = ToolpathGpuGeometry(
            bedBufferId = buffers[0],
            bedVertexCount = payload.bedVertices.remaining() / BED_FLOATS_PER_VERTEX - payload.pointCount,
            pointCount = payload.pointCount,
            instanceBufferId = buffers[1],
            instanceCount = payload.instanceCount,
            lineBufferId = buffers[2],
            lineVertexCount = payload.lineVertexCount,
        )
        val uploadStartedNanos = System.nanoTime()
        traced("DuckyPreview.uploadGeometry") {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, geometry.bedBufferId)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                payload.bedVertices.remaining() * Float.SIZE_BYTES,
                payload.bedVertices,
                GLES30.GL_STATIC_DRAW,
            )
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, geometry.instanceBufferId)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                payload.toolpathInstances.remaining(),
                payload.toolpathInstances,
                GLES30.GL_STATIC_DRAW,
            )
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, geometry.lineBufferId)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                payload.lineVertices.remaining(),
                payload.lineVertices,
                GLES30.GL_STATIC_DRAW,
            )
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        }
        geometryUploadNanos += System.nanoTime() - uploadStartedNanos
        if (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            deleteGeometry(geometry)
            failRenderer("buffer_upload")
            return null
        }
        uploadState.markUploaded(scene)?.let { evictedScene ->
            gpuGeometry.remove(evictedScene)?.let(::deleteGeometry)
        }
        gpuGeometry[scene] = geometry
        geometryUploadCount += 1
        return geometry
    }

    private fun deleteGeometry(geometry: ToolpathGpuGeometry) {
        GLES30.glDeleteBuffers(
            3,
            intArrayOf(geometry.bedBufferId, geometry.instanceBufferId, geometry.lineBufferId),
            0,
        )
    }

    private fun fitDistance(scene: ToolpathScene, aspect: Float): Float {
        val frame = scene.preview.frame ?: return max(scene.bedSizeX, scene.bedSizeY) * 1.55f
        val orbitFit = frame.span * 1.61f / aspect.coerceIn(0.08f, 1f)
        if (scene.preview.startLayer != scene.preview.endLayer || elevationDegrees <= 65f) return orbitFit
        // A flat section can use the phone's portrait area. Its projected
        // width and depth provide a closer fit than the 3D bounding sphere.
        val yaw = yawDegrees * (PI.toFloat() / 180f)
        val elevation = elevationDegrees * (PI.toFloat() / 180f)
        val sy = abs(sin(yaw))
        val cy = abs(cos(yaw))
        val dx = frame.width + 0.6f
        val dy = frame.depth + 0.6f
        val dz = scene.preview.maxZMm - scene.preview.minZMm + 0.1f
        val width = sy * dx + cy * dy
        val depth = cy * dx + sy * dy
        val height = sin(elevation) * depth + cos(elevation) * dz
        val nearExtent = (cos(elevation) * depth + sin(elevation) * dz) / 2f
        val planeFit = max(width / (aspect * 0.86f), height / 0.76f) / (2f * TAN_HALF_FOV) + nearExtent
        val blend = ((elevationDegrees - 65f) / 21f).coerceIn(0f, 1f)
        return orbitFit + (planeFit.coerceAtLeast(14f) - orbitFit) * blend
    }

    private fun inspectionWindow(scene: ToolpathScene): PreviewInspectionWindow? {
        val frame = scene.preview.frame ?: return null
        if (zoom < 2f || elevationDegrees < 55f) return null
        val aspect = viewportWidth.toFloat() / viewportHeight
        val distance = fitDistance(scene, aspect) / zoom
        val elevation = elevationDegrees * (PI.toFloat() / 180f)
        val yaw = yawDegrees * (PI.toFloat() / 180f)
        val se = sin(elevation)
        val ce = cos(elevation)
        val sy = abs(sin(yaw))
        val cy = abs(cos(yaw))
        val zExtent = (scene.preview.maxZMm - scene.preview.minZMm) * 0.5f + 0.05f
        // Bound all rays through the off-centre frustum, including the
        // tallest and lowest non-planar stroke, caps and a raster margin.
        val vertical = 1.08f * TAN_HALF_FOV
        val far = (distance * se + zExtent) / (se - vertical * ce)
        val halfWidth = far * aspect * TAN_HALF_FOV
        val halfDepth = (far * vertical + zExtent * ce) / se
        val dx = sy * halfWidth + cy * halfDepth + 1f
        val dy = cy * halfWidth + sy * halfDepth + 1f
        val x = frame.x + panX
        val y = frame.y + panY
        // Round outwards so small movements can reuse the same prepared mesh.
        val pitch = frame.horizontalSpan / 64f
        return PreviewInspectionWindow(
            floor((x - dx) / pitch) * pitch, floor((y - dy) / pitch) * pitch,
            ceil((x + dx) / pitch) * pitch, ceil((y + dy) / pitch) * pitch,
        )
    }

    private fun cameraMatrix(scene: ToolpathScene): FloatArray {
        val frame = scene.preview.frame
        val aspect = viewportWidth.toFloat() / viewportHeight
        val bedSpan = max(scene.bedSizeX, scene.bedSizeY)
        val distance = fitDistance(scene, aspect) / zoom
        val projection = FloatArray(16)
        val view = FloatArray(16)
        val result = FloatArray(16)
        Matrix.perspectiveM(
            projection,
            0,
            40f,
            aspect,
            0.5f,
            distance + max(bedSpan, frame?.span ?: bedSpan) * 3f,
        )
        val yaw = yawDegrees / 180f * PI.toFloat()
        val elevation = elevationDegrees / 180f * PI.toFloat()
        projection[9] = -0.08f
        val centerX = (frame?.x?.minus(scene.bedOriginX) ?: (scene.bedSizeX / 2f)) + panX
        val centerY = (frame?.y?.minus(scene.bedOriginY) ?: (scene.bedSizeY / 2f)) + panY
        val centerZ = frame?.z ?: 1f
        val horizontalDistance = distance * cos(elevation)
        Matrix.setLookAtM(
            view,
            0,
            centerX + horizontalDistance * cos(yaw),
            centerY + horizontalDistance * sin(yaw),
            centerZ + distance * sin(elevation),
            centerX,
            centerY,
            centerZ,
            0f,
            0f,
            1f,
        )
        Matrix.multiplyMM(result, 0, projection, 0, view, 0)
        return result
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        var vertex = 0
        var fragment = 0
        var created = 0
        try {
            vertex = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource)
            fragment = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
            created = GLES30.glCreateProgram()
            check(created != 0) { "Unable to create an OpenGL program" }
            GLES30.glAttachShader(created, vertex)
            GLES30.glAttachShader(created, fragment)
            GLES30.glLinkProgram(created)
            val status = IntArray(1)
            GLES30.glGetProgramiv(created, GLES30.GL_LINK_STATUS, status, 0)
            check(status[0] == GLES30.GL_TRUE) { GLES30.glGetProgramInfoLog(created) }
            return created
        } catch (failure: RuntimeException) {
            if (created != 0) GLES30.glDeleteProgram(created)
            throw failure
        } finally {
            if (vertex != 0) GLES30.glDeleteShader(vertex)
            if (fragment != 0) GLES30.glDeleteShader(fragment)
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        check(shader != 0) { "Unable to create an OpenGL shader" }
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] != GLES30.GL_TRUE) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            error(log)
        }
        return shader
    }

    private fun createProgramSafely(vertexSource: String, fragmentSource: String): Int = try {
        programFactory?.invoke(vertexSource, fragmentSource)
            ?: createProgram(vertexSource, fragmentSource)
    } catch (failure: RuntimeException) {
        Log.w(RENDERER_LOG_TAG, "Depth preview program creation failed", failure)
        0
    }

    private fun glOperationSucceeded(stage: String): Boolean {
        val error = GLES30.glGetError()
        if (error == GLES30.GL_NO_ERROR) return true
        failRenderer(stage, IllegalStateException("OpenGL error 0x${error.toString(16)}"))
        return false
    }

    private fun failRenderer(stage: String, failure: Throwable? = null) {
        if (rendererUnavailable) return
        rendererUnavailable = true
        geometryGeneration += 1
        if (failure == null) {
            Log.w(RENDERER_LOG_TAG, "Depth preview unavailable at $stage")
        } else {
            Log.w(RENDERER_LOG_TAG, "Depth preview unavailable at $stage", failure)
        }
        gpuGeometry.values.forEach(::deleteGeometry)
        gpuGeometry.clear()
        uploadState.invalidate()
        preparedGeometry.clear()
        pendingPrewarmScene = null
        refinementRequestedForScene = null
        lastDrawnScene = null
        if (bedProgram != 0) GLES30.glDeleteProgram(bedProgram)
        if (toolpathProgram != 0) GLES30.glDeleteProgram(toolpathProgram)
        if (sectionProgram != 0) GLES30.glDeleteProgram(sectionProgram)
        if (lineProgram != 0) GLES30.glDeleteProgram(lineProgram)
        bedProgram = 0
        toolpathProgram = 0
        sectionProgram = 0
        sectionMatrixLocation = -1
        lineProgram = 0
        reportUnavailable()
    }

    private companion object {
        const val RENDERER_LOG_TAG = "DuckyPreview"
        const val TAN_HALF_FOV = 0.36397023f // tan(40 degrees / 2)
        const val GPU_GEOMETRY_CACHE_SIZE = 2
        const val PREPARED_GEOMETRY_CACHE_SIZE = 3
        const val BED_FLOATS_PER_VERTEX = 8
        const val BED_STRIDE_BYTES = BED_FLOATS_PER_VERTEX * Float.SIZE_BYTES
        const val BED_POSITION_OFFSET_BYTES = 0
        const val BED_COLOR_OFFSET_BYTES = 3 * Float.SIZE_BYTES
        const val BED_ACROSS_OFFSET_BYTES = 7 * Float.SIZE_BYTES
        const val TOOLPATH_VERTICES_PER_INSTANCE = 4
        const val BED_VERTEX_SHADER = """#version 300 es
            uniform mat4 uMvp;
            in vec3 aPosition;
            in vec4 aColor;
            in float aAcross;
            uniform float uPointScale;
            out vec4 vColor;
            out float vAcross;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                gl_PointSize = clamp(uPointScale / max(gl_Position.w, 0.01), 1.5, 48.0);
                vColor = aColor;
                vAcross = uPointScale > 0.0 ? -2.0 : aAcross;
            }
        """
        const val TOOLPATH_VERTEX_SHADER = """#version 300 es
            uniform mat4 uMvp;
            layout(location=0) in vec3 aStart;
            layout(location=1) in vec3 aEnd;
            layout(location=2) in float aHalfWidth;
            layout(location=3) in vec4 aColor;
            out vec4 vColor;
            out float vAcross;
            out highp vec2 vEnds;
            const vec2 CORNERS[4] = vec2[4](
                vec2(0.0, -1.0),
                vec2(1.0, -1.0),
                vec2(0.0, 1.0),
                vec2(1.0, 1.0)
            );
            void main() {
                vec2 delta = aEnd.xy - aStart.xy;
                vec2 tangent = delta / max(length(delta), 0.0001);
                vec2 normal = vec2(-tangent.y, tangent.x);
                vec2 corner = CORNERS[gl_VertexID];
                vec3 cappedStart = vec3(aStart.xy - tangent * aHalfWidth, aStart.z);
                vec3 cappedEnd = vec3(aEnd.xy + tangent * aHalfWidth, aEnd.z);
                vec3 position = mix(cappedStart, cappedEnd, corner.x);
                position.xy += normal * aHalfWidth * corner.y;
                gl_Position = uMvp * vec4(position, 1.0);
                vColor = aColor;
                vAcross = corner.y;
                float lengthInRadii = length(delta) / max(aHalfWidth, 0.0001);
                vEnds = mix(vec2(-1.0, lengthInRadii + 1.0), vec2(lengthInRadii + 1.0, -1.0), corner.x);
            }
        """
        // Round the ends in the fragment shader. No extra cap vertices or per-stroke
        // draw calls. Keep points, the bed and low-detail lines on the cheaper shader.
        const val STROKE_FRAGMENT_SHADER = """#version 300 es
            precision highp float;
            in vec4 vColor;
            in float vAcross;
            in vec2 vEnds;
            out vec4 outColor;
            void main() {
                float endDistance = max(0.0, -min(vEnds.x, vEnds.y));
                float radius2 = vAcross * vAcross + endDistance * endDistance;
                float pixel = clamp(fwidth(radius2), 0.003, 0.22);
                if (radius2 > 1.0) discard;
                #ifdef SECTION_DEPTH
                float crownDepth = max(0.00005, 0.04 * gl_FragCoord.w * gl_FragCoord.w);
                gl_FragDepth = max(0.0, gl_FragCoord.z - (1.0 - radius2) * crownDepth);
                #endif
                float edge = smoothstep(0.56, 1.0, radius2);
                float crown = 0.06 * (1.0 - radius2);
                float light = 1.0 + crown - 0.30 * edge;
                float coverage = 1.0 - smoothstep(1.0 - pixel, 1.0, radius2);
                outColor = vec4(min(vColor.rgb * light, vec3(1.0)), vColor.a * coverage);
            }
        """
        const val LINE_VERTEX_SHADER = """#version 300 es
            uniform mat4 uMvp;
            in vec3 aPosition;
            in vec4 aColor;
            out vec4 vColor;
            out float vAcross;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                vColor = aColor;
                vAcross = 0.0;
            }
        """
        const val FRAGMENT_SHADER = """#version 300 es
            precision mediump float;
            in vec4 vColor;
            in float vAcross;
            out vec4 outColor;
            void main() {
                if (vAcross < -1.5) {
                    vec2 p = gl_PointCoord * 2.0 - 1.0;
                    if (dot(p, p) > 1.0) discard;
                    outColor = vColor;
                    return;
                }
                float edge = smoothstep(0.68, 0.98, abs(vAcross));
                float crown = (1.0 - abs(vAcross)) * 0.08;
                vec3 core = min(vColor.rgb * (1.0 + crown), vec3(1.0));
                outColor = vec4(mix(core, vColor.rgb * 0.14, edge), vColor.a);
            }
        """
    }
}

private data class AdaptiveToolpathWorkload(
    val scene: ToolpathScene?,
    val section: PreviewNavigation?,
    val workloadBand: Int,
    val viewportWidth: Int,
    val viewportHeight: Int,
    val denseOverview: Boolean,
)

private data class ToolpathGpuGeometry(
    val bedBufferId: Int,
    val bedVertexCount: Int,
    val pointCount: Int,
    val instanceBufferId: Int,
    val instanceCount: Int,
    val lineBufferId: Int,
    val lineVertexCount: Int,
)

internal class ToolpathGeometryUploadState(private val capacity: Int = 2) {
    private val uploadedScenes = ArrayList<ToolpathScene>(capacity)

    init {
        require(capacity > 0)
    }

    fun needsUpload(scene: ToolpathScene): Boolean = scene !in uploadedScenes

    fun markUploaded(scene: ToolpathScene): ToolpathScene? {
        uploadedScenes.remove(scene)
        uploadedScenes += scene
        return if (uploadedScenes.size > capacity) uploadedScenes.removeAt(0) else null
    }

    fun markUsed(scene: ToolpathScene) {
        if (uploadedScenes.remove(scene)) uploadedScenes += scene
    }

    fun remove(scene: ToolpathScene) {
        uploadedScenes.remove(scene)
    }

    fun invalidate() {
        uploadedScenes.clear()
    }
}

internal object ToolpathMeshBuilder {
    private val roleColors = arrayOf(
        floatArrayOf(1f, 0.812f, 0.251f),
        floatArrayOf(0.267f, 0.843f, 1f),
        floatArrayOf(0.4f, 0.545f, 1f),
        floatArrayOf(1f, 0.384f, 0.816f),
        floatArrayOf(0.655f, 0.545f, 0.98f),
        floatArrayOf(0.369f, 0.902f, 0.659f),
        floatArrayOf(1f, 0.42f, 0.42f),
        floatArrayOf(1f, 0.624f, 0.263f),
        floatArrayOf(0.275f, 0.396f, 0.565f),
        floatArrayOf(0f, 0.843f, 0.741f),
    )
    private val roleWidths =
        floatArrayOf(0.52f, 0.46f, 0.40f, 0.46f, 0.42f, 0.42f, 0.52f, 0.48f, 0.36f, 0.46f)

    internal const val INSTANCE_STRIDE_BYTES = 32
    internal const val INSTANCE_START_OFFSET_BYTES = 0
    internal const val INSTANCE_END_OFFSET_BYTES = 3 * Float.SIZE_BYTES
    internal const val INSTANCE_HALF_WIDTH_OFFSET_BYTES = 6 * Float.SIZE_BYTES
    internal const val INSTANCE_COLOR_OFFSET_BYTES = 7 * Float.SIZE_BYTES
    internal const val LINE_VERTEX_STRIDE_BYTES = 4 * Float.SIZE_BYTES
    internal const val LINE_POSITION_OFFSET_BYTES = 0
    internal const val LINE_COLOR_OFFSET_BYTES = 3 * Float.SIZE_BYTES
    internal const val EARLY_Z_OPACITY_THRESHOLD = 0.85f
    private const val PACKED_TOOLPATH_FLOATS = 8

    fun build(
        scene: ToolpathScene,
        useNativePacking: Boolean = true,
    ): ToolpathUploadPayload {
        val buildStartedNanos = System.nanoTime()
        val budget = scene.segmentBudgetOverride ?: depthPreviewSegmentBudget(scene.detail)
        val planStartedNanos = System.nanoTime()
        val plan = scene.preview.buildRenderPlan(budget, scene.visibleRoles, scene.inspectionWindow)
        val renderPlanNanos = System.nanoTime() - planStartedNanos
        val packingStartedNanos = System.nanoTime()
        val surface = scene.preview.surface?.takeIf { scene.opacity >= EARLY_Z_OPACITY_THRESHOLD }
        val bedBuilder = FloatBuilder(2_400 + (surface?.count ?: 0) * 8)
        val reverseForEarlyZ = scene.opacity >= EARLY_Z_OPACITY_THRESHOLD
        val nativePacked = if (useNativePacking && plan.segmentCount > 0) {
            NativeToolpathPacker.pack(scene, plan, reverseForEarlyZ)
        } else {
            null
        }
        val instanceBuilder = if (nativePacked == null && !scene.renderAsLines) {
            ToolpathInstanceBuilder(plan.segmentCount)
        } else {
            null
        }
        val lineBuilder = if (nativePacked == null && scene.renderAsLines) {
            ToolpathLineBuilder(plan.segmentCount)
        } else {
            null
        }
        addBed(
            bedBuilder,
            scene.bedSizeX,
            scene.bedSizeY,
            scene.bedPolygon,
            scene.bedExcludeArea,
        )
        val zSpan = (scene.preview.maxZMm - scene.preview.minZMm).coerceAtLeast(0.001f)
        // Preview G-code is layer ordered. For the normal near-opaque view, upload high
        // layers first so depth testing rejects covered internal fragments before shading.
        // A deliberately translucent view keeps source order so inner paths remain visible.
        val packedColors = FloatArray(GcodeLayerPreview.MAX_TOOL_COUNT)
        val packedColorValid = BooleanArray(GcodeLayerPreview.MAX_TOOL_COUNT)
        var colorZBits = 0
        var colorZInitialized = false
        var heightShadeMultiplier = 1f
        if (nativePacked == null) {
            val pathStep = if (reverseForEarlyZ) -1 else 1
            var pathIndex = if (reverseForEarlyZ) plan.pathStarts.lastIndex else 0
            while (pathIndex in plan.pathStarts.indices) {
                val pathStart = plan.pathStarts[pathIndex]
                val pathEndExclusive = plan.pathEndsExclusive[pathIndex]
                var segmentIndex = if (reverseForEarlyZ) pathEndExclusive - 1 else pathStart
                while (
                    if (reverseForEarlyZ) {
                        segmentIndex >= pathStart
                    } else {
                        segmentIndex < pathEndExclusive
                    }
                ) {
                    val offset = segmentIndex * GcodeLayerPreview.SEGMENT_STRIDE
                    val x1 = scene.preview.segments[offset] - scene.bedOriginX
                    val y1 = scene.preview.segments[offset + 1] - scene.bedOriginY
                    val x2 = scene.preview.segments[offset + 2] - scene.bedOriginX
                    val y2 = scene.preview.segments[offset + 3] - scene.bedOriginY
                    val z = scene.preview.segments[offset + 4]
                    val role = scene.preview.segments[offset + 5]
                        .toInt()
                        .coerceIn(0, roleColors.lastIndex)
                    val tool = scene.preview.segments[offset + GcodeLayerPreview.TOOL_OFFSET]
                        .toInt()
                        .coerceIn(0, GcodeLayerPreview.MAX_TOOL_COUNT - 1)
                    val dx = x2 - x1
                    val dy = y2 - y1
                    if (dx * dx + dy * dy >= 0.000001f) {
                        val nextZBits = z.toBits()
                        if (!colorZInitialized || nextZBits != colorZBits) {
                            colorZInitialized = true
                            colorZBits = nextZBits
                            packedColorValid.fill(false)
                            val normalizedHeight =
                                ((z - scene.preview.minZMm) / zSpan).coerceIn(0f, 1f)
                            val shade = scene.depthContrast * (1f - normalizedHeight) * 0.56f
                            heightShadeMultiplier = 1f - shade
                        }
                        val colorIndex = if (scene.colorMode == PreviewColorMode.FILAMENT) {
                            tool
                        } else {
                            role
                        }
                        if (!packedColorValid[colorIndex]) {
                            val base = if (scene.colorMode == PreviewColorMode.FILAMENT) {
                                rgbColor(scene.filamentColors[tool])
                            } else {
                                roleColors[role]
                            }
                            packedColors[colorIndex] = packedColor(
                                base[0] * heightShadeMultiplier,
                                base[1] * heightShadeMultiplier,
                                base[2] * heightShadeMultiplier,
                                scene.opacity,
                            )
                            packedColorValid[colorIndex] = true
                        }
                        val color = packedColors[colorIndex]
                        val halfWidth = roleWidths[role] / 2f
                        instanceBuilder?.segment(
                            x1, y1, z + 0.024f,
                            x2, y2, z + 0.024f,
                            halfWidth,
                            color,
                        )
                        lineBuilder?.segment(
                            x1, y1, z + 0.024f,
                            x2, y2, z + 0.024f,
                            color,
                        )
                    }
                    segmentIndex += pathStep
                }
                pathIndex += pathStep
            }
        }
        val pointCount = if (surface == null) 0 else addSurface(bedBuilder, scene, surface)
        val bedVertices = bedBuilder.finish()
        val nativeBuffer = nativePacked?.buffer
        val toolpathInstances = when {
            nativeBuffer != null && !scene.renderAsLines -> nativeBuffer
            else -> instanceBuilder?.finish() ?: ByteBuffer.allocateDirect(0)
        }
        val lineVertices = when {
            nativeBuffer != null && scene.renderAsLines -> nativeBuffer
            else -> lineBuilder?.finish() ?: ByteBuffer.allocateDirect(0)
        }
        val nativeSegmentCount = nativePacked?.segmentCount
        return ToolpathUploadPayload(
            bedVertices = bedVertices,
            toolpathInstances = toolpathInstances,
            instanceCount = if (scene.renderAsLines) {
                0
            } else {
                nativeSegmentCount ?: instanceBuilder?.instanceCount ?: 0
            },
            lineVertices = lineVertices,
            lineVertexCount = if (scene.renderAsLines) {
                nativeSegmentCount?.times(2) ?: lineBuilder?.vertexCount ?: 0
            } else {
                0
            },
            geometryBuildNanos = System.nanoTime() - buildStartedNanos,
            renderPlanNanos = renderPlanNanos,
            geometryPackNanos = System.nanoTime() - packingStartedNanos,
            nativePackingUsed = nativePacked != null,
            pointCount = pointCount,
        )
    }

    private object NativeToolpathPacker {
        @Volatile
        private var linkageAvailable = true

        fun pack(
            scene: ToolpathScene,
            plan: PreviewRenderPlan,
            reverseForEarlyZ: Boolean,
        ): NativePackedToolpath? {
            if (!linkageAvailable) return null
            val maximumBytes = plan.segmentCount * PACKED_TOOLPATH_FLOATS * Float.SIZE_BYTES
            val output = ByteBuffer.allocateDirect(maximumBytes).order(ByteOrder.nativeOrder())
            val segmentCount = try {
                NativeEngine.packToolpathGeometry(
                    segments = scene.preview.segments,
                    pathStarts = plan.pathStarts,
                    pathEndsExclusive = plan.pathEndsExclusive,
                    bedOriginX = scene.bedOriginX,
                    bedOriginY = scene.bedOriginY,
                    minZMm = scene.preview.minZMm,
                    maxZMm = scene.preview.maxZMm,
                    opacity = scene.opacity,
                    depthContrast = scene.depthContrast,
                    filamentColors = scene.filamentColors.toIntArray(),
                    colorByFilament = scene.colorMode == PreviewColorMode.FILAMENT,
                    reverseForEarlyZ = reverseForEarlyZ,
                    renderAsLines = scene.renderAsLines,
                    output = output,
                )
            } catch (_: LinkageError) {
                linkageAvailable = false
                return null
            }
            if (segmentCount !in 0..plan.segmentCount) return null
            val usedBytes = segmentCount * PACKED_TOOLPATH_FLOATS * Float.SIZE_BYTES
            output.position(0)
            output.limit(usedBytes)
            return NativePackedToolpath(output, segmentCount)
        }
    }

    private data class NativePackedToolpath(
        val buffer: ByteBuffer,
        val segmentCount: Int,
    )

    private fun packedColor(red: Float, green: Float, blue: Float, alpha: Float): Float =
        Float.fromBits(
            colorInt(alpha) shl 24 or
                (colorInt(blue) shl 16) or
                (colorInt(green) shl 8) or
                colorInt(red),
        )

    private fun rgbColor(rgb: Int): FloatArray = floatArrayOf(
        ((rgb shr 16) and 0xff) / 255f,
        ((rgb shr 8) and 0xff) / 255f,
        (rgb and 0xff) / 255f,
    )

    private fun colorInt(value: Float): Int =
        (value.coerceIn(0f, 1f) * 255f).roundToInt()

    private fun addSurface(builder: FloatBuilder, scene: ToolpathScene, surface: PreviewSurface): Int {
        val tools = scene.filamentColors.map(::rgbColor)
        val color = FloatArray(3)
        val points = surface.points
        val span = (scene.preview.maxZMm - scene.preview.minZMm).coerceAtLeast(0.001f)
        var count = 0
        for (i in points.indices step PreviewSurface.STRIDE) {
            val role = points[i + 3].toInt()
            if (role !in scene.visibleRoles) continue
            val base = if (scene.colorMode == PreviewColorMode.FILAMENT) tools[points[i + 4].toInt()] else roleColors[role]
            val depth = ((scene.preview.maxZMm - points[i + 2]) / span).coerceIn(0f, 1f)
            val light = points[i + 5] * (1f - scene.depthContrast * depth * 0.32f)
            for (channel in 0..2) color[channel] = (base[channel] * light).coerceIn(0f, 1f)
            builder.vertex(
                points[i] - scene.bedOriginX, points[i + 1] - scene.bedOriginY, points[i + 2],
                color, scene.opacity,
            )
            count++
        }
        return count
    }

    private fun addBed(
        builder: FloatBuilder,
        width: Float,
        depth: Float,
        bedPolygon: List<Float>,
        bedExcludeArea: List<Float>,
    ) {
        val polygon = bedPolygon.takeIf { bedPolygonIsValid(it, width, depth) }
            ?: rectangularBedPolygon(width, depth)
        val bedColor = with(DuckyPalette.bed) { floatArrayOf(red, green, blue) }
        val gridColor = with(DuckyPalette.grid) { floatArrayOf(red, green, blue) }
        val rimColor = with(DuckyPalette.rim) { floatArrayOf(red, green, blue) }
        triangulateBedPolygon(polygon).chunked(3).forEach { triangle ->
            triangle.forEach { index ->
                builder.vertex(polygon[index * 2], polygon[index * 2 + 1], -0.08f, bedColor, 1f)
            }
        }
        val step = if (max(width, depth) <= 230f) 20f else 30f
        var x = 0f
        while (x <= width) {
            verticalBedSegments(x, polygon).forEach { (start, end) ->
                addRibbon(
                    builder, x, start, x, end, -0.06f, -1f, 0f, 0.12f,
                    gridColor, 0.72f,
                )
            }
            x += step
        }
        var y = 0f
        while (y <= depth) {
            horizontalBedSegments(y, polygon).forEach { (start, end) ->
                addRibbon(
                    builder, start, y, end, y, -0.06f, 0f, 1f, 0.12f,
                    gridColor, 0.72f,
                )
            }
            y += step
        }
        repeat(polygon.size / 2) { index ->
            val next = (index + 1) % (polygon.size / 2)
            val x1 = polygon[index * 2]
            val y1 = polygon[index * 2 + 1]
            val x2 = polygon[next * 2]
            val y2 = polygon[next * 2 + 1]
            val length = hypot(x2 - x1, y2 - y1).coerceAtLeast(0.001f)
            addRibbon(
                builder,
                x1,
                y1,
                x2,
                y2,
                -0.04f,
                -(y2 - y1) / length,
                (x2 - x1) / length,
                0.35f,
                rimColor,
                0.9f,
            )
        }
        if (bedExcludeAreaIsValid(bedExcludeArea, width, depth) && bedExcludeArea.size >= 6) {
            repeat(bedExcludeArea.size / 2) { index ->
                val next = (index + 1) % (bedExcludeArea.size / 2)
                val x1 = bedExcludeArea[index * 2]
                val y1 = bedExcludeArea[index * 2 + 1]
                val x2 = bedExcludeArea[next * 2]
                val y2 = bedExcludeArea[next * 2 + 1]
                val length = hypot(x2 - x1, y2 - y1).coerceAtLeast(0.001f)
                addRibbon(
                    builder,
                    x1,
                    y1,
                    x2,
                    y2,
                    -0.02f,
                    -(y2 - y1) / length,
                    (x2 - x1) / length,
                    0.5f,
                    floatArrayOf(0.95f, 0.25f, 0.18f),
                    0.95f,
                )
            }
        }
    }

    private fun addRibbon(
        builder: FloatBuilder,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        z: Float,
        nx: Float,
        ny: Float,
        halfWidth: Float,
        color: FloatArray,
        alpha: Float,
        outlined: Boolean = false,
    ) = addQuad(
        builder,
        x1 + nx * halfWidth, y1 + ny * halfWidth, z,
        x2 + nx * halfWidth, y2 + ny * halfWidth, z,
        x2 - nx * halfWidth, y2 - ny * halfWidth, z,
        x1 - nx * halfWidth, y1 - ny * halfWidth, z,
        color,
        alpha,
        across1 = if (outlined) -1f else 0f,
        across2 = if (outlined) -1f else 0f,
        across3 = if (outlined) 1f else 0f,
        across4 = if (outlined) 1f else 0f,
    )

    private fun addQuad(
        builder: FloatBuilder,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        x4: Float, y4: Float, z4: Float,
        color: FloatArray,
        alpha: Float,
        across1: Float = 0f,
        across2: Float = 0f,
        across3: Float = 0f,
        across4: Float = 0f,
    ) {
        builder.vertex(x1, y1, z1, color, alpha, across1)
        builder.vertex(x2, y2, z2, color, alpha, across2)
        builder.vertex(x3, y3, z3, color, alpha, across3)
        builder.vertex(x1, y1, z1, color, alpha, across1)
        builder.vertex(x3, y3, z3, color, alpha, across3)
        builder.vertex(x4, y4, z4, color, alpha, across4)
    }
}

internal data class ToolpathUploadPayload(
    val bedVertices: FloatBuffer,
    val toolpathInstances: ByteBuffer,
    val instanceCount: Int,
    val lineVertices: ByteBuffer,
    val lineVertexCount: Int,
    val geometryBuildNanos: Long = 0L,
    val renderPlanNanos: Long = 0L,
    val geometryPackNanos: Long = 0L,
    val nativePackingUsed: Boolean = false,
    val pointCount: Int = 0,
) {
    val stagingByteCount: Int
        get() = bedVertices.remaining() * Float.SIZE_BYTES +
            toolpathInstances.remaining() + lineVertices.remaining()
}

private class ToolpathLineBuilder(initialSegmentCapacity: Int) {
    private var values = FloatArray(
        (initialSegmentCapacity * FLOATS_PER_SEGMENT).coerceAtLeast(FLOATS_PER_SEGMENT),
    )
    var vertexCount: Int = 0
        private set

    fun segment(
        startX: Float,
        startY: Float,
        startZ: Float,
        endX: Float,
        endY: Float,
        endZ: Float,
        packedColor: Float,
    ) {
        val offset = vertexCount * FLOATS_PER_VERTEX
        ensure(offset + FLOATS_PER_SEGMENT)
        values[offset] = startX
        values[offset + 1] = startY
        values[offset + 2] = startZ
        values[offset + 3] = packedColor
        values[offset + 4] = endX
        values[offset + 5] = endY
        values[offset + 6] = endZ
        values[offset + 7] = packedColor
        vertexCount += 2
    }

    fun finish(): ByteBuffer {
        val usedFloats = vertexCount * FLOATS_PER_VERTEX
        return ByteBuffer.allocateDirect(usedFloats * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .also { buffer -> buffer.asFloatBuffer().put(values, 0, usedFloats) }
    }

    private fun ensure(requiredFloats: Int) {
        if (requiredFloats <= values.size) return
        values = values.copyOf(max(values.size * 2, requiredFloats))
    }

    private companion object {
        const val FLOATS_PER_VERTEX =
            ToolpathMeshBuilder.LINE_VERTEX_STRIDE_BYTES / Float.SIZE_BYTES
        const val FLOATS_PER_SEGMENT = 2 * FLOATS_PER_VERTEX
    }
}

private class ToolpathInstanceBuilder(initialInstanceCapacity: Int) {
    private var values = FloatArray(
        (initialInstanceCapacity * TOOLPATH_INSTANCE_FLOATS).coerceAtLeast(
            TOOLPATH_INSTANCE_FLOATS,
        ),
    )
    var instanceCount: Int = 0
        private set

    fun segment(
        startX: Float,
        startY: Float,
        startZ: Float,
        endX: Float,
        endY: Float,
        endZ: Float,
        halfWidth: Float,
        packedColor: Float,
    ) {
        val offset = instanceCount * TOOLPATH_INSTANCE_FLOATS
        ensure(offset + TOOLPATH_INSTANCE_FLOATS)
        values[offset] = startX
        values[offset + 1] = startY
        values[offset + 2] = startZ
        values[offset + 3] = endX
        values[offset + 4] = endY
        values[offset + 5] = endZ
        values[offset + 6] = halfWidth
        values[offset + 7] = packedColor
        instanceCount += 1
    }

    fun finish(): ByteBuffer {
        val usedFloats = instanceCount * TOOLPATH_INSTANCE_FLOATS
        return ByteBuffer.allocateDirect(usedFloats * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .also { buffer -> buffer.asFloatBuffer().put(values, 0, usedFloats) }
    }

    private fun ensure(requiredFloats: Int) {
        if (requiredFloats <= values.size) return
        values = values.copyOf(max(values.size * 2, requiredFloats))
    }

    private companion object {
        const val TOOLPATH_INSTANCE_FLOATS =
            ToolpathMeshBuilder.INSTANCE_STRIDE_BYTES / Float.SIZE_BYTES
    }
}

private class FloatBuilder(initialCapacity: Int) {
    private var values = allocate(initialCapacity.coerceAtLeast(64))

    fun vertex(
        x: Float,
        y: Float,
        z: Float,
        color: FloatArray,
        alpha: Float,
        across: Float = 0f,
    ) {
        ensure(8)
        values.put(x)
        values.put(y)
        values.put(z)
        values.put(color[0])
        values.put(color[1])
        values.put(color[2])
        values.put(alpha)
        values.put(across)
    }

    fun finish(): FloatBuffer = values.apply { flip() }

    private fun ensure(additional: Int) {
        if (values.remaining() >= additional) return
        val next = allocate(max(values.capacity() * 2, values.position() + additional))
        values.flip()
        next.put(values)
        values = next
    }

    private fun allocate(capacity: Int): FloatBuffer = ByteBuffer
        .allocateDirect(capacity * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
}
