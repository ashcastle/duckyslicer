package com.ashcastle.duckyslicer

import android.net.Uri
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val WorkspaceAccent = DuckyPalette.accent
private val OnWorkspaceAccent = DuckyPalette.onAccent
private const val PreviewDepthBands = 12
private const val TabletShortestSideDp = 600f
private const val CompactNavigationLabelFontScale = 1.5f
private const val WorkspaceTopOverlayClearanceDp = 142f
private const val ModelFaceDepthBands = 32
private const val ModelFaceShadeBands = 8
// Keep broad curves smooth in the mobile preview while retaining structural creases.
private const val ModelSharpEdgeCosine = 0.422618f
private const val PREPARE_PICKING_PREWARM_DELAY_MS = 180L
private const val FACET_BRUSH_MIN_RADIUS_DP = 8f
private const val FACET_BRUSH_MAX_RADIUS_DP = 48f
private const val DEFAULT_FACET_BRUSH_RADIUS_DP = 18f
private const val FACET_BRUSH_SIZE_STEPS = 9
private const val FACET_BRUSH_SAMPLE_HIT_RADIUS_RATIO = 0.28f
internal const val FACET_BRUSH_SAMPLE_COUNT = 37
internal const val MAX_FACET_BRUSH_STROKE_CENTERS = 6

internal data class PrepareDerivedCacheLifecycle(
    val suspended: Boolean = false,
    val generation: Long = 0L,
) {
    fun release(): PrepareDerivedCacheLifecycle =
        if (suspended) this else copy(suspended = true, generation = generation + 1L)

    fun resume(): PrepareDerivedCacheLifecycle =
        if (!suspended) this else copy(suspended = false, generation = generation + 1L)
}

internal fun useWorkspaceNavigationRail(widthDp: Float, heightDp: Float): Boolean =
    minOf(widthDp, heightDp) >= TabletShortestSideDp

internal fun showWorkspaceNavigationLabels(fontScale: Float): Boolean =
    fontScale < CompactNavigationLabelFontScale

internal fun workspacePanelMaxHeightDp(availableHeightDp: Float): Float =
    (availableHeightDp - WorkspaceTopOverlayClearanceDp).coerceAtLeast(1f)

internal fun workspaceEditingBusy(
    autoLaying: Boolean,
    arranging: Boolean,
    slicing: Boolean,
    previewLoading: Boolean,
): Boolean = autoLaying || arranging || slicing || previewLoading

internal data class WorkspaceCameraGesture(
    val pan: Offset,
    val zoom: Float,
)

internal fun anchoredWorkspacePanZoom(
    pan: Offset,
    zoom: Float,
    viewportAnchor: Offset,
    previousCentroid: Offset,
    currentCentroid: Offset,
    zoomChange: Float,
    zoomRange: ClosedFloatingPointRange<Float> = 0.45f..4.5f,
): WorkspaceCameraGesture {
    if (
        !pan.x.isFinite() || !pan.y.isFinite() || !zoom.isFinite() || zoom <= 0f ||
        !previousCentroid.x.isFinite() || !previousCentroid.y.isFinite() ||
        !currentCentroid.x.isFinite() || !currentCentroid.y.isFinite() ||
        !zoomChange.isFinite() || zoomChange <= 0f
    ) {
        return WorkspaceCameraGesture(pan, zoom)
    }
    val nextZoom = (zoom * zoomChange.coerceIn(0.75f, 1.3333f)).coerceIn(zoomRange)
    val appliedScale = nextZoom / zoom
    val previousSceneCenter = viewportAnchor + pan
    val nextSceneCenter = currentCentroid -
        (previousCentroid - previousSceneCenter) * appliedScale
    return WorkspaceCameraGesture(
        pan = nextSceneCenter - viewportAnchor,
        zoom = nextZoom,
    )
}

internal fun workspaceOrbitDelta(
    pointerDelta: Offset,
    viewportWidth: Float,
    viewportHeight: Float,
): Offset {
    if (
        !pointerDelta.x.isFinite() || !pointerDelta.y.isFinite() ||
        viewportWidth <= 0f || viewportHeight <= 0f
    ) {
        return Offset.Zero
    }
    return Offset(
        x = pointerDelta.x / viewportWidth * 150f,
        y = pointerDelta.y / viewportHeight * 110f,
    )
}

internal fun shouldUseDepthTestedPreview(
    renderingMode: PreviewRenderingMode,
    deviceSupported: Boolean,
    runtimeAvailable: Boolean,
): Boolean = renderingMode == PreviewRenderingMode.DEPTH_TESTED &&
    deviceSupported && runtimeAvailable

internal fun filamentSlotColor(
    slot: Int,
    filamentColors: List<Int> = DefaultFilamentColors,
): Color {
    val colors = filamentColors.ifEmpty { DefaultFilamentColors }
    return Color(
        0xFF000000.toInt() or colors[Math.floorMod(slot, colors.size)],
    )
}

internal fun projectVolumeColor(
    role: ProjectVolumeRole,
    filamentSlot: Int,
    filamentColors: List<Int> = DefaultFilamentColors,
): Color = when (role) {
    ProjectVolumeRole.MODEL_PART -> filamentSlotColor(filamentSlot, filamentColors)
    ProjectVolumeRole.NEGATIVE_VOLUME -> Color(0xFFFF7043)
    ProjectVolumeRole.PARAMETER_MODIFIER -> Color(0xFF42C6D7)
    ProjectVolumeRole.SUPPORT_BLOCKER -> Color(0xFFEF5350)
    ProjectVolumeRole.SUPPORT_ENFORCER -> Color(0xFF66BB6A)
}

private enum class SupportPaintTool(val state: SupportPaintState?, val label: Int) {
    ENFORCE(SupportPaintState.ENFORCE, R.string.support_enforce),
    BLOCK(SupportPaintState.BLOCK, R.string.support_block),
    ERASE(null, R.string.support_erase),
}

private enum class SeamPaintTool(val state: SeamPaintState?, val label: Int) {
    ENFORCE(SeamPaintState.ENFORCE, R.string.seam_enforce),
    BLOCK(SeamPaintState.BLOCK, R.string.seam_block),
    ERASE(null, R.string.seam_erase),
}

internal data class ModelScreenTriangle(
    val sourceFacetIndex: Int,
    val a: Offset,
    val b: Offset,
    val c: Offset,
    val depth: Float,
    val previewTriangleIndex: Int = sourceFacetIndex,
    val surfaceShade: Float = 1f,
    val volumeId: String = "",
    val filamentSlot: Int = 0,
    val volumeRole: ProjectVolumeRole = ProjectVolumeRole.MODEL_PART,
)

private data class ModelFaceBucket(
    val depthBand: Int,
    val filamentSlot: Int,
    val shadeBand: Int,
    val volumeRole: ProjectVolumeRole,
)

internal data class ModelMeshEdge(
    val triangleIndex: Int,
    val startVertex: Int,
    val endVertex: Int,
    val adjacentTriangleIndex: Int?,
    val sharp: Boolean,
)

private data class MeshVertexKey(val x: Int, val y: Int, val z: Int)

private data class MeshEdgeKey(val first: MeshVertexKey, val second: MeshVertexKey)

private data class MeshEdgeAccumulator(
    val triangleIndex: Int,
    val startVertex: Int,
    val endVertex: Int,
    val normal: FloatArray,
    var adjacentTriangleIndex: Int? = null,
    var sharp: Boolean = false,
    var faceCount: Int = 1,
)

internal fun buildModelMeshEdges(previewTriangles: FloatArray): List<ModelMeshEdge> {
    require(previewTriangles.size % 9 == 0)
    val edgeMap = LinkedHashMap<MeshEdgeKey, MeshEdgeAccumulator>()
    repeat(previewTriangles.size / 9) { triangleIndex ->
        val triangleOffset = triangleIndex * 9
        val normal = previewTriangleNormal(previewTriangles, triangleOffset)
        arrayOf(0 to 1, 1 to 2, 2 to 0).forEach { (startVertex, endVertex) ->
            val startKey = previewVertexKey(previewTriangles, triangleOffset + startVertex * 3)
            val endKey = previewVertexKey(previewTriangles, triangleOffset + endVertex * 3)
            val key = if (startKey.isBefore(endKey)) {
                MeshEdgeKey(startKey, endKey)
            } else {
                MeshEdgeKey(endKey, startKey)
            }
            val existing = edgeMap[key]
            if (existing == null) {
                edgeMap[key] = MeshEdgeAccumulator(
                    triangleIndex = triangleIndex,
                    startVertex = startVertex,
                    endVertex = endVertex,
                    normal = normal,
                )
            } else {
                existing.faceCount += 1
                if (existing.adjacentTriangleIndex == null) {
                    existing.adjacentTriangleIndex = triangleIndex
                }
                val normalDot = abs(
                    existing.normal[0] * normal[0] +
                        existing.normal[1] * normal[1] +
                        existing.normal[2] * normal[2],
                )
                if (!normalDot.isFinite() || normalDot < ModelSharpEdgeCosine || existing.faceCount > 2) {
                    existing.sharp = true
                }
            }
        }
    }
    return edgeMap.values.map { edge ->
        ModelMeshEdge(
            triangleIndex = edge.triangleIndex,
            startVertex = edge.startVertex,
            endVertex = edge.endVertex,
            adjacentTriangleIndex = edge.adjacentTriangleIndex,
            sharp = edge.sharp,
        )
    }
}

private fun previewVertexKey(values: FloatArray, offset: Int): MeshVertexKey = MeshVertexKey(
    x = values[offset].normalizedFloatBits(),
    y = values[offset + 1].normalizedFloatBits(),
    z = values[offset + 2].normalizedFloatBits(),
)

private fun Float.normalizedFloatBits(): Int = if (this == 0f) 0 else toRawBits()

private fun MeshVertexKey.isBefore(other: MeshVertexKey): Boolean =
    x < other.x || x == other.x && (y < other.y || y == other.y && z <= other.z)

private fun previewTriangleNormal(values: FloatArray, offset: Int): FloatArray {
    val ux = values[offset + 3] - values[offset]
    val uy = values[offset + 4] - values[offset + 1]
    val uz = values[offset + 5] - values[offset + 2]
    val vx = values[offset + 6] - values[offset]
    val vy = values[offset + 7] - values[offset + 1]
    val vz = values[offset + 8] - values[offset + 2]
    val nx = uy * vz - uz * vy
    val ny = uz * vx - ux * vz
    val nz = ux * vy - uy * vx
    val length = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
    if (!length.isFinite() || length <= 0.000001f) return floatArrayOf(0f, 0f, 0f)
    return floatArrayOf(nx / length, ny / length, nz / length)
}

internal data class ModelPoint3(
    val x: Float,
    val y: Float,
    val z: Float,
)

internal data class ModelMeasurement(
    val distanceMm: Float,
    val deltaXmm: Float,
    val deltaYmm: Float,
    val deltaZmm: Float,
)

internal data class ToolpathStyle(
    val code: Int,
    val label: Int,
    val color: Color,
    val widthDp: Float,
)

internal val ToolpathStyles = listOf(
    ToolpathStyle(0, R.string.toolpath_outer_wall, Color(0xFFFFCF40), 0.80f),
    ToolpathStyle(1, R.string.toolpath_inner_wall, Color(0xFF44D7FF), 0.72f),
    ToolpathStyle(2, R.string.toolpath_infill, Color(0xFF668BFF), 0.58f),
    ToolpathStyle(3, R.string.toolpath_top_surface, Color(0xFFFF62D0), 0.68f),
    ToolpathStyle(4, R.string.toolpath_internal_solid, Color(0xFFA78BFA), 0.62f),
    ToolpathStyle(5, R.string.toolpath_support, Color(0xFF5EE6A8), 0.60f),
    ToolpathStyle(6, R.string.toolpath_bridge, Color(0xFFFF6B6B), 0.78f),
    ToolpathStyle(7, R.string.toolpath_adhesion, Color(0xFFFF9F43), 0.70f),
    ToolpathStyle(8, R.string.toolpath_other, Color(0xFF466590), 0.78f),
    ToolpathStyle(9, R.string.toolpath_bottom_surface, Color(0xFF00D7BD), 0.68f),
)

private val ToolpathDrawOrder = listOf(8, 2, 4, 9, 3, 5, 7, 1, 0, 6)

internal fun List<ProjectObject>.supportLayerFilamentChanges(): Boolean {
    val usedSlots = HashSet<Int>()
    forEach { projectObject ->
        projectObject.volumes.forEach { volume ->
            if (volume.role.acceptsFilament) usedSlots += volume.filamentSlot
            if (volume.role.acceptsFacetPaint) {
                usedSlots += volume.multiColorPaint.facets.values
                if (volume.orcaFacetAnnotations.multiColor.maximumState > 0) return false
            }
        }
    }
    return usedSlots.size <= 1
}

enum class WorkspaceTab {
    SLICE,
    PREVIEW,
    DEVICE,
    PROJECT,
    SETTINGS,
}

@Composable
internal fun WorkspaceScreen(
    draftScope: String = "",
    selectedTab: WorkspaceTab,
    projectPlates: List<ProjectPlate>,
    selectedPlateId: String,
    projectObjects: List<ProjectObject>,
    selectedObjectId: String?,
    layerPauseEvents: LayerPauseEvents,
    layerFilamentChanges: LayerFilamentChanges,
    layerCustomGCodeEvents: LayerCustomGCodeEvents,
    sliceOptions: SliceOptions,
    profileCatalog: ProfileCatalog,
    profileRecents: ProfileRecents,
    appSettings: AppSettings,
    remoteDevices: List<RemoteDeviceProfile>,
    selectedRemoteDeviceId: String?,
    remoteStatus: RemoteDeviceStatus?,
    remoteUpload: RemoteUpload?,
    remoteBusy: Boolean,
    remoteUploadProgress: Int?,
    remoteRequestActive: Boolean,
    remoteUploadActive: Boolean,
    remoteRequestCancellationRequested: Boolean,
    remoteMessage: String?,
    remoteMessageIsError: Boolean,
    profileBusy: Boolean,
    profileTransferDirection: ProfileTransferDirection?,
    profileTransferCancellationRequested: Boolean,
    appSettingsSaveFailed: Boolean,
    supportReportExportState: SupportReportExportState,
    sliceOutcome: SliceOutcome?,
    previewOutcome: SliceOutcome?,
    layerPreview: GcodeLayerPreview?,
    previewStale: Boolean,
    importing: Boolean,
    autoLaying: Boolean,
    arranging: Boolean,
    splitting: Boolean,
    cutting: Boolean,
    simplifying: Boolean,
    projectEditActive: Boolean,
    projectEditCancellationRequested: Boolean,
    projectImporting: Boolean,
    projectExporting: Boolean,
    projectTransferCancellationRequested: Boolean,
    linkedProjectName: String?,
    linkedProjectDirty: Boolean,
    recentProjectDocuments: List<LinkedProjectDocument>,
    slicing: Boolean,
    sliceCancellationRequested: Boolean,
    sliceProgress: SliceProgress,
    previewLoading: Boolean,
    gcodeExportState: GcodeExportState,
    canExportAllGcode: Boolean,
    error: String?,
    notice: String?,
    canUndo: Boolean,
    canRedo: Boolean,
    onTabSelected: (WorkspaceTab) -> Unit,
    onChoose: () -> Unit,
    onImportProfiles: () -> Unit,
    onExportProfiles: () -> Unit,
    onShareProfiles: () -> Unit,
    onCancelProfileTransfer: () -> Unit,
    onCreatePrimitive: (OrcaPrimitive, Float) -> Unit,
    onCreateAuxiliaryPrimitive: (OrcaAuxiliaryPrimitiveDraft) -> Unit,
    onEditAuxiliaryVolume: (OrcaAuxiliaryVolumeEditDraft) -> Unit,
    onNewProject: () -> Unit,
    onOpenProject: () -> Unit,
    onOpenRecentProject: (LinkedProjectDocument) -> Unit,
    onForgetRecentProject: (LinkedProjectDocument) -> Unit,
    onSaveProject: (Boolean) -> Unit,
    onShareProject: () -> Unit,
    onExportModel: () -> Unit,
    onExportSelectedStl: () -> Unit,
    onPlateSelected: (String) -> Unit,
    onAddPlate: () -> Unit,
    onDuplicatePlate: () -> Unit,
    onRenamePlate: (String) -> Unit,
    onMovePlate: (Int) -> Unit,
    onRemovePlate: () -> Unit,
    onObjectSelected: (String?) -> Unit,
    onModelTransformChanged: (ModelTransform) -> Unit,
    onModelTransformPreview: (ModelTransform) -> Unit,
    onModelTransformCommitted: (ModelTransform) -> Unit,
    onObjectFilamentSelected: (FilamentProfile) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDuplicate: (String) -> Unit,
    onRenameObject: (String, String) -> Unit,
    onCopyObjectToPlate: (String, String) -> Unit,
    onMoveObjectToPlate: (String, String) -> Unit,
    onArrange: () -> Unit,
    onAutoLay: () -> Unit,
    onLayOnFace: (String, FloatArray) -> Boolean,
    onSplit: () -> Unit,
    onSplitParts: (String) -> Unit,
    onCut: (Float, Boolean) -> Unit,
    onSimplify: (Int) -> Unit,
    onCancelProjectEdit: () -> Unit,
    onCancelProjectImport: () -> Unit,
    onCancelProjectExport: () -> Unit,
    onSupportPaintPreview: (String, String, List<FacetPaintTarget>, SupportPaintState?) -> Unit,
    onSupportPaintCommitted: (String, String, SupportPaint, OrcaFacetAnnotation) -> Unit,
    onSeamPaintPreview: (String, String, List<FacetPaintTarget>, SeamPaintState?) -> Unit,
    onSeamPaintCommitted: (String, String, SeamPaint, OrcaFacetAnnotation) -> Unit,
    onBrimPointsChanged: (String, BrimPoints) -> Unit,
    onMultiColorPaintPreview: (String, String, List<FacetPaintTarget>, Int?) -> Unit,
    onConnectedColorFill: (String, String, Int, Int?, Float) -> Unit,
    onMultiColorPaintCommitted: (String, String, MultiColorPaint, OrcaFacetAnnotation) -> Unit,
    onVariableLayerHeightsChanged: (VariableLayerHeights) -> Unit,
    onObjectProcessOverridesChanged: (ObjectProcessOverrides) -> Unit,
    onHeightRangeModifiersChanged: (HeightRangeModifiers) -> Unit,
    onRemoveAuxiliaryVolume: (String) -> Unit,
    onRemoveModel: (String) -> Unit,
    onSlice: (Boolean) -> Unit,
    onCancelSlice: () -> Unit,
    onSave: (Boolean) -> Unit,
    onShareGcode: () -> Unit,
    onCancelGcodeExport: () -> Unit,
    onSliceOptionsChanged: (SliceOptions) -> Unit,
    onSavePrinterProfile: (String, SliceOptions) -> Unit,
    completedProfileSave: ProfileEditorSaveApplied? = null,
    onSaveFilamentProfile: (String, SliceOptions, Int) -> Unit,
    onSaveSlicingProfile: (String, SliceOptions) -> Unit,
    onUpdatePrinterProfile: (String, SliceOptions) -> Unit,
    onUpdateFilamentProfile: (String, SliceOptions, Int) -> Unit,
    onUpdateSlicingProfile: (String, SliceOptions) -> Unit,
    onRenamePrinterProfile: (String, String, SliceOptions) -> Unit,
    onRenameFilamentProfile: (String, String, SliceOptions) -> Unit,
    onRenameSlicingProfile: (String, String, SliceOptions) -> Unit,
    onDeletePrinterProfile: (String) -> Unit,
    onDeleteFilamentProfile: (String) -> Unit,
    onDeleteSlicingProfile: (String) -> Unit,
    onLayerRangeSelected: (Int, Int) -> Unit,
    onAddLayerPause: (Int, Float) -> Unit,
    onRemoveLayerPause: (Float) -> Unit,
    onPutLayerFilamentChange: (Int, Float, Int) -> Unit,
    onRemoveLayerFilamentChange: (Float) -> Unit,
    onPutLayerCustomGCode: (LayerCustomGCodeEvent) -> Unit,
    onRemoveLayerCustomGCode: (Float) -> Unit,
    onAppSettingsChanged: (AppSettings) -> Unit,
    onSupportReportExport: (Uri) -> Unit,
    onCancelSupportReportExport: () -> Unit,
    onRemoteDeviceSelected: (String) -> Unit,
    onRemoteDeviceSaved: (RemoteDeviceDraft) -> Unit,
    onRemoteDeviceDeleted: (String) -> Unit,
    onRemoteRefresh: () -> Unit,
    onRemoteUpload: () -> Unit,
    onRemoteCancelRequest: () -> Unit,
    onRemoteStart: () -> Unit,
    onRemotePause: () -> Unit,
    onRemoteResume: () -> Unit,
    onRemoteCancel: () -> Unit,
    remoteSetup: RemoteSetupBinding? = null,
    bundledCatalogUnavailable: Boolean = profileCatalog.usesBundledFallback(),
    previewFailed: Boolean = false,
    plateActions: PlateActions? = null,
) = BoxWithConstraints {
    val gcodePreviewImportModel = LocalGcodePreviewImportModel.current
    var gcodePreviewMessage by remember { mutableStateOf<String?>(null) }
    val importedGcode = rememberGcodePreviewUiBinding(
        model = gcodePreviewImportModel,
        onSucceeded = { onTabSelected(WorkspaceTab.PREVIEW) },
        onPresentation = { nextNotice, nextError ->
            gcodePreviewMessage = nextError ?: nextNotice
        },
    )
    val importedGcodeState = importedGcode.state
    val externalPreview = importedGcodeState.document != null || importedGcodeState.importing
    val canUseProjectOutput = !externalPreview && !previewStale && !previewFailed &&
        !slicing && sliceOutcome != null
    val displayedPreview = if (importedGcodeState.document != null) {
        importedGcodeState.document.preview
    } else {
        layerPreview
    }
    val displayedPreviewLoading = previewLoading || importedGcodeState.busy
    val exportingGcode = gcodeExportState.busy
    val gcodeExportCancellationRequested = gcodeExportState.cancellationRequested
    val selectedObject = projectObjects.firstOrNull { it.id == selectedObjectId }
    val stringResourceBrimPlacementHint = stringResource(R.string.brim_point_invalid)
    val selectedSingleVolume = selectedObject?.singleVolumeOrNull
    val availableFilaments = sliceOptions.resolvedFilamentSlots()
    val filamentColors = sliceOptions.previewFilamentColors()
    val displayedFilamentColors = if (importedGcodeState.document != null) {
        importedGcodeState.document.filamentColors.previewFilamentColors()
    } else {
        filamentColors
    }
    val layerFilamentColors = sliceOptions.resolvedFilamentColors()
    val layerFilamentChangesAvailable = availableFilaments.size > 1 &&
        projectObjects.supportLayerFilamentChanges()
    val dimensionObject = selectedObject ?: projectObjects.singleOrNull()
    val shapeTransform = dimensionObject?.transform?.copy(offsetXmm = 0f, offsetYmm = 0f, offsetZmm = 0f)
    val modelDimensions = remember(dimensionObject?.volumes, shapeTransform) {
        dimensionObject?.printExtents()
    }
    val activePlate = projectPlates.first { it.id == selectedPlateId }
    val plateReview = rememberPlateReview(activePlate, sliceOptions)
    var openPrinterEditor by remember(selectedTab) { mutableStateOf(false) }
    val profileShortcut = remember(draftScope, selectedPlateId) { ProfileShortcut() }
    var showAdvisor by rememberSaveable(draftScope, selectedPlateId) { mutableStateOf(false) }
    var showSetup by rememberSaveable(draftScope, selectedPlateId) { mutableStateOf(false) }
    var showChecksFirst by rememberSaveable(draftScope, selectedPlateId) { mutableStateOf(false) }
    var checkModel by rememberSaveable(draftScope, selectedPlateId, selectedObjectId) { mutableStateOf(false) }
    var showTimeline by rememberSaveable(draftScope, selectedPlateId) { mutableStateOf(false) }
    var copyTarget by rememberSaveable(draftScope, selectedPlateId) { mutableStateOf<String?>(null) }
    var pendingAssistTool by remember { mutableStateOf<Pair<PrintFix, String>?>(null) }

    fun openSetup(checks: Boolean) {
        showChecksFirst = checks
        showSetup = true
    }

    fun duplicateModel(id: String) {
        if (plateActions == null) onDuplicate(id) else copyTarget = id
    }
    val modelTransform = selectedObject?.transform ?: ModelTransform()
    val editingBusy = workspaceEditingBusy(
        autoLaying,
        arranging,
        slicing,
        displayedPreviewLoading,
    ) ||
        splitting || cutting || simplifying
    val tabletLayout = useWorkspaceNavigationRail(maxWidth.value, maxHeight.value)
    val dockedLayout = maxWidth >= 720.dp || (maxWidth >= 560.dp && maxWidth > maxHeight)
    var dockPanelExpanded by rememberSaveable { mutableStateOf(true) }
    var dockPanelWidthDp by rememberSaveable { mutableFloatStateOf(360f) }
    val panelAlignment = if (dockedLayout) Alignment.TopStart else Alignment.BottomCenter
    var showModelTools by rememberSaveable(draftScope, selectedPlateId) { mutableStateOf(false) }
    var placementMode by rememberSaveable { mutableStateOf(PlacementMode.POSITION) }
    var transformGizmoMode by remember(selectedObjectId) {
        mutableStateOf(TransformGizmoMode.MOVE)
    }
    fun showPlacement(mode: PlacementMode) {
        placementMode = mode
        if (mode == PlacementMode.SIZE) transformGizmoMode = TransformGizmoMode.SCALE
        if (mode == PlacementMode.POSITION) transformGizmoMode = TransformGizmoMode.MOVE
        showModelTools = true
        dockPanelExpanded = true
    }
    var showFilamentPicker by remember { mutableStateOf(false) }
    var showCutTool by remember { mutableStateOf(false) }
    var showSimplifyTool by remember { mutableStateOf(false) }
    var showSplitPartsTool by remember { mutableStateOf(false) }
    var showVariableLayerHeightTool by remember { mutableStateOf(false) }
    var showBedFaces by rememberSaveable(draftScope, selectedPlateId, selectedObjectId) { mutableStateOf(false) }
    var showObjectProcessSettings by remember { mutableStateOf(false) }
    var showHeightRangeModifiers by rememberSaveable { mutableStateOf(false) }
    val heightRangeDrafts = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var heightRangeOwner by rememberSaveable { mutableStateOf("$draftScope/$selectedPlateId/$selectedObjectId") }
    var showPrimitivePicker by remember { mutableStateOf(false) }
    var showAuxiliaryVolumes by remember { mutableStateOf(false) }
    var showAuxiliaryPrimitivePicker by remember { mutableStateOf(false) }
    var editingAuxiliaryVolumeId by remember { mutableStateOf<String?>(null) }
    var layingOnFace by remember { mutableStateOf(false) }
    var measuring by remember { mutableStateOf(false) }
    var measurementPoints by remember { mutableStateOf<List<ModelPoint3>>(emptyList()) }
    var supportPainting by remember { mutableStateOf(false) }
    var supportPaintTool by remember { mutableStateOf(SupportPaintTool.ENFORCE) }
    var seamPainting by remember { mutableStateOf(false) }
    var seamPaintTool by remember { mutableStateOf(SeamPaintTool.ENFORCE) }
    var multiColorPainting by rememberSaveable { mutableStateOf(false) }
    var multiColorPaintSlot by rememberSaveable { mutableStateOf<Int?>(1) }
    var multiColorWholeFacet by rememberSaveable { mutableStateOf(false) }
    var multiColorConnectedFill by rememberSaveable { mutableStateOf(false) }
    var multiColorFillAngle by rememberSaveable { mutableFloatStateOf(30f) }
    var facetBrushRadiusDp by rememberSaveable {
        mutableFloatStateOf(DEFAULT_FACET_BRUSH_RADIUS_DP)
    }
    var brimEditing by remember { mutableStateOf(false) }
    var brimDraft by remember { mutableStateOf(BrimPoints()) }
    var selectedBrimPointIndex by remember { mutableStateOf<Int?>(null) }
    var brimAddMode by remember { mutableStateOf(true) }
    var brimEditMessage by remember { mutableStateOf<String?>(null) }
    val previewFile = importedGcodeState.document?.output ?: previewOutcome?.output
    val filterKey = previewFile?.absolutePath
    var visibleToolpathRoles by rememberSaveable(filterKey, stateSaver = previewRoleSaver) { mutableStateOf(allPreviewRoles) }
    var visibleTool by rememberSaveable(filterKey) { mutableStateOf<Int?>(null) }
    var fitSection by rememberSaveable(filterKey) { mutableStateOf(false) }
    val inspectingSection = selectedTab == WorkspaceTab.PREVIEW &&
        displayedPreview != null && displayedPreview.startLayer == displayedPreview.endLayer
    val filteredPreview = rememberToolPreview(
        displayedPreview.takeIf { selectedTab == WorkspaceTab.PREVIEW }, visibleTool, fitSection && inspectingSection,
    )
    val filtering = selectedTab == WorkspaceTab.PREVIEW && displayedPreview != null && filteredPreview == null
    var showEstimate by rememberSaveable(filterKey) { mutableStateOf(false) }
    var inspectActivity by rememberSaveable(filterKey, selectedTab) { mutableStateOf<Int?>(null) }
    val estimateInputs = remember(filterKey) { EstimateInputs() }
    val estimates = plateActions?.results ?: PlateSliceResults()
    val previousEstimate = rememberPreviousEstimate(draftScope, selectedPlateId, projectPlates.map { it.id }, estimates)
    if (showEstimate && previewFile != null && selectedTab == WorkspaceTab.PREVIEW &&
        (importedGcodeState.document != null || canUseProjectOutput)
    ) {
        PrintReportSheet(
            file = previewFile,
            outcome = previewOutcome.takeIf { importedGcodeState.document == null },
            imported = importedGcodeState.document,
            preview = displayedPreview,
            plateId = selectedPlateId,
            plates = projectPlates,
            results = estimates,
            previous = previousEstimate,
            options = sliceOptions,
            colors = displayedFilamentColors,
            inputs = estimateInputs,
            onSelect = { id -> showEstimate = false; onPlateSelected(id) },
            onInspect = { index -> showEstimate = false; inspectActivity = index ?: -1 },
            onDismiss = { showEstimate = false },
        )
    }
    var previewColorModeName by rememberSaveable { mutableStateOf(PreviewColorMode.FEATURE.name) }
    val previewColorMode = PreviewColorMode.entries.firstOrNull {
        it.name == previewColorModeName
    } ?: PreviewColorMode.FEATURE
    var previewControlsExpanded by rememberSaveable(filterKey) { mutableStateOf(false) }
    var maximizePreview by rememberSaveable(filterKey, selectedTab) { mutableStateOf(false) }
    var presentedFrame by remember(filterKey) { mutableStateOf<java.lang.ref.WeakReference<GcodeLayerPreview>?>(null) }
    val immersive = maximizePreview && selectedTab == WorkspaceTab.PREVIEW && displayedPreview != null &&
        (externalPreview || (!previewStale && !previewFailed))
    var cameraRequestSequence by rememberSaveable { mutableLongStateOf(0L) }
    var modelCameraRequest by remember { mutableStateOf<WorkspaceCameraRequest?>(null) }
    var previewCameraRequest by remember(filterKey) { mutableStateOf<WorkspaceCameraRequest?>(null) }
    val cameraScopes = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var plateRemovalRequested by remember { mutableStateOf(false) }
    val statusHostState = remember { SnackbarHostState() }
    val plateActionsEnabled = !importing && !editingBusy && !projectImporting &&
        !projectExporting && !slicing && !previewLoading && !exportingGcode && !remoteBusy
    val printableCount = projectPlates.count { it.objects.isNotEmpty() }
    val pendingCount = projectPlates.count { it.objects.isNotEmpty() && estimates.resultFor(it.id) == null }
    var pendingSlice by remember(projectPlates, selectedPlateId, plateActions?.plateOptions, selectedTab) {
        mutableStateOf<Boolean?>(null)
    }
    var pendingCheckId by remember(draftScope) { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedPlateId, selectedTab, pendingCheckId) {
        if (pendingCheckId == selectedPlateId && selectedTab == WorkspaceTab.SLICE) {
            pendingCheckId = null
            openSetup(true)
        }
    }
    LaunchedEffect(pendingSlice, plateActionsEnabled, profileBusy) {
        val all = pendingSlice ?: return@LaunchedEffect
        if (!plateActionsEnabled || profileBusy) {
            pendingSlice = null
            return@LaunchedEffect
        }
        val blocked = if (plateActions == null) null else withContext(Dispatchers.Default) {
            projectPlates.firstOrNull { candidate ->
                candidate.objects.isNotEmpty() && (all || candidate.id == selectedPlateId) && (
                    if (candidate.id == selectedPlateId && plateReview != null) plateReview.blockers
                    else reviewPlate(candidate, plateActions.plateOptions[candidate.id] ?: sliceOptions) {
                        ensureActive()
                    }.blockers
                ) > 0
            }
        }
        pendingSlice = null
        if (selectedTab != WorkspaceTab.SLICE) onTabSelected(WorkspaceTab.SLICE)
        if (blocked != null) {
            if (blocked.id != selectedPlateId) onPlateSelected(blocked.id)
            pendingCheckId = blocked.id
        } else {
            gcodePreviewImportModel.clearDocument()
            onSlice(all)
        }
    }
    val canDuplicateSelectedPlate = projectPlates.size < MAX_PROJECT_PLATES &&
        projectPlates.sumOf { it.objects.size } + projectObjects.size <=
        ProjectStore.MAX_PROJECT_OBJECTS &&
        projectPlates.sumOf { plate -> plate.objects.sumOf { it.volumes.size } } +
        projectObjects.sumOf { it.volumes.size } <= ProjectStore.MAX_PROJECT_VOLUMES

    LaunchedEffect(error, notice, gcodePreviewMessage) {
        val message = error ?: notice ?: gcodePreviewMessage ?: return@LaunchedEffect
        val presentedGcodeMessage = error == null && notice == null && gcodePreviewMessage != null
        statusHostState.showSnackbar(
            message = message,
            duration = if (error != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        if (presentedGcodeMessage) gcodePreviewMessage = null
    }

    fun beginBrimEditing(projectObject: ProjectObject) {
        showModelTools = false
        layingOnFace = false
        measuring = false
        measurementPoints = emptyList()
        supportPainting = false
        seamPainting = false
        multiColorPainting = false
        brimDraft = projectObject.brimPoints
        selectedBrimPointIndex = projectObject.brimPoints.points.lastIndex.takeIf { it >= 0 }
        brimAddMode = projectObject.brimPoints.points.isEmpty()
        brimEditMessage = null
        brimEditing = true
    }

    fun requestCameraPreset(preset: WorkspaceCameraPreset) {
        cameraRequestSequence += 1L
        val next = WorkspaceCameraRequest(cameraRequestSequence, preset)
        if (selectedTab == WorkspaceTab.PREVIEW) previewCameraRequest = next else modelCameraRequest = next
    }

    fun selectPreviewRange(start: Int, end: Int) {
        if (start != end) fitSection = false
        if (displayedPreview != null && (start == end) != inspectingSection) {
            requestCameraPreset(if (start == end) WorkspaceCameraPreset.TOP else WorkspaceCameraPreset.ISOMETRIC)
        }
        if (importedGcodeState.document != null) gcodePreviewImportModel.loadRange(start, end)
        else onLayerRangeSelected(start, end)
    }

    if (inspectActivity != null && selectedTab == WorkspaceTab.PREVIEW && displayedPreview != null &&
        !previewLoading && (externalPreview || (!previewStale && !previewFailed))
    ) {
        PreviewLayerJump(
            displayedPreview,
            initial = inspectActivity?.takeIf { it in 0 until displayedPreview.layerCount } ?: if (displayedPreview.isWholePrint) {
                displayedPreview.navigation?.activity?.gaps?.firstOrNull() ?: (displayedPreview.layerCount - 1) / 2
            } else displayedPreview.endLayer,
            through = false, visibleRoles = visibleToolpathRoles, visibleTool = visibleTool,
            onDismiss = { inspectActivity = null },
            onSelect = { start, end ->
                inspectActivity = null
                selectPreviewRange(start, end)
            },
        )
    }

    if (showBedFaces && selectedObject != null && selectedTab == WorkspaceTab.SLICE && plateActionsEnabled) {
        BedFaceSheet(
            selectedObject, projectObjects, sliceOptions,
            onAuto = {
                showBedFaces = false
                showModelTools = false
                onAutoLay()
            },
            onApply = { pose ->
                showBedFaces = false
                onModelTransformChanged(pose)
            },
            onDismiss = { showBedFaces = false },
        )
    }

    fun filterPaths(roles: Set<Int>, tool: Int?, mode: PreviewColorMode) {
        visibleToolpathRoles = roles
        visibleTool = tool
        previewColorModeName = mode.name
    }

    LaunchedEffect(draftScope, selectedPlateId, selectedObjectId, selectedTab) {
        plateRemovalRequested = false
        showAuxiliaryVolumes = false
        showAuxiliaryPrimitivePicker = false
        editingAuxiliaryVolumeId = null
        val currentHeightOwner = "$draftScope/$selectedPlateId/$selectedObjectId"
        if (heightRangeOwner != currentHeightOwner || selectedTab != WorkspaceTab.SLICE) {
            showHeightRangeModifiers = false
            heightRangeOwner = currentHeightOwner
        }
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) {
            layingOnFace = false
            showModelTools = false
        }
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) {
            measuring = false
            measurementPoints = emptyList()
        }
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) supportPainting = false
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) seamPainting = false
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) multiColorPainting = false
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) brimEditing = false
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) showFilamentPicker = false
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) showCutTool = false
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) showSimplifyTool = false
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) showSplitPartsTool = false
        if (selectedObjectId == null || selectedTab != WorkspaceTab.SLICE) {
            showVariableLayerHeightTool = false
            showObjectProcessSettings = false
        }
    }
    LaunchedEffect(selectedTab) {
        if (selectedTab != WorkspaceTab.SLICE) {
            showPrimitivePicker = false
            showAdvisor = false
            showSetup = false
            showTimeline = false
        }
    }
    LaunchedEffect(pendingAssistTool, selectedObjectId, selectedTab) {
        val (tool, target) = pendingAssistTool ?: return@LaunchedEffect
        if (target != selectedObjectId || selectedTab != WorkspaceTab.SLICE) return@LaunchedEffect
        pendingAssistTool = null
        when (tool) {
            PrintFix.OBJECT -> showObjectProcessSettings = true
            PrintFix.VARIABLE -> showVariableLayerHeightTool = true
            PrintFix.HEIGHT_RANGE -> {
                heightRangeOwner = "$draftScope/$selectedPlateId/$selectedObjectId"
                showHeightRangeModifiers = true
            }
            else -> showPlacement(PlacementMode.POSITION)
        }
    }
    LaunchedEffect(availableFilaments.size) {
        if (availableFilaments.size < 2) {
            multiColorPainting = false
        }
        if (multiColorPaintSlot != null && multiColorPaintSlot !in availableFilaments.indices) {
            multiColorPaintSlot = availableFilaments.indices.lastOrNull()
        }
    }
    // Isolate the callbacks for each pane. Capturing the entire workspace in
    // BoxWithConstraints can exceed ART's method argument register budget.
    val devicePane: @Composable (Modifier) -> Unit = { panel ->
        DeviceSheet(
            addRequested = openPrinterEditor,
            onAddedEditorOpened = { openPrinterEditor = false },
            profiles = remoteDevices,
            selectedProfileId = selectedRemoteDeviceId,
            status = remoteStatus,
            upload = remoteUpload.takeIf { canUseProjectOutput },
            gcodeAvailable = canUseProjectOutput,
            busy = remoteBusy,
            uploadProgress = remoteUploadProgress,
            requestActive = remoteRequestActive,
            uploadActive = remoteUploadActive,
            requestCancellationRequested = remoteRequestCancellationRequested,
            message = remoteMessage,
            isError = remoteMessageIsError,
            confirmBeforePrint = appSettings.confirmBeforeRemotePrint,
            onSelect = onRemoteDeviceSelected,
            onSave = onRemoteDeviceSaved,
            onDelete = onRemoteDeviceDeleted,
            onRefresh = onRemoteRefresh,
            remoteSetup = remoteSetup,
            onUpload = onRemoteUpload,
            onCancelRequest = onRemoteCancelRequest,
            onStart = onRemoteStart,
            onPause = onRemotePause,
            onResume = onRemoteResume,
            onCancel = onRemoteCancel,
            modifier = panel,
        )
    }
    val projectPane: @Composable (Modifier) -> Unit = { panel ->
        ProjectSheet(
            objects = projectObjects,
            plates = projectPlates,
            selectedPlateId = selectedPlateId,
            replacementConfirmationRequired = requiresProjectReplacementConfirmation(
                plates = projectPlates,
                linkedDocumentDirty = linkedProjectDirty,
            ),
            selectedObjectId = selectedObjectId,
            outcome = sliceOutcome,
            busy = importing || editingBusy,
            importing = projectImporting,
            exporting = projectExporting,
            cancellationRequested = projectTransferCancellationRequested,
            linkedProjectName = linkedProjectName,
            linkedProjectDirty = linkedProjectDirty,
            recentProjectDocuments = recentProjectDocuments,
            onObjectSelected = onObjectSelected,
            canDuplicateObject = projectPlates.sumOf { it.objects.size } <
                ProjectStore.MAX_PROJECT_OBJECTS,
            onDuplicateObject = ::duplicateModel,
            onRenameObject = onRenameObject,
            onCopyObjectToPlate = onCopyObjectToPlate,
            onMoveObjectToPlate = onMoveObjectToPlate,
            onRemoveObject = onRemoveModel,
            onNewProject = onNewProject,
            onOpenProject = onOpenProject,
            onOpenRecentProject = onOpenRecentProject,
            onForgetRecentProject = onForgetRecentProject,
            onSaveProject = onSaveProject,
            onShareProject = onShareProject,
            onCancelProjectImport = onCancelProjectImport,
            onCancelProjectExport = onCancelProjectExport,
            modifier = panel,
        )
    }
    val settingsPane: @Composable (Modifier) -> Unit = { panel ->
        AppSettingsSheet(
            settings = appSettings,
            saveFailed = appSettingsSaveFailed,
            supportReportExportState = supportReportExportState,
            onSettingsChanged = onAppSettingsChanged,
            onSupportReportExport = onSupportReportExport,
            onCancelSupportReportExport = onCancelSupportReportExport,
            modifier = panel,
        )
    }
    val renderBed: @Composable (Boolean, Boolean, Modifier) -> Unit = { focusSelected, emptyPlate, bedModifier ->
        val inPreview = selectedTab == WorkspaceTab.PREVIEW
        // Keep an inspection's top view separate from model placement and its gestures.
        cameraScopes.SaveableStateProvider(if (inPreview) "preview" else "placement") {
            key(if (inPreview) filterKey else null) {
                BedScene(
                    projectObjects = if (selectedTab == WorkspaceTab.PREVIEW) emptyList() else projectObjects,
                    selectedObjectId = selectedObjectId,
                    // Keep the GL surface and its camera alive while preparing a filter.
                    preview = filteredPreview ?: displayedPreview.takeIf { filtering },
                    onPresented = { presentedFrame = java.lang.ref.WeakReference(it) },
                    filamentColors = displayedFilamentColors,
                    bedSizeX = sliceOptions.bedSizeX,
                    bedSizeY = sliceOptions.bedSizeY,
                    maxPrintHeight = sliceOptions.maxPrintHeight,
                    bedOriginX = sliceOptions.bedOriginX,
                    bedOriginY = sliceOptions.bedOriginY,
                    bedPolygon = sliceOptions.bedPolygon,
                    bedExcludeArea = sliceOptions.bedExcludeArea,
                    toolpathOpacity = appSettings.toolpathOpacity,
                    toolpathDepthContrast = appSettings.toolpathDepthContrast,
                    visibleToolpathRoles = visibleToolpathRoles,
                    previewColorMode = previewColorMode,
                    previewDetail = appSettings.previewDetail,
                    previewRenderingMode = appSettings.previewRenderingMode,
                    cameraRequest = if (selectedTab == WorkspaceTab.PREVIEW) previewCameraRequest else modelCameraRequest,
                    focusExtents = modelDimensions.takeIf { focusSelected },
                    objectManipulationEnabled = selectedTab == WorkspaceTab.SLICE &&
                        !importing && !editingBusy && !slicing && !previewLoading &&
                        !layingOnFace && !measuring && !supportPainting && !seamPainting &&
                        !multiColorPainting && !brimEditing,
                    transformGizmoMode = transformGizmoMode,
                    layOnFaceObjectId = selectedObjectId.takeIf { layingOnFace },
                    measureObjectId = selectedObjectId.takeIf { measuring },
                    measurementPoints = measurementPoints,
                    supportPaintObjectId = selectedObjectId.takeIf { supportPainting },
                    supportPaintState = supportPaintTool.state,
                    seamPaintObjectId = selectedObjectId.takeIf { seamPainting },
                    seamPaintState = seamPaintTool.state,
                    multiColorPaintObjectId = selectedObjectId.takeIf { multiColorPainting },
                    multiColorPaintSlot = multiColorPaintSlot,
                    facetBrushRadiusDp = facetBrushRadiusDp,
                    multiColorWholeFacet = multiColorWholeFacet,
                    multiColorConnectedFill = multiColorConnectedFill,
                    multiColorFillAngle = multiColorFillAngle,
                    brimEditObjectId = selectedObjectId.takeIf { brimEditing },
                    brimPoints = brimDraft,
                    selectedBrimPointIndex = selectedBrimPointIndex,
                    brimAddMode = brimAddMode,
                    onObjectSelected = onObjectSelected,
                    onModelTransformPreview = onModelTransformPreview,
                    onModelTransformCommitted = onModelTransformCommitted,
                    onLayOnFace = { objectId, triangle ->
                        if (onLayOnFace(objectId, triangle)) layingOnFace = false
                    },
                    onMeasurePoint = { point ->
                        measurementPoints = nextMeasurementPoints(measurementPoints, point)
                    },
                    onSupportPaintPreview = onSupportPaintPreview,
                    onSupportPaintCommitted = onSupportPaintCommitted,
                    onSeamPaintPreview = onSeamPaintPreview,
                    onSeamPaintCommitted = onSeamPaintCommitted,
                    onBrimPointSelected = { selectedBrimPointIndex = it },
                    onBrimPointAdded = { point ->
                        if (brimDraft.points.size < BrimPoints.MAX_POINTS) {
                            brimDraft = BrimPoints(brimDraft.points + point)
                            selectedBrimPointIndex = brimDraft.points.lastIndex
                            brimAddMode = false
                            brimEditMessage = null
                        }
                    },
                    onBrimPointMoved = { index, point ->
                        if (index in brimDraft.points.indices) {
                            brimDraft = BrimPoints(
                                brimDraft.points.toMutableList().apply { this[index] = point },
                            )
                            brimEditMessage = null
                        }
                    },
                    onBrimPointInvalid = {
                        brimEditMessage = stringResourceBrimPlacementHint
                    },
                    onMultiColorPaintPreview = onMultiColorPaintPreview,
                    onConnectedColorFill = onConnectedColorFill,
                    onMultiColorPaintCommitted = onMultiColorPaintCommitted,
                    emptyPlate = emptyPlate,
                    onImport = onChoose,
                    modifier = bedModifier,
                )
            }
        }
    }

    Scaffold(
        modifier = Modifier.workspaceLight(),
        containerColor = Color.Transparent,
        contentColor = DuckyPalette.text,
        snackbarHost = {
            SnackbarHost(
                statusHostState,
                modifier = Modifier.padding(bottom = if (selectedTab == WorkspaceTab.SLICE) 80.dp else 0.dp),
            )
        },
        bottomBar = {
            if (!tabletLayout && !immersive) WorkspaceNavigation(selectedTab = selectedTab, onSelected = onTabSelected)
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            if (tabletLayout && !immersive) WorkspaceNavigation(selectedTab, onTabSelected, vertical = true)
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxSize().clipToBounds()) {
                // Measure below Scaffold insets and navigation. This keeps the menu and
                // export actions reachable when large text makes a bottom sheet fill its height.
                val availableHeight = maxHeight
                val panelMaxHeight = workspacePanelMaxHeightDp(availableHeight.value).dp
                val maximumDockWidth = (maxWidth.value - 320f).coerceIn(280f, 560f)
                val expandedDockWidth = dockPanelWidthDp.coerceIn(280f, maximumDockWidth).dp
                val panelDensity = LocalDensity.current.density
                val dockWidth = if (dockedLayout && dockPanelExpanded && !immersive) expandedDockWidth else 0.dp
                val viewportWidth = maxWidth - dockWidth
                val settingsPanelModifier = if (dockedLayout) {
                    Modifier.align(panelAlignment).width(expandedDockWidth)
                        .then(if (selectedTab == WorkspaceTab.SLICE) Modifier else Modifier.fillMaxHeight())
                        .offset {
                            if (dockPanelExpanded) IntOffset.Zero else IntOffset(-expandedDockWidth.roundToPx(), 0)
                        }
                        .then(if (dockPanelExpanded) Modifier else Modifier.clearAndSetSemantics { })
                } else if (selectedTab == WorkspaceTab.SETTINGS) {
                    Modifier.align(panelAlignment).padding(top = 66.dp).fillMaxHeight()
                } else Modifier.align(panelAlignment).heightIn(max = panelMaxHeight)
                val editingTransform = showModelTools && selectedObject != null &&
                    selectedTab == WorkspaceTab.SLICE && !editingBusy && !importing && !slicing &&
                    !layingOnFace && !measuring && !brimEditing && !supportPainting && !seamPainting && !multiColorPainting
                val detailEditing = (editingTransform && (placementMode == PlacementMode.SIZE || placementMode == PlacementMode.ROTATION)) ||
                    measuring || layingOnFace || supportPainting || seamPainting || multiColorPainting || brimEditing
                var focusOverride by remember(selectedObjectId, selectedTab, detailEditing) { mutableStateOf<Boolean?>(null) }
                val focusSelected = selectedTab == WorkspaceTab.SLICE && selectedObject != null && (focusOverride ?: detailEditing)
                val emptyPlate = selectedTab == WorkspaceTab.SLICE && projectObjects.isEmpty()
                val compactProfiles = !dockedLayout || (!emptyPlate && availableHeight < 380.dp)
                var panelHeight by remember(selectedTab) { mutableFloatStateOf(0f) }
                val scene = if (!dockedLayout && Build.VERSION.SDK_INT >= 31 &&
                    selectedTab != WorkspaceTab.PREVIEW
                ) {
                    val layer = rememberGraphicsLayer()
                    remember(layer) { GlassScene(layer) }
                } else null
                Box(Modifier.fillMaxSize().padding(start = dockWidth)) {
                    val showBed = dockedLayout || (selectedTab != WorkspaceTab.SETTINGS &&
                        selectedTab != WorkspaceTab.DEVICE)
                    Box(
                        Modifier.fillMaxSize().sceneSource(scene)
                            .then(if (showBed) Modifier else Modifier.graphicsLayer { alpha = 0f }),
                    ) {
                        renderBed(
                            focusSelected, emptyPlate,
                            when {
                                emptyPlate && !dockedLayout -> Modifier.fillMaxSize().padding(
                                    top = minOf(56.dp, availableHeight * 0.17f),
                                    bottom = minOf(panelHeight.dp, panelMaxHeight),
                                )
                                dockedLayout && selectedTab == WorkspaceTab.SLICE ->
                                    Modifier.fillMaxSize().padding(top = 56.dp, bottom = 48.dp)
                                editingTransform -> Modifier.fillMaxSize().padding(
                                    top = minOf(
                                        if (projectPlates.size > 1 || canUndo || canRedo) 112.dp else 66.dp,
                                        availableHeight * 0.20f,
                                    ),
                                    bottom = minOf(panelHeight.dp, availableHeight * 0.53f),
                                )
                                selectedTab == WorkspaceTab.SLICE ->
                                    Modifier.fillMaxSize().padding(top = (640.dp - availableHeight).coerceIn(0.dp, 108.dp))
                                selectedTab == WorkspaceTab.PREVIEW && !dockedLayout -> Modifier.fillMaxSize().padding(
                                    top = minOf(
                                        if (!immersive && !externalPreview && projectPlates.size > 1) 116.dp else 62.dp,
                                        availableHeight * 0.22f,
                                    ),
                                    bottom = if (immersive) minOf(118.dp, availableHeight * 0.28f)
                                        else panelHeight.dp.coerceIn(0.dp, availableHeight * 0.52f),
                                )
                                else -> Modifier.fillMaxSize()
                            },
                        )
                    }

                    if (!dockedLayout && selectedTab == WorkspaceTab.DEVICE && remoteDevices.isEmpty()) {
                        Icon(
                            WorkspaceIcons.printer, stringResource(R.string.lan_add_title),
                            modifier = Modifier.align(Alignment.Center).offset(y = (-52).dp)
                                .size(112.dp).glassSurface(34.dp, DuckyPalette.glassControl)
                                .clip(RoundedCornerShape(34.dp))
                                .clickable(enabled = !remoteBusy, role = Role.Button) { openPrinterEditor = true }
                                .padding(25.dp),
                            tint = WorkspaceAccent,
                        )
                    }
                    val showCamera = selectedTab == WorkspaceTab.SLICE || selectedTab == WorkspaceTab.PREVIEW
                    val showExport = selectedTab == WorkspaceTab.PREVIEW &&
                        (canUseProjectOutput || exportingGcode)
                    val currentName = if (selectedTab == WorkspaceTab.SLICE && projectObjects.isNotEmpty()) {
                        selectedObject?.volumes?.firstOrNull()?.model?.fileName
                            ?: if (projectObjects.size == 1) stringResource(R.string.single_object)
                            else stringResource(R.string.object_count, projectObjects.size)
                    } else null
                    val showPlates = selectedTab == WorkspaceTab.SLICE || selectedTab == WorkspaceTab.PROJECT ||
                        (selectedTab == WorkspaceTab.PREVIEW && !externalPreview)
                    val plateInTitle = showPlates && projectPlates.size == 1 && !showExport
                    val plates: @Composable (Modifier, Boolean) -> Unit = { placement, inTitle ->
                        PlateSwitcher(
                            plates = projectPlates,
                            selectedPlateId = selectedPlateId,
                            actions = plateActions,
                            activeOptions = sliceOptions,
                            enabled = plateActionsEnabled,
                            canDuplicate = canDuplicateSelectedPlate,
                            onSelected = onPlateSelected,
                            onAdd = onAddPlate,
                            onDuplicate = onDuplicatePlate,
                            onRename = onRenamePlate,
                            onMove = onMovePlate,
                            onRemove = { plateRemovalRequested = true },
                            modifier = placement,
                            modelName = if (inTitle) currentName else null,
                            dimensions = modelDimensions.takeIf { inTitle && selectedTab == WorkspaceTab.SLICE },
                        )
                    }
                    val showHistory = selectedTab == WorkspaceTab.SLICE &&
                        !layingOnFace && !measuring && !supportPainting && !seamPainting &&
                        !multiColorPainting && !brimEditing &&
                        (selectedObject != null || canUndo || canRedo)
                    val historyInTools = !editingTransform && plateInTitle && selectedObject != null && viewportWidth >= 368.dp
                    val history: @Composable () -> Unit = {
                        if (canUndo) {
                            IconButton(onClick = onUndo, enabled = !editingBusy) {
                                Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo))
                            }
                        }
                        if (canRedo) {
                            IconButton(onClick = onRedo, enabled = !editingBusy) {
                                Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo))
                            }
                        }
                    }
                    if (immersive) {
                        LayerReplay(
                            displayedPreview,
                            loading = displayedPreviewLoading || filtering,
                            frameReady = presentedFrame?.get() === filteredPreview,
                            hasVisiblePaths = filteredPreview?.hasVisiblePaths(visibleToolpathRoles) == true,
                            importedColors = importedGcodeState.document?.filamentColors?.size,
                            roles = visibleToolpathRoles, tool = visibleTool, colors = displayedFilamentColors,
                            mode = previewColorMode, onApply = ::filterPaths, onRange = ::selectPreviewRange,
                            onClose = { maximizePreview = false },
                        ) {
                            CameraPresetButton(
                                onPresetSelected = ::requestCameraPreset,
                                focused = fitSection, section = inspectingSection,
                                onFocus = if (inspectingSection) ({
                                    fitSection = !fitSection
                                    requestCameraPreset(WorkspaceCameraPreset.TOP)
                                }) else null,
                            )
                        }
                    } else Column(
                        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WorkspaceMenu(
                                contextualActions = {
                                    buildList {
                                        if (selectedTab == WorkspaceTab.SLICE && projectObjects.isNotEmpty() &&
                                            plateActionsEnabled && !profileBusy && !layingOnFace && !measuring &&
                                            !brimEditing && !supportPainting && !seamPainting && !multiColorPainting
                                        ) {
                                            if (plateActions != null) {
                                                add(WorkspaceCommand(R.string.advisor_title, Icons.Default.AutoAwesome,
                                                    "AI advisor print defect symptom stringing warp 3D 출력 불량 증상 문제 해결 추천 거미줄") {
                                                    showAdvisor = true
                                                })
                                                add(WorkspaceCommand(R.string.prep_changes, Icons.Default.Tune,
                                                    "quick quality speed strength wall infill brim support 품질 속도 벽 채우기 브림 서포트") { openSetup(false) })
                                                add(WorkspaceCommand(R.string.prep_checks, Icons.Default.GridView,
                                                    "check preflight overlap error boundary 충돌 간격 범위 확인 오류") { openSetup(true) })
                                            }
                                            if (selectedObject != null) {
                                                if (plateActions != null) add(WorkspaceCommand(
                                                    R.string.mesh_open, Icons.Default.GridView,
                                                    "mesh repair stl topology hole fix surface 오류 수리 복구 구멍 중복 모서리",
                                                ) { checkModel = true })
                                                add(WorkspaceCommand(R.string.face_title, Icons.Default.AutoFixHigh,
                                                    "orient auto lay overhang support bottom 눕히기 받침 접촉 돌출 자동") {
                                                    showBedFaces = true
                                                })
                                                add(WorkspaceCommand(R.string.variable_layer_height, Icons.Default.Layers,
                                                    "nonplanar adaptive variable height z curve 가변 곡면 높이 윗면 보정") {
                                                    showVariableLayerHeightTool = true
                                                })
                                                add(WorkspaceCommand(R.string.prep_layout, Icons.Default.ContentCopy,
                                                    "duplicate quantity fill copies multiply 자동 복사 채우기 여러 개",
                                                    enabled = projectPlates.availableCopies(selectedObject) > 0) {
                                                    duplicateModel(selectedObject.id)
                                                })
                                                add(WorkspaceCommand(R.string.commands_size, Icons.Default.Straighten,
                                                    "scale size dimensions fit mm 축소 확대 치수 배율 비율") { showPlacement(PlacementMode.SIZE) })
                                                add(WorkspaceCommand(R.string.commands_position, Icons.Default.Tune,
                                                    "move center align drop x y z 이동 중앙 바닥 좌표") { showPlacement(PlacementMode.POSITION) })
                                                add(WorkspaceCommand(R.string.commands_rotate, Icons.AutoMirrored.Filled.RotateRight,
                                                    "rotate mirror angle 각도 미러") { showPlacement(PlacementMode.ROTATION) })
                                                add(WorkspaceCommand(R.string.commands_tools_model, Icons.Default.Tune,
                                                    "tools cut split simplify support paint face 자르기 단순화 분리 채색") { showPlacement(PlacementMode.TOOLS) })
                                                if (selectedSingleVolume != null) {
                                                    add(WorkspaceCommand(R.string.cut_model, Icons.Default.ContentCut,
                                                        "cut split 부분 절단") { showCutTool = true })
                                                    add(WorkspaceCommand(R.string.simplify_model, Icons.Default.Layers,
                                                        "simplify decimate 감량 삼각형 최적화 용량") { showSimplifyTool = true })
                                                }
                                            }
                                            if (activePlate.layerEventCount > 0) add(WorkspaceCommand(R.string.timeline_title,
                                                Icons.Default.Schedule, "events pause layer change 정지 교체 타임라인") { showTimeline = true })
                                        }
                                        if (selectedTab == WorkspaceTab.PREVIEW && displayedPreview != null &&
                                            (externalPreview || canUseProjectOutput) && !displayedPreviewLoading
                                        ) {
                                            add(WorkspaceCommand(R.string.replay_full, Icons.Default.Fullscreen,
                                                "full preview layer playback 단면 재생 확대") { maximizePreview = true })
                                            add(WorkspaceCommand(R.string.report_title, Icons.Default.Schedule,
                                                "cost material price weight estimate compare 비용 비교 단가 남은 무게") { showEstimate = true })
                                            add(WorkspaceCommand(R.string.commands_appearance, Icons.Default.Tune,
                                                "range opacity layer pause depth 높이 대비 불투명도 일시 정지") {
                                                previewControlsExpanded = true
                                                dockPanelExpanded = true
                                            })
                                        }
                                        if (selectedTab != WorkspaceTab.DEVICE) {
                                            add(WorkspaceCommand(R.string.tab_device, WorkspaceIcons.printer,
                                                "printer klipper moonraker octoprint 클리퍼 옥토프린트 연결 자동 설정") {
                                                onTabSelected(WorkspaceTab.DEVICE)
                                            })
                                        } else if (!remoteBusy) {
                                            add(WorkspaceCommand(R.string.lan_add_title, WorkspaceIcons.printer,
                                                "printer klipper octoprint moonraker 검색 찾기 연결 추가") { openPrinterEditor = true })
                                        }
                                    }
                                },
                                importing = importing,
                                gcodeImporting = importedGcodeState.importing,
                                gcodeImportCancellationRequested = importedGcodeState.cancellationRequested,
                                gcodeImported = importedGcodeState.document != null,
                                editingBusy = editingBusy,
                                profileBusy = profileBusy,
                                profileTransferDirection = profileTransferDirection,
                                profileTransferCancellationRequested = profileTransferCancellationRequested,
                                projectEditActive = projectEditActive,
                                cancellationRequested = projectEditCancellationRequested,
                                projectImporting = projectImporting,
                                projectExporting = projectExporting,
                                projectTransferCancellationRequested = projectTransferCancellationRequested,
                                slicing = slicing,
                                previewLoading = displayedPreviewLoading,
                                canExportModel = projectObjects.isNotEmpty(),
                                canExportSelectedStl = selectedObjectId != null,
                                canExport = canUseProjectOutput && !exportingGcode && !displayedPreviewLoading,
                                canExportAll = canUseProjectOutput && canExportAllGcode &&
                                    !exportingGcode && !displayedPreviewLoading,
                                exportingGcode = exportingGcode,
                                gcodeExportCancellationRequested = gcodeExportCancellationRequested,
                                exportCurrentFile = gcodeExportState.currentFile,
                                exportTotalFiles = gcodeExportState.totalFiles,
                                onImport = onChoose,
                                onOpenGcode = importedGcode.openPicker,
                                onCancelGcodeImport = gcodePreviewImportModel::cancel,
                                onCloseGcode = gcodePreviewImportModel::clearDocument,
                                onImportProfiles = onImportProfiles,
                                onExportProfiles = onExportProfiles,
                                onShareProfiles = onShareProfiles,
                                onCancelProfileTransfer = onCancelProfileTransfer,
                                onAddShape = { showPrimitivePicker = true },
                                onExportModel = onExportModel,
                                onExportSelectedStl = onExportSelectedStl,
                                onExport = { onSave(false) },
                                onExportAll = { onSave(true) },
                                onCancelGcodeExport = onCancelGcodeExport,
                                canArrange = projectObjects.size > 1 &&
                                    projectObjects.sumOf { it.volumes.size } <= ProjectStore.MAX_PROJECT_VOLUMES,
                                onArrange = onArrange,
                                onCancelProjectEdit = onCancelProjectEdit,
                                onCancelProjectImport = onCancelProjectImport,
                                onCancelProjectExport = onCancelProjectExport,
                            )
                            if (plateInTitle) {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    plates(Modifier, true)
                                }
                            } else if (selectedTab == WorkspaceTab.PREVIEW && dockedLayout && availableHeight <= 420.dp) {
                                Spacer(Modifier.weight(1f))
                            } else {
                                WorkspaceTitle(
                                    title = if (showExport || selectedTab == WorkspaceTab.PREVIEW) {
                                        gcodeExportState.currentFile?.let {
                                            stringResource(R.string.exporting_gcode_files, it, gcodeExportState.totalFiles)
                                        } ?: stringResource(R.string.tab_preview)
                                    } else currentName,
                                    dimensions = modelDimensions.takeIf { selectedTab == WorkspaceTab.SLICE },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (showCamera) {
                                CameraPresetButton(
                                    onPresetSelected = ::requestCameraPreset,
                                    focused = if (inspectingSection) fitSection else focusSelected,
                                    section = inspectingSection,
                                    onFocus = when {
                                        selectedTab == WorkspaceTab.SLICE && selectedObject != null ->
                                            ({ focusOverride = !focusSelected })
                                        inspectingSection -> ({
                                            fitSection = !fitSection
                                            requestCameraPreset(WorkspaceCameraPreset.TOP)
                                        })
                                        else -> null
                                    },
                                )
                            } else {
                                Spacer(Modifier.width(48.dp))
                            }
                            if (showExport) {
                                PreviewExportSplitButton(
                                    canExport = canUseProjectOutput && !exportingGcode,
                                    canExportAll = canUseProjectOutput && canExportAllGcode && !exportingGcode,
                                    exporting = exportingGcode,
                                    cancellationRequested = gcodeExportCancellationRequested,
                                    exportCurrentFile = gcodeExportState.currentFile,
                                    exportTotalFiles = gcodeExportState.totalFiles,
                                    canSend = canUseProjectOutput && selectedRemoteDeviceId != null &&
                                        !remoteBusy && !exportingGcode && !displayedPreviewLoading,
                                    printerName = remoteDevices.firstOrNull { it.id == selectedRemoteDeviceId }?.name,
                                    onExport = { onSave(false) },
                                    onExportAll = { onSave(true) },
                                    onShare = onShareGcode,
                                    onCancelExport = onCancelGcodeExport,
                                    onSend = onRemoteUpload,
                                )
                            }
                        }
                        if ((showPlates && !plateInTitle) || (showHistory && !historyInTools && (canUndo || canRedo))) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp)
                                    .widthIn(max = 620.dp).fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                if (!plateInTitle) {
                                    plates(Modifier.weight(1f), false)
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                                if (showHistory) {
                                    Row(Modifier.padding(start = 8.dp)) { history() }
                                }
                            }
                        }

                        if (selectedObject != null && showHistory && !editingTransform) {
                            // Keep the center of a short landscape viewport free for the transform handles.
                            if (dockedLayout) Spacer(Modifier.weight(1f))
                            ObjectToolRail(
                                modifier = if (dockedLayout) Modifier.padding(bottom = 8.dp) else Modifier,
                                history = if (historyInTools && (canUndo || canRedo)) history else null,
                                canDuplicate = projectPlates.availableCopies(selectedObject) > 0 && plateActionsEnabled,
                                onDuplicate = { duplicateModel(selectedObject.id) },
                                transformGizmoMode = transformGizmoMode,
                                onTransformGizmoModeChanged = { next ->
                                    val mode = if (next == TransformGizmoMode.SCALE) PlacementMode.SIZE else PlacementMode.POSITION
                                    if (editingTransform && placementMode == mode) showModelTools = false
                                    else showPlacement(mode)
                                },
                                onCompareFaces = { showBedFaces = true },
                                canAutoLay = true,
                                onLayOnFace = {
                                    measuring = false
                                    measurementPoints = emptyList()
                                    supportPainting = false
                                    seamPainting = false
                                    multiColorPainting = false
                                    brimEditing = false
                                    layingOnFace = true
                                },
                                onMeasure = {
                                    layingOnFace = false
                                    supportPainting = false
                                    seamPainting = false
                                    multiColorPainting = false
                                    brimEditing = false
                                    measurementPoints = emptyList()
                                    measuring = true
                                },
                                onBrimEars = { beginBrimEditing(selectedObject) },
                                autoLaying = autoLaying,
                                editingBusy = editingBusy,
                                canPaintColor = availableFilaments.size > 1,
                                onMultiColorPaint = {
                                    supportPainting = false
                                    seamPainting = false
                                    multiColorPaintSlot = multiColorPaintSlot
                                        ?.takeIf { it in availableFilaments.indices }
                                        ?: availableFilaments.indices.last()
                                    multiColorPainting = true
                                    brimEditing = false
                                },
                                onSupportPaint = {
                                    seamPainting = false
                                    multiColorPainting = false
                                    brimEditing = false
                                    supportPainting = true
                                },
                                onVariableLayerHeight = { showVariableLayerHeightTool = true },
                                onMore = { showPlacement(PlacementMode.TOOLS) },
                                onRemove = {
                                    onRemoveModel(selectedObject.id)
                                },
                            )
                        }

                        if (selectedObject != null && selectedTab == WorkspaceTab.SLICE && layingOnFace) {
                            LayOnFacePalette(
                                onDone = { layingOnFace = false },
                            )
                        }

                        if (selectedObject != null && selectedTab == WorkspaceTab.SLICE && measuring) {
                            MeasurePalette(
                                points = measurementPoints,
                                onClear = { measurementPoints = emptyList() },
                                onDone = {
                                    measuring = false
                                    measurementPoints = emptyList()
                                },
                            )
                        }

                        if (selectedObject != null && selectedTab == WorkspaceTab.SLICE && supportPainting) {
                            SupportPaintPalette(
                                selectedTool = supportPaintTool,
                                onToolSelected = { supportPaintTool = it },
                                brushRadiusDp = facetBrushRadiusDp,
                                onBrushRadiusChanged = { facetBrushRadiusDp = it },
                                onDone = { supportPainting = false },
                            )
                        }

                        if (selectedObject != null && selectedTab == WorkspaceTab.SLICE && seamPainting) {
                            SeamPaintPalette(
                                selectedTool = seamPaintTool,
                                onToolSelected = { seamPaintTool = it },
                                brushRadiusDp = facetBrushRadiusDp,
                                onBrushRadiusChanged = { facetBrushRadiusDp = it },
                                onDone = { seamPainting = false },
                            )
                        }

                        if (selectedObject != null && selectedTab == WorkspaceTab.SLICE && multiColorPainting) {
                            MultiColorPaintPalette(
                                onHeightRanges = { multiColorPainting = false; showHeightRangeModifiers = true },
                                wholeFacet = multiColorWholeFacet,
                                onWholeFacetChanged = { multiColorWholeFacet = it; multiColorConnectedFill = false },
                                connectedFill = multiColorConnectedFill,
                                onConnectedFillSelected = { multiColorConnectedFill = true; multiColorWholeFacet = false },
                                fillAngle = multiColorFillAngle,
                                onFillAngleChanged = { multiColorFillAngle = it },
                                filaments = availableFilaments,
                                filamentColors = filamentColors,
                                selectedSlot = multiColorPaintSlot,
                                onSlotSelected = { multiColorPaintSlot = it },
                                brushRadiusDp = facetBrushRadiusDp,
                                onBrushRadiusChanged = { facetBrushRadiusDp = it },
                                onDone = { multiColorPainting = false },
                            )
                        }

                        if (selectedObject != null && selectedTab == WorkspaceTab.SLICE && brimEditing) {
                            BrimEarPalette(
                                projectObject = selectedObject,
                                points = brimDraft,
                                selectedIndex = selectedBrimPointIndex,
                                addMode = brimAddMode,
                                message = brimEditMessage,
                                bedSizeX = sliceOptions.bedSizeX,
                                bedSizeY = sliceOptions.bedSizeY,
                                bedPolygon = sliceOptions.bedPolygon,
                                onAddModeChanged = {
                                    brimAddMode = it
                                    brimEditMessage = null
                                },
                                onPointSelected = { selectedBrimPointIndex = it },
                                onPointsChanged = { points, selected ->
                                    brimDraft = points
                                    selectedBrimPointIndex = selected
                                    brimEditMessage = null
                                },
                                onInvalid = { brimEditMessage = stringResourceBrimPlacementHint },
                                onCancel = {
                                    brimEditing = false
                                    brimEditMessage = null
                                },
                                onApply = {
                                    onBrimPointsChanged(selectedObject.id, brimDraft)
                                    brimEditing = false
                                    brimEditMessage = null
                                },
                            )
                        }
                    }
                }
                if (!immersive) androidx.compose.runtime.CompositionLocalProvider(
                    LocalDockedProfileEditor provides dockedLayout,
                    LocalGlassScene provides scene,
                ) {
                    when (selectedTab) {
                        WorkspaceTab.SLICE -> if (editingTransform) {
                            val filamentSlots = sliceOptions.resolvedFilamentSlots()
                            val selectedFilamentSlot = selectedObject.primaryModelPart.filamentSlot
                            ModelTransformSheet(
                                transform = modelTransform,
                                filamentSlot = selectedFilamentSlot,
                                filamentColor = filamentColors.getOrElse(selectedFilamentSlot) { filamentColors.first() },
                                filamentProfile = filamentSlots.getOrElse(selectedFilamentSlot) {
                                    filamentSlots.first()
                                },
                                obj = selectedObject, options = sliceOptions, single = projectObjects.size == 1,
                                mode = placementMode,
                                onMode = ::showPlacement,
                                canDuplicate = projectPlates.availableCopies(selectedObject) > 0 && plateActionsEnabled,
                                onDuplicate = { showModelTools = false; duplicateModel(selectedObject.id) },
                                modifier = settingsPanelModifier.then(
                                    if (dockedLayout) Modifier.fillMaxHeight()
                                    else Modifier.heightIn(max = (availableHeight * 0.53f).coerceAtMost(432.dp)),
                                ).onSizeChanged { panelHeight = it.height / panelDensity },
                                autoLaying = autoLaying,
                                splitting = splitting,
                                cutting = cutting,
                                simplifying = simplifying,
                                triangleCount = selectedObject.modelPartVolumes.sumOf { it.model.triangles },
                                canAutoLay = true,
                                canEditSingleVolumeModel = selectedSingleVolume != null,
                                onAutoLay = { showModelTools = false; onAutoLay() },
                                onLayOnFace = {
                                    showModelTools = false
                                    measuring = false
                                    measurementPoints = emptyList()
                                    supportPainting = false
                                    seamPainting = false
                                    multiColorPainting = false
                                    layingOnFace = true
                                },
                                onMeasure = {
                                    showModelTools = false
                                    layingOnFace = false
                                    supportPainting = false
                                    seamPainting = false
                                    multiColorPainting = false
                                    measurementPoints = emptyList()
                                    measuring = true
                                },
                                onSplit = {
                                    showModelTools = false
                                    onSplit()
                                },
                                onSplitParts = {
                                    showModelTools = false
                                    showSplitPartsTool = true
                                },
                                onCut = {
                                    showModelTools = false
                                    showCutTool = true
                                },
                                onSimplify = {
                                    showModelTools = false
                                    showSimplifyTool = true
                                },
                                onSeamPaint = {
                                    showModelTools = false
                                    supportPainting = false
                                    multiColorPainting = false
                                    seamPainting = true
                                },
                                onBrimEars = {
                                    beginBrimEditing(selectedObject)
                                },
                                onVariableLayerHeight = {
                                    showModelTools = false
                                    showVariableLayerHeightTool = true
                                },
                                onHeightRangeModifiers = {
                                    showModelTools = false
                                    showHeightRangeModifiers = true
                                },
                                onObjectSettings = {
                                    showModelTools = false
                                    showObjectProcessSettings = true
                                },
                                auxiliaryVolumeCount = selectedObject.volumes.count {
                                    it.role != ProjectVolumeRole.MODEL_PART
                                },
                                canAddAuxiliaryVolume = selectedObject.volumes.size < MAX_PROJECT_VOLUMES_PER_OBJECT &&
                                    projectObjects.sumOf { it.volumes.size } < ProjectStore.MAX_PROJECT_VOLUMES,
                                onManageAuxiliaryVolumes = {
                                    showModelTools = false
                                    showAuxiliaryVolumes = true
                                },
                                onChooseFilament = {
                                    showModelTools = false
                                    showFilamentPicker = true
                                },
                                onTransformChanged = onModelTransformChanged,
                                onTransformPreview = onModelTransformPreview,
                                onTransformCommitted = onModelTransformCommitted,
                                onRemoveModel = {
                                    showModelTools = false
                                    onRemoveModel(selectedObject.id)
                                },
                                onDismiss = { showModelTools = false },
                            )
                        } else SliceSheet(
                            draftScope = "$draftScope/$selectedPlateId",
                            hasModel = projectObjects.isNotEmpty(),
                            review = plateReview,
                            prepareEnabled = plateActionsEnabled && !profileBusy,
                            onSetup = ::openSetup,
                            onAdvisor = { showAdvisor = true },
                            onViewResult = if (canUseProjectOutput && !displayedPreviewLoading) {
                                { onTabSelected(WorkspaceTab.PREVIEW) }
                            } else null,
                            compactProfiles = compactProfiles,
                            profileShortcut = profileShortcut,
                            onImport = onChoose,
                            onAddShape = { showPrimitivePicker = true },
                            options = sliceOptions,
                            catalog = profileCatalog,
                            bundledCatalogUnavailable = bundledCatalogUnavailable,
                            recents = profileRecents,
                            profileBusy = profileBusy,
                            importing = importing || editingBusy,
                            projectEditActive = projectEditActive,
                            projectEditCancellationRequested = projectEditCancellationRequested,
                            previewLoading = displayedPreviewLoading,
                            slicing = slicing,
                            cancellationRequested = sliceCancellationRequested,
                            progress = sliceProgress.percent,
                            batchProgress = sliceProgress.batch,
                            printableCount = printableCount,
                            pendingCount = pendingCount,
                            checking = pendingSlice != null,
                            error = error,
                            onSlice = { pendingSlice = false },
                            onSliceAll = { pendingSlice = true },
                            onCancelSlice = onCancelSlice,
                            onCancelProjectEdit = onCancelProjectEdit,
                            onOptionsChanged = onSliceOptionsChanged,
                            onSavePrinter = onSavePrinterProfile,
                            completedSave = completedProfileSave,
                            onSaveFilament = onSaveFilamentProfile,
                            onSaveSlicing = onSaveSlicingProfile,
                            onUpdatePrinter = onUpdatePrinterProfile,
                            onUpdateFilament = onUpdateFilamentProfile,
                            onUpdateSlicing = onUpdateSlicingProfile,
                            onRenamePrinter = onRenamePrinterProfile,
                            onRenameFilament = onRenameFilamentProfile,
                            onRenameSlicing = onRenameSlicingProfile,
                            onDeletePrinter = onDeletePrinterProfile,
                            onDeleteFilament = onDeleteFilamentProfile,
                            onDeleteSlicing = onDeleteSlicingProfile,
                            modifier = settingsPanelModifier.onSizeChanged { panelHeight = it.height / panelDensity },
                        )

                        WorkspaceTab.PREVIEW -> PreviewSheet(
                            outcome = previewOutcome.takeIf { importedGcodeState.document == null },
                            importedSummary = importedGcodeState.document?.summary,
                            importedDisplayName = importedGcodeState.document?.displayName,
                            imported = importedGcodeState.document != null,
                            importedColors = importedGcodeState.document?.filamentColors?.size,
                            preview = displayedPreview,
                            filteredPreview = filteredPreview,
                            visibleTool = visibleTool,
                            sequential = !externalPreview && sliceOptions.printSequence == "by object",
                            onSetFilter = ::filterPaths,
                            onMaximize = { maximizePreview = true },
                            onEstimate = { showEstimate = true },
                            exceededLayer = if (externalPreview) null else displayedPreview?.navigation
                                ?.activity?.exceeds(sliceOptions)?.layer,
                            onInspectCorrection = { target ->
                                fitSection = true
                                visibleToolpathRoles = allPreviewRoles
                                visibleTool = null
                                previewControlsExpanded = false
                                requestCameraPreset(WorkspaceCameraPreset.TOP)
                                onLayerRangeSelected(target, target)
                            },
                            onReslice = { pendingSlice = false },
                            stale = !externalPreview && previewStale,
                            loading = displayedPreviewLoading || filtering,
                            failed = !externalPreview && previewFailed,
                            onCloseGcode = gcodePreviewImportModel::clearDocument,
                            onShowAllRoles = { visibleToolpathRoles = allPreviewRoles; visibleTool = null },
                            expanded = previewControlsExpanded,
                            onExpandedChanged = { previewControlsExpanded = it },
                            toolpathOpacity = appSettings.toolpathOpacity,
                            onToolpathOpacityChanged = {
                                onAppSettingsChanged(appSettings.copy(toolpathOpacity = it))
                            },
                            toolpathDepthContrast = appSettings.toolpathDepthContrast,
                            onToolpathDepthContrastChanged = {
                                onAppSettingsChanged(appSettings.copy(toolpathDepthContrast = it))
                            },
                            visibleToolpathRoles = visibleToolpathRoles,
                            previewColorMode = previewColorMode,
                            filamentColors = displayedFilamentColors,
                            layerFilamentColors = layerFilamentColors,
                            layerPauseEvents = layerPauseEvents,
                            layerFilamentChanges = layerFilamentChanges,
                            layerCustomGCodeEvents = layerCustomGCodeEvents,
                            layerFilamentChangesAvailable = layerFilamentChangesAvailable,
                            printerTemplateGcode = sliceOptions.printerProfile.templateCustomGcode,
                            onPreviewColorModeChanged = { mode -> previewColorModeName = mode.name },
                            onToolpathRoleVisibilityChanged = { role, visible ->
                                visibleToolpathRoles = if (visible) {
                                    visibleToolpathRoles + role
                                } else {
                                    visibleToolpathRoles - role
                                }
                            },
                            onLayerRangeSelected = ::selectPreviewRange,
                            onAddLayerPause = onAddLayerPause,
                            onRemoveLayerPause = onRemoveLayerPause,
                            onPutLayerFilamentChange = onPutLayerFilamentChange,
                            onRemoveLayerFilamentChange = onRemoveLayerFilamentChange,
                            onPutLayerCustomGCode = onPutLayerCustomGCode,
                            onRemoveLayerCustomGCode = onRemoveLayerCustomGCode,
                            onGoToSlice = { onTabSelected(WorkspaceTab.SLICE) },
                            onOpenGcode = importedGcode.openPicker,
                            modifier = settingsPanelModifier.then(
                                if (!dockedLayout && previewControlsExpanded)
                                    Modifier.heightIn(max = maxOf(260.dp, availableHeight * 0.50f))
                                else Modifier,
                            ).onSizeChanged { panelHeight = it.height / panelDensity },
                        )

                        WorkspaceTab.DEVICE -> devicePane(settingsPanelModifier)

                        WorkspaceTab.PROJECT -> projectPane(settingsPanelModifier)

                        WorkspaceTab.SETTINGS -> settingsPane(settingsPanelModifier)
                    }
                }
                if (dockedLayout && !immersive) {
                    if (dockPanelExpanded) {
                        val resizeLabel = stringResource(R.string.resize_settings_panel)
                        Box(
                            Modifier.align(Alignment.CenterStart).offset(x = dockWidth - 12.dp)
                                .width(24.dp).fillMaxHeight()
                                .draggable(
                                    orientation = Orientation.Horizontal,
                                    state = rememberDraggableState { delta ->
                                        dockPanelWidthDp = (dockPanelWidthDp.coerceIn(280f, maximumDockWidth) + delta / panelDensity)
                                            .coerceIn(280f, maximumDockWidth)
                                    },
                                )
                                .semantics {
                                    contentDescription = resizeLabel
                                    progressBarRangeInfo = ProgressBarRangeInfo(
                                        expandedDockWidth.value, 280f..maximumDockWidth,
                                    )
                                    setProgress { requested ->
                                        if (!requested.isFinite()) false else {
                                            dockPanelWidthDp = requested.coerceIn(280f, maximumDockWidth)
                                            true
                                        }
                                    }
                                }.focusable(),
                        ) {
                            Surface(
                                color = WorkspaceAccent.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(2.dp),
                                modifier = Modifier.align(Alignment.Center).width(3.dp).height(72.dp),
                            ) { }
                        }
                    }
                    IconButton(
                        onClick = { dockPanelExpanded = !dockPanelExpanded },
                        modifier = Modifier.align(Alignment.CenterStart).offset(x = dockWidth)
                            .size(48.dp),
                    ) {
                        Icon(
                            if (dockPanelExpanded) Icons.AutoMirrored.Filled.KeyboardArrowLeft
                            else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(
                                if (dockPanelExpanded) R.string.hide_settings_panel else R.string.show_settings_panel,
                            ),
                            tint = WorkspaceAccent,
                        )
                    }
                }
            }
        }
        if (plateRemovalRequested) {
            AlertDialog(
                onDismissRequest = { plateRemovalRequested = false },
                title = { Text(stringResource(R.string.remove_plate_title)) },
                text = { Text(stringResource(R.string.remove_plate_message)) },
                dismissButton = {
                    TextButton(onClick = { plateRemovalRequested = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            plateRemovalRequested = false
                            onRemovePlate()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFD9534F),
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(stringResource(R.string.remove_plate))
                    }
                },
            )
        }
    }
    if (checkModel && selectedObject != null && plateActions != null &&
        selectedTab == WorkspaceTab.SLICE && plateActionsEnabled
    ) {
        MeshSheet(selectedObject, canDuplicateSelectedPlate, plateActions.cleanOnCopy) { checkModel = false }
    }
    if (showAdvisor && selectedTab == WorkspaceTab.SLICE && plateActionsEnabled && !profileBusy) {
        AdvisorSheet(
            plate = activePlate, options = sliceOptions,
            canCopy = projectObjects.isNotEmpty() && canDuplicateSelectedPlate && plateActions != null,
            onCopy = { candidate -> plateActions?.tryOnCopy?.invoke(candidate) == true },
            onApply = onSliceOptionsChanged,
            onDetails = { kind, field ->
                showAdvisor = false
                profileShortcut.setting = field
                profileShortcut.requested = kind
            },
            onDismiss = { showAdvisor = false },
        )
    }
    if (showSetup && plateActions != null && projectObjects.isNotEmpty() &&
        selectedTab == WorkspaceTab.SLICE && plateActionsEnabled
    ) {
        PlateSetupSheet(
            plate = activePlate, options = sliceOptions, liveReview = plateReview,
            onEvents = { showSetup = false; showTimeline = true },
            onDetails = { kind ->
                showSetup = false
                profileShortcut.requested = kind
            },
            actions = plateActions, canCopy = canDuplicateSelectedPlate,
            startOnChecks = showChecksFirst,
            onApply = onSliceOptionsChanged,
            onSelect = onObjectSelected,
            onArrange = onArrange,
            onTool = { tool, target ->
                showSetup = false
                pendingAssistTool = tool to target.id
                onObjectSelected(target.id)
            },
            onCopies = { id -> showSetup = false; duplicateModel(id) },
            onDismiss = { showSetup = false },
        )
    }
    if (showTimeline && selectedTab == WorkspaceTab.SLICE) {
        PlateTimeline(
            activePlate, sliceOptions,
            preview = layerPreview?.takeIf { canUseProjectOutput && !previewLoading && sliceOptions.printSequence != "by object" },
            onInspect = { layer ->
                showTimeline = false
                onTabSelected(WorkspaceTab.PREVIEW)
                previewCameraRequest = WorkspaceCameraRequest(++cameraRequestSequence, WorkspaceCameraPreset.TOP)
                onLayerRangeSelected(layer, layer)
            },
            onRemovePause = onRemoveLayerPause,
            onRemoveTool = onRemoveLayerFilamentChange,
            onRemoveCode = onRemoveLayerCustomGCode,
            onDismiss = { showTimeline = false },
        )
    }
    if (plateActions != null && plateActionsEnabled) {
        projectObjects.firstOrNull { it.id == copyTarget }?.let { target ->
            PlateCopySheet(
                source = target, items = projectObjects, options = sliceOptions,
                capacity = projectPlates.availableCopies(target), onApply = plateActions.applyCopies,
                onDismiss = { copyTarget = null },
            )
        }
    }

    if (showFilamentPicker && selectedObject != null) {
        FilamentAssignmentSheet(
            selectedSlot = selectedObject.primaryModelPart.filamentSlot,
            options = sliceOptions,
            catalog = profileCatalog,
            recentIds = profileRecents.filamentIds,
            onSelected = {
                showFilamentPicker = false
                onObjectFilamentSelected(it)
            },
            onDismiss = { showFilamentPicker = false },
        )
    }
    if (showCutTool && selectedSingleVolume != null) {
        CutObjectSheet(
            modelHeightMm = selectedSingleVolume.model.dimensions[2].toFloat(),
            onCut = { heightRatio, placeOnCut ->
                showCutTool = false
                onCut(heightRatio, placeOnCut)
            },
            onDismiss = { showCutTool = false },
        )
    }
    if (showSimplifyTool && selectedSingleVolume != null) {
        SimplifyModelSheet(
            originalTriangleCount = selectedSingleVolume.model.triangles,
            hasSurfacePaint = selectedSingleVolume.supportPaint.facets.isNotEmpty() ||
                selectedSingleVolume.seamPaint.facets.isNotEmpty() ||
                selectedSingleVolume.multiColorPaint.facets.isNotEmpty(),
            onApply = { keepPercent ->
                showSimplifyTool = false
                onSimplify(keepPercent)
            },
            onDismiss = { showSimplifyTool = false },
        )
    }
    if (showSplitPartsTool && selectedObject != null) {
        SplitPartsSheet(
            projectObject = selectedObject,
            onApply = { volumeId ->
                showSplitPartsTool = false
                onSplitParts(volumeId)
            },
            onDismiss = { showSplitPartsTool = false },
        )
    }
    if (showVariableLayerHeightTool && selectedObject != null) {
        VariableLayerHeightSheet(
            current = selectedObject.variableLayerHeights,
            topConflict = sliceOptions.topFinishingConflict(
                projectObjects.sumOf { it.volumes.size },
                layerPauseEvents, layerFilamentChanges, layerCustomGCodeEvents,
            ),
            baseLayerHeightMm = sliceOptions.layerHeight,
            minimumLayerHeightMm = sliceOptions.printerProfile.minLayerHeight,
            maximumLayerHeightMm = sliceOptions.printerProfile.maxLayerHeight,
            onApply = {
                showVariableLayerHeightTool = false
                onVariableLayerHeightsChanged(it)
            },
            onDismiss = { showVariableLayerHeightTool = false },
        )
    }
    if (showObjectProcessSettings && selectedObject != null) {
        ObjectProcessSettingsSheet(
            current = selectedObject.processOverrides,
            options = sliceOptions,
            onApply = {
                showObjectProcessSettings = false
                onObjectProcessOverridesChanged(it)
            },
            onDismiss = { showObjectProcessSettings = false },
        )
    }
    if (showHeightRangeModifiers && selectedObject != null) {
        val editorKey = "$draftScope/$selectedPlateId/${selectedObject.id}/${selectedObject.heightRangeModifiers.toProjectJson()}"
        heightRangeDrafts.SaveableStateProvider(editorKey) {
            HeightRangeModifiersSheet(
                current = selectedObject.heightRangeModifiers,
                objectOverrides = selectedObject.processOverrides,
                objectHeightMm = selectedObject.transform.placedHeight(selectedObject),
                options = sliceOptions,
                onApply = {
                    showHeightRangeModifiers = false
                    onHeightRangeModifiersChanged(it)
                    heightRangeDrafts.removeState(editorKey)
                },
                onDismiss = { showHeightRangeModifiers = false },
            )
        }
    }
    if (showAuxiliaryVolumes && selectedObject != null) {
        AuxiliaryVolumesSheet(
            projectObject = selectedObject,
            canAdd = selectedObject.volumes.size < MAX_PROJECT_VOLUMES_PER_OBJECT &&
                projectObjects.sumOf { it.volumes.size } < ProjectStore.MAX_PROJECT_VOLUMES,
            onAdd = {
                showAuxiliaryVolumes = false
                showAuxiliaryPrimitivePicker = true
            },
            onRemove = onRemoveAuxiliaryVolume,
            onEdit = { volumeId ->
                showAuxiliaryVolumes = false
                editingAuxiliaryVolumeId = volumeId
            },
            onDismiss = { showAuxiliaryVolumes = false },
        )
    }
    if (showAuxiliaryPrimitivePicker && selectedObject != null) {
        AuxiliaryShapeSheet(
            projectObject = selectedObject,
            onAdd = {
                showAuxiliaryPrimitivePicker = false
                onCreateAuxiliaryPrimitive(it)
            },
            onDismiss = { showAuxiliaryPrimitivePicker = false },
        )
    }
    val editingAuxiliaryVolume = selectedObject?.volumes?.firstOrNull {
        it.id == editingAuxiliaryVolumeId && it.role != ProjectVolumeRole.MODEL_PART
    }
    if (
        editingAuxiliaryVolumeId != null && selectedObject != null &&
        editingAuxiliaryVolume != null
    ) {
        AuxiliaryVolumeEditSheet(
            projectObject = selectedObject,
            volume = editingAuxiliaryVolume,
            onApply = {
                editingAuxiliaryVolumeId = null
                onEditAuxiliaryVolume(it)
            },
            onDismiss = { editingAuxiliaryVolumeId = null },
        )
    }
    if (showPrimitivePicker) {
        BasicShapeSheet(
            bedSizeX = sliceOptions.bedSizeX,
            bedSizeY = sliceOptions.bedSizeY,
            onAdd = { primitive, sizeMm ->
                showPrimitivePicker = false
                onCreatePrimitive(primitive, sizeMm)
            },
            onDismiss = { showPrimitivePicker = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BasicShapeSheet(
    bedSizeX: Float,
    bedSizeY: Float,
    onAdd: (OrcaPrimitive, Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(OrcaPrimitive.CUBE) }
    val initialSize = (minOf(bedSizeX, bedSizeY) * 0.1f).coerceIn(10f, 40f)
    var sizeMm by rememberSaveable(bedSizeX, bedSizeY) { mutableFloatStateOf(initialSize) }
    var editingSize by rememberSaveable { mutableStateOf(false) }
    val shapeSizeLabel = stringResource(R.string.shape_size)
    val shapeSizeValue = exactSettingDisplay(
        stringResource(R.string.millimeters_value, sizeMm), sizeMm, 1f, LocalConfiguration.current.locales[0],
    )
    if (editingSize) {
        NumberEditor(
            label = shapeSizeLabel, value = sizeMm, unit = "mm",
            range = MIN_PRIMITIVE_SIZE_MM..MAX_PRIMITIVE_SIZE_MM,
            suggestions = listOf(20f, initialSize, 50f),
            onDismiss = { editingSize = false },
        ) { sizeMm = it }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(R.string.add_shape),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.add_shape_hint),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
            OrcaPrimitive.entries.chunked(if (LocalDensity.current.fontScale > 1.3f) 2 else 3).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { primitive ->
                        Button(
                            onClick = { selected = primitive },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            shape = DuckyShapes.medium,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { this.selected = selected == primitive },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selected == primitive) {
                                    WorkspaceAccent
                                } else {
                                    DuckyPalette.raised
                                },
                                contentColor = if (selected == primitive) {
                                    OnWorkspaceAccent
                                } else {
                                    DuckyPalette.text
                                },
                            ),
                        ) {
                            Text(
                                stringResource(primitive.label),
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(shapeSizeLabel, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                EditableNumber(shapeSizeLabel, shapeSizeValue, true, Modifier.widthIn(max = 155.dp)) {
                    editingSize = true
                }
            }
            DuckySlider(
                value = sizeMm,
                onValueChange = { sizeMm = it },
                valueRange = MIN_PRIMITIVE_SIZE_MM..MAX_PRIMITIVE_SIZE_MM,
                steps = 38,
                modifier = Modifier.semantics {
                    contentDescription = "$shapeSizeLabel $shapeSizeValue"
                },
            )
            Button(
                onClick = { onAdd(selected, sizeMm) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WorkspaceAccent,
                    contentColor = OnWorkspaceAccent,
                ),
            ) {
                Text(stringResource(R.string.add_shape))
            }
        }
    }
}

private fun auxiliaryVolumeRoleLabel(role: ProjectVolumeRole): Int = when (role) {
    ProjectVolumeRole.NEGATIVE_VOLUME -> R.string.region_cutout
    ProjectVolumeRole.PARAMETER_MODIFIER -> R.string.region_settings
    ProjectVolumeRole.SUPPORT_BLOCKER -> R.string.region_support_blocker
    ProjectVolumeRole.SUPPORT_ENFORCER -> R.string.region_support_enforcer
    ProjectVolumeRole.MODEL_PART -> error("Printable parts are not auxiliary volumes")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuxiliaryVolumesSheet(
    projectObject: ProjectObject,
    canAdd: Boolean,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val volumes = projectObject.volumes.filter { it.role != ProjectVolumeRole.MODEL_PART }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.parts_and_regions),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.parts_and_regions_summary),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (volumes.isEmpty()) {
                Text(
                    stringResource(R.string.region_none),
                    color = DuckyPalette.textMuted,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            volumes.forEach { volume ->
                val roleLabel = stringResource(auxiliaryVolumeRoleLabel(volume.role))
                Card(
                    colors = CardDefaults.cardColors(containerColor = DuckyPalette.raised),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(roleLabel, fontWeight = FontWeight.SemiBold)
                            Text(
                                volume.model.fileName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = DuckyPalette.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            volume.config.values["sparse_infill_density"]?.let { density ->
                                Text(
                                    stringResource(R.string.region_infill) + " · " + density,
                                    color = WorkspaceAccent,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                        IconButton(
                            onClick = { onEdit(volume.id) },
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = stringResource(
                                    R.string.edit_region,
                                    roleLabel,
                                ),
                                tint = WorkspaceAccent,
                            )
                        }
                        IconButton(
                            onClick = { onRemove(volume.id) },
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = stringResource(
                                    R.string.remove_region,
                                    roleLabel,
                                ),
                                tint = DuckyPalette.error,
                            )
                        }
                    }
                }
            }
            Button(
                onClick = onAdd,
                enabled = canAdd,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WorkspaceAccent,
                    contentColor = OnWorkspaceAccent,
                ),
            ) {
                Icon(Icons.Default.AddBox, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.add_region))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuxiliaryVolumeEditSheet(
    projectObject: ProjectObject,
    volume: ProjectVolume,
    onApply: (OrcaAuxiliaryVolumeEditDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    require(volume.role != ProjectVolumeRole.MODEL_PART) {
        "Printable parts are not auxiliary volumes"
    }
    val objectGeometry = projectObject.geometry()
    val objectCenter = objectGeometry.center
    val volumeCenterX = ((volume.model.minMm[0] + volume.model.maxMm[0]) / 2.0).toFloat()
    val volumeCenterY = ((volume.model.minMm[1] + volume.model.maxMm[1]) / 2.0).toFloat()
    val volumeCenterZ = ((volume.model.minMm[2] + volume.model.maxMm[2]) / 2.0).toFloat()
    val initialOffsetX = volumeCenterX - objectCenter[0]
    val initialOffsetY = volumeCenterY - objectCenter[1]
    val initialOffsetZ = volumeCenterZ - objectCenter[2]
    val width = objectGeometry.maxX - objectGeometry.minX
    val depth = objectGeometry.maxY - objectGeometry.minY
    val height = objectGeometry.maxZ - objectGeometry.minZ
    val xLimit = max(max(1f, width / 2f), abs(initialOffsetX))
    val yLimit = max(max(1f, depth / 2f), abs(initialOffsetY))
    val zLimit = max(max(1f, height / 2f), abs(initialOffsetZ))
    val initialInfill = volume.config.values["sparse_infill_density"]
        ?.removeSuffix("%")
        ?.toFloatOrNull()
        ?.coerceIn(0f, 100f)
        ?: 100f
    var scalePercent by rememberSaveable(projectObject.id, volume.id) {
        mutableFloatStateOf(100f)
    }
    var offsetXmm by rememberSaveable(projectObject.id, volume.id) {
        mutableFloatStateOf(initialOffsetX)
    }
    var offsetYmm by rememberSaveable(projectObject.id, volume.id) {
        mutableFloatStateOf(initialOffsetY)
    }
    var offsetZmm by rememberSaveable(projectObject.id, volume.id) {
        mutableFloatStateOf(initialOffsetZ)
    }
    var infillPercent by rememberSaveable(projectObject.id, volume.id) {
        mutableFloatStateOf(initialInfill)
    }
    val roleLabel = stringResource(auxiliaryVolumeRoleLabel(volume.role))
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.edit_region_title, roleLabel),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            TransformSlider(
                label = stringResource(R.string.scale),
                valueText = stringResource(R.string.percent_value, scalePercent.roundToInt()),
                value = scalePercent,
                range = MIN_AUXILIARY_EDIT_SCALE_PERCENT.toFloat()..
                    MAX_AUXILIARY_EDIT_SCALE_PERCENT.toFloat(),
                steps = 74,
                onValueChange = { scalePercent = it },
            )
            TransformSlider(
                label = stringResource(R.string.region_left_right),
                valueText = stringResource(R.string.millimeters_value, offsetXmm),
                value = offsetXmm,
                range = -xLimit..xLimit,
                onValueChange = { offsetXmm = it },
            )
            TransformSlider(
                label = stringResource(R.string.region_front_back),
                valueText = stringResource(R.string.millimeters_value, offsetYmm),
                value = offsetYmm,
                range = -yLimit..yLimit,
                onValueChange = { offsetYmm = it },
            )
            TransformSlider(
                label = stringResource(R.string.region_up_down),
                valueText = stringResource(R.string.millimeters_value, offsetZmm),
                value = offsetZmm,
                range = -zLimit..zLimit,
                onValueChange = { offsetZmm = it },
            )
            if (volume.role == ProjectVolumeRole.PARAMETER_MODIFIER) {
                TransformSlider(
                    label = stringResource(R.string.region_infill),
                    valueText = stringResource(
                        R.string.percent_value,
                        infillPercent.roundToInt(),
                    ),
                    value = infillPercent,
                    range = 0f..100f,
                    steps = 99,
                    onValueChange = { infillPercent = it },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(0.3f),
                ) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    onClick = {
                        onApply(
                            OrcaAuxiliaryVolumeEditDraft(
                                volumeId = volume.id,
                                scalePercent = scalePercent.roundToInt(),
                                centerOffsetXmm = offsetXmm,
                                centerOffsetYmm = offsetYmm,
                                centerOffsetZmm = offsetZmm,
                                modifierInfillPercent = infillPercent.roundToInt(),
                            ),
                        )
                    },
                    modifier = Modifier.weight(0.7f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WorkspaceAccent,
                        contentColor = OnWorkspaceAccent,
                    ),
                ) {
                    Text(stringResource(R.string.apply_region_changes))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuxiliaryShapeSheet(
    projectObject: ProjectObject,
    onAdd: (OrcaAuxiliaryPrimitiveDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    val geometry = projectObject.geometry()
    val width = geometry.maxX - geometry.minX
    val depth = geometry.maxY - geometry.minY
    val height = geometry.maxZ - geometry.minZ
    val initialSize = (minOf(width, depth, height) * 0.35f)
        .coerceIn(MIN_PRIMITIVE_SIZE_MM, MAX_PRIMITIVE_SIZE_MM)
    var selectedPrimitive by remember { mutableStateOf(OrcaPrimitive.CUBE) }
    var selectedRole by remember { mutableStateOf(ProjectVolumeRole.NEGATIVE_VOLUME) }
    var sizeMm by rememberSaveable(projectObject.id) { mutableFloatStateOf(initialSize) }
    var offsetXmm by rememberSaveable(projectObject.id) { mutableFloatStateOf(0f) }
    var offsetYmm by rememberSaveable(projectObject.id) { mutableFloatStateOf(0f) }
    var offsetZmm by rememberSaveable(projectObject.id) { mutableFloatStateOf(0f) }
    var infillPercent by rememberSaveable(projectObject.id) { mutableFloatStateOf(100f) }
    val sizeLabel = stringResource(R.string.shape_size)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.add_region),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.add_region_hint),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
            CREATABLE_AUXILIARY_VOLUME_ROLES.chunked(2).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { role ->
                        Button(
                            onClick = { selectedRole = role },
                            modifier = Modifier.weight(1f).semantics {
                                selected = selectedRole == role
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selectedRole == role) {
                                    WorkspaceAccent
                                } else {
                                    DuckyPalette.raised
                                },
                                contentColor = if (selectedRole == role) {
                                    OnWorkspaceAccent
                                } else {
                                    DuckyPalette.text
                                },
                            ),
                        ) {
                            Text(
                                stringResource(auxiliaryVolumeRoleLabel(role)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            OrcaPrimitive.entries.chunked(3).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { primitive ->
                        Button(
                            onClick = { selectedPrimitive = primitive },
                            modifier = Modifier.weight(1f).semantics {
                                selected = selectedPrimitive == primitive
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selectedPrimitive == primitive) {
                                    WorkspaceAccent
                                } else {
                                    DuckyPalette.raised
                                },
                                contentColor = if (selectedPrimitive == primitive) {
                                    OnWorkspaceAccent
                                } else {
                                    DuckyPalette.text
                                },
                            ),
                        ) {
                            Text(
                                stringResource(primitive.label),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            TransformSlider(
                label = sizeLabel,
                valueText = stringResource(R.string.millimeters_value, sizeMm),
                value = sizeMm,
                range = MIN_PRIMITIVE_SIZE_MM..MAX_PRIMITIVE_SIZE_MM,
                steps = 38,
                onValueChange = { sizeMm = it },
            )
            TransformSlider(
                label = stringResource(R.string.region_left_right),
                valueText = stringResource(R.string.millimeters_value, offsetXmm),
                value = offsetXmm,
                range = -max(1f, width / 2f)..max(1f, width / 2f),
                onValueChange = { offsetXmm = it },
            )
            TransformSlider(
                label = stringResource(R.string.region_front_back),
                valueText = stringResource(R.string.millimeters_value, offsetYmm),
                value = offsetYmm,
                range = -max(1f, depth / 2f)..max(1f, depth / 2f),
                onValueChange = { offsetYmm = it },
            )
            TransformSlider(
                label = stringResource(R.string.region_up_down),
                valueText = stringResource(R.string.millimeters_value, offsetZmm),
                value = offsetZmm,
                range = -max(1f, height / 2f)..max(1f, height / 2f),
                onValueChange = { offsetZmm = it },
            )
            if (selectedRole == ProjectVolumeRole.PARAMETER_MODIFIER) {
                TransformSlider(
                    label = stringResource(R.string.region_infill),
                    valueText = stringResource(
                        R.string.percent_value,
                        infillPercent.roundToInt(),
                    ),
                    value = infillPercent,
                    range = 0f..100f,
                    steps = 99,
                    onValueChange = { infillPercent = it },
                )
            }
            Button(
                onClick = {
                    onAdd(
                        OrcaAuxiliaryPrimitiveDraft(
                            primitive = selectedPrimitive,
                            role = selectedRole,
                            sizeMm = sizeMm,
                            centerOffsetXmm = offsetXmm,
                            centerOffsetYmm = offsetYmm,
                            centerOffsetZmm = offsetZmm,
                            modifierInfillPercent = infillPercent.roundToInt(),
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WorkspaceAccent,
                    contentColor = OnWorkspaceAccent,
                ),
            ) {
                Text(stringResource(R.string.add_region))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SimplifyModelSheet(
    originalTriangleCount: Int,
    hasSurfacePaint: Boolean,
    onApply: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    require(originalTriangleCount >= MINIMUM_SIMPLIFIABLE_TRIANGLES)
    var keepPercent by rememberSaveable(originalTriangleCount) {
        mutableFloatStateOf(DEFAULT_SIMPLIFY_KEEP_PERCENT.toFloat())
    }
    val keepPercentInt = keepPercent.roundToInt().coerceIn(
        MINIMUM_SIMPLIFY_KEEP_PERCENT,
        MAXIMUM_SIMPLIFY_KEEP_PERCENT,
    )
    val targetTriangleCount = simplificationTargetTriangleCount(
        originalTriangleCount,
        keepPercentInt,
    )
    val detailLabel = stringResource(R.string.simplify_detail_to_keep)
    val detailValue = stringResource(R.string.percent_value, keepPercentInt)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(R.string.simplify_model),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.simplify_model_hint),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(detailLabel, fontWeight = FontWeight.SemiBold)
                Text(detailValue, color = WorkspaceAccent, fontWeight = FontWeight.Bold)
            }
            DuckySlider(
                value = keepPercent,
                onValueChange = { keepPercent = it.roundToInt().toFloat() },
                valueRange = MINIMUM_SIMPLIFY_KEEP_PERCENT.toFloat()..
                    MAXIMUM_SIMPLIFY_KEEP_PERCENT.toFloat(),
                steps = 79,
                modifier = Modifier.semantics {
                    contentDescription = "$detailLabel $detailValue"
                },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.simplify_current_faces, originalTriangleCount),
                    color = DuckyPalette.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(R.string.simplify_expected_faces, targetTriangleCount),
                    color = WorkspaceAccent,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (hasSurfacePaint) {
                Text(
                    stringResource(R.string.simplify_paint_warning),
                    color = DuckyPalette.warning,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(0.3f).heightIn(min = 52.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    onClick = { onApply(keepPercentInt) },
                    modifier = Modifier.weight(0.7f).heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WorkspaceAccent,
                        contentColor = OnWorkspaceAccent,
                    ),
                ) {
                    Text(stringResource(R.string.simplify_model))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SplitPartsSheet(
    projectObject: ProjectObject,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val splittableVolumes = projectObject.modelPartVolumes
    var selectedVolumeId by rememberSaveable(
        projectObject.id,
        splittableVolumes.map(ProjectVolume::id),
    ) {
        mutableStateOf(splittableVolumes.first().id)
    }
    val selectedVolume = splittableVolumes.first { it.id == selectedVolumeId }
    val clearsPaint = selectedVolume.supportPaint.facets.isNotEmpty() ||
        selectedVolume.seamPaint.facets.isNotEmpty() ||
        selectedVolume.multiColorPaint.facets.isNotEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.split_parts_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.split_parts_hint),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
            splittableVolumes.forEachIndexed { index, volume ->
                val isSelected = volume.id == selectedVolumeId
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { selectedVolumeId = volume.id },
                        ),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) DuckyPalette.accent.copy(alpha = 0.1f) else DuckyPalette.raised,
                    contentColor = if (isSelected) WorkspaceAccent else DuckyPalette.text,
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(
                            volume.model.fileName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(
                                R.string.split_part_summary,
                                index + 1,
                                volume.model.triangles,
                            ),
                            color = if (isSelected) {
                                WorkspaceAccent.copy(alpha = 0.82f)
                            } else {
                                DuckyPalette.textMuted
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (clearsPaint) {
                Text(
                    stringResource(R.string.split_parts_paint_warning),
                    color = DuckyPalette.warning,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(0.3f).heightIn(min = 52.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    onClick = { onApply(selectedVolumeId) },
                    modifier = Modifier.weight(0.7f).heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WorkspaceAccent,
                        contentColor = OnWorkspaceAccent,
                    ),
                ) {
                    Text(stringResource(R.string.split_to_parts))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CutObjectSheet(
    modelHeightMm: Float,
    onCut: (Float, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var heightRatio by rememberSaveable { mutableFloatStateOf(0.5f) }
    var placeOnCut by rememberSaveable { mutableStateOf(true) }
    val safeHeight = modelHeightMm.takeIf { it.isFinite() && it > 0f } ?: 0f

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(R.string.cut_model_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                stringResource(R.string.cut_height),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                stringResource(
                    R.string.cut_height_value,
                    safeHeight * heightRatio,
                    (heightRatio * 100f).roundToInt(),
                ),
                color = WorkspaceAccent,
                style = MaterialTheme.typography.titleMedium,
            )
            DuckySlider(
                value = heightRatio,
                onValueChange = { heightRatio = it },
                valueRange = 0.05f..0.95f,
                steps = 17,
            )
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = placeOnCut,
                        role = Role.Switch,
                        onValueChange = { placeOnCut = it },
                    ),
                shape = RoundedCornerShape(14.dp),
                color = DuckyPalette.raised,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        stringResource(R.string.place_on_cut),
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = placeOnCut,
                        onCheckedChange = null,
                    )
                }
            }
            Button(
                onClick = { onCut(heightRatio, placeOnCut) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WorkspaceAccent,
                    contentColor = OnWorkspaceAccent,
                ),
            ) {
                Icon(Icons.Default.ContentCut, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.cut_model))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VariableLayerHeightSheet(
    current: VariableLayerHeights,
    topConflict: Int?,
    baseLayerHeightMm: Float,
    minimumLayerHeightMm: Float,
    maximumLayerHeightMm: Float,
    onApply: (VariableLayerHeights) -> Unit,
    onDismiss: () -> Unit,
) {
    val minimumLayerHeight = minimumLayerHeightMm.coerceAtLeast(0.01f)
    val maximumLayerHeight = maximumLayerHeightMm.coerceAtLeast(minimumLayerHeight)
    val initialLayerHeight = (baseLayerHeightMm * 0.5f)
        .coerceIn(minimumLayerHeight, maximumLayerHeight)
    var staged by remember(current) { mutableStateOf(current) }
    var selectedIndex by remember(current) { mutableStateOf(-1) }
    var selectedRange by remember(current) { mutableStateOf(0.25f..0.75f) }
    var selectedLayerHeight by remember(current) { mutableFloatStateOf(initialLayerHeight) }
    var rangeError by remember(current) { mutableStateOf(false) }

    fun stageRange() {
        val minimumGap = 0.01f
        val safeStart = selectedRange.start.coerceIn(0f, 1f - minimumGap)
        val safeEnd = selectedRange.endInclusive
            .coerceAtLeast(safeStart + minimumGap)
            .coerceAtMost(1f)
        val candidate = VariableLayerRange(
            startRatio = safeStart,
            endRatio = safeEnd,
            layerHeightMm = selectedLayerHeight,
        )
        val next = staged.ranges.toMutableList().apply {
            if (selectedIndex in indices) this[selectedIndex] = candidate else add(candidate)
            sortBy(VariableLayerRange::startRatio)
        }
        runCatching { staged.copy(ranges = next) }
            .onSuccess {
                staged = it
                selectedIndex = -1
                rangeError = false
            }
            .onFailure { rangeError = true }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.variable_layer_height),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                SettingsSwitch(
                    label = stringResource(R.string.nonplanar_top),
                    checked = staged.nonPlanarTop,
                ) { staged = staged.copy(nonPlanarTop = it) }
                if (staged.nonPlanarTop) {
                    Text(
                        stringResource(topConflict ?: R.string.nonplanar_hint),
                        color = if (topConflict == null) DuckyPalette.textMuted else DuckyPalette.warning,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                HorizontalDivider(color = DuckyPalette.hairline)
                Text(
                    stringResource(R.string.variable_layer_height_hint),
                    color = DuckyPalette.textMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            staged = staged.copy(
                                ranges = emptyList(),
                                adaptiveQuality = staged.adaptiveQuality ?: 0.5f,
                            )
                            selectedIndex = -1
                            rangeError = false
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (staged.adaptiveQuality != null) {
                                WorkspaceAccent
                            } else {
                                DuckyPalette.raised
                            },
                            contentColor = if (staged.adaptiveQuality != null) {
                                OnWorkspaceAccent
                            } else {
                                DuckyPalette.text
                            },
                        ),
                    ) {
                        Text(stringResource(R.string.automatic_layer_height))
                    }
                    Button(
                        onClick = {
                            if (staged.adaptiveQuality != null) staged = staged.copy(adaptiveQuality = null)
                            selectedIndex = -1
                            rangeError = false
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (staged.adaptiveQuality == null) {
                                WorkspaceAccent
                            } else {
                                DuckyPalette.raised
                            },
                            contentColor = if (staged.adaptiveQuality == null) {
                                OnWorkspaceAccent
                            } else {
                                DuckyPalette.text
                            },
                        ),
                    ) {
                        Text(stringResource(R.string.manual_layer_height))
                    }
                }
                val adaptiveQuality = staged.adaptiveQuality
                if (adaptiveQuality != null) {
                    Text(
                        stringResource(R.string.automatic_layer_height_hint),
                        color = DuckyPalette.textMuted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TransformSlider(
                        label = stringResource(R.string.surface_detail),
                        valueText = stringResource(
                            R.string.percent_value,
                            ((1f - adaptiveQuality) * 100f).roundToInt(),
                        ),
                        value = 1f - adaptiveQuality,
                        range = 0f..1f,
                        steps = 9,
                        enabled = true,
                        onValueChange = {
                            staged = staged.copy(adaptiveQuality = 1f - it)
                        },
                    )
                } else {
                    staged.ranges.forEachIndexed { index, range ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedIndex = index
                                    selectedRange = range.startRatio..range.endRatio
                                    selectedLayerHeight = range.layerHeightMm
                                    rangeError = false
                                },
                            colors = CardDefaults.cardColors(
                                containerColor = if (selectedIndex == index) {
                                    DuckyPalette.accent.copy(alpha = 0.1f)
                                } else {
                                    DuckyPalette.raised
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(
                                        R.string.variable_layer_range_summary,
                                        (range.startRatio * 100).roundToInt(),
                                        (range.endRatio * 100).roundToInt(),
                                        range.layerHeightMm,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = {
                                        staged = staged.copy(
                                            ranges = staged.ranges.filterIndexed { itemIndex, _ ->
                                                itemIndex != index
                                            },
                                        )
                                        selectedIndex = -1
                                        rangeError = false
                                    },
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        stringResource(R.string.remove_layer_range),
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        stringResource(
                            R.string.variable_layer_range_percent,
                            (selectedRange.start * 100).roundToInt(),
                            (selectedRange.endInclusive * 100).roundToInt(),
                        ),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    RangeSlider(
                        value = selectedRange,
                        onValueChange = {
                            selectedRange = it
                            rangeError = false
                        },
                        valueRange = 0f..1f,
                        steps = 19,
                        colors = SliderDefaults.colors(
                            thumbColor = WorkspaceAccent,
                            activeTrackColor = WorkspaceAccent,
                            inactiveTrackColor = DuckyPalette.track,
                        ),
                    )
                    TransformSlider(
                        label = stringResource(R.string.layer_height),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            selectedLayerHeight,
                        ),
                        value = selectedLayerHeight,
                        range = minimumLayerHeight..maximumLayerHeight,
                        steps = ((maximumLayerHeight - minimumLayerHeight) / 0.01f)
                            .roundToInt().coerceAtLeast(1) - 1,
                        enabled = true,
                        onValueChange = {
                            selectedLayerHeight = it
                            rangeError = false
                        },
                    )
                    if (rangeError) {
                        Text(
                            stringResource(R.string.layer_ranges_overlap),
                            color = DuckyPalette.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(
                        onClick = ::stageRange,
                        enabled = selectedIndex >= 0 ||
                            staged.ranges.size < VariableLayerHeights.MAX_RANGES,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DuckyPalette.raised,
                            contentColor = DuckyPalette.text,
                        ),
                    ) {
                        Text(
                            stringResource(
                                if (selectedIndex >= 0) R.string.update_layer_range
                                else R.string.add_layer_range,
                            ),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = {
                        staged = current
                        selectedIndex = -1
                        selectedRange = 0.25f..0.75f
                        selectedLayerHeight = initialLayerHeight
                        rangeError = false
                    },
                    modifier = Modifier.weight(0.3f),
                ) {
                    Text(stringResource(R.string.revert_changes))
                }
                Button(
                    onClick = { onApply(staged) },
                    modifier = Modifier.weight(0.7f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WorkspaceAccent,
                        contentColor = OnWorkspaceAccent,
                    ),
                ) {
                    Text(stringResource(R.string.apply_changes))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilamentAssignmentSheet(
    selectedSlot: Int,
    options: SliceOptions,
    catalog: ProfileCatalog,
    recentIds: List<String>,
    onSelected: (FilamentProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    val slots = options.resolvedFilamentSlots()
    val selected = slots.getOrElse(selectedSlot) { slots.first() }
    val slotLimit = options.printerProfile.extruderCount.coerceIn(1, MAX_FILAMENT_SLOTS)
    val profiles = catalog.filaments
        .asSequence()
        .filter { it.compatiblePrinters.matchesPrinter(options.printerProfile) }
        .filter { it.compatiblePrints.matchesQuality(options.quality) }
        .filter { candidate ->
            selectedSlot == 0 || candidate.hasCompatibleDiameter(options.filamentProfile)
        }
        .filter { candidate ->
            slots.any { it.id == candidate.id } || slots.size < slotLimit
        }
        .plus(selected)
        .distinctBy(FilamentProfile::id)
        .toList()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(R.string.object_filament),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            SearchableGroupedProfileChoices(
                modifier = Modifier.weight(1f),
                entries = profiles,
                selected = selected,
                recentIds = recentIds,
                id = FilamentProfile::id,
                name = FilamentProfile::name,
                label = { profileLabel(it) },
                brand = FilamentProfile::brand,
                builtIn = FilamentProfile::builtIn,
                searchTerms = {
                    listOf(
                        it.name,
                        it.nativeName,
                        it.brand.orEmpty(),
                        it.diameter.toString(),
                        it.density.toString(),
                        it.costPerKilogram.toString(),
                    )
                },
                onSelected = onSelected,
            )
        }
    }
}

@Composable
private fun TransformSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontWeight = FontWeight.SemiBold)
        Text(valueText, color = DuckyPalette.textMuted)
    }
    DuckySlider(
        value = value,
        enabled = enabled,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = Modifier.semantics {
            contentDescription = label
            stateDescription = valueText
        },
        valueRange = range,
        steps = steps,
    )
}

@Composable
private fun WorkspaceTitle(
    title: String?,
    dimensions: PrintExtents?,
    modifier: Modifier,
) {
    if (title == null) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(R.drawable.ic_ducky), contentDescription = null, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (dimensions != null) {
                ModelDimensions(dimensions)
            }
        }
    }
}

@Composable
private fun ModelDimensions(dimensions: PrintExtents) {
    Text(
        (if (dimensions.conservative) "≈ " else "") +
            dimensions.dimensions.joinToString(" × ") { String.format(Locale.getDefault(), "%.1f", it) } + " mm",
        color = DuckyPalette.textMuted,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun PlateSwitcher(
    plates: List<ProjectPlate>,
    selectedPlateId: String,
    actions: PlateActions?,
    activeOptions: SliceOptions,
    enabled: Boolean,
    canDuplicate: Boolean,
    onSelected: (String) -> Unit,
    onAdd: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: (String) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    modelName: String? = null,
    dimensions: PrintExtents? = null,
) {
    val selectedIndex = plates.indexOfFirst { it.id == selectedPlateId }.coerceAtLeast(0)
    val selectedPlate = plates.getOrNull(selectedIndex)
    val platesLabel = stringResource(R.string.plates)
    val selectedPlateLabel = selectedPlate?.name ?: stringResource(R.string.plate_number, selectedIndex + 1)
    val positionLabel = "${selectedIndex + 1}/${plates.size}"
    var renameRequested by rememberSaveable(selectedPlateId) { mutableStateOf(false) }
    var actionsExpanded by rememberSaveable(selectedPlateId) { mutableStateOf(false) }
    var renameValue by rememberSaveable(selectedPlateId) {
        mutableStateOf(selectedPlate?.name.orEmpty())
    }
    Surface(
        modifier = modifier
            .semantics {
                contentDescription = platesLabel
                stateDescription = positionLabel
            }
            .then(if (plates.size > 1) Modifier.glassSurface(DuckyRadius.control, DuckyPalette.glassControl) else Modifier),
        color = Color.Transparent,
        contentColor = DuckyPalette.text,
        shape = RoundedCornerShape(DuckyRadius.control),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (plates.size > 1) {
                PlateTabs(plates, selectedPlateId, actions?.results ?: PlateSliceResults(), enabled, onSelected) {
                    actionsExpanded = true
                }
                IconButton(
                    onClick = onAdd,
                    enabled = enabled && plates.size < MAX_PROJECT_PLATES,
                ) {
                    Icon(Icons.Default.AddBox, stringResource(R.string.add_plate))
                }
            }
            Box {
                if (plates.size == 1) {
                    TextButton(
                        onClick = { actionsExpanded = true },
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        modifier = Modifier.widthIn(max = 320.dp).semantics {
                            selected = true
                            stateDescription = positionLabel
                            if (modelName != null) contentDescription = "$selectedPlateLabel, $modelName"
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = DuckyPalette.text),
                    ) {
                        Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (modelName == null && LocalDensity.current.fontScale <= 1.3f) {
                                    Image(painterResource(R.drawable.ic_ducky), null, Modifier.size(25.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    modelName ?: selectedPlateLabel,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 17.sp,
                                    maxLines = if (modelName == null && LocalDensity.current.fontScale > 1.3f) 2 else 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(17.dp), tint = DuckyPalette.textMuted)
                            }
                            if (dimensions != null) ModelDimensions(dimensions)
                        }
                    }
                } else {
                    IconButton(
                        onClick = { actionsExpanded = true },
                        enabled = enabled && selectedPlate != null,
                    ) {
                        Icon(Icons.Default.MoreVert, stringResource(R.string.plate_actions))
                    }
                }
                if (plates.size == 1) {
                    DropdownMenu(
                        expanded = actionsExpanded,
                        onDismissRequest = { actionsExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.add_plate)) },
                            leadingIcon = { Icon(Icons.Default.AddBox, null) },
                            enabled = enabled,
                            onClick = { actionsExpanded = false; onAdd() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.duplicate_plate)) },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                            enabled = enabled && canDuplicate,
                            onClick = { actionsExpanded = false; onDuplicate() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename_plate)) },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = {
                                actionsExpanded = false
                                renameValue = selectedPlateLabel
                                renameRequested = true
                            },
                        )
                    }
                }
            }
        }
    }
    if (plates.size > 1 && actionsExpanded && enabled) {
        PlateBrowser(
            plates, selectedIndex, actions, activeOptions, canDuplicate, onSelected, onDuplicate,
            onRename = { renameValue = selectedPlateLabel; renameRequested = true },
            onMove = onMove,
            onRemove = onRemove,
            onDismiss = { actionsExpanded = false },
        )
    }
    if (renameRequested && selectedPlate != null) {
        val normalizedName = normalizedProjectPlateName(renameValue)
        AlertDialog(
            onDismissRequest = { renameRequested = false },
            title = { Text(stringResource(R.string.rename_plate)) },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it.take(ProjectStore.MAX_PLATE_NAME_LENGTH + 1) },
                    label = { Text(stringResource(R.string.plate_name)) },
                    singleLine = true,
                )
            },
            dismissButton = {
                TextButton(onClick = { renameRequested = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        renameRequested = false
                        onRename(requireNotNull(normalizedName))
                    },
                    enabled = normalizedName != null && normalizedName != selectedPlate.name,
                ) {
                    Text(stringResource(R.string.done))
                }
            },
        )
    }
}

@Composable
private fun WorkspaceMenu(
    contextualActions: () -> List<WorkspaceCommand>,
    importing: Boolean,
    gcodeImporting: Boolean,
    gcodeImportCancellationRequested: Boolean,
    gcodeImported: Boolean,
    editingBusy: Boolean,
    profileBusy: Boolean,
    profileTransferDirection: ProfileTransferDirection?,
    profileTransferCancellationRequested: Boolean,
    projectEditActive: Boolean,
    cancellationRequested: Boolean,
    projectImporting: Boolean,
    projectExporting: Boolean,
    projectTransferCancellationRequested: Boolean,
    slicing: Boolean,
    previewLoading: Boolean,
    canExportModel: Boolean,
    canExportSelectedStl: Boolean,
    canExport: Boolean,
    canExportAll: Boolean,
    exportingGcode: Boolean,
    gcodeExportCancellationRequested: Boolean,
    exportCurrentFile: Int?,
    exportTotalFiles: Int,
    canArrange: Boolean,
    onImport: () -> Unit,
    onOpenGcode: () -> Unit,
    onCancelGcodeImport: () -> Unit,
    onCloseGcode: () -> Unit,
    onImportProfiles: () -> Unit,
    onExportProfiles: () -> Unit,
    onShareProfiles: () -> Unit,
    onCancelProfileTransfer: () -> Unit,
    onAddShape: () -> Unit,
    onExportModel: () -> Unit,
    onExportSelectedStl: () -> Unit,
    onExport: () -> Unit,
    onExportAll: () -> Unit,
    onCancelGcodeExport: () -> Unit,
    onArrange: () -> Unit,
    onCancelProjectEdit: () -> Unit,
    onCancelProjectImport: () -> Unit,
    onCancelProjectExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val menuDescription = stringResource(R.string.menu)
    val exportProgressDescription = exportCurrentFile?.let { current ->
        stringResource(R.string.exporting_gcode_files, current, exportTotalFiles)
    }
    Box(modifier) {
        Surface(
            color = Color.Transparent,
            contentColor = DuckyPalette.text,
            shape = CircleShape,
            modifier = Modifier.size(48.dp).glassSurface(DuckyRadius.control, DuckyPalette.glassControl),
        ) {
            IconButton(
                onClick = { expanded = true },
                modifier = Modifier.semantics {
                    contentDescription = menuDescription
                    exportProgressDescription?.let { stateDescription = it }
                },
            ) {
                if (
                    importing || gcodeImporting || editingBusy ||
                    profileTransferDirection != null || exportingGcode
                ) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = WorkspaceAccent, strokeWidth = 2.dp)
                } else {
                    Icon(WorkspaceIcons.menu, contentDescription = null)
                }
            }
        }
        if (expanded) {
            val createEnabled = !importing && !editingBusy && !slicing && !previewLoading
            val saveModel = createEnabled && !projectImporting && !projectExporting
            val profileEnabled = !profileBusy && createEnabled
            val actions = buildList {
                add(WorkspaceCommand(R.string.import_model, Icons.Default.FileOpen,
                    "open import file model stl step obj 3mf 파일 불러오기", CommandGroup.OPEN, createEnabled, onImport))
                add(WorkspaceCommand(R.string.open_gcode, Icons.Default.Layers,
                    "open gcode preview 지코드 미리보기", CommandGroup.OPEN, !gcodeImporting && !slicing && !previewLoading, onOpenGcode))
                add(WorkspaceCommand(R.string.add_shape, Icons.Default.AddBox,
                    "primitive shape cube cylinder cone box torus 원기둥 정육면체 구 원뿔 도넛", CommandGroup.OPEN, createEnabled, onAddShape))
                add(WorkspaceCommand(R.string.import_profiles, Icons.Default.Tune,
                    "import profiles orca json ini 설정 프리셋 불러오기", CommandGroup.OPEN, profileEnabled, onImportProfiles))
                if (canArrange) add(WorkspaceCommand(R.string.arrange_objects, Icons.Default.GridView,
                    "auto arrange pack align 자동 정리 간격", enabled = !editingBusy && !slicing && !previewLoading, run = onArrange))
                addAll(contextualActions())
                if (canExport && !exportingGcode) add(WorkspaceCommand(R.string.export_gcode, Icons.Default.SaveAlt,
                    "save gcode export 저장 지코드", CommandGroup.EXPORT, true, onExport))
                if (canExportAll) add(WorkspaceCommand(R.string.export_all_gcode, Icons.Default.Folder,
                    "all export save gcode batch 전체 저장 일괄", CommandGroup.EXPORT, true, onExportAll))
                if (canExportModel) add(WorkspaceCommand(R.string.export_model, Icons.Default.SaveAlt,
                    "save model export 3mf 저장", CommandGroup.EXPORT, saveModel, onExportModel))
                if (canExportSelectedStl) add(WorkspaceCommand(R.string.export_selected_stl, Icons.Default.SaveAlt,
                    "save stl selected export 저장", CommandGroup.EXPORT, saveModel, onExportSelectedStl))
                add(WorkspaceCommand(R.string.export_profiles, Icons.Default.Tune,
                    "export profiles settings save json 백업 프리셋 저장", CommandGroup.EXPORT, profileEnabled, onExportProfiles))
                add(WorkspaceCommand(R.string.share_profiles, Icons.Default.Share,
                    "share profile send 전송 프리셋 보내기", CommandGroup.EXPORT, profileEnabled, onShareProfiles))
            }
            val ongoing = buildList {
                fun item(title: Int, canRun: Boolean, run: () -> Unit) {
                    add(WorkspaceCommand(title, Icons.Default.Close, "", enabled = canRun, run = run))
                }
                if (gcodeImporting) item(
                    if (gcodeImportCancellationRequested) R.string.canceling_gcode_import else R.string.cancel_gcode_import,
                    !gcodeImportCancellationRequested, onCancelGcodeImport,
                )
                if (gcodeImported && !previewLoading) item(R.string.close_gcode, true, onCloseGcode)
                if (projectEditActive) item(
                    if (cancellationRequested) R.string.canceling_model_edit else R.string.cancel_model_edit,
                    !cancellationRequested, onCancelProjectEdit,
                )
                if (projectImporting || projectExporting) item(
                    when {
                        projectTransferCancellationRequested && projectImporting -> R.string.canceling_project_import
                        projectTransferCancellationRequested -> R.string.canceling_project_export
                        projectImporting -> R.string.cancel_project_import
                        else -> R.string.cancel_project_export
                    },
                    !projectTransferCancellationRequested,
                    if (projectImporting) onCancelProjectImport else onCancelProjectExport,
                )
                if (profileTransferDirection != null) item(
                    when {
                        profileTransferCancellationRequested -> R.string.canceling_profile_transfer
                        profileTransferDirection == ProfileTransferDirection.IMPORT -> R.string.cancel_profile_import
                        else -> R.string.cancel_profile_export
                    },
                    !profileTransferCancellationRequested, onCancelProfileTransfer,
                )
                if (exportingGcode) item(
                    if (gcodeExportCancellationRequested) R.string.canceling_gcode_export else R.string.cancel_gcode_export,
                    !gcodeExportCancellationRequested, onCancelGcodeExport,
                )
            }
            WorkspaceCommands(actions, ongoing) { expanded = false }
        }
    }
}

@Composable
private fun PreviewExportSplitButton(
    canExport: Boolean,
    canExportAll: Boolean,
    exporting: Boolean,
    cancellationRequested: Boolean,
    exportCurrentFile: Int?,
    exportTotalFiles: Int,
    canSend: Boolean,
    printerName: String?,
    onExport: () -> Unit,
    onExportAll: () -> Unit,
    onShare: () -> Unit,
    onCancelExport: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val exportOptionsLabel = stringResource(R.string.export_options)
    val exportProgressLabel = exportCurrentFile?.let { current ->
        stringResource(R.string.exporting_gcode_files, current, exportTotalFiles)
    }
    Box(modifier) {
        Row(
            modifier = Modifier.glassSurface(DuckyRadius.control, DuckyPalette.glassControl),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(50.dp)
                    .clickable(
                        enabled = canExport,
                        onClickLabel = exportOptionsLabel,
                        role = Role.Button,
                        onClick = { expanded = true },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = exportOptionsLabel)
            }
            Surface(
                color = WorkspaceAccent,
                contentColor = OnWorkspaceAccent,
                shape = RoundedCornerShape(50),
                modifier = Modifier.size(50.dp),
            ) {
                IconButton(
                    enabled = if (exporting) !cancellationRequested else canExport,
                    onClick = { if (exporting) onCancelExport() else onExport() },
                    modifier = Modifier.semantics {
                        exportProgressLabel?.let { stateDescription = it }
                    },
                ) {
                    if (exporting) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = OnWorkspaceAccent,
                                strokeWidth = 2.dp,
                            )
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(
                                    if (cancellationRequested) {
                                        R.string.canceling_gcode_export
                                    } else {
                                        R.string.cancel_gcode_export
                                    },
                                ),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        Icon(
                            Icons.Default.SaveAlt,
                            contentDescription = stringResource(R.string.export_gcode),
                        )
                    }
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = {
                    Text(
                        if (exportCurrentFile != null) {
                            stringResource(
                                R.string.exporting_gcode_files,
                                exportCurrentFile,
                                exportTotalFiles,
                            )
                        } else {
                            stringResource(
                                when {
                                    cancellationRequested -> R.string.canceling_gcode_export
                                    exporting -> R.string.cancel_gcode_export
                                    else -> R.string.export_gcode
                                },
                            )
                        },
                    )
                },
                leadingIcon = {
                    Icon(if (exporting) Icons.Default.Close else Icons.Default.SaveAlt, null)
                },
                enabled = if (exporting) !cancellationRequested else canExport,
                onClick = {
                    expanded = false
                    if (exporting) onCancelExport() else onExport()
                },
            )
            if (canExportAll) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.export_all_gcode)) },
                    leadingIcon = { Icon(Icons.Default.Folder, null) },
                    onClick = {
                        expanded = false
                        onExportAll()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.share_gcode)) },
                leadingIcon = { Icon(Icons.Default.Share, null) },
                enabled = canExport && !exporting,
                onClick = {
                    expanded = false
                    onShare()
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (printerName == null) stringResource(R.string.send_gcode)
                        else stringResource(R.string.prep_send_target, printerName),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(Icons.Default.UploadFile, null) },
                enabled = canSend,
                onClick = {
                    expanded = false
                    onSend()
                },
            )
        }
    }
}

@Composable
private fun CameraPresetButton(
    onPresetSelected: (WorkspaceCameraPreset) -> Unit,
    focused: Boolean,
    section: Boolean,
    onFocus: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val optionsLabel = stringResource(R.string.view_options)
    Box(modifier) {
        Surface(
            color = Color.Transparent,
            contentColor = DuckyPalette.text,
            shape = CircleShape,
            modifier = Modifier.size(48.dp).glassSurface(DuckyRadius.control, DuckyPalette.glassControl),
        ) {
            IconButton(
                onClick = { expanded = true },
                modifier = Modifier.semantics { contentDescription = optionsLabel },
            ) {
                Icon(WorkspaceIcons.camera, contentDescription = null)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (onFocus != null) {
                DropdownMenuItem(
                    text = {
                        Text(stringResource(when {
                            section && focused -> R.string.trace_full_width
                            section -> R.string.trace_fit_section
                            focused -> R.string.place_show_bed
                            else -> R.string.place_focus
                        }))
                    },
                    onClick = { expanded = false; onFocus() },
                )
            }
            listOf(
                WorkspaceCameraPreset.ISOMETRIC to R.string.view_isometric,
                WorkspaceCameraPreset.TOP to R.string.view_top,
                WorkspaceCameraPreset.FRONT to R.string.view_front,
                WorkspaceCameraPreset.RIGHT to R.string.view_right,
            ).forEach { (preset, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        expanded = false
                        onPresetSelected(preset)
                    },
                )
            }
        }
    }
}

@Composable
private fun WorkspaceNavigation(
    selectedTab: WorkspaceTab,
    onSelected: (WorkspaceTab) -> Unit,
    vertical: Boolean = false,
) {
    val items = workspaceNavigationItems()
    val showLabels = showWorkspaceNavigationLabels(LocalDensity.current.fontScale)
    val index = items.indexOfFirst { it.first == selectedTab }.coerceAtLeast(0)
    val position by animateFloatAsState(
        targetValue = index.toFloat(),
        animationSpec = spring(dampingRatio = 0.77f, stiffness = 540f),
        label = "Workspace tab",
    )
    val outer = if (vertical) {
        Modifier.fillMaxHeight().padding(start = 12.dp, end = 2.dp)
    } else {
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp)
    }
    Box(outer, contentAlignment = Alignment.Center) {
        val height = if (showLabels) 58.dp else 50.dp
        val bounds = if (vertical) {
            Modifier.width(82.dp).height(height * items.size + 10.dp)
        } else {
            Modifier.widthIn(max = 490.dp).fillMaxWidth().height(height + 10.dp)
        }
        BoxWithConstraints(bounds.glassPanel(navigation = true).padding(5.dp).selectableGroup()) {
            val extent = if (vertical) maxHeight / items.size else maxWidth / items.size
            val itemSize = if (vertical) Modifier.fillMaxWidth().height(extent)
                else Modifier.fillMaxHeight().width(extent)
            Box(
                itemSize.offset {
                    val delta = (position * extent.toPx()).roundToInt()
                    if (vertical) IntOffset(0, delta) else IntOffset(delta, 0)
                }.graphicsLayer {
                    val stretch = 1f + 0.09f * abs(sin(position * PI)).toFloat()
                    if (vertical) scaleY = stretch else scaleX = stretch
                }.background(Color.White.copy(alpha = 0.86f), CircleShape),
            )
            items.forEachIndexed { i, (tab, icon, label) ->
                val active = selectedTab == tab
                val text = stringResource(label)
                val tint = if (active) WorkspaceAccent else DuckyPalette.text
                val item = if (vertical) itemSize.offset(y = extent * i) else itemSize.offset(x = extent * i)
                Column(
                    modifier = item.clip(CircleShape).selectable(
                        selected = active,
                        onClick = { onSelected(tab) },
                        role = Role.Tab,
                    ),
                    verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(icon, if (showLabels) null else text, Modifier.size(24.dp), tint = tint)
                    if (showLabels) {
                        Text(
                            text,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun workspaceNavigationItems() = listOf(
    Triple(WorkspaceTab.SLICE, WorkspaceIcons.layers, R.string.tab_slice),
    Triple(WorkspaceTab.PREVIEW, WorkspaceIcons.preview, R.string.tab_preview),
    Triple(WorkspaceTab.DEVICE, WorkspaceIcons.printer, R.string.tab_device),
    Triple(WorkspaceTab.PROJECT, WorkspaceIcons.folder, R.string.tab_project),
    Triple(WorkspaceTab.SETTINGS, WorkspaceIcons.settings, R.string.settings),
)

@Composable
private fun BedScene(
    projectObjects: List<ProjectObject>,
    onPresented: (GcodeLayerPreview) -> Unit,
    selectedObjectId: String?,
    preview: GcodeLayerPreview?,
    filamentColors: List<Int>,
    bedSizeX: Float,
    bedSizeY: Float,
    maxPrintHeight: Float,
    bedOriginX: Float,
    bedOriginY: Float,
    bedPolygon: List<Float>,
    bedExcludeArea: List<Float>,
    toolpathOpacity: Float,
    toolpathDepthContrast: Float,
    visibleToolpathRoles: Set<Int>,
    previewColorMode: PreviewColorMode,
    previewDetail: PreviewDetail,
    previewRenderingMode: PreviewRenderingMode,
    cameraRequest: WorkspaceCameraRequest?,
    focusExtents: PrintExtents?,
    objectManipulationEnabled: Boolean,
    transformGizmoMode: TransformGizmoMode,
    layOnFaceObjectId: String?,
    measureObjectId: String?,
    measurementPoints: List<ModelPoint3>,
    supportPaintObjectId: String?,
    supportPaintState: SupportPaintState?,
    seamPaintObjectId: String?,
    seamPaintState: SeamPaintState?,
    multiColorPaintObjectId: String?,
    multiColorPaintSlot: Int?,
    facetBrushRadiusDp: Float,
    multiColorWholeFacet: Boolean,
    multiColorConnectedFill: Boolean,
    multiColorFillAngle: Float,
    brimEditObjectId: String?,
    brimPoints: BrimPoints,
    selectedBrimPointIndex: Int?,
    brimAddMode: Boolean,
    onObjectSelected: (String?) -> Unit,
    onModelTransformPreview: (ModelTransform) -> Unit,
    onModelTransformCommitted: (ModelTransform) -> Unit,
    onLayOnFace: (String, FloatArray) -> Unit,
    onMeasurePoint: (ModelPoint3) -> Unit,
    onSupportPaintPreview: (String, String, List<FacetPaintTarget>, SupportPaintState?) -> Unit,
    onSupportPaintCommitted: (String, String, SupportPaint, OrcaFacetAnnotation) -> Unit,
    onSeamPaintPreview: (String, String, List<FacetPaintTarget>, SeamPaintState?) -> Unit,
    onSeamPaintCommitted: (String, String, SeamPaint, OrcaFacetAnnotation) -> Unit,
    onBrimPointSelected: (Int?) -> Unit,
    onBrimPointAdded: (BrimPoint) -> Unit,
    onBrimPointMoved: (Int, BrimPoint) -> Unit,
    onBrimPointInvalid: () -> Unit,
    onMultiColorPaintPreview: (String, String, List<FacetPaintTarget>, Int?) -> Unit,
    onConnectedColorFill: (String, String, Int, Int?, Float) -> Unit,
    onMultiColorPaintCommitted: (String, String, MultiColorPaint, OrcaFacetAnnotation) -> Unit,
    emptyPlate: Boolean,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val depthPreviewSupported = remember(context) { supportsDepthTestedPreview(context) }
    var depthPreviewRuntimeAvailable by remember(previewRenderingMode) { mutableStateOf(true) }
    var prepareRendererRuntimeAvailable by remember { mutableStateOf(true) }
    val previewCapabilities = remember(context) { previewDeviceCapabilities(context) }
    val effectivePreviewDetail = remember(previewDetail, previewCapabilities) {
        resolvePreviewDetail(previewDetail, previewCapabilities)
    }
    if (preview != null && shouldUseDepthTestedPreview(
            renderingMode = previewRenderingMode,
            deviceSupported = depthPreviewSupported,
            runtimeAvailable = depthPreviewRuntimeAvailable,
        )
    ) {
        DepthTestedToolpathScene(
            preview = preview,
            bedSizeX = bedSizeX,
            bedSizeY = bedSizeY,
            bedOriginX = bedOriginX,
            bedOriginY = bedOriginY,
            bedPolygon = bedPolygon,
            bedExcludeArea = bedExcludeArea,
            opacity = toolpathOpacity,
            depthContrast = toolpathDepthContrast,
            visibleRoles = visibleToolpathRoles,
            colorMode = previewColorMode,
            filamentColors = filamentColors,
            // Keep the Automatic request intact so the GLES renderer can promote its
            // settled geometry from Performance to Balanced/Detail using measured work.
            detail = previewDetail,
            cameraRequest = cameraRequest,
            onUnavailable = { depthPreviewRuntimeAvailable = false },
            modifier = modifier,
            onPresented = onPresented,
        )
        return
    }
    if (preview != null) {
        LaunchedEffect(preview) {
            androidx.compose.runtime.withFrameNanos { }
            onPresented(preview)
        }
    }
    var yaw by rememberSaveable { mutableFloatStateOf(-45f) }
    var pitch by rememberSaveable { mutableFloatStateOf(55f) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var pan by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.listSaver<Offset, Float>(
        save = { listOf(it.x, it.y) },
        restore = { Offset(it[0], it[1]) },
    )) { mutableStateOf(Offset.Zero) }
    var modelViewport by remember { mutableStateOf(IntSize.Zero) }
    val focusObject = if (focusExtents == null) null else projectObjects.firstOrNull { it.id == selectedObjectId }
    var unfocusedCamera by remember { mutableStateOf<WorkspaceCameraGesture?>(null) }
    var followModel by remember(focusObject?.id, cameraRequest?.id) { mutableStateOf(true) }
    var fitZoom by remember(focusObject?.id, modelViewport, cameraRequest?.id) { mutableStateOf<Float?>(null) }
    var appliedCameraRequest by rememberSaveable { mutableStateOf<Long?>(null) }
    var interactionActive by remember { mutableStateOf(false) }
    var refinedPreview by remember { mutableStateOf(true) }

    LaunchedEffect(cameraRequest?.id) {
        val request = cameraRequest ?: return@LaunchedEffect
        if (appliedCameraRequest == request.id) return@LaunchedEffect
        val pose = cameraPoseForPreset(request.preset)
        yaw = pose.yawDegrees
        pitch = pose.elevationDegrees
        zoom = pose.zoom
        pan = Offset(pose.panX, pose.panY)
        appliedCameraRequest = request.id
    }
    LaunchedEffect(focusObject?.id, focusExtents, modelViewport, yaw, pitch, followModel, appliedCameraRequest) {
        if (focusObject == null || focusExtents == null) {
            unfocusedCamera?.let { saved -> zoom = saved.zoom; pan = saved.pan }
            unfocusedCamera = null
        } else if (followModel) {
            val pose = focusedModelPose(
                focusObject.transform, focusExtents, modelViewport.width.toFloat(), modelViewport.height.toFloat(),
                bedSizeX, bedSizeY, yaw, pitch, fitZoom,
            ) ?: return@LaunchedEffect
            if (unfocusedCamera == null) unfocusedCamera = WorkspaceCameraGesture(pan, zoom)
            if (fitZoom == null) fitZoom = pose.zoom
            zoom = pose.zoom
            pan = Offset(pose.panX, pose.panY)
        }
    }
    val useDepthTestedPrepare = preview == null && projectObjects.isNotEmpty() &&
        depthPreviewSupported && prepareRendererRuntimeAvailable
    val objectIds = projectObjects.map(ProjectObject::id)
    val modelTopology = projectObjects.flatMap { projectObject ->
        projectObject.volumes.map { volume -> (projectObject.id to volume.id) to volume.model }
    }
    var prepareDerivedCacheLifecycle by remember(modelTopology) {
        mutableStateOf(PrepareDerivedCacheLifecycle())
    }
    val modelMeshEdges = remember(modelTopology, useDepthTestedPrepare) {
        if (useDepthTestedPrepare) {
            emptyMap()
        } else {
            projectObjects.flatMap { projectObject ->
                projectObject.volumes.map { volume ->
                    (projectObject.id to volume.id) to
                        buildModelMeshEdges(volume.model.previewTriangles)
                }
            }.toMap()
        }
    }
    val modelPlacementOrientations = projectObjects.map { projectObject ->
        projectObject.id to projectObject.transform.placementOrientation()
    }
    val modelPlacements = remember(modelTopology, modelPlacementOrientations) {
        projectObjects.associate { projectObject ->
            projectObject.id to PrepareObjectPlacement(
                geometry = projectObject.geometry(),
                minimumRotatedZ = projectObject.transform.minimumRotatedZ(projectObject),
            )
        }
    }
    var modelPickingIndices by remember(modelTopology) {
        mutableStateOf<Map<PreparePickingIndexKey, PrepareVolumePickingIndex>>(emptyMap())
    }
    LaunchedEffect(
        modelTopology,
        interactionActive,
        layOnFaceObjectId,
        prepareDerivedCacheLifecycle,
    ) {
        if (
            prepareDerivedCacheLifecycle.suspended || interactionActive ||
            layOnFaceObjectId != null ||
            modelPickingIndices.size == modelTopology.size
        ) {
            return@LaunchedEffect
        }
        delay(PREPARE_PICKING_PREWARM_DELAY_MS)
        val snapshot = projectObjects
        modelPickingIndices = withModelPreparationContext {
            buildPreparePickingIndices(snapshot) { ensureActive() }
        }
    }
    LaunchedEffect(modelTopology, layOnFaceObjectId, prepareDerivedCacheLifecycle) {
        if (prepareDerivedCacheLifecycle.suspended) return@LaunchedEffect
        val selected = projectObjects.firstOrNull { it.id == layOnFaceObjectId }
            ?: return@LaunchedEffect
        val missingIndex = selected.volumes.any { volume ->
            PreparePickingIndexKey(selected.id, volume.id) !in modelPickingIndices
        }
        if (!missingIndex) return@LaunchedEffect
        val selectedIndices = withModelPreparationContext {
            buildPreparePickingIndices(listOf(selected)) { ensureActive() }
        }
        modelPickingIndices = modelPickingIndices + selectedIndices
    }
    var layOnFaceCandidates by remember(layOnFaceObjectId, modelTopology) {
        mutableStateOf<Map<String, List<LayOnFaceCandidate>>>(emptyMap())
    }
    LaunchedEffect(layOnFaceObjectId, modelTopology, prepareDerivedCacheLifecycle) {
        if (prepareDerivedCacheLifecycle.suspended) {
            layOnFaceCandidates = emptyMap()
            return@LaunchedEffect
        }
        val selected = projectObjects.firstOrNull { it.id == layOnFaceObjectId }
        layOnFaceCandidates = if (selected == null) {
            emptyMap()
        } else {
            withModelPreparationContext {
                selected.modelPartVolumes.associate { volume ->
                    volume.id to detectLayOnFaceCandidates(
                        volume.model.previewTriangles,
                        checkCancellation = { ensureActive() },
                    )
                }
            }
        }
    }
    val layOnFaceCandidateFacets = remember(layOnFaceCandidates, modelTopology) {
        projectObjects.firstOrNull { it.id == layOnFaceObjectId }
            ?.modelPartVolumes
            ?.associate { volume ->
                val selectable = BooleanArray(volume.model.previewTriangles.size / 9)
                layOnFaceCandidates[volume.id].orEmpty().forEach { candidate ->
                    candidate.previewTriangleIndices.forEach { triangleIndex ->
                        selectable[triangleIndex] = true
                    }
                }
                volume.id to selectable
            }
            .orEmpty()
    }
    val prepareOverlayTopology = projectObjects.flatMap { projectObject ->
        projectObject.volumes.map { volume ->
            PrepareModelOverlayKey(
                objectId = projectObject.id,
                volumeId = volume.id,
                model = volume.model,
                supportPaint = volume.supportPaint,
                seamPaint = volume.seamPaint,
                multiColorPaint = volume.multiColorPaint,
                orcaFacetAnnotations = volume.orcaFacetAnnotations,
            )
        }
    }
    val prepareMeshIndices = remember(modelTopology) {
        buildMap {
            var meshIndex = 0
            projectObjects.forEach { projectObject ->
                projectObject.volumes.forEach { volume ->
                    put(projectObject.id to volume.id, meshIndex++)
                }
            }
        }
    }
    var prepareOverlays by remember(
        prepareOverlayTopology,
        layOnFaceObjectId,
        layOnFaceCandidateFacets,
        filamentColors,
    ) {
        mutableStateOf<List<PrepareModelOverlayData>>(emptyList())
    }
    LaunchedEffect(
        prepareOverlayTopology,
        layOnFaceObjectId,
        layOnFaceCandidateFacets,
        filamentColors,
        prepareDerivedCacheLifecycle,
    ) {
        if (prepareDerivedCacheLifecycle.suspended) {
            prepareOverlays = emptyList()
            return@LaunchedEffect
        }
        val snapshot = projectObjects
        prepareOverlays = withModelPreparationContext {
            PrepareModelOverlayBuilder.build(
                projectObjects = snapshot,
                layOnFaceObjectId = layOnFaceObjectId,
                layOnFaceCandidateFacets = layOnFaceCandidateFacets,
                filamentColors = filamentColors,
            )
        }
    }
    val prepareOverlaysByMesh = remember(prepareOverlays) {
        prepareOverlays.groupBy(PrepareModelOverlayData::meshIndex)
    }
    var modelScreenBounds by remember(objectIds) { mutableStateOf<Map<String, Rect>>(emptyMap()) }
    var modelScreenTriangles by remember(objectIds) {
        mutableStateOf<Map<String, List<ModelScreenTriangle>>>(emptyMap())
    }
    var brimPointScreenPositions by remember(brimEditObjectId) {
        mutableStateOf<Map<Int, Offset>>(emptyMap())
    }
    var facetBrushCursor by remember(
        supportPaintObjectId,
        seamPaintObjectId,
        multiColorPaintObjectId,
    ) {
        mutableStateOf<Offset?>(null)
    }
    val currentObjects by rememberUpdatedState(projectObjects)
    val currentModelPlacements by rememberUpdatedState(modelPlacements)
    val currentModelPickingIndices by rememberUpdatedState(modelPickingIndices)
    val currentResumePrepareDerivedCaches by rememberUpdatedState<() -> Unit> {
        prepareDerivedCacheLifecycle = prepareDerivedCacheLifecycle.resume()
    }
    val currentSelectionCallback by rememberUpdatedState(onObjectSelected)
    val currentTransformCallback by rememberUpdatedState(onModelTransformPreview)
    val currentTransformCommitCallback by rememberUpdatedState(onModelTransformCommitted)
    val currentLayOnFaceCallback by rememberUpdatedState(onLayOnFace)
    val currentMeasurePointCallback by rememberUpdatedState(onMeasurePoint)
    val currentSupportPaintPreviewCallback by rememberUpdatedState(onSupportPaintPreview)
    val currentSupportPaintCommitCallback by rememberUpdatedState(onSupportPaintCommitted)
    val currentSeamPaintPreviewCallback by rememberUpdatedState(onSeamPaintPreview)
    val currentSeamPaintCommitCallback by rememberUpdatedState(onSeamPaintCommitted)
    val currentBrimPoints by rememberUpdatedState(brimPoints)
    val currentBrimPointSelectionCallback by rememberUpdatedState(onBrimPointSelected)
    val currentBrimPointAddedCallback by rememberUpdatedState(onBrimPointAdded)
    val currentBrimPointMovedCallback by rememberUpdatedState(onBrimPointMoved)
    val currentBrimPointInvalidCallback by rememberUpdatedState(onBrimPointInvalid)
    val currentMultiColorPaintPreviewCallback by rememberUpdatedState(onMultiColorPaintPreview)
    val currentConnectedColorFill by rememberUpdatedState(onConnectedColorFill)
    val currentMultiColorPaintCommitCallback by rememberUpdatedState(onMultiColorPaintCommitted)
    val effectiveBedPolygon = remember(bedPolygon, bedSizeX, bedSizeY) {
        bedPolygon.takeIf { bedPolygonIsValid(it, bedSizeX, bedSizeY) }
            ?: rectangularBedPolygon(bedSizeX, bedSizeY)
    }
    val brimEditFootprint = remember(
        brimEditObjectId,
        modelTopology,
        projectObjects.firstOrNull { it.id == brimEditObjectId }?.transform,
        bedSizeX,
        bedSizeY,
    ) {
        projectObjects.firstOrNull { it.id == brimEditObjectId }
            ?.placedModelFootprint(bedSizeX, bedSizeY)
    }
    val previewPaths = remember(preview) {
        Array(PreviewDepthBands) {
            arrayOfNulls<Path>(ToolpathStyles.size * GcodeLayerPreview.MAX_TOOL_COUNT)
        }
    }
    val previewFrame = preview?.frame
    val surface = preview?.surface?.takeIf { toolpathOpacity >= ToolpathMeshBuilder.EARLY_Z_OPACITY_THRESHOLD }
    var overview by remember(surface, yaw, pitch, visibleToolpathRoles, previewColorMode, filamentColors, toolpathDepthContrast) {
        mutableStateOf<ImageBitmap?>(null)
    }
    if (surface != null && previewFrame != null && !interactionActive && overview == null) {
        LaunchedEffect(surface, yaw, pitch, visibleToolpathRoles, previewColorMode, filamentColors, toolpathDepthContrast) {
            val byTool = previewColorMode == PreviewColorMode.FILAMENT
            val colors = if (byTool) filamentColors else ToolpathStyles.map { it.color.toArgb() }
            overview = withContext(Dispatchers.Default) {
                surface.renderOverview(
                    previewFrame, yaw, pitch, visibleToolpathRoles, colors, byTool, toolpathDepthContrast,
                )
            }
        }
    }
    val movingPreviewPlan = remember(preview, effectivePreviewDetail, visibleToolpathRoles) {
        preview?.buildRenderPlan(
            segmentBudget = compatibilityPreviewSegmentBudget(effectivePreviewDetail, refined = false),
            visibleRoles = visibleToolpathRoles,
        )
    }
    val refinedPreviewPlan = remember(preview, effectivePreviewDetail, visibleToolpathRoles) {
        preview?.buildRenderPlan(
            segmentBudget = compatibilityPreviewSegmentBudget(effectivePreviewDetail, refined = true),
            visibleRoles = visibleToolpathRoles,
        )
    }

    LaunchedEffect(interactionActive) {
        if (interactionActive) {
            refinedPreview = false
        } else {
            delay(650)
            refinedPreview = true
        }
    }

    fun orbitBy(delta: Offset, viewportWidth: Int, viewportHeight: Int) {
        val orbit = workspaceOrbitDelta(
            pointerDelta = delta,
            viewportWidth = viewportWidth.toFloat(),
            viewportHeight = viewportHeight.toFloat(),
        )
        yaw += orbit.x
        pitch = (pitch - orbit.y).coerceIn(18f, 86f)
    }

    fun panAndZoomBy(event: PointerEvent, viewportWidth: Int, viewportHeight: Int) {
        val gesture = anchoredWorkspacePanZoom(
            pan = pan,
            zoom = zoom,
            viewportAnchor = Offset(viewportWidth / 2f, viewportHeight * 0.48f),
            previousCentroid = event.calculateCentroid(useCurrent = false),
            currentCentroid = event.calculateCentroid(useCurrent = true),
            zoomChange = event.calculateZoom(),
            zoomRange = 0.45f..12f,
        )
        followModel = false
        pan = gesture.pan
        zoom = gesture.zoom
    }

    Box(modifier.onSizeChanged { modelViewport = it }) {
        if (useDepthTestedPrepare) {
            DepthTestedPrepareModelScene(
                projectObjects = projectObjects,
                filamentColors = filamentColors,
                placements = modelPlacements,
                selectedObjectId = selectedObjectId,
                bedSizeX = bedSizeX,
                bedSizeY = bedSizeY,
                bedPolygon = effectiveBedPolygon,
                bedExcludeArea = bedExcludeArea,
                yawDegrees = yaw,
                pitchDegrees = pitch,
                zoom = zoom,
                panX = pan.x,
                panY = pan.y,
                interactionActive = interactionActive,
                overlays = prepareOverlays,
                onUnavailable = { prepareRendererRuntimeAvailable = false },
                memoryPressureActive = prepareDerivedCacheLifecycle.suspended,
                onMemoryPressure = {
                    val released = prepareDerivedCacheLifecycle.release()
                    if (released != prepareDerivedCacheLifecycle) {
                        prepareDerivedCacheLifecycle = released
                        modelPickingIndices = emptyMap()
                        layOnFaceCandidates = emptyMap()
                        prepareOverlays = emptyList()
                    }
                },
                onMemoryPressureRecovered = {
                    prepareDerivedCacheLifecycle = prepareDerivedCacheLifecycle.resume()
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        val facetPaintingActive = supportPaintObjectId != null || seamPaintObjectId != null ||
            multiColorPaintObjectId != null
        Canvas(
            Modifier.fillMaxSize().pointerInput(
            objectIds,
            preview,
            objectManipulationEnabled,
            selectedObjectId,
            transformGizmoMode,
            maxPrintHeight,
            layOnFaceObjectId,
            measureObjectId,
            supportPaintObjectId,
            supportPaintState,
            seamPaintObjectId,
            seamPaintState,
            multiColorPaintObjectId,
            multiColorPaintSlot,
            multiColorWholeFacet,
            multiColorConnectedFill,
            multiColorFillAngle,
            brimEditObjectId,
            brimAddMode,
            useDepthTestedPrepare,
        ) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                currentResumePrepareDerivedCaches()
                val brimEditingObject = brimEditObjectId?.let { objectId ->
                    currentObjects.firstOrNull { it.id == objectId }
                }
                val layOnFaceObject = layOnFaceObjectId?.let { objectId ->
                    currentObjects.firstOrNull { it.id == objectId }
                }
                val measuringObject = measureObjectId?.let { objectId ->
                    currentObjects.firstOrNull { it.id == objectId }
                }
                val supportPaintingObject = supportPaintObjectId?.let { objectId ->
                    currentObjects.firstOrNull { it.id == objectId }
                }
                val seamPaintingObject = seamPaintObjectId?.let { objectId ->
                    currentObjects.firstOrNull { it.id == objectId }
                }
                val multiColorPaintingObject = multiColorPaintObjectId?.let { objectId ->
                    currentObjects.firstOrNull { it.id == objectId }
                }
                val paintingObject = supportPaintingObject ?: seamPaintingObject ?:
                    multiColorPaintingObject
                val paintableVolumeIds = paintingObject?.modelPartVolumes
                    ?.mapTo(HashSet()) { it.id }
                    .orEmpty()
                val brushRadiusPx = facetBrushRadiusDp
                    .coerceIn(FACET_BRUSH_MIN_RADIUS_DP, FACET_BRUSH_MAX_RADIUS_DP)
                    .dp.toPx()
                val wholeFacet = multiColorPaintingObject != null && multiColorWholeFacet
                val brushSampleOffsets = if (wholeFacet) listOf(Offset.Zero)
                    else facetBrushSampleOffsets(brushRadiusPx)
                val brushSampleHitRadiusPx = max(
                    3.dp.toPx(),
                    brushRadiusPx * FACET_BRUSH_SAMPLE_HIT_RADIUS_RATIO,
                )
                val paintViewport = PrepareHitTestViewport(
                    widthPx = size.width.toFloat(),
                    heightPx = size.height.toFloat(),
                    bedSizeX = bedSizeX,
                    bedSizeY = bedSizeY,
                    yawDegrees = yaw,
                    pitchDegrees = pitch,
                    zoom = zoom,
                    panX = pan.x,
                    panY = pan.y,
                )
                if (brimEditingObject != null) {
                    val markerTouchRadius = 24.dp.toPx()
                    val touchedIndex = brimPointScreenPositions
                        .mapValues { (_, position) -> (position - down.position).getDistance() }
                        .filterValues { it <= markerTouchRadius }
                        .minByOrNull { it.value }
                        ?.key
                    if (touchedIndex != null) currentBrimPointSelectionCallback(touchedIndex)
                    val draggedRadius = touchedIndex
                        ?.let { currentBrimPoints.points.getOrNull(it)?.radiusMm }

                    fun pointAtScreen(position: Offset, radiusMm: Float): BrimPoint? {
                        val currentSceneScale = min(
                            size.width * 0.64f,
                            size.height * 0.72f,
                        ) / max(bedSizeX, bedSizeY) * zoom
                        if (!currentSceneScale.isFinite() || currentSceneScale <= 0.0001f) return null
                        val currentSceneCenter = Offset(
                            size.width / 2f + pan.x,
                            size.height * 0.48f + pan.y,
                        )
                        val pitchRadians = pitch / 180f * PI.toFloat()
                        val yawRadians = yaw / 180f * PI.toFloat()
                        val sinPitch = sin(pitchRadians)
                        if (abs(sinPitch) <= 0.0001f) return null
                        val rotatedX = (position.x - currentSceneCenter.x) / currentSceneScale
                        val rotatedY = (position.y - currentSceneCenter.y) /
                            (currentSceneScale * sinPitch)
                        val worldX = bedSizeX / 2f +
                            rotatedX * cos(yawRadians) + rotatedY * sin(yawRadians)
                        val worldY = bedSizeY / 2f -
                            rotatedX * sin(yawRadians) + rotatedY * cos(yawRadians)
                        if (!pointInsideBedPolygon(worldX, worldY, effectiveBedPolygon)) return null
                        return brimEditingObject.transform.manualBrimPointAtBed(
                            brimEditingObject,
                            worldX,
                            worldY,
                            bedSizeX,
                            bedSizeY,
                            radiusMm,
                            brimEditFootprint ?: return null,
                        )
                    }

                    var movement = 0f
                    var usedMultiplePointers = false
                    interactionActive = true
                    try {
                        var event: PointerEvent
                        do {
                            event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size == 1) {
                                val change = pressed.first()
                                val delta = change.position - change.previousPosition
                                movement += abs(delta.x) + abs(delta.y)
                                if (touchedIndex != null && draggedRadius != null) {
                                    val candidate = pointAtScreen(change.position, draggedRadius)
                                    if (candidate != null) {
                                        currentBrimPointMovedCallback(touchedIndex, candidate)
                                    } else {
                                        currentBrimPointInvalidCallback()
                                    }
                                } else {
                                    orbitBy(delta, size.width, size.height)
                                }
                            } else if (pressed.size >= 2) {
                                usedMultiplePointers = true
                                panAndZoomBy(event, size.width, size.height)
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        interactionActive = false
                    }
                    if (movement < 12f && !usedMultiplePointers && touchedIndex == null) {
                        if (brimAddMode) {
                            val candidate = pointAtScreen(
                                down.position,
                                BrimPoint.DEFAULT_RADIUS_MM,
                            )
                            if (candidate != null) {
                                currentBrimPointAddedCallback(candidate)
                            } else {
                                currentBrimPointInvalidCallback()
                            }
                        } else {
                            currentBrimPointSelectionCallback(null)
                        }
                    }
                    return@awaitEachGesture
                }
                if (layOnFaceObject != null || measuringObject != null) {
                    var movement = 0f
                    var usedMultiplePointers = false
                    interactionActive = true
                    try {
                        var event: PointerEvent
                        do {
                            event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size == 1) {
                                val change = pressed.first()
                                val delta = change.position - change.previousPosition
                                movement += abs(delta.x) + abs(delta.y)
                                orbitBy(delta, size.width, size.height)
                            } else if (pressed.size >= 2) {
                                usedMultiplePointers = true
                                panAndZoomBy(event, size.width, size.height)
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        interactionActive = false
                    }
                    if (movement < 12f && !usedMultiplePointers) {
                        val activeObject = layOnFaceObject ?: checkNotNull(measuringObject)
                        val hit = if (useDepthTestedPrepare) {
                            currentModelPlacements[activeObject.id]?.let { placement ->
                                val hitTestViewport = PrepareHitTestViewport(
                                    widthPx = size.width.toFloat(),
                                    heightPx = size.height.toFloat(),
                                    bedSizeX = bedSizeX,
                                    bedSizeY = bedSizeY,
                                    yawDegrees = yaw,
                                    pitchDegrees = pitch,
                                    zoom = zoom,
                                    panX = pan.x,
                                    panY = pan.y,
                                )
                                if (layOnFaceObject != null) {
                                    findLayOnFaceFacetAtScreen(
                                        projectObject = activeObject,
                                        placement = placement,
                                        viewport = hitTestViewport,
                                        screenX = down.position.x,
                                        screenY = down.position.y,
                                        touchRadiusPx = 18.dp.toPx(),
                                        pickingIndices = currentModelPickingIndices,
                                    )
                                } else {
                                    findPrepareFacetAtScreen(
                                        projectObject = activeObject,
                                        placement = placement,
                                        viewport = hitTestViewport,
                                        screenX = down.position.x,
                                        screenY = down.position.y,
                                        touchRadiusPx = 18.dp.toPx(),
                                        pickingIndices = currentModelPickingIndices,
                                    )
                                }
                            }
                        } else {
                            closestModelTriangle(
                                modelScreenTriangles[activeObject.id].orEmpty(),
                                down.position,
                                18.dp.toPx(),
                            )
                        }
                        if (hit != null) {
                            val activeVolume = activeObject.volumes.firstOrNull {
                                it.id == hit.volumeId
                            }
                            if (activeVolume == null) return@awaitEachGesture
                            val model = activeVolume.model
                            val start = hit.previewTriangleIndex * 9
                            if (start >= 0 && start + 9 <= model.previewTriangles.size) {
                                if (layOnFaceObject != null) {
                                    currentLayOnFaceCallback(
                                        layOnFaceObject.id,
                                        model.previewTriangles.copyOfRange(start, start + 9),
                                    )
                                } else {
                                    val transform = activeObject.transform
                                    val placement = checkNotNull(
                                        currentModelPlacements[activeObject.id],
                                    )
                                    val geometry = placement.geometry
                                    val minimumRotatedZ = placement.minimumRotatedZ
                                    val worldA = transform.placeVertex(
                                        model.previewTriangles[start],
                                        model.previewTriangles[start + 1],
                                        model.previewTriangles[start + 2],
                                        geometry,
                                        bedSizeX,
                                        bedSizeY,
                                        minimumRotatedZ,
                                    )
                                    val worldB = transform.placeVertex(
                                        model.previewTriangles[start + 3],
                                        model.previewTriangles[start + 4],
                                        model.previewTriangles[start + 5],
                                        geometry,
                                        bedSizeX,
                                        bedSizeY,
                                        minimumRotatedZ,
                                    )
                                    val worldC = transform.placeVertex(
                                        model.previewTriangles[start + 6],
                                        model.previewTriangles[start + 7],
                                        model.previewTriangles[start + 8],
                                        geometry,
                                        bedSizeX,
                                        bedSizeY,
                                        minimumRotatedZ,
                                    )
                                    modelSurfacePoint(hit, down.position, worldA, worldB, worldC)
                                        ?.let(currentMeasurePointCallback)
                                }
                            }
                        }
                    }
                    return@awaitEachGesture
                }
                if (multiColorPaintingObject != null && multiColorConnectedFill) {
                    var movement = 0f
                    var multiplePointers = false
                    interactionActive = true
                    try {
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                multiplePointers = true
                                panAndZoomBy(event, size.width, size.height)
                            } else if (pressed.size == 1) {
                                val delta = pressed.first().position - pressed.first().previousPosition
                                movement += delta.getDistance()
                                orbitBy(delta, size.width, size.height)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        interactionActive = false
                    }
                    if (!multiplePointers && movement < 12f) {
                        val placement = currentModelPlacements[multiColorPaintingObject.id]
                        val hit = placement?.let {
                            findPrepareFacetsAtScreenSamples(
                                projectObject = multiColorPaintingObject,
                                placement = it,
                                viewport = paintViewport,
                                centerX = down.position.x,
                                centerY = down.position.y,
                                samplePositions = listOf(down.position),
                                touchRadiusPx = 3.dp.toPx(),
                                selectableVolumeIds = paintableVolumeIds,
                                pickingIndices = currentModelPickingIndices,
                            ).firstOrNull()
                        }
                        if (hit != null) currentConnectedColorFill(
                            multiColorPaintingObject.id, hit.triangle.volumeId,
                            hit.triangle.sourceFacetIndex, multiColorPaintSlot, multiColorFillAngle,
                        )
                    }
                    return@awaitEachGesture
                }
                val selectedManipulationObject = if (
                    objectManipulationEnabled && paintingObject == null
                ) {
                    selectedObjectId?.let { selectedId ->
                        currentObjects.firstOrNull { it.id == selectedId }
                    }
                } else {
                    null
                }
                val gizmoLayoutAtDown = selectedManipulationObject?.let { projectObject ->
                    currentModelPlacements[projectObject.id]?.let { placement ->
                        transformGizmoLayoutForObject(
                            projectObject = projectObject,
                            minimumRotatedZ = placement.minimumRotatedZ,
                            mode = transformGizmoMode,
                            viewportWidthPx = size.width.toFloat(),
                            viewportHeightPx = size.height.toFloat(),
                            bedSizeX = bedSizeX,
                            bedSizeY = bedSizeY,
                            yawDegrees = yaw,
                            pitchDegrees = pitch,
                            zoom = zoom,
                            pan = pan,
                            handleLengthPx = 74.dp.toPx(),
                            centerClearancePx = 15.dp.toPx(),
                        )
                    }
                }
                val grabbedGizmoAxis = gizmoLayoutAtDown?.let { layout ->
                    hitTestTransformGizmo(layout, down.position, 22.dp.toPx())
                }
                val grabbedGizmoHandle = gizmoLayoutAtDown?.handles?.firstOrNull {
                    it.axis == grabbedGizmoAxis
                }
                val hitObjectId = if (grabbedGizmoAxis != null) {
                    selectedManipulationObject.id
                } else if (objectManipulationEnabled && paintingObject == null) {
                    val touchRadius = 14.dp.toPx()
                    val candidates = modelScreenBounds.filterValues { bounds ->
                        bounds.inflate(touchRadius).contains(down.position)
                    }.keys
                    if (useDepthTestedPrepare && candidates.isNotEmpty()) {
                        findPrepareObjectAtScreen(
                            projectObjects = currentObjects.filter { it.id in candidates },
                            placements = currentModelPlacements,
                            viewport = PrepareHitTestViewport(
                                widthPx = size.width.toFloat(),
                                heightPx = size.height.toFloat(),
                                bedSizeX = bedSizeX,
                                bedSizeY = bedSizeY,
                                yawDegrees = yaw,
                                pitchDegrees = pitch,
                                zoom = zoom,
                                panX = pan.x,
                                panY = pan.y,
                            ),
                            screenX = down.position.x,
                            screenY = down.position.y,
                            touchRadiusPx = touchRadius,
                            pickingIndices = currentModelPickingIndices,
                        )
                    } else {
                        modelScreenBounds.entries.toList().asReversed().firstOrNull { (_, bounds) ->
                            bounds.inflate(touchRadius).contains(down.position)
                        }?.key
                    }
                } else {
                    null
                }
                val dragStartTransform = currentObjects
                    .firstOrNull { it.id == hitObjectId }
                    ?.transform
                var paintedVolumeId: String? = null
                var supportPaintStart: SupportPaint? = null
                var supportAnnotationStart: OrcaFacetAnnotation? = null
                var seamPaintStart: SeamPaint? = null
                var seamAnnotationStart: OrcaFacetAnnotation? = null
                var multiColorPaintStart: MultiColorPaint? = null
                var multiColorAnnotationStart: OrcaFacetAnnotation? = null
                val paintedTargets = HashSet<FacetPaintTarget>()
                fun targetForHit(
                    hit: ModelScreenTriangle,
                    position: Offset,
                ): FacetPaintTarget? {
                    val activePaintingObject = paintingObject ?: return null
                    if (paintedVolumeId == null) {
                        val volume = activePaintingObject.volumes.firstOrNull {
                            it.id == hit.volumeId
                        } ?: return null
                        if (!volume.role.acceptsFacetPaint) return null
                        paintedVolumeId = volume.id
                        supportPaintStart = volume.supportPaint.takeIf { supportPaintingObject != null }
                        supportAnnotationStart = volume.orcaFacetAnnotations.support.takeIf {
                            supportPaintingObject != null
                        }
                        seamPaintStart = volume.seamPaint.takeIf { seamPaintingObject != null }
                        seamAnnotationStart = volume.orcaFacetAnnotations.seam.takeIf {
                            seamPaintingObject != null
                        }
                        multiColorPaintStart = volume.multiColorPaint.takeIf {
                            multiColorPaintingObject != null
                        }
                        multiColorAnnotationStart = volume.orcaFacetAnnotations.multiColor.takeIf {
                            multiColorPaintingObject != null
                        }
                    }
                    if (paintedVolumeId != hit.volumeId) return null
                    val target = if (wholeFacet) {
                        FacetPaintTarget(hit.sourceFacetIndex, 1f, 0f, 0f, subdivisionDepth = 0)
                    } else facetPaintTarget(hit, position, brushRadiusPx)
                    return target.takeIf(paintedTargets::add)
                }
                fun paintFootprintsAt(centers: List<Offset>) {
                    val activePaintingObject = paintingObject ?: return
                    val objectId = activePaintingObject.id
                    val newTargets = ArrayList<FacetPaintTarget>(
                        min(
                            centers.size * brushSampleOffsets.size,
                            MAX_FACET_PAINT_BATCH_TARGETS,
                        ),
                    )
                    centers.forEach { center ->
                        val samplePositions = buildList(brushSampleOffsets.size) {
                            brushSampleOffsets.forEach { offset -> add(center + offset) }
                        }
                        val hits = if (useDepthTestedPrepare) {
                            currentModelPlacements[objectId]?.let { placement ->
                                findPrepareFacetsAtScreenSamples(
                                    projectObject = activePaintingObject,
                                    placement = placement,
                                    viewport = paintViewport,
                                    centerX = center.x,
                                    centerY = center.y,
                                    samplePositions = samplePositions,
                                    touchRadiusPx = brushSampleHitRadiusPx,
                                    selectableVolumeIds = paintableVolumeIds,
                                    pickingIndices = currentModelPickingIndices,
                                )
                            }.orEmpty()
                        } else {
                            closestModelTrianglesAtPoints(
                                triangles = modelScreenTriangles[objectId].orEmpty(),
                                points = samplePositions,
                                touchRadius = brushSampleHitRadiusPx,
                                selectableVolumeIds = paintableVolumeIds,
                            )
                        }
                        hits.mapNotNullTo(newTargets) { hit ->
                            targetForHit(hit.triangle, hit.position)
                        }
                    }
                    val volumeId = paintedVolumeId ?: return
                    if (newTargets.isEmpty()) return
                    if (supportPaintingObject != null) {
                        currentSupportPaintPreviewCallback(
                            objectId,
                            volumeId,
                            newTargets,
                            supportPaintState,
                        )
                    } else if (seamPaintingObject != null) {
                        currentSeamPaintPreviewCallback(
                            objectId,
                            volumeId,
                            newTargets,
                            seamPaintState,
                        )
                    } else if (multiColorPaintingObject != null) {
                        currentMultiColorPaintPreviewCallback(
                            objectId,
                            volumeId,
                            newTargets,
                            multiColorPaintSlot,
                        )
                    }
                }
                if (hitObjectId != null) currentSelectionCallback(hitObjectId)
                if (paintingObject != null) {
                    facetBrushCursor = down.position
                    paintFootprintsAt(listOf(down.position))
                }
                var previousPaintCenter = down.position.takeIf { paintingObject != null }
                var movement = 0f
                var gizmoTransformChanged = false
                interactionActive = true
                try {
                    var event: PointerEvent
                    do {
                        event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        when {
                            pressed.size == 1 -> {
                                val change = pressed.first()
                                val delta = change.position - change.previousPosition
                                movement += abs(delta.x) + abs(delta.y)
                                if (paintingObject != null) {
                                    facetBrushCursor = change.position
                                    val previous = previousPaintCenter
                                    val centers = if (previous == null) {
                                        listOf(change.position)
                                    } else {
                                        facetBrushStrokeCenters(
                                            previous,
                                            change.position,
                                            brushRadiusPx,
                                        )
                                    }
                                    paintFootprintsAt(centers)
                                    previousPaintCenter = change.position
                                } else if (
                                    hitObjectId != null && grabbedGizmoAxis != null &&
                                    grabbedGizmoHandle != null && dragStartTransform != null
                                ) {
                                    val dragMillimeters = transformGizmoDragMillimeters(
                                        grabbedGizmoHandle,
                                        change.position - down.position,
                                    )
                                    val nextTransform = if (
                                        transformGizmoMode == TransformGizmoMode.SCALE
                                    ) {
                                        val geometry = selectedManipulationObject.geometry()
                                        val sourceDimension = when (grabbedGizmoAxis) {
                                            TransformGizmoAxis.X -> geometry.maxX - geometry.minX
                                            TransformGizmoAxis.Y -> geometry.maxY - geometry.minY
                                            TransformGizmoAxis.Z -> geometry.maxZ - geometry.minZ
                                        }
                                        scaleTransformFromGizmo(
                                            start = dragStartTransform,
                                            axis = grabbedGizmoAxis,
                                            dragMillimeters = dragMillimeters,
                                            sourceDimensionMm = sourceDimension,
                                        )
                                    } else {
                                        moveTransformFromGizmo(
                                            start = dragStartTransform,
                                            axis = grabbedGizmoAxis,
                                            dragMillimeters = dragMillimeters,
                                            bedSizeX = bedSizeX,
                                            bedSizeY = bedSizeY,
                                            bedPolygon = effectiveBedPolygon,
                                            maxPrintHeight = maxPrintHeight,
                                        )
                                    }
                                    if (nextTransform != dragStartTransform) {
                                        gizmoTransformChanged = true
                                        currentTransformCallback(nextTransform)
                                    }
                                } else if (hitObjectId != null) {
                                    val currentSceneScale = min(
                                        size.width * 0.64f,
                                        size.height * 0.72f,
                                    ) / max(bedSizeX, bedSizeY) * zoom
                                    val pitchRadians = pitch / 180f * PI.toFloat()
                                    val yawRadians = yaw / 180f * PI.toFloat()
                                    val projectedX = delta.x / currentSceneScale.coerceAtLeast(0.001f)
                                    val projectedY = delta.y /
                                        (currentSceneScale * sin(pitchRadians)).coerceAtLeast(0.001f)
                                    val bedDeltaX = projectedX * cos(yawRadians) + projectedY * sin(yawRadians)
                                    val bedDeltaY = -projectedX * sin(yawRadians) + projectedY * cos(yawRadians)
                                    val transform = currentObjects
                                        .firstOrNull { it.id == hitObjectId }
                                        ?.transform
                                        ?: dragStartTransform
                                        ?: ModelTransform()
                                    val coerced = coercePointToBedPolygon(
                                        bedSizeX / 2f + transform.offsetXmm + bedDeltaX,
                                        bedSizeY / 2f + transform.offsetYmm + bedDeltaY,
                                        effectiveBedPolygon,
                                    )
                                    currentTransformCallback(
                                        transform.copy(
                                            offsetXmm = coerced.first - bedSizeX / 2f,
                                            offsetYmm = coerced.second - bedSizeY / 2f,
                                        ),
                                    )
                                } else {
                                    orbitBy(delta, size.width, size.height)
                                }
                            }

                            pressed.size >= 2 -> {
                                facetBrushCursor = null
                                previousPaintCenter = null
                                panAndZoomBy(event, size.width, size.height)
                            }
                        }
                        event.changes.forEach { change ->
                            if (change.positionChanged()) change.consume()
                        }
                    } while (event.changes.any { it.pressed })
                } finally {
                    interactionActive = false
                    facetBrushCursor = null
                    if (
                        supportPaintingObject != null && supportPaintStart != null &&
                        supportAnnotationStart != null && paintedTargets.isNotEmpty() &&
                        paintedVolumeId != null
                    ) {
                        currentSupportPaintCommitCallback(
                            supportPaintingObject.id,
                            checkNotNull(paintedVolumeId),
                            checkNotNull(supportPaintStart),
                            checkNotNull(supportAnnotationStart),
                        )
                    } else if (
                        seamPaintingObject != null && seamPaintStart != null &&
                        seamAnnotationStart != null && paintedTargets.isNotEmpty() &&
                        paintedVolumeId != null
                    ) {
                        currentSeamPaintCommitCallback(
                            seamPaintingObject.id,
                            checkNotNull(paintedVolumeId),
                            checkNotNull(seamPaintStart),
                            checkNotNull(seamAnnotationStart),
                        )
                    } else if (
                        multiColorPaintingObject != null && multiColorPaintStart != null &&
                        multiColorAnnotationStart != null && paintedTargets.isNotEmpty() &&
                        paintedVolumeId != null
                    ) {
                        currentMultiColorPaintCommitCallback(
                            multiColorPaintingObject.id,
                            checkNotNull(paintedVolumeId),
                            checkNotNull(multiColorPaintStart),
                            checkNotNull(multiColorAnnotationStart),
                        )
                    } else if (
                        hitObjectId != null && dragStartTransform != null &&
                        (movement >= 1f || gizmoTransformChanged)
                    ) {
                        currentTransformCommitCallback(dragStartTransform)
                    } else if (hitObjectId == null && paintingObject == null && movement < 12f) {
                        currentSelectionCallback(null)
                    }
                }
            }
            },
        ) {
        val yawRadians = yaw / 180f * PI.toFloat()
        val pitchRadians = pitch / 180f * PI.toFloat()
        val sceneScale = if (previewFrame != null) {
            min(size.width * 0.86f, size.height * 0.54f) / previewFrame.span * zoom
        } else {
            min(size.width * 0.64f, size.height * 0.72f) / max(bedSizeX, bedSizeY) * zoom
        }
        val sceneCenter = Offset(size.width / 2f + pan.x, size.height * (if (previewFrame != null) 0.45f else 0.48f) + pan.y)
        val focusX = previewFrame?.x?.minus(bedOriginX) ?: (bedSizeX / 2f)
        val focusY = previewFrame?.y?.minus(bedOriginY) ?: (bedSizeY / 2f)
        val focusZ = previewFrame?.z ?: 0f

        fun project(x: Float, y: Float, z: Float = 0f): Offset {
            val dx = x - focusX
            val dy = y - focusY
            val rotatedX = dx * cos(yawRadians) - dy * sin(yawRadians)
            val rotatedY = dx * sin(yawRadians) + dy * cos(yawRadians)
            val screenY = rotatedY * sin(pitchRadians) - (z - focusZ) * cos(pitchRadians)
            return Offset(
                x = sceneCenter.x + rotatedX * sceneScale,
                y = sceneCenter.y + screenY * sceneScale,
            )
        }

        fun cameraDepth(x: Float, y: Float, z: Float): Float {
            val dx = x - bedSizeX / 2f
            val dy = y - bedSizeY / 2f
            val rotatedY = dx * sin(yawRadians) + dy * cos(yawRadians)
            return rotatedY * cos(pitchRadians) + z * sin(pitchRadians)
        }

        fun drawFacetBrushCursor() {
            val center = facetBrushCursor ?: return
            val radius = facetBrushRadiusDp
                .coerceIn(FACET_BRUSH_MIN_RADIUS_DP, FACET_BRUSH_MAX_RADIUS_DP)
                .dp.toPx()
            drawCircle(
                color = Color.Black.copy(alpha = 0.28f),
                radius = radius,
                center = center,
                style = Stroke(3.dp.toPx()),
            )
            drawCircle(
                color = WorkspaceAccent.copy(alpha = 0.96f),
                radius = radius,
                center = center,
                style = Stroke(1.5.dp.toPx()),
            )
        }

        fun drawSelectedTransformGizmo() {
            if (!objectManipulationEnabled || preview != null) return
            val selected = projectObjects.firstOrNull { it.id == selectedObjectId } ?: return
            val placement = modelPlacements[selected.id] ?: return
            val layout = transformGizmoLayoutForObject(
                projectObject = selected,
                minimumRotatedZ = placement.minimumRotatedZ,
                mode = transformGizmoMode,
                viewportWidthPx = size.width,
                viewportHeightPx = size.height,
                bedSizeX = bedSizeX,
                bedSizeY = bedSizeY,
                yawDegrees = yaw,
                pitchDegrees = pitch,
                zoom = zoom,
                pan = pan,
                handleLengthPx = 74.dp.toPx(),
                centerClearancePx = 15.dp.toPx(),
            )
            layout.handles.forEach { handle ->
                val color = when (handle.axis) {
                    TransformGizmoAxis.X -> Color(0xFFF54553)
                    TransformGizmoAxis.Y -> Color(0xFF0AC57A)
                    TransformGizmoAxis.Z -> Color(0xFF087AFF)
                }
                drawLine(
                    color = Color.White.copy(alpha = 0.9f),
                    start = handle.start,
                    end = handle.end,
                    strokeWidth = 5.dp.toPx(),
                )
                drawLine(
                    color = color,
                    start = handle.start,
                    end = handle.end,
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawCircle(
                    color = Color.White,
                    radius = 10.dp.toPx(),
                    center = handle.end,
                )
                if (transformGizmoMode == TransformGizmoMode.MOVE) {
                    drawCircle(color = color, radius = 6.5.dp.toPx(), center = handle.end)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.82f),
                        radius = 2.dp.toPx(),
                        center = handle.end,
                    )
                } else {
                    val half = 6.5.dp.toPx()
                    drawRect(
                        color = color,
                        topLeft = handle.end - Offset(half, half),
                        size = androidx.compose.ui.geometry.Size(half * 2f, half * 2f),
                    )
                }
            }
            drawCircle(
                color = Color.White,
                radius = 9.dp.toPx(),
                center = layout.anchor,
            )
            drawCircle(color = WorkspaceAccent, radius = 5.5.dp.toPx(), center = layout.anchor)
        }

        if (useDepthTestedPrepare) {
            val nextBounds = mutableMapOf<String, Rect>()
            projectObjects.forEach { projectObject ->
                val placement = checkNotNull(modelPlacements[projectObject.id])
                val geometry = placement.geometry
                val minimumRotatedZ = placement.minimumRotatedZ
                var left = Float.POSITIVE_INFINITY
                var top = Float.POSITIVE_INFINITY
                var right = Float.NEGATIVE_INFINITY
                var bottom = Float.NEGATIVE_INFINITY
                floatArrayOf(geometry.minX, geometry.maxX).forEach { x ->
                    floatArrayOf(geometry.minY, geometry.maxY).forEach { y ->
                        floatArrayOf(geometry.minZ, geometry.maxZ).forEach { z ->
                            val world = projectObject.transform.placeVertex(
                                x, y, z, geometry, bedSizeX, bedSizeY, minimumRotatedZ,
                            )
                            val point = project(world[0], world[1], world[2])
                            left = min(left, point.x)
                            top = min(top, point.y)
                            right = max(right, point.x)
                            bottom = max(bottom, point.y)
                        }
                    }
                }
                if (left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite()) {
                    val bounds = Rect(left, top, right, bottom)
                    nextBounds[projectObject.id] = bounds
                    if (projectObject.id == selectedObjectId) {
                        val color = WorkspaceAccent.copy(alpha = 0.82f)
                        val width = 1.5.dp.toPx()
                        drawLine(color, bounds.topLeft, bounds.topRight, width)
                        drawLine(color, bounds.topRight, bounds.bottomRight, width)
                        drawLine(color, bounds.bottomRight, bounds.bottomLeft, width)
                        drawLine(color, bounds.bottomLeft, bounds.topLeft, width)
                    }
                }
            }
            if (modelScreenBounds != nextBounds) modelScreenBounds = nextBounds
            if (modelScreenTriangles.isNotEmpty()) modelScreenTriangles = emptyMap()
            if (brimPointScreenPositions.isNotEmpty()) brimPointScreenPositions = emptyMap()
            if (brimEditObjectId != null) {
                projectObjects.firstOrNull { it.id == brimEditObjectId }?.let { projectObject ->
                    val nextBrimPositions = mutableMapOf<Int, Offset>()
                    brimPoints.points.forEachIndexed { index, brimPoint ->
                        val world = projectObject.transform.placeBrimPoint(
                            brimPoint,
                            projectObject,
                            bedSizeX,
                            bedSizeY,
                        )
                        val center = project(world[0], world[1], world[2])
                        nextBrimPositions[index] = center
                        val selected = index == selectedBrimPointIndex
                        val radius = max(7.dp.toPx(), brimPoint.radiusMm * sceneScale)
                        drawCircle(
                            color = WorkspaceAccent.copy(alpha = if (selected) 0.28f else 0.16f),
                            radius = radius,
                            center = center,
                        )
                        drawCircle(
                            color = if (selected) WorkspaceAccent else DuckyPalette.text,
                            radius = radius,
                            center = center,
                            style = Stroke(if (selected) 2.dp.toPx() else 1.dp.toPx()),
                        )
                        drawCircle(Color.Black.copy(alpha = 0.9f), 6.dp.toPx(), center)
                        drawCircle(
                            if (world[2] <= 0.05f) WorkspaceAccent else Color(0xFFFF6B6B),
                            3.5.dp.toPx(),
                            center,
                        )
                    }
                    if (brimPointScreenPositions != nextBrimPositions) {
                        brimPointScreenPositions = nextBrimPositions
                    }
                }
            }
            if (measureObjectId != null && measurementPoints.isNotEmpty()) {
                val projectedPoints = measurementPoints.take(2).map { point ->
                    project(point.x, point.y, point.z)
                }
                if (projectedPoints.size == 2) {
                    drawLine(
                        color = Color.Black.copy(alpha = 0.86f),
                        start = projectedPoints[0],
                        end = projectedPoints[1],
                        strokeWidth = 4.5.dp.toPx(),
                    )
                    drawLine(
                        color = WorkspaceAccent,
                        start = projectedPoints[0],
                        end = projectedPoints[1],
                        strokeWidth = 2.dp.toPx(),
                    )
                }
                projectedPoints.forEachIndexed { index, point ->
                    drawCircle(Color.Black.copy(alpha = 0.88f), 7.dp.toPx(), point)
                    drawCircle(
                        if (index == 0) WorkspaceAccent else DuckyPalette.text,
                        4.dp.toPx(),
                        point,
                    )
                }
            }
            drawSelectedTransformGizmo()
            drawFacetBrushCursor()
            return@Canvas
        }

        val bed = Path().apply {
            val first = project(effectiveBedPolygon[0], effectiveBedPolygon[1])
            moveTo(first.x, first.y)
            for (index in 2 until effectiveBedPolygon.size step 2) {
                val point = project(effectiveBedPolygon[index], effectiveBedPolygon[index + 1])
                lineTo(point.x, point.y)
            }
            close()
        }
        if (emptyPlate) {
            val bounds = bed.getBounds()
            for (step in 1..10) {
                translate(top = (step + 4).dp.toPx()) {
                    drawPath(bed, Color(0x032868B2), style = Stroke((step * 2).dp.toPx()))
                }
            }
            translate(top = 4.dp.toPx()) {
                drawPath(bed, Color(0x315394D6))
                drawPath(bed, Color(0x5684ABDC), style = Stroke(1.dp.toPx()))
            }
            drawPath(
                bed,
                Brush.linearGradient(
                    listOf(Color(0xE6FFFFFF), Color(0xA6E9F6FF), Color(0xC6B5D8FF)),
                    bounds.topLeft, bounds.bottomRight,
                ),
            )
        } else {
            drawPath(bed, DuckyPalette.bed)
        }
        val gridColor = if (emptyPlate) Color(0x385C95CC) else DuckyPalette.grid

        val gridStep = if (max(bedSizeX, bedSizeY) <= 230f) 20f else 30f
        var gridX = 0f
        while (gridX <= bedSizeX) {
            verticalBedSegments(gridX, effectiveBedPolygon).forEach { (start, end) ->
                drawLine(
                    gridColor,
                    project(gridX, start),
                    project(gridX, end),
                    0.65.dp.toPx(),
                )
            }
            gridX += gridStep
        }
        var gridY = 0f
        while (gridY <= bedSizeY) {
            horizontalBedSegments(gridY, effectiveBedPolygon).forEach { (start, end) ->
                drawLine(
                    gridColor,
                    project(start, gridY),
                    project(end, gridY),
                    0.65.dp.toPx(),
                )
            }
            gridY += gridStep
        }
        drawPath(
            bed,
            color = if (emptyPlate) Color.White else DuckyPalette.rim,
            style = Stroke(1.dp.toPx()),
        )
        if (bedExcludeAreaIsValid(bedExcludeArea, bedSizeX, bedSizeY) && bedExcludeArea.size >= 6) {
            val excluded = Path().apply {
                val first = project(bedExcludeArea[0], bedExcludeArea[1])
                moveTo(first.x, first.y)
                for (index in 2 until bedExcludeArea.size step 2) {
                    val point = project(bedExcludeArea[index], bedExcludeArea[index + 1])
                    lineTo(point.x, point.y)
                }
                close()
            }
            drawPath(
                excluded,
                color = Color(0xFFF24038).copy(alpha = 0.95f),
                style = Stroke(3.dp.toPx()),
            )
        }

        if (preview != null) {
            previewPaths.forEach { bandPaths -> bandPaths.forEach { it?.reset() } }
            val renderPlan = if (interactionActive || !refinedPreview) {
                movingPreviewPlan
            } else {
                refinedPreviewPlan
            }
            val zSpan = (preview.maxZMm - preview.minZMm).coerceAtLeast(0.001f)
            renderPlan?.segmentOffsets?.forEachIndexed { selectedIndex, segmentIndex ->
                val role = preview.segments[segmentIndex + 5].roundToInt()
                    .coerceIn(0, ToolpathStyles.lastIndex)
                val tool = preview.segments[segmentIndex + GcodeLayerPreview.TOOL_OFFSET]
                    .roundToInt()
                    .coerceIn(0, GcodeLayerPreview.MAX_TOOL_COUNT - 1)
                if (role !in visibleToolpathRoles) return@forEachIndexed
                val startX = preview.segments[segmentIndex] - bedOriginX
                val startY = preview.segments[segmentIndex + 1] - bedOriginY
                val z = preview.segments[segmentIndex + 4]
                val normalizedHeight = ((z - preview.minZMm) / zSpan).coerceIn(0f, 1f)
                val depthBand = (normalizedHeight * (PreviewDepthBands - 1))
                    .roundToInt()
                    .coerceIn(0, PreviewDepthBands - 1)
                val bucket = role * GcodeLayerPreview.MAX_TOOL_COUNT + tool
                val rolePath = previewPaths[depthBand][bucket] ?: Path().also {
                    previewPaths[depthBand][bucket] = it
                }
                val end = project(
                    preview.segments[segmentIndex + 2] - bedOriginX,
                    preview.segments[segmentIndex + 3] - bedOriginY,
                    z,
                )
                if (renderPlan.connectsToPrevious[selectedIndex]) {
                    rolePath.lineTo(end.x, end.y)
                } else {
                    val start = project(startX, startY, z)
                    rolePath.moveTo(start.x, start.y)
                    rolePath.lineTo(end.x, end.y)
                }
            }
            previewPaths.forEachIndexed { depthBand, bandPaths ->
                val normalizedHeight = depthBand.toFloat() / (PreviewDepthBands - 1)
                ToolpathDrawOrder.forEach { role ->
                    val style = ToolpathStyles[role]
                    repeat(GcodeLayerPreview.MAX_TOOL_COUNT) { tool ->
                        val bucket = role * GcodeLayerPreview.MAX_TOOL_COUNT + tool
                        val path = bandPaths[bucket] ?: return@repeat
                        val baseColor = if (previewColorMode == PreviewColorMode.FILAMENT) {
                            filamentSlotColor(tool, filamentColors)
                        } else {
                            style.color
                        }
                        val coreWidth = style.widthDp.dp.toPx()
                        val shadeAmount = toolpathDepthContrast * (1f - normalizedHeight) * 0.72f
                        val highlightAmount = toolpathDepthContrast * normalizedHeight * 0.08f
                        val shadedColor = lerp(baseColor, Color(0xFF10120F), shadeAmount)
                        val visibleColor = lerp(shadedColor, Color.White, highlightAmount)
                        val heightAlpha =
                            1f - toolpathDepthContrast * (1f - normalizedHeight) * 0.36f
                        drawPath(
                            path = path,
                            color = Color.Black.copy(alpha = toolpathOpacity * 0.82f),
                            style = Stroke(width = coreWidth + 0.5.dp.toPx()),
                        )
                        drawPath(
                            path = path,
                            color = visibleColor.copy(alpha = toolpathOpacity * heightAlpha),
                            style = Stroke(width = coreWidth),
                        )
                    }
                }
            }
            if (previewFrame != null && zoom <= 2.1f) {
                overview?.let { bitmap ->
                    val side = (previewFrame.span * sceneScale).roundToInt().coerceAtLeast(1)
                    drawImage(
                        bitmap,
                        dstOffset = IntOffset(sceneCenter.x.roundToInt() - side / 2, sceneCenter.y.roundToInt() - side / 2),
                        dstSize = IntSize(side, side),
                        alpha = toolpathOpacity,
                    )
                }
            }
        } else if (projectObjects.isNotEmpty()) {
            val nextBounds = mutableMapOf<String, Rect>()
            val nextScreenTriangles = mutableMapOf<String, List<ModelScreenTriangle>>()
            val nextBrimPositions = mutableMapOf<Int, Offset>()
            projectObjects.forEach { projectObject ->
                val modelTransform = projectObject.transform
                val objectSelected = projectObject.id == selectedObjectId
                val placement = checkNotNull(modelPlacements[projectObject.id])
                val objectGeometry = placement.geometry
                val minimumRotatedZ = placement.minimumRotatedZ
                val objectOverlayPaths = ArrayList<Pair<PrepareModelOverlayData, Path>>()
                val screenTriangles = ArrayList<ModelScreenTriangle>(
                    projectObject.volumes.sumOf { it.model.previewTriangleIndices.size },
                )
                val screenTrianglesByVolume = mutableMapOf<String, List<ModelScreenTriangle>>()
                var minimumScreenX = Float.POSITIVE_INFINITY
                var minimumScreenY = Float.POSITIVE_INFINITY
                var maximumScreenX = Float.NEGATIVE_INFINITY
                var maximumScreenY = Float.NEGATIVE_INFINITY
                var minimumModelDepth = Float.POSITIVE_INFINITY
                var maximumModelDepth = Float.NEGATIVE_INFINITY
                projectObject.volumes.forEach { volume ->
                    val model = volume.model
                    val volumeScreenTriangles = ArrayList<ModelScreenTriangle>(
                        model.previewTriangleIndices.size,
                    )
                    var triangleIndex = 0
                    while (triangleIndex + 8 < model.previewTriangles.size) {
                    val aPosition = modelTransform.placeVertex(
                        model.previewTriangles[triangleIndex],
                        model.previewTriangles[triangleIndex + 1],
                        model.previewTriangles[triangleIndex + 2],
                        objectGeometry,
                        bedSizeX,
                        bedSizeY,
                        minimumRotatedZ,
                    )
                    val bPosition = modelTransform.placeVertex(
                        model.previewTriangles[triangleIndex + 3],
                        model.previewTriangles[triangleIndex + 4],
                        model.previewTriangles[triangleIndex + 5],
                        objectGeometry,
                        bedSizeX,
                        bedSizeY,
                        minimumRotatedZ,
                    )
                    val cPosition = modelTransform.placeVertex(
                        model.previewTriangles[triangleIndex + 6],
                        model.previewTriangles[triangleIndex + 7],
                        model.previewTriangles[triangleIndex + 8],
                        objectGeometry,
                        bedSizeX,
                        bedSizeY,
                        minimumRotatedZ,
                    )
                    val a = project(aPosition[0], aPosition[1], aPosition[2])
                    val b = project(bPosition[0], bPosition[1], bPosition[2])
                    val c = project(cPosition[0], cPosition[1], cPosition[2])
                    val sourceFacetIndex = model.previewTriangleIndices
                        .getOrElse(triangleIndex / 9) { triangleIndex / 9 }
                    val screenTriangle = ModelScreenTriangle(
                        sourceFacetIndex = sourceFacetIndex,
                        previewTriangleIndex = triangleIndex / 9,
                        a = a,
                        b = b,
                        c = c,
                        depth = (
                            cameraDepth(aPosition[0], aPosition[1], aPosition[2]) +
                                cameraDepth(bPosition[0], bPosition[1], bPosition[2]) +
                                cameraDepth(cPosition[0], cPosition[1], cPosition[2])
                            ) / 3f,
                        surfaceShade = modelSurfaceShade(aPosition, bPosition, cPosition),
                        volumeId = volume.id,
                        filamentSlot = volume.filamentSlot,
                        volumeRole = volume.role,
                    )
                    screenTriangles += screenTriangle
                    volumeScreenTriangles += screenTriangle
                    minimumModelDepth = min(minimumModelDepth, screenTriangle.depth)
                    maximumModelDepth = max(maximumModelDepth, screenTriangle.depth)
                    minimumScreenX = min(minimumScreenX, min(a.x, min(b.x, c.x)))
                    minimumScreenY = min(minimumScreenY, min(a.y, min(b.y, c.y)))
                    maximumScreenX = max(maximumScreenX, max(a.x, max(b.x, c.x)))
                    maximumScreenY = max(maximumScreenY, max(a.y, max(b.y, c.y)))
                    triangleIndex += 9
                    }
                    screenTrianglesByVolume[volume.id] = volumeScreenTriangles
                    val overlayMeshIndex = checkNotNull(
                        prepareMeshIndices[projectObject.id to volume.id],
                    )
                    prepareOverlaysByMesh[overlayMeshIndex].orEmpty().forEach { overlay ->
                        val customVertices = overlay.customVertices
                        if (
                            interactionActive && !facetPaintingActive && customVertices != null
                        ) {
                            return@forEach
                        }
                        val path = Path()
                        if (customVertices == null) {
                            for (indexOffset in overlay.fillIndices.indices step 3) {
                                val previewTriangleIndex = overlay.fillIndices[indexOffset] / 3
                                volumeScreenTriangles.getOrNull(previewTriangleIndex)?.let { triangle ->
                                    path.addTriangle(triangle.a, triangle.b, triangle.c)
                                }
                            }
                        } else {
                            for (vertexOffset in customVertices.indices step 9) {
                                fun projectedVertex(offset: Int): Offset {
                                    val world = modelTransform.placeVertex(
                                        customVertices[vertexOffset],
                                        customVertices[vertexOffset + 1],
                                        customVertices[vertexOffset + 2],
                                        objectGeometry,
                                        bedSizeX,
                                        bedSizeY,
                                        minimumRotatedZ,
                                    )
                                    return project(world[0], world[1], world[2])
                                }
                                path.addTriangle(
                                    projectedVertex(vertexOffset),
                                    projectedVertex(vertexOffset + 3),
                                    projectedVertex(vertexOffset + 6),
                                )
                            }
                        }
                        objectOverlayPaths += overlay to path
                    }
                }
                if (minimumScreenX.isFinite()) {
                    nextBounds[projectObject.id] = Rect(
                        minimumScreenX,
                        minimumScreenY,
                        maximumScreenX,
                        maximumScreenY,
                    )
                }
                nextScreenTriangles[projectObject.id] = screenTriangles
                val minimumDepth = minimumModelDepth.takeIf(Float::isFinite) ?: 0f
                val maximumDepth = maximumModelDepth.takeIf(Float::isFinite) ?: 0f
                val depthSpan = (maximumDepth - minimumDepth).coerceAtLeast(0.0001f)
                val facePaths = HashMap<ModelFaceBucket, Path>()
                screenTriangles.forEach { triangle ->
                    val depthBand = (
                        (triangle.depth - minimumDepth) / depthSpan * (ModelFaceDepthBands - 1)
                        ).roundToInt().coerceIn(0, ModelFaceDepthBands - 1)
                    val shadeBand = (
                        triangle.surfaceShade * (ModelFaceShadeBands - 1)
                        ).roundToInt().coerceIn(0, ModelFaceShadeBands - 1)
                    val bucket = ModelFaceBucket(
                        depthBand,
                        triangle.filamentSlot,
                        shadeBand,
                        triangle.volumeRole,
                    )
                    facePaths.getOrPut(bucket, ::Path).addTriangle(
                        triangle.a,
                        triangle.b,
                        triangle.c,
                    )
                }
                facePaths.entries
                    .sortedWith(
                        compareBy<Map.Entry<ModelFaceBucket, Path>>(
                            { it.key.depthBand },
                            { it.key.filamentSlot },
                            { it.key.volumeRole.nativeValue },
                            { it.key.shadeBand },
                        ),
                    )
                    .forEach { (bucket, path) ->
                    val surfaceShade = bucket.shadeBand.toFloat() / (ModelFaceShadeBands - 1)
                    val light = if (objectSelected) {
                        0.78f + surfaceShade * 0.16f
                    } else {
                        0.70f + surfaceShade * 0.18f
                    }
                    drawPath(
                        path,
                        lerp(
                            Color(0xFF11130F),
                            projectVolumeColor(
                                bucket.volumeRole,
                                bucket.filamentSlot,
                                filamentColors,
                            ),
                            light.coerceIn(0f, 1f),
                        )
                            .copy(
                                alpha = if (bucket.volumeRole == ProjectVolumeRole.MODEL_PART) {
                                    0.98f
                                } else {
                                    0.52f
                                },
                            ),
                    )
                    }
                val featureEdgePath = Path()
                projectObject.volumes.forEach { volume ->
                    val volumeTriangles = screenTrianglesByVolume[volume.id].orEmpty()
                    modelMeshEdges[projectObject.id to volume.id].orEmpty().forEach { edge ->
                        val triangle = volumeTriangles.getOrNull(edge.triangleIndex)
                            ?: return@forEach
                        val adjacent = edge.adjacentTriangleIndex?.let(volumeTriangles::getOrNull)
                        val silhouette = adjacent == null ||
                            triangle.screenOrientation() * adjacent.screenOrientation() < 0f
                        if (!edge.sharp && !silhouette) return@forEach
                        val start = triangle.vertex(edge.startVertex)
                        val end = triangle.vertex(edge.endVertex)
                        featureEdgePath.moveTo(start.x, start.y)
                        featureEdgePath.lineTo(end.x, end.y)
                    }
                }
                drawPath(
                    featureEdgePath,
                    color = Color(0xFF12130F).copy(alpha = if (objectSelected) 0.34f else 0.22f),
                    style = Stroke(if (objectSelected) 0.7.dp.toPx() else 0.55.dp.toPx()),
                )
                objectOverlayPaths.forEach { (overlay, path) ->
                    drawPath(path, overlay.fillColor.toComposeColor())
                    drawPath(
                        path,
                        overlay.lineColor.toComposeColor(),
                        style = Stroke(1.dp.toPx()),
                    )
                }
                if (projectObject.id == brimEditObjectId) {
                    brimPoints.points.forEachIndexed { index, brimPoint ->
                        val world = modelTransform.placeBrimPoint(
                            brimPoint,
                            projectObject,
                            bedSizeX,
                            bedSizeY,
                        )
                        val center = project(world[0], world[1], world[2])
                        nextBrimPositions[index] = center
                        val selected = index == selectedBrimPointIndex
                        val radius = max(7.dp.toPx(), brimPoint.radiusMm * sceneScale)
                        drawCircle(
                            color = WorkspaceAccent.copy(alpha = if (selected) 0.28f else 0.16f),
                            radius = radius,
                            center = center,
                        )
                        drawCircle(
                            color = if (selected) WorkspaceAccent else DuckyPalette.text,
                            radius = radius,
                            center = center,
                            style = Stroke(if (selected) 2.dp.toPx() else 1.dp.toPx()),
                        )
                        drawCircle(Color.Black.copy(alpha = 0.9f), 6.dp.toPx(), center)
                        drawCircle(
                            if (world[2] <= 0.05f) WorkspaceAccent else Color(0xFFFF6B6B),
                            3.5.dp.toPx(),
                            center,
                        )
                    }
                }
            }
            if (measureObjectId != null && measurementPoints.isNotEmpty()) {
                val projectedPoints = measurementPoints.take(2).map { point ->
                    project(point.x, point.y, point.z)
                }
                if (projectedPoints.size == 2) {
                    drawLine(
                        color = Color.Black.copy(alpha = 0.86f),
                        start = projectedPoints[0],
                        end = projectedPoints[1],
                        strokeWidth = 4.5.dp.toPx(),
                    )
                    drawLine(
                        color = WorkspaceAccent,
                        start = projectedPoints[0],
                        end = projectedPoints[1],
                        strokeWidth = 2.dp.toPx(),
                    )
                }
                projectedPoints.forEachIndexed { index, point ->
                    drawCircle(Color.Black.copy(alpha = 0.88f), 7.dp.toPx(), point)
                    drawCircle(
                        if (index == 0) WorkspaceAccent else DuckyPalette.text,
                        4.dp.toPx(),
                        point,
                    )
                }
            }
            if (modelScreenBounds != nextBounds) modelScreenBounds = nextBounds
            if (modelScreenTriangles != nextScreenTriangles) modelScreenTriangles = nextScreenTriangles
            if (brimPointScreenPositions != nextBrimPositions) {
                brimPointScreenPositions = nextBrimPositions
            }
        }
        drawSelectedTransformGizmo()
        drawFacetBrushCursor()
        }
        // Only show the import shortcut on the untouched, empty isometric bed.
        val initialView = cameraPoseForPreset(WorkspaceCameraPreset.ISOMETRIC)
        if (emptyPlate && objectManipulationEnabled && !interactionActive &&
            yaw == initialView.yawDegrees && pitch == initialView.elevationDegrees &&
            pan == Offset.Zero && zoom == initialView.zoom
        ) {
            val label = stringResource(R.string.import_model)
            Canvas(
                Modifier.align(Alignment.Center)
                    .size(124.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClickLabel = label, onClick = onImport)
                    .semantics { contentDescription = label },
            ) { drawImportCube() }
        }
    }
}

private fun Path.addTriangle(a: Offset, b: Offset, c: Offset) {
    moveTo(a.x, a.y)
    lineTo(b.x, b.y)
    lineTo(c.x, c.y)
    close()
}

private fun PrepareOverlayColor.toComposeColor() = Color(red, green, blue, alpha)

private fun ModelScreenTriangle.vertex(index: Int): Offset = when (index) {
    0 -> a
    1 -> b
    2 -> c
    else -> error("model_vertex_invalid")
}

private fun ModelScreenTriangle.screenOrientation(): Float =
    (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)

internal fun modelSurfaceShade(a: FloatArray, b: FloatArray, c: FloatArray): Float {
    require(a.size >= 3 && b.size >= 3 && c.size >= 3)
    val ux = b[0] - a[0]
    val uy = b[1] - a[1]
    val uz = b[2] - a[2]
    val vx = c[0] - a[0]
    val vy = c[1] - a[1]
    val vz = c[2] - a[2]
    val nx = uy * vz - uz * vy
    val ny = uz * vx - ux * vz
    val nz = ux * vy - uy * vx
    val length = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
    if (!length.isFinite() || length <= 0.000001f) return 0.45f
    val diffuse = abs(nx * 0.36f + ny * -0.48f + nz * 0.80f) / length
    return (0.55f + diffuse.coerceIn(0f, 1f) * 0.45f).coerceIn(0f, 1f)
}

internal fun closestPaintFacet(
    triangles: List<ModelScreenTriangle>,
    point: Offset,
    brushRadius: Float,
): Int? = closestModelTriangle(triangles, point, brushRadius)?.sourceFacetIndex

internal fun closestModelTriangle(
    triangles: List<ModelScreenTriangle>,
    point: Offset,
    touchRadius: Float,
): ModelScreenTriangle? {
    var bestInside: ModelScreenTriangle? = null
    var bestNearby: ModelScreenTriangle? = null
    var bestNearbyDistance = Float.POSITIVE_INFINITY
    triangles.forEach { triangle ->
        if (pointInsideTriangle(point, triangle)) {
            val current = bestInside
            if (
                current == null || triangle.depth > current.depth + 0.0001f ||
                (
                    abs(triangle.depth - current.depth) <= 0.0001f &&
                        triangle.previewTriangleIndex < current.previewTriangleIndex
                    )
            ) {
                bestInside = triangle
            }
        } else if (bestInside == null) {
            val distance = minOf(
                pointToSegmentDistance(point, triangle.a, triangle.b),
                pointToSegmentDistance(point, triangle.b, triangle.c),
                pointToSegmentDistance(point, triangle.c, triangle.a),
            )
            val current = bestNearby
            if (
                distance <= touchRadius &&
                (
                    current == null || distance < bestNearbyDistance - 0.001f ||
                        (
                            abs(distance - bestNearbyDistance) <= 0.001f &&
                                (
                                    triangle.depth > current.depth + 0.0001f ||
                                        (
                                            abs(triangle.depth - current.depth) <= 0.0001f &&
                                                triangle.previewTriangleIndex <
                                                current.previewTriangleIndex
                                            )
                                    )
                            )
                    )
            ) {
                bestNearby = triangle
                bestNearbyDistance = distance
            }
        }
    }
    return bestInside ?: bestNearby
}

internal fun closestModelTrianglesAtPoints(
    triangles: List<ModelScreenTriangle>,
    points: List<Offset>,
    touchRadius: Float,
    selectableVolumeIds: Set<String>? = null,
): List<PrepareFacetSampleHit> {
    if (
        touchRadius < 0f || points.isEmpty() || points.size > MAX_PREPARE_BRUSH_SAMPLES ||
        points.any { !it.x.isFinite() || !it.y.isFinite() }
    ) {
        return emptyList()
    }
    val bestInside = BooleanArray(points.size)
    val bestDistance = FloatArray(points.size) { Float.POSITIVE_INFINITY }
    val bestTriangle = arrayOfNulls<ModelScreenTriangle>(points.size)
    val bestTriangleOrder = IntArray(points.size) { Int.MAX_VALUE }
    triangles.forEachIndexed { triangleOrder, triangle ->
        if (selectableVolumeIds != null && triangle.volumeId !in selectableVolumeIds) {
            return@forEachIndexed
        }
        points.forEachIndexed { pointIndex, point ->
            val inside = pointInsideTriangle(point, triangle)
            val distance = if (!inside && !bestInside[pointIndex]) {
                minOf(
                    pointToSegmentDistance(point, triangle.a, triangle.b),
                    pointToSegmentDistance(point, triangle.b, triangle.c),
                    pointToSegmentDistance(point, triangle.c, triangle.a),
                )
            } else {
                Float.POSITIVE_INFINITY
            }
            val current = bestTriangle[pointIndex]
            val replace = if (inside) {
                !bestInside[pointIndex] || current == null ||
                    triangle.depth > current.depth + 0.0001f ||
                    (
                        abs(triangle.depth - current.depth) <= 0.0001f &&
                            triangleOrder < bestTriangleOrder[pointIndex]
                        )
            } else {
                !bestInside[pointIndex] && distance <= touchRadius &&
                    (
                        current == null || distance < bestDistance[pointIndex] - 0.001f ||
                            (
                                abs(distance - bestDistance[pointIndex]) <= 0.001f &&
                                    (
                                        triangle.depth > current.depth + 0.0001f ||
                                            (
                                                abs(triangle.depth - current.depth) <= 0.0001f &&
                                                    triangleOrder < bestTriangleOrder[pointIndex]
                                                )
                                    )
                                )
                        )
            }
            if (replace) {
                bestInside[pointIndex] = inside
                bestDistance[pointIndex] = distance
                bestTriangle[pointIndex] = triangle
                bestTriangleOrder[pointIndex] = triangleOrder
            }
        }
    }
    return buildList(points.size) {
        points.forEachIndexed { index, point ->
            bestTriangle[index]?.let { triangle -> add(PrepareFacetSampleHit(point, triangle)) }
        }
    }
}

private fun pointInsideTriangle(
    point: Offset,
    triangle: ModelScreenTriangle,
): Boolean {
    fun sign(first: Offset, second: Offset, third: Offset): Float =
        (first.x - third.x) * (second.y - third.y) -
            (second.x - third.x) * (first.y - third.y)
    val first = sign(point, triangle.a, triangle.b)
    val second = sign(point, triangle.b, triangle.c)
    val third = sign(point, triangle.c, triangle.a)
    return !(first < 0f || second < 0f || third < 0f) ||
        !(first > 0f || second > 0f || third > 0f)
}

private fun pointToSegmentDistance(point: Offset, start: Offset, end: Offset): Float {
    val segment = end - start
    val lengthSquared = segment.x * segment.x + segment.y * segment.y
    if (lengthSquared <= 0.0001f) return (point - start).getDistance()
    val offset = point - start
    val position = ((offset.x * segment.x + offset.y * segment.y) / lengthSquared).coerceIn(0f, 1f)
    return (point - (start + segment * position)).getDistance()
}

private data class TriangleWeights(
    val a: Float,
    val b: Float,
    val c: Float,
)

internal fun modelSurfacePoint(
    triangle: ModelScreenTriangle,
    point: Offset,
    worldA: FloatArray,
    worldB: FloatArray,
    worldC: FloatArray,
): ModelPoint3? {
    if (worldA.size < 3 || worldB.size < 3 || worldC.size < 3) return null
    if (
        worldA.take(3).any { !it.isFinite() } ||
        worldB.take(3).any { !it.isFinite() } ||
        worldC.take(3).any { !it.isFinite() }
    ) {
        return null
    }
    val weights = triangleWeights(triangle, point)
    val result = ModelPoint3(
        x = worldA[0] * weights.a + worldB[0] * weights.b + worldC[0] * weights.c,
        y = worldA[1] * weights.a + worldB[1] * weights.b + worldC[1] * weights.c,
        z = worldA[2] * weights.a + worldB[2] * weights.b + worldC[2] * weights.c,
    )
    return result.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
}

private fun triangleWeights(triangle: ModelScreenTriangle, point: Offset): TriangleWeights {
    val denominator =
        (triangle.b.y - triangle.c.y) * (triangle.a.x - triangle.c.x) +
            (triangle.c.x - triangle.b.x) * (triangle.a.y - triangle.c.y)
    if (abs(denominator) > 0.000001f && pointInsideTriangle(point, triangle)) {
        val a = (
            (triangle.b.y - triangle.c.y) * (point.x - triangle.c.x) +
                (triangle.c.x - triangle.b.x) * (point.y - triangle.c.y)
            ) / denominator
        val b = (
            (triangle.c.y - triangle.a.y) * (point.x - triangle.c.x) +
                (triangle.a.x - triangle.c.x) * (point.y - triangle.c.y)
            ) / denominator
        val c = 1f - a - b
        if (a.isFinite() && b.isFinite() && c.isFinite()) {
            return TriangleWeights(a, b, c)
        }
    }

    data class EdgeCandidate(val distance: Float, val weights: TriangleWeights)

    fun edge(start: Offset, end: Offset, startIndex: Int, endIndex: Int): EdgeCandidate {
        val segment = end - start
        val lengthSquared = segment.x * segment.x + segment.y * segment.y
        val position = if (lengthSquared <= 0.000001f) {
            0f
        } else {
            val offset = point - start
            ((offset.x * segment.x + offset.y * segment.y) / lengthSquared).coerceIn(0f, 1f)
        }
        val closest = start + segment * position
        val values = FloatArray(3)
        values[startIndex] = 1f - position
        values[endIndex] = position
        return EdgeCandidate(
            distance = (point - closest).getDistance(),
            weights = TriangleWeights(values[0], values[1], values[2]),
        )
    }

    return listOf(
        edge(triangle.a, triangle.b, 0, 1),
        edge(triangle.b, triangle.c, 1, 2),
        edge(triangle.c, triangle.a, 2, 0),
    ).minBy(EdgeCandidate::distance).weights
}

internal fun facetPaintTarget(
    triangle: ModelScreenTriangle,
    point: Offset,
    brushRadius: Float,
): FacetPaintTarget {
    require(brushRadius.isFinite() && brushRadius > 0f) { "Facet brush radius is invalid" }
    val weights = triangleWeights(triangle, point)
    val longestEdge = maxOf(
        (triangle.a - triangle.b).getDistance(),
        (triangle.b - triangle.c).getDistance(),
        (triangle.c - triangle.a).getDistance(),
    )
    val targetDiameter = brushRadius * 2f
    val depth = if (longestEdge <= targetDiameter || longestEdge <= 0f) {
        1
    } else {
        ceil(log2((longestEdge / targetDiameter).toDouble())).toInt()
            .coerceIn(1, FacetPaintTarget.MAX_SUBDIVISION_DEPTH)
    }
    return FacetPaintTarget(
        facetIndex = triangle.sourceFacetIndex,
        weightA = weights.a,
        weightB = weights.b,
        weightC = weights.c,
        subdivisionDepth = depth,
    )
}

internal fun facetBrushSampleOffsets(radiusPx: Float): List<Offset> {
    require(radiusPx.isFinite() && radiusPx > 0f) { "Facet brush radius is invalid" }
    return buildList(FACET_BRUSH_SAMPLE_COUNT) {
        add(Offset.Zero)

        fun addRing(count: Int, radiusRatio: Float, phaseRadians: Float) {
            val ringRadius = radiusPx * radiusRatio
            repeat(count) { index ->
                val angle = 2f * PI.toFloat() * index / count + phaseRadians
                add(Offset(cos(angle) * ringRadius, sin(angle) * ringRadius))
            }
        }

        addRing(count = 6, radiusRatio = 0.34f, phaseRadians = 0f)
        addRing(count = 12, radiusRatio = 0.62f, phaseRadians = PI.toFloat() / 12f)
        addRing(count = 18, radiusRatio = 0.78f, phaseRadians = 0f)
    }
}

internal fun facetBrushStrokeCenters(
    previous: Offset,
    current: Offset,
    radiusPx: Float,
): List<Offset> {
    require(radiusPx.isFinite() && radiusPx > 0f) { "Facet brush radius is invalid" }
    require(
        previous.x.isFinite() && previous.y.isFinite() &&
            current.x.isFinite() && current.y.isFinite(),
    ) { "Facet brush position is invalid" }
    val delta = current - previous
    val distance = delta.getDistance()
    if (!distance.isFinite() || distance <= 0.001f) return listOf(current)
    val centerCount = ceil(distance / (radiusPx * 0.72f)).toInt()
        .coerceIn(1, MAX_FACET_BRUSH_STROKE_CENTERS)
    return List(centerCount) { index ->
        previous + delta * ((index + 1f) / centerCount)
    }
}

internal fun measurementBetween(first: ModelPoint3, second: ModelPoint3): ModelMeasurement? {
    val deltaX = abs(second.x - first.x)
    val deltaY = abs(second.y - first.y)
    val deltaZ = abs(second.z - first.z)
    val distance = kotlin.math.sqrt(deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ)
    return ModelMeasurement(distance, deltaX, deltaY, deltaZ).takeIf {
        it.distanceMm.isFinite() && it.deltaXmm.isFinite() &&
            it.deltaYmm.isFinite() && it.deltaZmm.isFinite()
    }
}

internal fun nextMeasurementPoints(
    current: List<ModelPoint3>,
    point: ModelPoint3,
): List<ModelPoint3> {
    if (!point.x.isFinite() || !point.y.isFinite() || !point.z.isFinite()) return current.take(2)
    return if (current.size >= 2) listOf(point) else (current + point).take(2)
}

@Composable
private fun BrimEarPalette(
    projectObject: ProjectObject,
    points: BrimPoints,
    selectedIndex: Int?,
    addMode: Boolean,
    message: String?,
    bedSizeX: Float,
    bedSizeY: Float,
    bedPolygon: List<Float>,
    onAddModeChanged: (Boolean) -> Unit,
    onPointSelected: (Int?) -> Unit,
    onPointsChanged: (BrimPoints, Int?) -> Unit,
    onInvalid: () -> Unit,
    onCancel: () -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val effectiveBedPolygon = remember(bedPolygon, bedSizeX, bedSizeY) {
        bedPolygon.takeIf { bedPolygonIsValid(it, bedSizeX, bedSizeY) }
            ?: rectangularBedPolygon(bedSizeX, bedSizeY)
    }
    val footprint = remember(projectObject, bedSizeX, bedSizeY) {
        projectObject.placedModelFootprint(bedSizeX, bedSizeY)
    }
    val selectedPoint = selectedIndex?.let(points.points::getOrNull)
    val stringResourceBrimRadius = stringResource(R.string.brim_radius)
    val stringResourceBrimRadiusValue = stringResource(
        R.string.millimeters_value_precise,
        selectedPoint?.radiusMm ?: BrimPoint.DEFAULT_RADIUS_MM,
    )
    val stringResourceAddModeState = stringResource(
        if (addMode) R.string.object_setting_on else R.string.object_setting_off,
    )

    fun addDefaultPoint() {
        if (points.points.size >= BrimPoints.MAX_POINTS) {
            onInvalid()
            return
        }
        val candidate = projectObject.defaultManualBrimPoint(bedSizeX, bedSizeY)
        if (candidate == null) {
            onInvalid()
            return
        }
        val placed = projectObject.transform.placeBrimPoint(
            candidate,
            projectObject,
            bedSizeX,
            bedSizeY,
        )
        if (!pointInsideBedPolygon(placed[0], placed[1], effectiveBedPolygon)) {
            onInvalid()
            return
        }
        val existing = points.points.indexOfFirst { point ->
            abs(point.xMm - candidate.xMm) < 0.01f &&
                abs(point.yMm - candidate.yMm) < 0.01f &&
                abs(point.zMm - candidate.zMm) < 0.01f
        }
        if (existing >= 0) {
            onPointSelected(existing)
        } else {
            val next = BrimPoints(points.points + candidate)
            onPointsChanged(next, next.points.lastIndex)
        }
        onAddModeChanged(false)
    }

    fun moveSelected(worldDeltaX: Float, worldDeltaY: Float) {
        val index = selectedIndex ?: return
        val current = points.points.getOrNull(index) ?: return
        val placed = projectObject.transform.placeBrimPoint(
            current,
            projectObject,
            bedSizeX,
            bedSizeY,
        )
        val targetX = placed[0] + worldDeltaX
        val targetY = placed[1] + worldDeltaY
        if (!pointInsideBedPolygon(targetX, targetY, effectiveBedPolygon)) {
            onInvalid()
            return
        }
        val candidate = projectObject.transform.manualBrimPointAtBed(
            projectObject,
            targetX,
            targetY,
            bedSizeX,
            bedSizeY,
            current.radiusMm,
            footprint,
        )
        if (candidate == null) {
            onInvalid()
            return
        }
        onPointsChanged(
            BrimPoints(points.points.toMutableList().apply { this[index] = candidate }),
            index,
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth(0.94f)
            .widthIn(max = 540.dp)
            .glassSurface(radius = DuckyRadius.control, tint = DuckyPalette.glassControl),
        shape = RoundedCornerShape(DuckyRadius.control),
        color = Color.Transparent,
        contentColor = DuckyPalette.text,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.manual_brim_ears),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(R.string.brim_point_count, points.points.size),
                    color = DuckyPalette.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                message ?: stringResource(R.string.brim_point_hint),
                color = if (message == null) DuckyPalette.textMuted else DuckyPalette.warning,
                style = MaterialTheme.typography.bodySmall,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(
                    onClick = { onAddModeChanged(!addMode) },
                    enabled = points.points.size < BrimPoints.MAX_POINTS,
                    modifier = Modifier.semantics {
                        selected = addMode
                        stateDescription = stringResourceAddModeState
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (addMode) WorkspaceAccent else DuckyPalette.raised,
                        contentColor = if (addMode) OnWorkspaceAccent else DuckyPalette.text,
                    ),
                ) {
                    Icon(Icons.Default.AddBox, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.brim_add_mode))
                }
                TextButton(
                    onClick = ::addDefaultPoint,
                    enabled = points.points.size < BrimPoints.MAX_POINTS,
                ) {
                    Text(stringResource(R.string.brim_add_automatic))
                }
                IconButton(
                    onClick = {
                        if (points.points.isNotEmpty()) {
                            onPointSelected(
                                ((selectedIndex ?: 0) - 1 + points.points.size) % points.points.size,
                            )
                        }
                    },
                    enabled = points.points.isNotEmpty(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.brim_previous_point))
                }
                IconButton(
                    onClick = {
                        if (points.points.isNotEmpty()) {
                            onPointSelected(((selectedIndex ?: -1) + 1) % points.points.size)
                        }
                    },
                    enabled = points.points.isNotEmpty(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.brim_next_point))
                }
                IconButton(
                    onClick = {
                        val index = selectedIndex ?: return@IconButton
                        val next = points.points.toMutableList().apply { removeAt(index) }
                        onPointsChanged(
                            BrimPoints(next),
                            next.indices.lastOrNull()?.coerceAtMost(index),
                        )
                    },
                    enabled = selectedPoint != null,
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        stringResource(R.string.brim_remove_point),
                        tint = DuckyPalette.error,
                    )
                }
            }
            if (selectedPoint != null) {
                DuckySlider(
                    value = selectedPoint.radiusMm,
                    onValueChange = { value ->
                        val index = requireNotNull(selectedIndex)
                        val radius = (value * 2f).roundToInt() / 2f
                        onPointsChanged(
                            BrimPoints(
                                points.points.toMutableList().apply {
                                    this[index] = selectedPoint.copy(radiusMm = radius)
                                },
                            ),
                            index,
                        )
                    },
                    valueRange = BrimPoint.MIN_RADIUS_MM..BrimPoint.MAX_RADIUS_MM,
                    steps = 14,
                    modifier = Modifier.semantics {
                        contentDescription = stringResourceBrimRadius
                        stateDescription = stringResourceBrimRadiusValue
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { moveSelected(-0.5f, 0f) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.brim_move_left))
                    }
                    IconButton(onClick = { moveSelected(0f, 0.5f) }) {
                        Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.brim_move_up))
                    }
                    IconButton(onClick = { moveSelected(0f, -0.5f) }) {
                        Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.brim_move_down))
                    }
                    IconButton(onClick = { moveSelected(0.5f, 0f) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.brim_move_right))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(0.3f).heightIn(min = 52.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    onClick = onApply,
                    modifier = Modifier.weight(0.7f).heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WorkspaceAccent,
                        contentColor = OnWorkspaceAccent,
                    ),
                ) {
                    Text(stringResource(R.string.apply_changes))
                }
            }
        }
    }
}

@Composable
private fun MeasurePalette(
    points: List<ModelPoint3>,
    onClear: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurement = points.takeIf { it.size == 2 }
        ?.let { measurementBetween(it[0], it[1]) }
    Surface(
        modifier = modifier
            .widthIn(max = 540.dp)
            .glassSurface(radius = DuckyRadius.control, tint = DuckyPalette.glassControl),
        shape = RoundedCornerShape(DuckyRadius.control),
        color = Color.Transparent,
        contentColor = DuckyPalette.text,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Straighten, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.measure_model),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = onClear, enabled = points.isNotEmpty()) {
                    Text(stringResource(R.string.measure_clear))
                }
                TextButton(onClick = onDone) {
                    Text(stringResource(R.string.done), color = WorkspaceAccent)
                }
            }
            when {
                measurement != null -> {
                    Text(
                        stringResource(R.string.measure_distance, measurement.distanceMm),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        color = WorkspaceAccent,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(
                            R.string.measure_axes,
                            measurement.deltaXmm,
                            measurement.deltaYmm,
                            measurement.deltaZmm,
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp),
                        color = DuckyPalette.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                points.size == 1 -> Text(
                    stringResource(R.string.measure_second_point),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    color = DuckyPalette.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
                else -> Text(
                    stringResource(R.string.measure_hint),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    color = DuckyPalette.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun LayOnFacePalette(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .widthIn(max = 540.dp)
            .glassSurface(radius = DuckyRadius.control, tint = DuckyPalette.glassControl),
        shape = RoundedCornerShape(DuckyRadius.control),
        color = Color.Transparent,
        contentColor = DuckyPalette.text,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.VerticalAlignBottom, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.lay_on_face),
                    modifier = Modifier.weight(1f),
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = onDone) {
                    Text(stringResource(R.string.cancel), color = WorkspaceAccent)
                }
            }
            Text(
                stringResource(R.string.lay_on_face_hint),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SupportPaintPalette(
    selectedTool: SupportPaintTool,
    onToolSelected: (SupportPaintTool) -> Unit,
    brushRadiusDp: Float,
    onBrushRadiusChanged: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .widthIn(max = 540.dp)
            .glassSurface(radius = DuckyRadius.control, tint = DuckyPalette.glassControl),
        shape = RoundedCornerShape(DuckyRadius.control),
        color = Color.Transparent,
        contentColor = DuckyPalette.text,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SupportPaintTool.entries.forEach { tool ->
                    TextButton(
                        onClick = { onToolSelected(tool) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = if (selectedTool == tool) {
                                when (tool) {
                                    SupportPaintTool.ENFORCE -> Color(0xFFC6F1DE)
                                    SupportPaintTool.BLOCK -> Color(0xFFFFD4D6)
                                    SupportPaintTool.ERASE -> DuckyPalette.raised
                                }
                            } else {
                                Color.Transparent
                            },
                            contentColor = DuckyPalette.text,
                        ),
                    ) {
                        Text(stringResource(tool.label), maxLines = 1)
                    }
                }
                TextButton(onClick = onDone) {
                    Text(stringResource(R.string.done), color = WorkspaceAccent)
                }
            }
            FacetBrushSizeControl(brushRadiusDp, onBrushRadiusChanged)
            Text(
                stringResource(R.string.support_paint_hint),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SeamPaintPalette(
    selectedTool: SeamPaintTool,
    onToolSelected: (SeamPaintTool) -> Unit,
    brushRadiusDp: Float,
    onBrushRadiusChanged: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .widthIn(max = 540.dp)
            .glassSurface(radius = DuckyRadius.control, tint = DuckyPalette.glassControl),
        shape = RoundedCornerShape(DuckyRadius.control),
        color = Color.Transparent,
        contentColor = DuckyPalette.text,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SeamPaintTool.entries.forEach { tool ->
                    TextButton(
                        onClick = { onToolSelected(tool) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = if (selectedTool == tool) {
                                when (tool) {
                                    SeamPaintTool.ENFORCE -> Color(0xFFC4E9FA)
                                    SeamPaintTool.BLOCK -> Color(0xFFFFE0BD)
                                    SeamPaintTool.ERASE -> DuckyPalette.raised
                                }
                            } else {
                                Color.Transparent
                            },
                            contentColor = DuckyPalette.text,
                        ),
                    ) {
                        Text(stringResource(tool.label), maxLines = 1)
                    }
                }
                TextButton(onClick = onDone) {
                    Text(stringResource(R.string.done), color = WorkspaceAccent)
                }
            }
            FacetBrushSizeControl(brushRadiusDp, onBrushRadiusChanged)
            Text(
                stringResource(R.string.seam_paint_hint),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun MultiColorPaintPalette(
    onHeightRanges: () -> Unit,
    wholeFacet: Boolean,
    onWholeFacetChanged: (Boolean) -> Unit,
    connectedFill: Boolean,
    onConnectedFillSelected: () -> Unit,
    fillAngle: Float,
    onFillAngleChanged: (Float) -> Unit,
    filaments: List<FilamentProfile>,
    filamentColors: List<Int>,
    selectedSlot: Int?,
    onSlotSelected: (Int?) -> Unit,
    brushRadiusDp: Float,
    onBrushRadiusChanged: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .widthIn(max = 540.dp)
            .glassSurface(radius = DuckyRadius.control, tint = DuckyPalette.glassControl),
        shape = RoundedCornerShape(DuckyRadius.control),
        color = Color.Transparent,
        contentColor = DuckyPalette.text,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.paint_color),
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = onDone) {
                    Text(stringResource(R.string.done), color = WorkspaceAccent)
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                filaments.forEachIndexed { index, filament ->
                    val filamentLabel = profileLabel(filament)
                    TextButton(
                        onClick = { onSlotSelected(index) },
                        modifier = Modifier.widthIn(min = 72.dp).semantics {
                            contentDescription = "T${index + 1} · $filamentLabel"
                            selected = selectedSlot == index
                        },
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = if (selectedSlot == index) {
                                filamentSlotColor(index, filamentColors).copy(alpha = 0.35f)
                            } else {
                                Color.Transparent
                            },
                            contentColor = DuckyPalette.text,
                        ),
                    ) {
                        Surface(
                            modifier = Modifier.size(14.dp),
                            color = filamentSlotColor(index, filamentColors),
                            shape = RoundedCornerShape(50),
                        ) {}
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(
                                R.string.filament_tool_summary,
                                index + 1,
                                filamentLabel,
                            ),
                        )
                    }
                }
                TextButton(
                    onClick = { onSlotSelected(null) },
                    modifier = Modifier.semantics { selected = selectedSlot == null },
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (selectedSlot == null) DuckyPalette.raised
                        else Color.Transparent,
                        contentColor = DuckyPalette.text,
                    ),
                ) {
                    Text(stringResource(R.string.color_paint_erase))
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val toolColors = FilterChipDefaults.filterChipColors(
                    labelColor = DuckyPalette.text,
                    selectedContainerColor = WorkspaceAccent,
                    selectedLabelColor = DuckyPalette.onAccent,
                )
                FilterChip(
                    selected = !wholeFacet && !connectedFill,
                    colors = toolColors,
                    onClick = { onWholeFacetChanged(false) },
                    label = { Text(stringResource(R.string.paint_tool_brush)) },
                )
                FilterChip(
                    selected = wholeFacet,
                    colors = toolColors,
                    onClick = { onWholeFacetChanged(true) },
                    label = { Text(stringResource(R.string.paint_tool_triangle)) },
                )
                FilterChip(
                    selected = connectedFill,
                    colors = toolColors,
                    onClick = onConnectedFillSelected,
                    label = { Text(stringResource(R.string.paint_tool_connected)) },
                )
            }
            TextButton(onClick = onHeightRanges) { Text(stringResource(R.string.height_range_modifiers), color = WorkspaceAccent) }
            if (connectedFill) {
                SettingSlider(
                    label = stringResource(R.string.paint_fill_angle),
                    valueText = "$fillAngle°",
                    value = fillAngle,
                    range = 0f..90f,
                    steps = 89,
                    onValueChange = onFillAngleChanged,
                )
            } else if (!wholeFacet) FacetBrushSizeControl(brushRadiusDp, onBrushRadiusChanged)
            Text(
                stringResource(when {
                    connectedFill -> R.string.paint_connected_hint
                    wholeFacet -> R.string.paint_triangle_hint
                    else -> R.string.color_paint_hint
                }),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun FacetBrushSizeControl(
    radiusDp: Float,
    onRadiusChanged: (Float) -> Unit,
) {
    val label = stringResource(R.string.paint_brush_size)
    val percent = (
        (radiusDp - FACET_BRUSH_MIN_RADIUS_DP) /
            (FACET_BRUSH_MAX_RADIUS_DP - FACET_BRUSH_MIN_RADIUS_DP) * 100f
        ).roundToInt().coerceIn(0, 100)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Default.Brush,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = DuckyPalette.textMuted,
        )
        DuckySlider(
            value = radiusDp,
            onValueChange = {
                onRadiusChanged(it.coerceIn(FACET_BRUSH_MIN_RADIUS_DP, FACET_BRUSH_MAX_RADIUS_DP))
            },
            valueRange = FACET_BRUSH_MIN_RADIUS_DP..FACET_BRUSH_MAX_RADIUS_DP,
            steps = FACET_BRUSH_SIZE_STEPS,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .clearAndSetSemantics {
                    contentDescription = label
                    stateDescription = "$percent%"
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = radiusDp,
                        range = FACET_BRUSH_MIN_RADIUS_DP..FACET_BRUSH_MAX_RADIUS_DP,
                        steps = FACET_BRUSH_SIZE_STEPS,
                    )
                    setProgress { requestedValue ->
                        onRadiusChanged(
                            requestedValue.coerceIn(
                                FACET_BRUSH_MIN_RADIUS_DP,
                                FACET_BRUSH_MAX_RADIUS_DP,
                            ),
                        )
                        true
                    }
                }
                .focusable(),
        )
        Icon(
            Icons.Default.Brush,
            contentDescription = null,
            modifier = Modifier.size(26.dp),
            tint = WorkspaceAccent,
        )
    }
}

@Composable
private fun ObjectToolRail(
    history: (@Composable () -> Unit)?,
    canDuplicate: Boolean,
    onDuplicate: () -> Unit,
    transformGizmoMode: TransformGizmoMode,
    onTransformGizmoModeChanged: (TransformGizmoMode) -> Unit,
    onCompareFaces: () -> Unit,
    canAutoLay: Boolean,
    onLayOnFace: () -> Unit,
    onMeasure: () -> Unit,
    onBrimEars: () -> Unit,
    autoLaying: Boolean,
    editingBusy: Boolean,
    canPaintColor: Boolean,
    onMultiColorPaint: () -> Unit,
    onSupportPaint: () -> Unit,
    onVariableLayerHeight: () -> Unit,
    onMore: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .padding(horizontal = 12.dp)
            .widthIn(max = if (history == null) 296.dp else 390.dp)
            .fillMaxWidth()
            .glassSurface(DuckyRadius.control, DuckyPalette.glassControl)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (history != null) {
            history()
            Spacer(Modifier.width(1.dp).height(20.dp).background(DuckyPalette.hairline))
        }
        ModelTool(
            icon = Icons.Default.OpenWith,
            label = R.string.move_object,
            description = R.string.model_placement,
            enabled = !editingBusy,
            active = transformGizmoMode == TransformGizmoMode.MOVE,
            modifier = Modifier.weight(1f),
            onClick = { onTransformGizmoModeChanged(TransformGizmoMode.MOVE) },
        )
        ModelTool(
            icon = Icons.Default.AspectRatio,
            label = R.string.scale,
            enabled = !editingBusy,
            active = transformGizmoMode == TransformGizmoMode.SCALE,
            modifier = Modifier.weight(1f),
            onClick = { onTransformGizmoModeChanged(TransformGizmoMode.SCALE) },
        )
        ModelTool(
            icon = Icons.Default.AutoFixHigh,
            label = R.string.face_title,
            enabled = canAutoLay && !editingBusy,
            busy = autoLaying,
            modifier = Modifier.weight(1f),
            onClick = onCompareFaces,
        )
        ModelTool(
            icon = WorkspaceIcons.adjust,
            label = R.string.edit_model,
            enabled = !editingBusy,
            modifier = Modifier.weight(1f),
            onClick = onMore,
        )
        Box(Modifier.weight(1f)) {
            ModelTool(
                icon = Icons.Default.MoreHoriz,
                label = R.string.more_settings,
                enabled = !editingBusy,
                modifier = Modifier.fillMaxWidth(),
                onClick = { expanded = true },
            )
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                @Composable
                fun action(icon: ImageVector, label: Int, enabled: Boolean = true, onClick: () -> Unit) {
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        leadingIcon = { Icon(icon, null) },
                        enabled = enabled && !editingBusy,
                        onClick = {
                            expanded = false
                            onClick()
                        },
                    )
                }
                action(Icons.Default.VerticalAlignBottom, R.string.lay_on_face, onClick = onLayOnFace)
                action(Icons.Default.Straighten, R.string.measure_model, onClick = onMeasure)
                action(Icons.Default.Layers, R.string.variable_layer_height, onClick = onVariableLayerHeight)
                action(Icons.Default.Brush, R.string.paint_support, onClick = onSupportPaint)
                action(Icons.Default.AddBox, R.string.manual_brim_ears, onClick = onBrimEars)
                action(Icons.Default.Palette, R.string.paint_color, canPaintColor, onMultiColorPaint)
                HorizontalDivider()
                action(Icons.Default.ContentCopy, R.string.duplicate_object, canDuplicate, onDuplicate)
                action(Icons.Default.DeleteOutline, R.string.remove_model, onClick = onRemove)
            }
        }
    }
}

@Composable
private fun ModelTool(
    icon: ImageVector,
    label: Int,
    enabled: Boolean,
    modifier: Modifier,
    description: Int = label,
    active: Boolean? = null,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val state = stringResource(R.string.active_transform_mode)
    val tint = when {
        !enabled -> DuckyPalette.text.copy(alpha = 0.42f)
        active == true -> WorkspaceAccent
        else -> DuckyPalette.text
    }
    Column(
        modifier = modifier
            .clip(CircleShape)
            .background(if (active == true) WorkspaceAccent.copy(alpha = 0.11f) else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                if (active != null) selected = active
                if (active == true) stateDescription = state
            }
            .heightIn(min = 48.dp)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(21.dp), strokeWidth = 2.dp)
        } else {
            Icon(icon, stringResource(description), Modifier.size(21.dp), tint = tint)
        }
        if (busy) {
            Text(
                stringResource(label),
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SliceSheet(
    draftScope: String,
    hasModel: Boolean,
    review: PlateReview?,
    prepareEnabled: Boolean,
    onSetup: (Boolean) -> Unit,
    onAdvisor: () -> Unit,
    onViewResult: (() -> Unit)?,
    compactProfiles: Boolean,
    profileShortcut: ProfileShortcut,
    onImport: () -> Unit,
    onAddShape: () -> Unit,
    options: SliceOptions,
    catalog: ProfileCatalog,
    bundledCatalogUnavailable: Boolean,
    recents: ProfileRecents,
    profileBusy: Boolean,
    importing: Boolean,
    projectEditActive: Boolean,
    projectEditCancellationRequested: Boolean,
    previewLoading: Boolean,
    slicing: Boolean,
    cancellationRequested: Boolean,
    progress: Int,
    batchProgress: PlateSliceBatchProgress?,
    printableCount: Int,
    pendingCount: Int,
    checking: Boolean,
    error: String?,
    onSlice: () -> Unit,
    onSliceAll: () -> Unit,
    onCancelSlice: () -> Unit,
    onCancelProjectEdit: () -> Unit,
    onOptionsChanged: (SliceOptions) -> Unit,
    onSavePrinter: (String, SliceOptions) -> Unit,
    onSaveFilament: (String, SliceOptions, Int) -> Unit,
    onSaveSlicing: (String, SliceOptions) -> Unit,
    onUpdatePrinter: (String, SliceOptions) -> Unit,
    onUpdateFilament: (String, SliceOptions, Int) -> Unit,
    onUpdateSlicing: (String, SliceOptions) -> Unit,
    onRenamePrinter: (String, String, SliceOptions) -> Unit,
    onRenameFilament: (String, String, SliceOptions) -> Unit,
    onRenameSlicing: (String, String, SliceOptions) -> Unit,
    onDeletePrinter: (String) -> Unit,
    onDeleteFilament: (String) -> Unit,
    onDeleteSlicing: (String) -> Unit,
    modifier: Modifier = Modifier,
    completedSave: ProfileEditorSaveApplied? = null,
) {
    var profileEditorVisible by remember { mutableStateOf(false) }
    val inlineEditing = LocalDockedProfileEditor.current && profileEditorVisible
    val floating = compactProfiles && !LocalDockedProfileEditor.current && error == null &&
        !slicing && !projectEditActive && !bundledCatalogUnavailable
    WorkspaceCard(modifier, scrollable = !inlineEditing, floating = floating) {
        ProfileSettings(
            draftScope = draftScope,
            compact = compactProfiles,
            floating = floating,
            shortcut = profileShortcut,
            onAdvisor = onAdvisor,
            advisorEnabled = prepareEnabled && !projectEditActive,
            options = options,
            catalog = catalog,
            bundledCatalogUnavailable = bundledCatalogUnavailable,
            recents = recents,
            enabled = !profileBusy && !slicing && !importing && !previewLoading,
            onOptionsChanged = onOptionsChanged,
            onSavePrinter = onSavePrinter,
            completedSave = completedSave,
            onEditorVisibilityChanged = { profileEditorVisible = it },
            onSaveFilament = onSaveFilament,
            onSaveSlicing = onSaveSlicing,
            onUpdatePrinter = onUpdatePrinter,
            onUpdateFilament = onUpdateFilament,
            onUpdateSlicing = onUpdateSlicing,
            onRenamePrinter = onRenamePrinter,
            onRenameFilament = onRenameFilament,
            onRenameSlicing = onRenameSlicing,
            onDeletePrinter = onDeletePrinter,
            onDeleteFilament = onDeleteFilament,
            onDeleteSlicing = onDeleteSlicing,
        )
        if (inlineEditing) return@WorkspaceCard
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        if (projectEditActive) {
            Text(stringResource(R.string.editing_model), fontWeight = FontWeight.SemiBold)
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = WorkspaceAccent,
            )
            TextButton(
                onClick = onCancelProjectEdit,
                enabled = !projectEditCancellationRequested,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (projectEditCancellationRequested) {
                            R.string.canceling_model_edit
                        } else {
                            R.string.cancel_model_edit
                        },
                    ),
                )
            }
        }
        if (slicing) {
            if (batchProgress?.workingPlate != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        batchProgress.workingPlate, Modifier.weight(1f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        stringResource(R.string.slicing_progress, batchProgress.workingPercent),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                AssistNote(stringResource(R.string.prep_queue_overall, batchProgress.current, batchProgress.total, progress))
            } else Text(
                if (batchProgress == null) {
                    stringResource(R.string.slicing_progress, progress)
                } else {
                    stringResource(
                        R.string.slicing_all_plates_progress,
                        batchProgress.current,
                        batchProgress.total,
                        progress,
                    )
                },
                fontWeight = FontWeight.SemiBold,
            )
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = WorkspaceAccent,
            )
            TextButton(
                onClick = onCancelSlice,
                enabled = !cancellationRequested,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (cancellationRequested) R.string.canceling_slice else R.string.cancel,
                    ),
                )
            }
        }
        if (slicing || projectEditActive) return@WorkspaceCard
        val enabled = !importing && !previewLoading
        val actionColors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = OnWorkspaceAccent,
        )
        if (hasModel) {
            val canSlice = enabled && !profileBusy && !checking && prepareEnabled
            val count = review?.issues?.size ?: 0
            val blocked = (review?.blockers ?: 0) > 0
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.35f) 1 else 2,
            ) {
                Button(
                    onClick = { onSetup(count > 0) },
                    enabled = prepareEnabled,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (floating) DuckyPalette.glassControl else DuckyPalette.raised,
                        contentColor = when {
                            blocked -> DuckyPalette.error
                            count > 0 -> DuckyPalette.warning
                            else -> DuckyPalette.text
                        },
                    ),
                ) {
                    Icon(
                        if (count > 0) Icons.Default.WarningAmber else Icons.Default.Tune,
                        null, Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (count > 0) stringResource(R.string.prep_checks_count, count)
                        else stringResource(R.string.prep_short),
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    )
                }
                Button(
                    onClick = onViewResult ?: onSlice, enabled = canSlice,
                    modifier = Modifier.weight(1.35f).heightIn(min = 52.dp).primaryGlass(canSlice),
                    shape = CircleShape, colors = actionColors,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        stringResource(when {
                            onViewResult != null -> R.string.prep_audit_completed
                            blocked -> R.string.prep_hard_stop
                            else -> R.string.slice_model
                        }), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                }
            }
            if (onViewResult != null) {
                TextButton(onClick = onSlice, enabled = canSlice, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.prep_slice_again))
                }
            }
            if (printableCount >= 2) {
                OutlinedButton(
                    onClick = onSliceAll, enabled = canSlice,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.GridView, null)
                    Spacer(Modifier.width(7.dp))
                    Text(
                        when {
                            checking -> stringResource(R.string.prep_check_batch, printableCount)
                            pendingCount == 0 -> stringResource(R.string.prep_refresh_all)
                            pendingCount < printableCount -> stringResource(R.string.prep_resume_count, pendingCount)
                            else -> stringResource(R.string.slice_all_plates)
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        } else {
            val stack = LocalDensity.current.fontScale > 1.25f
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = if (stack) 1 else 2,
            ) {
                Button(
                    onClick = onImport,
                    enabled = enabled,
                    modifier = Modifier.weight(1.25f).heightIn(min = 52.dp).primaryGlass(enabled),
                    shape = CircleShape,
                    contentPadding = PaddingValues(8.dp),
                    colors = actionColors,
                ) {
                    Icon(Icons.Default.Add, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.import_model), fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onAddShape,
                    enabled = enabled,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    shape = CircleShape,
                    contentPadding = PaddingValues(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (floating) DuckyPalette.glassControl else DuckyPalette.raised,
                        contentColor = DuckyPalette.text,
                    ),
                ) {
                    Icon(WorkspaceIcons.shape, null, Modifier.size(21.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.add_shape))
                }
            }
        }
    }
}

@Composable
private fun PreviewSheet(
    outcome: SliceOutcome?,
    importedSummary: PreviewSummary?,
    importedDisplayName: String?,
    imported: Boolean,
    importedColors: Int?,
    preview: GcodeLayerPreview?,
    filteredPreview: GcodeLayerPreview?,
    visibleTool: Int?,
    sequential: Boolean,
    onSetFilter: (Set<Int>, Int?, PreviewColorMode) -> Unit,
    onEstimate: () -> Unit,
    exceededLayer: Int?,
    onInspectCorrection: (Int) -> Unit,
    onMaximize: () -> Unit,
    onReslice: () -> Unit,
    stale: Boolean,
    loading: Boolean,
    failed: Boolean,
    onCloseGcode: () -> Unit,
    onShowAllRoles: () -> Unit,
    expanded: Boolean,
    onExpandedChanged: (Boolean) -> Unit,
    toolpathOpacity: Float,
    onToolpathOpacityChanged: (Float) -> Unit,
    toolpathDepthContrast: Float,
    onToolpathDepthContrastChanged: (Float) -> Unit,
    visibleToolpathRoles: Set<Int>,
    previewColorMode: PreviewColorMode,
    filamentColors: List<Int>,
    layerFilamentColors: List<Int>,
    layerPauseEvents: LayerPauseEvents,
    layerFilamentChanges: LayerFilamentChanges,
    layerCustomGCodeEvents: LayerCustomGCodeEvents,
    layerFilamentChangesAvailable: Boolean,
    printerTemplateGcode: String,
    onPreviewColorModeChanged: (PreviewColorMode) -> Unit,
    onToolpathRoleVisibilityChanged: (Int, Boolean) -> Unit,
    onLayerRangeSelected: (Int, Int) -> Unit,
    onAddLayerPause: (Int, Float) -> Unit,
    onRemoveLayerPause: (Float) -> Unit,
    onPutLayerFilamentChange: (Int, Float, Int) -> Unit,
    onRemoveLayerFilamentChange: (Float) -> Unit,
    onPutLayerCustomGCode: (LayerCustomGCodeEvent) -> Unit,
    onRemoveLayerCustomGCode: (Float) -> Unit,
    onGoToSlice: () -> Unit,
    onOpenGcode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .widthIn(max = 620.dp)
            .fillMaxWidth()
            .glassPanel(),
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = DuckyPalette.text,
        ),
        shape = RoundedCornerShape(DuckyRadius.panel),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val summary = importedSummary ?: outcome?.previewSummary()
            if (summary == null) {
                Text(stringResource(R.string.preview_requires_slice), fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onGoToSlice, colors = primaryButtonColors()) {
                        Text(stringResource(R.string.tab_slice))
                    }
                    OutlinedButton(onClick = onOpenGcode) {
                        Text(stringResource(R.string.open_gcode))
                    }
                }
                return@Column
            }
            if (importedDisplayName != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = importedDisplayName,
                        modifier = Modifier.weight(1f),
                        color = DuckyPalette.textMuted,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = onCloseGcode, enabled = !loading) {
                        Text(stringResource(R.string.close_gcode))
                    }
                }
            }
            PreviewSummaryHeader(
                summary = summary,
                activity = preview?.navigation?.activity,
                expanded = expanded,
                loading = loading,
                onToggle = { onExpandedChanged(!expanded) },
                onEstimate = onEstimate.takeUnless { stale },
                onMaximize = onMaximize.takeIf { preview != null && !stale && !failed },
                filters = {
                    if (preview != null && !stale) {
                        PreviewIsolationButton(
                            preview, visibleToolpathRoles, visibleTool, filamentColors, previewColorMode, importedColors,
                            onRange = onLayerRangeSelected,
                        ) { roles, tool, color ->
                            onSetFilter(roles, tool, color)
                            onExpandedChanged(false)
                        }
                    }
                },
            )
            if (!expanded && !stale) {
                if (preview == null && loading) {
                    Text(stringResource(R.string.loading_preview), color = DuckyPalette.textMuted)
                } else if (preview != null) {
                    PreviewLayerPicker(
                        preview, loading, imported, onLayerRangeSelected, visibleToolpathRoles, visibleTool,
                    )
                }
            }
            if (stale) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.preview_changes_pending), modifier = Modifier.weight(1f),
                        color = DuckyPalette.warning, style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onReslice, enabled = !loading) {
                        Text(stringResource(R.string.inspect_reslice))
                    }
                }
            }
            if (preview != null && !stale && !loading && !failed) {
                val gaps = preview.navigation?.activity?.gaps?.size ?: 0
                if (exceededLayer != null || (gaps > 0 && preview.isWholePrint)) {
                    TextButton(onClick = onEstimate, contentPadding = PaddingValues(horizontal = 3.dp)) {
                        Text(if (exceededLayer != null) stringResource(R.string.activity_bounds_mini, exceededLayer + 1)
                            else stringResource(R.string.activity_gap, gaps), color = DuckyPalette.warning)
                    }
                }
                if (preview.segments.isEmpty() && preview.surface == null) {
                    Text(stringResource(R.string.preview_empty_layer), color = DuckyPalette.warning)
                } else if (filteredPreview?.hasVisiblePaths(
                        visibleToolpathRoles, includeSurface = toolpathOpacity >= ToolpathMeshBuilder.EARLY_Z_OPACITY_THRESHOLD,
                    ) != true
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.inspect_filter_empty), modifier = Modifier.weight(1f),
                            color = DuckyPalette.warning, style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = onShowAllRoles) { Text(stringResource(R.string.inspect_filter_reset)) }
                    }
                }
            }
            val warnings = if (stale) emptySet() else outcome?.warnings.orEmpty()
            val correction = outcome?.topCorrection?.takeIf { !stale && it.layerIndex in 1 until outcome.layers }
            if (correction != null && !expanded) {
                CorrectionSummary(
                    outcome.output, correction,
                    preview?.startLayer?.takeIf { it == preview.endLayer },
                    enabled = !loading,
                    onInspect = onInspectCorrection,
                    onOverview = { onLayerRangeSelected(0, Int.MAX_VALUE) },
                )
            }
            val nonPlanarMessage = warnings.topFinishingMessage()
            if (nonPlanarMessage != null && correction == null) {
                Text(
                    stringResource(nonPlanarMessage),
                    color = DuckyPalette.warning,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (SliceWarningCode.NOZZLE_HARDNESS in warnings) {
                Text(
                    stringResource(R.string.nozzle_hardness_warning),
                    color = DuckyPalette.warning,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (failed && !loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.preview_error),
                        color = DuckyPalette.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onLayerRangeSelected(0, 0) }) {
                        Text(stringResource(R.string.preview_retry_first))
                    }
                }
            }
            if (expanded && !stale && !failed) {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (loading) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                Modifier.size(22.dp),
                                color = WorkspaceAccent,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.loading_preview))
                        }
                    }
                    if (preview != null) {
                        PreviewControls(
                            preview = preview,
                            filamentColors = filamentColors,
                            layerFilamentColors = layerFilamentColors,
                            layerPauseEvents = layerPauseEvents,
                            layerFilamentChanges = layerFilamentChanges,
                            layerCustomGCodeEvents = layerCustomGCodeEvents,
                            layerFilamentChangesAvailable = layerFilamentChangesAvailable,
                            printerTemplateAvailable = printerTemplateGcode.isNotBlank(),
                            literalToolNumbers = imported,
                            inlineFilters = false,
                            layerEventsEditable = !imported && !sequential && !preview.sequentialOrder,
                            sequentialOrder = sequential || preview.sequentialOrder,
                            toolpathOpacity = toolpathOpacity,
                            onToolpathOpacityChanged = onToolpathOpacityChanged,
                            toolpathDepthContrast = toolpathDepthContrast,
                            onToolpathDepthContrastChanged = onToolpathDepthContrastChanged,
                            visibleToolpathRoles = visibleToolpathRoles,
                            previewColorMode = previewColorMode,
                            onPreviewColorModeChanged = onPreviewColorModeChanged,
                            onToolpathRoleVisibilityChanged = onToolpathRoleVisibilityChanged,
                            onLayerRangeSelected = onLayerRangeSelected,
                            onAddLayerPause = onAddLayerPause,
                            onRemoveLayerPause = onRemoveLayerPause,
                            onPutLayerFilamentChange = onPutLayerFilamentChange,
                            onRemoveLayerFilamentChange = onRemoveLayerFilamentChange,
                            onPutLayerCustomGCode = onPutLayerCustomGCode,
                            onRemoveLayerCustomGCode = onRemoveLayerCustomGCode,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewSummaryHeader(
    summary: PreviewSummary,
    activity: LayerActivity?,
    expanded: Boolean,
    loading: Boolean,
    onToggle: () -> Unit,
    onEstimate: (() -> Unit)?,
    onMaximize: (() -> Unit)?,
    filters: @Composable () -> Unit,
) {
    val durationText = when {
        summary.duration == null -> stringResource(R.string.activity_summary)
        summary.duration.underOneMinute -> stringResource(R.string.duration_under_one_minute)
        summary.duration.hours > 0 -> stringResource(
            R.string.duration_hours_minutes,
            summary.duration.hours,
            summary.duration.minutes,
        )
        else -> stringResource(R.string.duration_minutes, summary.duration.minutes)
    }
    val filamentText = when {
        summary.filamentGrams != null && summary.filamentMeters != null -> stringResource(
            R.string.filament_usage_compact, summary.filamentGrams, summary.filamentMeters,
        )
        summary.filamentGrams != null -> summary.filamentGrams.shortMm() + " g"
        summary.filamentMeters != null -> summary.filamentMeters.shortMm() + " m"
        activity != null -> stringResource(R.string.activity_movements,
            java.text.NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0]).format(activity.total))
        else -> null
    }
    val toggleDescription = stringResource(
        if (expanded) R.string.collapse_preview_controls else R.string.expand_preview_controls,
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.weight(1f),
            onClick = { onEstimate?.invoke() },
            enabled = onEstimate != null,
            shape = RoundedCornerShape(16.dp),
            color = Color.Transparent,
            contentColor = DuckyPalette.text,
        ) {
            Row(
                Modifier.heightIn(min = 46.dp).padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(if (summary.duration == null) Icons.Default.Layers else Icons.Default.Schedule,
                            stringResource(R.string.inspect_show_estimate),
                            modifier = Modifier.size(16.dp), tint = WorkspaceAccent)
                        Text(
                            durationText, maxLines = 1, style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold, overflow = TextOverflow.Ellipsis,
                        )
                        if (onEstimate != null) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = WorkspaceAccent)
                        }
                    }
                    if (filamentText != null) Text(filamentText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = DuckyPalette.textMuted, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), color = WorkspaceAccent, strokeWidth = 2.dp)
        }
        filters()
        if (onMaximize != null) IconButton(onClick = onMaximize, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Default.Fullscreen, stringResource(R.string.replay_full))
        }
        IconButton(onClick = onToggle, modifier = Modifier.size(44.dp)) {
            Icon(
                if (expanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                contentDescription = toggleDescription, tint = DuckyPalette.text,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun PreviewControls(
    preview: GcodeLayerPreview,
    filamentColors: List<Int> = DefaultFilamentColors,
    layerFilamentColors: List<Int> = filamentColors,
    layerPauseEvents: LayerPauseEvents = LayerPauseEvents(),
    layerFilamentChanges: LayerFilamentChanges = LayerFilamentChanges(),
    layerCustomGCodeEvents: LayerCustomGCodeEvents = LayerCustomGCodeEvents(),
    layerFilamentChangesAvailable: Boolean = false,
    printerTemplateAvailable: Boolean = false,
    layerEventsEditable: Boolean = true,
    literalToolNumbers: Boolean = false,
    inlineFilters: Boolean = true,
    sequentialOrder: Boolean = false,
    toolpathOpacity: Float,
    onToolpathOpacityChanged: (Float) -> Unit,
    toolpathDepthContrast: Float,
    onToolpathDepthContrastChanged: (Float) -> Unit,
    visibleToolpathRoles: Set<Int>,
    previewColorMode: PreviewColorMode,
    onPreviewColorModeChanged: (PreviewColorMode) -> Unit,
    onToolpathRoleVisibilityChanged: (Int, Boolean) -> Unit,
    onLayerRangeSelected: (Int, Int) -> Unit,
    onAddLayerPause: (Int, Float) -> Unit = { _, _ -> },
    onRemoveLayerPause: (Float) -> Unit = {},
    onPutLayerFilamentChange: (Int, Float, Int) -> Unit = { _, _, _ -> },
    onRemoveLayerFilamentChange: (Float) -> Unit = {},
    onPutLayerCustomGCode: (LayerCustomGCodeEvent) -> Unit = {},
    onRemoveLayerCustomGCode: (Float) -> Unit = {},
) {
    val lastLayerIndex = (preview.layerCount - 1).coerceAtLeast(0)
    val safeStartLayer = preview.startLayer.coerceIn(0, lastLayerIndex)
    val safeEndLayer = preview.endLayer.coerceIn(safeStartLayer, lastLayerIndex)
    var selectedRange by remember(safeStartLayer, safeEndLayer, preview.layerCount) {
        mutableStateOf(safeStartLayer.toFloat()..safeEndLayer.toFloat())
    }
    var filamentChangeTarget by remember(preview.layerCount) {
        mutableStateOf<Pair<Int, Float>?>(null)
    }
    var customGCodeTarget by remember(preview.layerCount) {
        mutableStateOf<Pair<Int, Float>?>(null)
    }
    var customGCodeDraft by rememberSaveable { mutableStateOf("") }
    val rangeColors = duckySliderColors()
    val toolpathVisibilityLabel = stringResource(R.string.toolpath_visibility_control)
    val toolpathVisibilityState = stringResource(
        R.string.percent_value,
        (toolpathOpacity * 100).roundToInt(),
    )
    val toolpathDepthLabel = stringResource(R.string.toolpath_depth_contrast_control)
    val toolpathDepthState = stringResource(
        R.string.percent_value,
        (toolpathDepthContrast * 100).roundToInt(),
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (inlineFilters) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.preview_color_mode),
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelLarge,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PreviewColorMode.entries.forEach { mode ->
                    val selected = previewColorMode == mode
                    val label = stringResource(
                        if (mode == PreviewColorMode.FEATURE) {
                            R.string.preview_color_feature
                        } else {
                            R.string.preview_color_filament
                        },
                    )
                    Surface(
                        onClick = { onPreviewColorModeChanged(mode) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) WorkspaceAccent else DuckyPalette.raised,
                        contentColor = if (selected) OnWorkspaceAccent else DuckyPalette.text,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(label, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                when {
                    selectedRange.start.roundToInt() == selectedRange.endInclusive.roundToInt() ->
                        stringResource(R.string.preview_layer_number, selectedRange.start.roundToInt() + 1, preview.layerCount)
                    selectedRange.start.roundToInt() == 0 && selectedRange.endInclusive.roundToInt() == preview.layerCount - 1 ->
                        stringResource(R.string.preview_layer_count, preview.layerCount)
                    else -> stringResource(
                        R.string.inspect_range, selectedRange.start.roundToInt() + 1,
                        selectedRange.endInclusive.roundToInt() + 1, preview.layerCount,
                    )
                },
                modifier = Modifier.weight(1f),
                fontWeight = FontWeight.SemiBold,
            )
            val firstHeight = preview.navigationHeight(selectedRange.start.roundToInt())
            val lastHeight = preview.navigationHeight(selectedRange.endInclusive.roundToInt())
            Text(
                when {
                    firstHeight == null || lastHeight == null -> stringResource(R.string.z_range, preview.minZMm, preview.maxZMm)
                    firstHeight == lastHeight -> stringResource(R.string.inspect_z, firstHeight.shortMm())
                    else -> stringResource(R.string.inspect_z_span, firstHeight.shortMm(), lastHeight.shortMm())
                },
                color = DuckyPalette.textMuted, style = MaterialTheme.typography.labelLarge,
            )
        }
        if (preview.layerCount > 1) {
            val startLayerLabel = stringResource(R.string.first_visible_layer)
            val endLayerLabel = stringResource(R.string.last_visible_layer)
            val startLayerState = stringResource(
                R.string.layer_position,
                selectedRange.start.roundToInt() + 1,
                preview.layerCount,
            )
            val endLayerState = stringResource(
                R.string.layer_position,
                selectedRange.endInclusive.roundToInt() + 1,
                preview.layerCount,
            )
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                RangeSlider(
                    value = selectedRange,
                    onValueChange = { selectedRange = it },
                    onValueChangeFinished = {
                        onLayerRangeSelected(
                            selectedRange.start.roundToInt(),
                            selectedRange.endInclusive.roundToInt(),
                        )
                    },
                    modifier = Modifier.clearAndSetSemantics { },
                    valueRange = 0f..lastLayerIndex.toFloat(),
                    colors = rangeColors,
                    steps = 0,
                )

                val accessibilityThumbSize = 48.dp
                val accessibilityTrackWidth = (maxWidth - accessibilityThumbSize).coerceAtLeast(0.dp)
                val rangeMaximum = lastLayerIndex.toFloat()
                val startFraction = (selectedRange.start / rangeMaximum).coerceIn(0f, 1f)
                val endFraction = (selectedRange.endInclusive / rangeMaximum).coerceIn(0f, 1f)

                Box(
                    Modifier
                        .offset(x = accessibilityTrackWidth * startFraction)
                        .size(accessibilityThumbSize)
                        .semantics {
                            contentDescription = startLayerLabel
                            stateDescription = startLayerState
                            progressBarRangeInfo = ProgressBarRangeInfo(
                                current = selectedRange.start,
                                range = 0f..rangeMaximum,
                            )
                            setProgress { requestedValue ->
                                val nextStart = requestedValue
                                    .roundToInt()
                                    .coerceIn(0, selectedRange.endInclusive.roundToInt())
                                    .toFloat()
                                selectedRange = nextStart..selectedRange.endInclusive
                                onLayerRangeSelected(
                                    nextStart.roundToInt(),
                                    selectedRange.endInclusive.roundToInt(),
                                )
                                true
                            }
                        }
                        .focusable(),
                )
                Box(
                    Modifier
                        .offset(x = accessibilityTrackWidth * endFraction)
                        .size(accessibilityThumbSize)
                        .semantics {
                            contentDescription = endLayerLabel
                            stateDescription = endLayerState
                            progressBarRangeInfo = ProgressBarRangeInfo(
                                current = selectedRange.endInclusive,
                                range = 0f..rangeMaximum,
                            )
                            setProgress { requestedValue ->
                                val nextEnd = requestedValue
                                    .roundToInt()
                                    .coerceIn(selectedRange.start.roundToInt(), lastLayerIndex)
                                    .toFloat()
                                selectedRange = selectedRange.start..nextEnd
                                onLayerRangeSelected(
                                    selectedRange.start.roundToInt(),
                                    nextEnd.roundToInt(),
                                )
                                true
                            }
                        }
                        .focusable(),
                )
            }
        }
        if (sequentialOrder) AssistNote(stringResource(R.string.inspect_by_object))
        if (layerEventsEditable) {
        val selectedLayerIndex = selectedRange.endInclusive.roundToInt()
        val selectedLayerZ = preview.printZForLayer(selectedLayerIndex)
        val selectedPause = selectedLayerZ?.let(layerPauseEvents::eventAt)
        val selectedFilamentChange = selectedLayerZ?.let(layerFilamentChanges::changeAt)
        val selectedCustomGCode = selectedLayerZ?.let(layerCustomGCodeEvents::eventAt)
        Button(
            onClick = {
                selectedLayerZ?.let { printZ ->
                    if (selectedPause == null) {
                        onAddLayerPause(selectedLayerIndex, printZ)
                    } else {
                        onRemoveLayerPause(printZ)
                    }
                }
            },
            enabled = selectedLayerZ != null &&
                (selectedPause != null || layerPauseEvents.values.size < LayerPauseEvents.MAX_EVENTS),
            modifier = Modifier.fillMaxWidth(),
            colors = if (selectedPause == null) primaryButtonColors() else ButtonDefaults.buttonColors(
                containerColor = DuckyPalette.raised,
                contentColor = DuckyPalette.text,
            ),
        ) {
            Icon(
                if (selectedPause == null) Icons.Default.PauseCircle else Icons.Default.DeleteOutline,
                null,
            )
            Spacer(Modifier.width(7.dp))
            Text(
                stringResource(
                    if (selectedPause == null) R.string.add_layer_pause else R.string.remove_layer_pause,
                    selectedLayerIndex + 1,
                ),
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (layerFilamentChangesAvailable) {
            Button(
                onClick = {
                    selectedLayerZ?.let { printZ ->
                        filamentChangeTarget = selectedLayerIndex to printZ
                    }
                },
                enabled = selectedLayerZ != null &&
                    (selectedFilamentChange != null ||
                        layerFilamentChanges.values.size < LayerFilamentChanges.MAX_EVENTS),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DuckyPalette.raised,
                    contentColor = DuckyPalette.text,
                ),
            ) {
                Icon(Icons.Default.Palette, null)
                Spacer(Modifier.width(7.dp))
                Text(
                    stringResource(
                        if (selectedFilamentChange == null) {
                            R.string.add_layer_filament_change
                        } else {
                            R.string.edit_layer_filament_change
                        },
                        selectedLayerIndex + 1,
                    ),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        } else if (layerFilamentChanges.values.isNotEmpty()) {
            Text(
                stringResource(R.string.layer_filament_change_unavailable),
                color = DuckyPalette.warning,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Button(
            onClick = {
                selectedLayerZ?.let { printZ ->
                    customGCodeDraft = selectedCustomGCode
                        ?.takeIf { it.kind == LayerCustomGCodeKind.CUSTOM }
                        ?.gcode
                        .orEmpty()
                    customGCodeTarget = selectedLayerIndex to printZ
                }
            },
            enabled = selectedLayerZ != null &&
                (selectedCustomGCode != null ||
                    layerCustomGCodeEvents.values.size < LayerCustomGCodeEvents.MAX_EVENTS),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = DuckyPalette.raised,
                contentColor = DuckyPalette.text,
            ),
        ) {
            Icon(Icons.Default.Edit, null)
            Spacer(Modifier.width(7.dp))
            Text(
                stringResource(
                    if (selectedCustomGCode == null) {
                        R.string.add_layer_custom_gcode
                    } else {
                        R.string.edit_layer_custom_gcode
                    },
                    selectedLayerIndex + 1,
                ),
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (layerPauseEvents.values.isNotEmpty()) {
            Text(
                stringResource(R.string.saved_layer_pauses, layerPauseEvents.values.size),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
            layerPauseEvents.values.forEach { event ->
                val removeDescription = stringResource(
                    R.string.remove_layer_pause_height,
                    event.printZMm,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.layer_pause_height, event.printZMm),
                        modifier = Modifier.weight(1f),
                        color = DuckyPalette.text,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    IconButton(
                        onClick = { onRemoveLayerPause(event.printZMm) },
                        modifier = Modifier.semantics {
                            contentDescription = removeDescription
                        },
                    ) {
                        Icon(Icons.Default.DeleteOutline, null)
                    }
                }
            }
        }
        if (layerFilamentChanges.values.isNotEmpty()) {
            Text(
                stringResource(
                    R.string.saved_layer_filament_changes,
                    layerFilamentChanges.values.size,
                ),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
            layerFilamentChanges.values.forEach { change ->
                val removeDescription = stringResource(
                    R.string.remove_layer_filament_change_height,
                    change.printZMm,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        modifier = Modifier.size(18.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = filamentSlotColor(change.filamentSlot, layerFilamentColors),
                    ) {}
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            R.string.layer_filament_change_height,
                            change.printZMm,
                            change.filamentSlot + 1,
                        ),
                        modifier = Modifier.weight(1f),
                        color = DuckyPalette.text,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    IconButton(
                        onClick = { onRemoveLayerFilamentChange(change.printZMm) },
                        modifier = Modifier.semantics {
                            contentDescription = removeDescription
                        },
                    ) {
                        Icon(Icons.Default.DeleteOutline, null)
                    }
                }
            }
        }
        if (layerCustomGCodeEvents.values.isNotEmpty()) {
            Text(
                stringResource(
                    R.string.saved_layer_custom_gcodes,
                    layerCustomGCodeEvents.values.size,
                ),
                color = DuckyPalette.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
            layerCustomGCodeEvents.values.forEach { event ->
                val removeDescription = stringResource(
                    R.string.remove_layer_custom_gcode_height,
                    event.printZMm,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.layer_custom_gcode_height, event.printZMm),
                            color = DuckyPalette.text,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            if (event.kind == LayerCustomGCodeKind.PRINTER_TEMPLATE) {
                                stringResource(R.string.printer_gcode_template)
                            } else {
                                event.gcode.lineSequence().first()
                            },
                            color = DuckyPalette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    IconButton(
                        onClick = { onRemoveLayerCustomGCode(event.printZMm) },
                        modifier = Modifier.semantics { contentDescription = removeDescription },
                    ) {
                        Icon(Icons.Default.DeleteOutline, null)
                    }
                }
            }
        }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.toolpath_opacity, (toolpathOpacity * 100).roundToInt()),
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge,
                )
                DuckySlider(
                    value = toolpathOpacity,
                    onValueChange = onToolpathOpacityChanged,
                    modifier = Modifier.semantics {
                        contentDescription = toolpathVisibilityLabel
                        stateDescription = toolpathVisibilityState
                    },
                    valueRange = 0.3f..1f,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(
                        R.string.toolpath_depth_contrast,
                        (toolpathDepthContrast * 100).roundToInt(),
                    ),
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge,
                )
                DuckySlider(
                    value = toolpathDepthContrast,
                    onValueChange = onToolpathDepthContrastChanged,
                    modifier = Modifier.semantics {
                        contentDescription = toolpathDepthLabel
                        stateDescription = toolpathDepthState
                    },
                    valueRange = 0f..1f,
                )
            }
        }
        if (previewColorMode == PreviewColorMode.FILAMENT) {
            Text(
                stringResource(R.string.preview_filaments),
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelLarge,
            )
            preview.toolSegmentCounts.indices
                .filter { preview.toolSegmentCounts[it] > 0 }
                .chunked(2)
                .forEach { tools ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        tools.forEach { tool ->
                            Row(
                                modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    modifier = Modifier.size(width = 18.dp, height = 6.dp),
                                    color = filamentSlotColor(tool, filamentColors),
                                    shape = RoundedCornerShape(50),
                                ) {}
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    if (literalToolNumbers) "T$tool" else stringResource(R.string.preview_filament_number, tool + 1),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = DuckyPalette.text,
                                )
                            }
                        }
                        if (tools.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
        }
        if (inlineFilters) Text(
            stringResource(R.string.preview_visible_features),
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelLarge,
        )
        if (inlineFilters) ToolpathStyles.chunked(2).forEach { rowStyles ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowStyles.forEach { style ->
                    val visible = style.code in visibleToolpathRoles
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .toggleable(
                                value = visible,
                                role = Role.Checkbox,
                                onValueChange = { nextVisible ->
                                    onToolpathRoleVisibilityChanged(style.code, nextVisible)
                                },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier.size(width = 18.dp, height = 6.dp),
                            color = if (visible) style.color else Color(0xFF62635F),
                            shape = RoundedCornerShape(50),
                        ) {}
                        Spacer(Modifier.width(7.dp))
                        Text(
                            stringResource(style.label),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (visible) DuckyPalette.text else DuckyPalette.textMuted,
                        )
                    }
                }
            }
        }
    }
    filamentChangeTarget?.let { (layerIndex, printZMm) ->
        AlertDialog(
            onDismissRequest = { filamentChangeTarget = null },
            title = { Text(stringResource(R.string.choose_layer_filament)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    layerFilamentColors.forEachIndexed { slot, _ ->
                        TextButton(
                            onClick = {
                                onPutLayerFilamentChange(layerIndex, printZMm, slot)
                                filamentChangeTarget = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Surface(
                                modifier = Modifier.size(22.dp),
                                shape = RoundedCornerShape(7.dp),
                                color = filamentSlotColor(slot, layerFilamentColors),
                            ) {}
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.preview_filament_number, slot + 1),
                                modifier = Modifier.weight(1f),
                                color = DuckyPalette.text,
                            )
                            if (layerFilamentChanges.changeAt(printZMm)?.filamentSlot == slot) {
                                Text(
                                    stringResource(R.string.current_selection),
                                    color = Color(0xFFFFCF40),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { filamentChangeTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    customGCodeTarget?.let { target ->
        val normalized = normalizedLayerCustomGCode(customGCodeDraft)
        val valid = runCatching {
            LayerCustomGCodeEvent(printZMm = target.second, gcode = normalized)
        }.isSuccess
        AlertDialog(
            onDismissRequest = {
                customGCodeTarget = null
                customGCodeDraft = ""
            },
            title = { Text(stringResource(R.string.layer_custom_gcode_title, target.first + 1)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customGCodeDraft,
                        onValueChange = { customGCodeDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.gcode)) },
                        placeholder = { Text(stringResource(R.string.layer_custom_gcode_example)) },
                        supportingText = { Text(stringResource(R.string.layer_custom_gcode_limits)) },
                        isError = customGCodeDraft.isNotEmpty() && !valid,
                        minLines = 3,
                        maxLines = 10,
                    )
                    if (printerTemplateAvailable) {
                        OutlinedButton(
                            onClick = {
                                onPutLayerCustomGCode(
                                    LayerCustomGCodeEvent(
                                        target.second,
                                        "",
                                        LayerCustomGCodeKind.PRINTER_TEMPLATE,
                                    ),
                                )
                                customGCodeTarget = null
                                customGCodeDraft = ""
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.use_printer_gcode_template))
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        customGCodeTarget = null
                        customGCodeDraft = ""
                    },
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = valid,
                    onClick = {
                        onPutLayerCustomGCode(
                            LayerCustomGCodeEvent(target.second, normalized),
                        )
                        customGCodeTarget = null
                        customGCodeDraft = ""
                    },
                ) {
                    Text(stringResource(R.string.layer_custom_gcode_apply))
                }
            },
        )
    }
}

@Composable
private fun ProjectSheet(
    objects: List<ProjectObject>,
    plates: List<ProjectPlate>,
    selectedPlateId: String,
    replacementConfirmationRequired: Boolean,
    selectedObjectId: String?,
    outcome: SliceOutcome?,
    busy: Boolean,
    importing: Boolean,
    exporting: Boolean,
    cancellationRequested: Boolean,
    linkedProjectName: String?,
    linkedProjectDirty: Boolean,
    recentProjectDocuments: List<LinkedProjectDocument>,
    onObjectSelected: (String) -> Unit,
    canDuplicateObject: Boolean,
    onDuplicateObject: (String) -> Unit,
    onRenameObject: (String, String) -> Unit,
    onCopyObjectToPlate: (String, String) -> Unit,
    onMoveObjectToPlate: (String, String) -> Unit,
    onRemoveObject: (String) -> Unit,
    onNewProject: () -> Unit,
    onOpenProject: () -> Unit,
    onOpenRecentProject: (LinkedProjectDocument) -> Unit,
    onForgetRecentProject: (LinkedProjectDocument) -> Unit,
    onSaveProject: (Boolean) -> Unit,
    onShareProject: () -> Unit,
    onCancelProjectImport: () -> Unit,
    onCancelProjectExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmReplacement by remember { mutableStateOf(false) }
    var recentReplacement by remember { mutableStateOf<LinkedProjectDocument?>(null) }
    var recentMenuUri by remember { mutableStateOf<String?>(null) }
    var confirmNewProject by remember { mutableStateOf(false) }
    var objectMenuId by remember { mutableStateOf<String?>(null) }
    var renameObjectId by remember { mutableStateOf<String?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var copyObjectId by remember { mutableStateOf<String?>(null) }
    var moveObjectId by remember { mutableStateOf<String?>(null) }
    var removeObjectId by remember { mutableStateOf<String?>(null) }
    var saveMenuExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(busy, importing, exporting) {
        if (busy || importing || exporting) {
            saveMenuExpanded = false
            recentReplacement = null
            recentMenuUri = null
        }
    }
    WorkspaceCard(modifier) {
        Text(
            stringResource(R.string.tab_project),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            when (objects.size) {
                0 -> stringResource(R.string.no_model)
                1 -> stringResource(R.string.single_object)
                else -> stringResource(R.string.object_count, objects.size)
            },
            color = DuckyPalette.textMuted,
        )
        linkedProjectName?.let { name ->
            Text(
                stringResource(R.string.linked_project_file, name),
                color = DuckyPalette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (linkedProjectDirty) {
                Text(
                    stringResource(R.string.linked_project_unsaved),
                    color = WorkspaceAccent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (recentProjectDocuments.isNotEmpty()) {
            Text(
                stringResource(R.string.recent_projects),
                modifier = Modifier.semantics { heading() },
                fontWeight = FontWeight.SemiBold,
            )
            recentProjectDocuments.forEach { document ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = {
                            if (replacementConfirmationRequired) {
                                recentReplacement = document
                            } else {
                                onOpenRecentProject(document)
                            }
                        },
                        enabled = !busy && !importing && !exporting,
                        color = DuckyPalette.raised,
                        contentColor = DuckyPalette.text,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.History, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                document.displayName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { recentMenuUri = document.uri },
                            enabled = !busy && !importing && !exporting,
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                stringResource(
                                    R.string.recent_project_actions,
                                    document.displayName,
                                ),
                            )
                        }
                        DropdownMenu(
                            expanded = recentMenuUri == document.uri,
                            onDismissRequest = { recentMenuUri = null },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.remove_recent_project)) },
                                leadingIcon = {
                                    Icon(Icons.Default.Close, contentDescription = null)
                                },
                                onClick = {
                                    recentMenuUri = null
                                    onForgetRecentProject(document)
                                },
                            )
                        }
                    }
                }
            }
        }
        objects.forEach { projectObject ->
            val selected = projectObject.id == selectedObjectId
            val displayName = projectObject.primaryModelPart.model.fileName
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { onObjectSelected(projectObject.id) },
                    color = if (selected) {
                        WorkspaceAccent.copy(alpha = 0.18f)
                    } else {
                        Color.Transparent
                    },
                    contentColor = if (selected) WorkspaceAccent else DuckyPalette.text,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        displayName,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    IconButton(
                        onClick = {
                            onObjectSelected(projectObject.id)
                            objectMenuId = projectObject.id
                        },
                        enabled = !busy && !importing && !exporting,
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            stringResource(R.string.object_actions, displayName),
                        )
                    }
                    DropdownMenu(
                        expanded = objectMenuId == projectObject.id,
                        onDismissRequest = { objectMenuId = null },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename_object)) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = {
                                objectMenuId = null
                                renameObjectId = projectObject.id
                                renameValue = displayName
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.duplicate_object)) },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                            enabled = canDuplicateObject,
                            onClick = {
                                objectMenuId = null
                                onDuplicateObject(projectObject.id)
                            },
                        )
                        if (plates.size > 1) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.copy_to_plate)) },
                                leadingIcon = {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                                },
                                enabled = canDuplicateObject,
                                onClick = {
                                    objectMenuId = null
                                    copyObjectId = projectObject.id
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.move_object)) },
                                leadingIcon = {
                                    Icon(Icons.Default.OpenWith, contentDescription = null)
                                },
                                onClick = {
                                    objectMenuId = null
                                    moveObjectId = projectObject.id
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.remove_model)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    tint = DuckyPalette.error,
                                )
                            },
                            onClick = {
                                objectMenuId = null
                                removeObjectId = projectObject.id
                            },
                        )
                    }
                }
            }
        }
        Text(
            if (outcome == null) stringResource(R.string.no_gcode) else stringResource(R.string.gcode_ready),
            color = if (outcome == null) DuckyPalette.textMuted else WorkspaceAccent,
        )
        Button(
            onClick = { confirmNewProject = true },
            enabled = replacementConfirmationRequired && !busy && !importing && !exporting,
            colors = ButtonDefaults.buttonColors(
                containerColor = DuckyPalette.raised,
                contentColor = DuckyPalette.text,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.AddBox, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.new_project))
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    when {
                        importing -> onCancelProjectImport()
                        replacementConfirmationRequired -> confirmReplacement = true
                        else -> onOpenProject()
                    }
                },
                enabled = if (importing) !cancellationRequested else !busy && !exporting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DuckyPalette.raised,
                    contentColor = DuckyPalette.text,
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                if (importing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = DuckyPalette.text,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.Default.FileOpen, contentDescription = null)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(
                        when {
                            cancellationRequested && importing -> R.string.canceling_project_import
                            importing -> R.string.cancel_project_import
                            else -> R.string.open_project
                        },
                    ),
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        if (exporting) onCancelProjectExport() else onSaveProject(false)
                    },
                    enabled = if (exporting) !cancellationRequested else !busy && !importing,
                    colors = primaryButtonColors(),
                    shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    if (exporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = OnWorkspaceAccent,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.Default.SaveAlt, contentDescription = null)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            when {
                                cancellationRequested -> R.string.canceling_project_export
                                exporting -> R.string.cancel_project_export
                                else -> R.string.save_project
                            },
                        ),
                    )
                }
                Box {
                    Button(
                        onClick = { saveMenuExpanded = true },
                        enabled = !busy && !importing && !exporting,
                        colors = primaryButtonColors(),
                        shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Default.ExpandMore, stringResource(R.string.project_save_options))
                    }
                    DropdownMenu(
                        expanded = saveMenuExpanded,
                        onDismissRequest = { saveMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.save_project_as)) },
                            leadingIcon = { Icon(Icons.Default.SaveAlt, contentDescription = null) },
                            onClick = {
                                saveMenuExpanded = false
                                onSaveProject(true)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share_project)) },
                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                            onClick = {
                                saveMenuExpanded = false
                                onShareProject()
                            },
                        )
                    }
                }
            }
        }
    }
    if (confirmReplacement) {
        ProjectReplacementDialog(
            linkedProjectName = linkedProjectName,
            linkedProjectDirty = linkedProjectDirty,
            onConfirm = {
                confirmReplacement = false
                onOpenProject()
            },
            onDismiss = { confirmReplacement = false },
        )
    }
    recentReplacement?.let { document ->
        ProjectReplacementDialog(
            linkedProjectName = linkedProjectName,
            linkedProjectDirty = linkedProjectDirty,
            onConfirm = {
                recentReplacement = null
                onOpenRecentProject(document)
            },
            onDismiss = { recentReplacement = null },
        )
    }
    if (confirmNewProject) {
        AlertDialog(
            onDismissRequest = { confirmNewProject = false },
            title = { Text(stringResource(R.string.new_project_title)) },
            text = {
                Text(
                    if (linkedProjectDirty && linkedProjectName != null) {
                        stringResource(R.string.new_project_unsaved_body, linkedProjectName)
                    } else {
                        stringResource(R.string.new_project_body)
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmNewProject = false
                        onNewProject()
                    },
                    colors = primaryButtonColors(),
                ) {
                    Text(stringResource(R.string.start_new_project))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmNewProject = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    val renameTarget = objects.firstOrNull { it.id == renameObjectId }
    if (renameTarget != null) {
        val currentName = renameTarget.primaryModelPart.model.fileName
        val normalizedName = normalizedProjectObjectName(renameValue)
        AlertDialog(
            onDismissRequest = { renameObjectId = null },
            title = { Text(stringResource(R.string.rename_object)) },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    label = { Text(stringResource(R.string.object_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        renameObjectId = null
                        onRenameObject(renameTarget.id, requireNotNull(normalizedName))
                    },
                    enabled = normalizedName != null && normalizedName != currentName,
                    colors = primaryButtonColors(),
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameObjectId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    val copyTarget = objects.firstOrNull { it.id == copyObjectId }
    if (copyTarget != null) {
        AlertDialog(
            onDismissRequest = { copyObjectId = null },
            title = { Text(stringResource(R.string.copy_to_plate)) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    plates.forEachIndexed { index, plate ->
                        if (plate.id != selectedPlateId) {
                            Surface(
                                onClick = {
                                    copyObjectId = null
                                    onCopyObjectToPlate(copyTarget.id, plate.id)
                                },
                                color = DuckyPalette.raised,
                                contentColor = DuckyPalette.text,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    stringResource(R.string.plate_number, index + 1),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { copyObjectId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    val moveTarget = objects.firstOrNull { it.id == moveObjectId }
    if (moveTarget != null) {
        AlertDialog(
            onDismissRequest = { moveObjectId = null },
            title = { Text(stringResource(R.string.move_object)) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    plates.forEachIndexed { index, plate ->
                        if (plate.id != selectedPlateId) {
                            Surface(
                                onClick = {
                                    moveObjectId = null
                                    onMoveObjectToPlate(moveTarget.id, plate.id)
                                },
                                color = DuckyPalette.raised,
                                contentColor = DuckyPalette.text,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    stringResource(R.string.plate_number, index + 1),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { moveObjectId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    val removalTarget = objects.firstOrNull { it.id == removeObjectId }
    if (removalTarget != null) {
        val displayName = removalTarget.primaryModelPart.model.fileName
        AlertDialog(
            onDismissRequest = { removeObjectId = null },
            title = { Text(stringResource(R.string.remove_object_title)) },
            text = { Text(stringResource(R.string.remove_object_body, displayName)) },
            confirmButton = {
                Button(
                    onClick = {
                        removeObjectId = null
                        onRemoveObject(removalTarget.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFD9534F),
                        contentColor = Color.White,
                    ),
                ) {
                    Text(stringResource(R.string.remove_model))
                }
            },
            dismissButton = {
                TextButton(onClick = { removeObjectId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
internal fun ProjectReplacementDialog(
    linkedProjectName: String? = null,
    linkedProjectDirty: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.replace_project_title)) },
        text = {
            Text(
                if (linkedProjectDirty && linkedProjectName != null) {
                    stringResource(R.string.replace_project_unsaved_body, linkedProjectName)
                } else {
                    stringResource(R.string.replace_project_body)
                },
            )
        },
        confirmButton = {
            Button(onClick = onConfirm, colors = primaryButtonColors()) {
                Text(stringResource(R.string.open_project))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun WorkspaceCard(
    modifier: Modifier,
    scrollable: Boolean = true,
    floating: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier
            .then(if (scrollable) Modifier else Modifier.fillMaxHeight())
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .widthIn(max = 620.dp)
            .fillMaxWidth()
            .then(if (floating) Modifier else Modifier.glassPanel()),
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = DuckyPalette.text,
        ),
        shape = RoundedCornerShape(if (floating) 0.dp else DuckyRadius.panel),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = if (floating) 4.dp else 18.dp, vertical = if (floating) 6.dp else 16.dp)
                .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier.fillMaxHeight()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun primaryButtonColors() = ButtonDefaults.buttonColors(
    containerColor = WorkspaceAccent,
    contentColor = OnWorkspaceAccent,
)

@Composable
internal fun duckySliderColors() = SliderDefaults.colors(
    thumbColor = WorkspaceAccent,
    activeTrackColor = WorkspaceAccent,
    inactiveTrackColor = DuckyPalette.track,
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent,
)
