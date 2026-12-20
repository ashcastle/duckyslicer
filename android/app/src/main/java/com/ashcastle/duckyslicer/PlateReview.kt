package com.ashcastle.duckyslicer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sqrt

internal val ProjectPlate.layerEventCount: Int
    get() = layerPauseEvents.values.size + layerFilamentChanges.values.size + layerCustomGCodeEvents.values.size

internal enum class PrintFix {
    PLACE, FIT, ARRANGE, DROP, LAYER, THIN_LAYER, OBJECT, HEIGHT_RANGE, VARIABLE, SUPPORT, BRIM, VASE, BY_LAYER,
    EVENTS,
}

internal data class PrintIssue(
    val message: Int,
    val index: Int = -1,
    val other: Int = -1,
    val fix: PrintFix? = null,
    // True only where the same setting or geometry is rejected by the slicing path.
    val blocking: Boolean = false,
)

internal data class PlateReview(
    val bounds: List<PrintRect>,
    val issues: List<PrintIssue>,
    val conservative: Boolean,
) {
    val blockers = issues.count { it.blocking }
    val affected = issues.flatMap { listOf(it.index, it.other) }.filter { it >= 0 }.toSet()
}

internal fun SliceOptions.nozzleLayerRange() =
    maxOf(0.02f, printerProfile.minLayerHeight)..minOf(printerProfile.maxLayerHeight, nozzleDiameter * 0.9f)

internal fun SliceOptions.matchLayerRange(): SliceOptions? {
    val layers = nozzleLayerRange()
    val first = maxOf(0.02f, printerProfile.minLayerHeight)..minOf(printerProfile.maxLayerHeight, 1f)
    if (layers.isEmpty() || first.isEmpty()) return null
    return copy(layerHeight = layerHeight.coerceIn(layers), firstLayerHeight = firstLayerHeight.coerceIn(first))
}

/**
 * This is an aid to inspection, not a mesh repair or a support simulation.
 * Only score actual downward-facing triangles above the bed. Small bridges can
 * be printable unsupported, so this is always advisory. Ignore uncertain normals
 * on a decimated, tilted mesh where the true placement plane is not available.
 */
private fun ProjectObject.hasLowFaces(extents: PrintExtents, options: SliceOptions): Boolean {
    if (extents.conservative || transform.offsetZmm != 0f) return false
    val threshold = options.supportAngle.takeIf { it in 1f..89f } ?: 45f
    val limit = kotlin.math.cos(Math.toRadians(threshold.toDouble())).toFloat()
    val direction = if (transform.mirrorX xor transform.mirrorY xor transform.mirrorZ) -1f else 1f
    val basis = PlacementBasis(transform)
    val center = geometry().center
    val base = extents.lowZ + options.firstLayerHeight.coerceAtLeast(0.05f)
    val minimum = maxOf(4f, options.nozzleDiameter * options.nozzleDiameter * 25f)
    var projectedArea = 0f
    for (volume in volumes) {
        if (volume.role != ProjectVolumeRole.MODEL_PART) continue
        val v = volume.model.previewTriangles
        for (i in 0 until v.size - 8 step 9) {
            val z = basis.z(v[i] - center[0], v[i + 1] - center[1], v[i + 2] - center[2])
            val ux = v[i + 3] - v[i]
            val uy = v[i + 4] - v[i + 1]
            val uz = v[i + 5] - v[i + 2]
            val vx = v[i + 6] - v[i]
            val vy = v[i + 7] - v[i + 1]
            val vz = v[i + 8] - v[i + 2]
            val az = basis.z(ux, uy, uz)
            val bz = basis.z(vx, vy, vz)
            if (z + (az + bz) / 3f <= base) continue
            val ax = basis.x(ux, uy, uz)
            val ay = basis.y(ux, uy, uz)
            val bx = basis.x(vx, vy, vz)
            val by = basis.y(vx, vy, vz)
            val nz = (ax * by - ay * bx) * direction
            if (nz >= 0f) continue
            val nx = ay * bz - az * by
            val ny = az * bx - ax * bz
            if (-nz > limit * sqrt(nx * nx + ny * ny + nz * nz)) {
                projectedArea += -nz * 0.5f
                if (projectedArea >= minimum) return true
            }
        }
    }
    return false
}

internal fun reviewPlate(
    plate: ProjectPlate,
    options: SliceOptions,
    checkActive: () -> Unit = {},
): PlateReview {
    val items = plate.objects
    val issues = mutableListOf<PrintIssue>()
    val area = ArrayList<PrintRect>(items.size)
    if (items.isEmpty()) return PlateReview(emptyList(), emptyList(), false)
    val layerRange = options.printerProfile.minLayerHeight..options.printerProfile.maxLayerHeight
    if (options.layerHeight !in layerRange || options.firstLayerHeight !in layerRange) {
        issues += PrintIssue(R.string.prep_layer_range, fix = PrintFix.LAYER, blocking = true)
    }
    if (options.spiralMode && (items.size != 1 || options.perimeters != 1 ||
            options.fillDensity != 0f || options.topSolidLayers != 0 || options.supportEnabled ||
            options.supportCoverage.enforcedLayers != 0)
    ) issues += PrintIssue(R.string.prep_vase_conflict, fix = PrintFix.VASE, blocking = true)

    val slots = options.resolvedFilamentSlots().indices
    val sequential = options.printSequence == "by object"
    val hasColors = plate.layerFilamentChanges.values.isNotEmpty()
    if (hasColors && (slots.count() < 2 || !items.supportLayerFilamentChanges() ||
            plate.layerFilamentChanges.values.any { it.filamentSlot !in slots })) {
        issues += PrintIssue(R.string.prep_mix_layer, fix = PrintFix.EVENTS, blocking = true)
    }
    if (options.spiralMode && items.flatMap { it.volumes }.flatMap { volume ->
            if (volume.role.acceptsFilament) listOf(volume.filamentSlot) + volume.multiColorPaint.facets.values.toSet()
            else emptyList()
        }.distinct().size > 1) {
        issues += PrintIssue(R.string.prep_vase_colors, fix = PrintFix.VASE, blocking = true)
    }
    if (sequential && items.size > 1 && plate.layerEventCount > 0) {
        issues += PrintIssue(R.string.prep_event_order, fix = PrintFix.BY_LAYER)
    }
    if (plate.layerCustomGCodeEvents.values.any { it.kind == LayerCustomGCodeKind.PRINTER_TEMPLATE } &&
        options.printerProfile.templateCustomGcode.isBlank()) {
        issues += PrintIssue(R.string.prep_template_removed, fix = PrintFix.EVENTS)
    }
    val border = options.edgeReserve()
    var tallest = 0f
    var conservative = false
    var lowFacesIndex = -1
    val variable = items.indexOfFirst { it.variableLayerHeights.nonPlanarTop }
    if (variable >= 0) {
        options.topFinishingConflict(
            items.sumOf { it.volumes.size },
            plate.layerPauseEvents, plate.layerFilamentChanges, plate.layerCustomGCodeEvents,
        )?.let { issues += PrintIssue(it, variable, fix = PrintFix.VARIABLE) }
    }
    // Copies share a model and orientation. Reuse the geometric result across those copies.
    val shapes = HashMap<Pair<List<String>, ModelTransform>, PrintExtents>()
    val checkedNormals = HashSet<Pair<List<String>, ModelTransform>>()
    for ((index, obj) in items.withIndex()) {
        checkActive()
        val t = obj.transform
        val key = obj.modelPartVolumes.map { it.model.localPath } to
            t.copy(offsetXmm = 0f, offsetYmm = 0f, offsetZmm = 0f)
        val ext = shapes.getOrPut(key) { obj.printExtents() }
        val rect = ext.placed(t, options)
        area.add(rect)
        conservative = conservative || ext.conservative
        val z = ext.height + t.offsetZmm
        tallest = maxOf(tallest, z)
        val tooWide = rect.width > options.bedSizeX + 0.001f || rect.depth > options.bedSizeY + 0.001f
        val outside = rect.left < -0.001f || rect.bottom < -0.001f ||
            rect.right > options.bedSizeX + 0.001f || rect.top > options.bedSizeY + 0.001f
        when {
            tooWide || ext.height > options.maxPrintHeight + 0.001f && z > options.maxPrintHeight + 0.001f ->
                issues += PrintIssue(R.string.prep_oversize, index, fix = PrintFix.FIT, blocking = !ext.conservative)
            outside -> issues += PrintIssue(
                R.string.prep_outside, index, fix = if (items.size > 1) PrintFix.ARRANGE else PrintFix.PLACE,
                blocking = !ext.conservative,
            )
            !rect.isInsideBed(options) -> issues += PrintIssue(
                R.string.prep_bed_shape, index, fix = if (items.size > 1) PrintFix.ARRANGE else PrintFix.FIT,
            )
            rect.hitsExclusion(options) -> issues += PrintIssue(
                R.string.prep_excluded, index, fix = if (items.size > 1) PrintFix.ARRANGE else PrintFix.PLACE,
            )
            border > 1f && !rect.grow(border).fitsBed(options) -> issues += PrintIssue(
                R.string.prep_edge, index, fix = if (items.size > 1) PrintFix.ARRANGE else PrintFix.FIT,
            )
        }
        when {
            z <= 0f -> issues += PrintIssue(R.string.prep_submerged, index, fix = PrintFix.DROP, blocking = true)
            t.offsetZmm > 0.001f -> issues += PrintIssue(
                R.string.prep_floating, index, fix = PrintFix.DROP,
                blocking = !ext.conservative && z > options.maxPrintHeight + 0.001f,
            )
            t.offsetZmm < -0.001f -> issues += PrintIssue(R.string.prep_sunk, index, fix = PrintFix.DROP)
            ext.height < options.firstLayerHeight * 0.5f ->
                issues += PrintIssue(
                    R.string.prep_too_thin, index, fix = if (ext.height * 1.95f >= layerRange.start)
                        PrintFix.THIN_LAYER else PrintFix.PLACE,
                )
        }
        if (obj.processOverrides.layerHeightMm?.let { it !in layerRange } == true) {
            issues += PrintIssue(R.string.prep_object_layer, index, fix = PrintFix.OBJECT, blocking = true)
        }
        if (obj.variableLayerHeights.ranges.any { it.layerHeightMm !in layerRange }) {
            issues += PrintIssue(R.string.prep_variable_layer, index, fix = PrintFix.VARIABLE, blocking = true)
        }
        if (obj.heightRangeModifiers.ranges.any { range ->
                range.overrides.layerHeightMm?.let { it !in layerRange } == true ||
                    range.filamentSlot?.let { it !in slots } == true
            }
        ) issues += PrintIssue(R.string.prep_range_layer, index, fix = PrintFix.HEIGHT_RANGE, blocking = true)
        if (obj.volumes.any { it.filamentSlot !in slots || it.multiColorPaint.facets.values.any { slot -> slot !in slots } }) {
            issues += PrintIssue(R.string.prep_missing_filament, index, blocking = true)
        }
        if (obj.volumes.any { volume ->
                val triangles = volume.model.triangles
                volume.seamPaint.facets.keys.any { it !in 0 until triangles } ||
                    volume.supportPaint.facets.keys.any { it !in 0 until triangles } ||
                    volume.multiColorPaint.facets.keys.any { it !in 0 until triangles }
            }) issues += PrintIssue(R.string.prep_missing_paint, index, blocking = true)
        if (lowFacesIndex == -1 && !options.spiralMode && !options.supportEnabled &&
            obj.processOverrides.supportEnabled == null &&
            !ext.conservative && t.offsetZmm == 0f && checkedNormals.add(key) &&
            obj.hasLowFaces(ext, options)
        ) lowFacesIndex = index
        if (options.brimType == "no_brim" && options.raftLayers == 0 && obj.brimPoints.points.isEmpty() &&
            ext.height > 20f && ext.height > 5 * minOf(rect.width, rect.depth)
        ) issues += PrintIssue(R.string.prep_tall, index, fix = PrintFix.BRIM)
    }
    val clearance = options.modelClearance()
    // One closest conflict per object keeps even a 256-object pile bounded.
    for (i in area.indices) {
        var near = -1
        for (j in 0 until i) {
            if (area[i].overlaps(area[j], -0.001f)) {
                issues += PrintIssue(R.string.prep_overlap, i, j, PrintFix.ARRANGE)
                near = -1
                break
            }
            if (clearance > 0f && area[i].overlaps(area[j], clearance - 0.001f)) near = j
        }
        if (near >= 0) issues += PrintIssue(
            if (sequential) R.string.prep_sequence else R.string.prep_brims_close, i, near,
            if (sequential) PrintFix.BY_LAYER else PrintFix.ARRANGE,
        )
    }
    if (lowFacesIndex >= 0) issues += PrintIssue(R.string.prep_faces, lowFacesIndex, fix = PrintFix.SUPPORT)
    if (options.raftLayers == 0 && (plate.layerPauseEvents.values.any { it.printZMm > tallest + 0.001f } ||
            plate.layerFilamentChanges.values.any { it.printZMm > tallest + 0.001f } ||
            plate.layerCustomGCodeEvents.values.any { it.printZMm > tallest + 0.001f })
    ) issues += PrintIssue(R.string.prep_high_event, fix = PrintFix.EVENTS)
    return PlateReview(area, issues.sortedByDescending { it.blocking }, conservative)
}

@Composable
internal fun rememberPlateReview(plate: ProjectPlate, options: SliceOptions): PlateReview? {
    val items = plate.objects
    val events = Triple(plate.layerPauseEvents, plate.layerFilamentChanges, plate.layerCustomGCodeEvents)
    var review by remember(plate.id, items, options, events) { mutableStateOf<PlateReview?>(null) }
    LaunchedEffect(plate.id, items, options, events) {
        if (items.isEmpty()) return@LaunchedEffect
        // Drag gestures update the snapshot on every frame. Wait for a stable frame.
        delay(120)
        review = withContext(Dispatchers.Default) { reviewPlate(plate, options) { ensureActive() } }
    }
    return review
}
