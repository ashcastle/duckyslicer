package com.ashcastle.duckyslicer

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.BitSet
import kotlin.math.abs
import kotlin.math.hypot

/** Conservative model-space bounds of a magnified, stationary section. */
internal data class PreviewInspectionWindow(
    val left: Float,
    val bottom: Float,
    val right: Float,
    val top: Float,
) {
    fun intersects(segments: FloatArray, i: Int): Boolean {
        val x1 = segments[i]
        val y1 = segments[i + 1]
        val x2 = segments[i + 2]
        val y2 = segments[i + 3]
        // A line may cross the view with both endpoints outside it.
        return !(x1 < left && x2 < left || x1 > right && x2 > right ||
            y1 < bottom && y2 < bottom || y1 > top && y2 > top)
    }
}

internal class PreviewRenderPlan(
    internal val pathStarts: IntArray,
    internal val pathEndsExclusive: IntArray,
    internal val segmentCount: Int,
) {
    init {
        require(pathStarts.size == pathEndsExclusive.size)
    }

    // GLES consumes the compact path ranges directly. The Canvas fallback and diagnostics
    // retain the former segment view, but only pay to materialize it when they actually use it.
    val segmentOffsets: IntArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
        IntArray(segmentCount).also { offsets ->
            var writeIndex = 0
            pathStarts.indices.forEach { pathIndex ->
                for (segmentIndex in pathStarts[pathIndex] until pathEndsExclusive[pathIndex]) {
                    offsets[writeIndex++] = segmentIndex * GcodeLayerPreview.SEGMENT_STRIDE
                }
            }
            check(writeIndex == segmentCount) { "Preview path range size changed" }
        }
    }

    val connectsToPrevious: BooleanArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
        BooleanArray(segmentCount).also { connections ->
            var writeIndex = 0
            pathStarts.indices.forEach { pathIndex ->
                val pathSize = pathEndsExclusive[pathIndex] - pathStarts[pathIndex]
                repeat(pathSize) { offsetInPath ->
                    connections[writeIndex++] = offsetInPath > 0
                }
            }
            check(writeIndex == segmentCount) { "Preview connection range size changed" }
        }
    }

    companion object {
        val NONE = PreviewRenderPlan(IntArray(0), IntArray(0), 0)
    }
}

data class GcodeLayerPreview(
    val startLayer: Int,
    val endLayer: Int,
    val layerCount: Int,
    val minZMm: Float,
    val maxZMm: Float,
    val segments: FloatArray,
    val roleSegmentCounts: IntArray,
    val layerZValues: FloatArray = FloatArray(0),
    internal val sectionFit: Boolean = false,
) {
    internal var motionSource: MotionSource? = null
    internal var surface: PreviewSurface? = null
        private set
    private val localFrame: PreviewFrame? by lazy(LazyThreadSafetyMode.PUBLICATION) { PreviewFrame.from(this) }
    private var registeredFrame: PreviewFrame? = null
    internal val frame: PreviewFrame? get() = if (sectionFit) localFrame ?: registeredFrame else registeredFrame ?: localFrame

    // Only the camera bounds change. Share the immutable geometry and exact travel breaks.
    internal fun fitToSection(): GcodeLayerPreview {
        if (startLayer != endLayer || sectionFit || segments.isEmpty()) return this
        return copy(sectionFit = true).also { fit ->
            fit.motionSource = motionSource
            fit.surface = surface
            fit.navigation = navigation
            fit.exactPathStarts = exactPathStarts
            fit.cachedPathIndex = cachedPathIndex
            fit.registeredFrame = registeredFrame
            fit.frame // precompute on the worker that filters paths
        }
    }
    internal var navigation: PreviewNavigation? = null
        private set

    /** Called on the preview worker before publishing to the UI. Moving between
     * sections or hiding a tool should never make the part jump under a finger. */
    internal fun attachNavigation(document: PreviewNavigation) {
        navigation = document
        val overview = document.overviewFrame
        if (overview != null && startLayer == endLayer && layerCount > 1) {
            // A fine per-layer path can reach beyond a decimated overview.
            // Expand around the same centre only if it escapes the fit margin.
            val layer = localFrame
            val width = layer?.let { it.width + 2f * abs(it.x - overview.x) }
                ?.takeIf { it > overview.width * 1.03f + 0.5f } ?: overview.width
            val depth = layer?.let { it.depth + 2f * abs(it.y - overview.y) }
                ?.takeIf { it > overview.depth * 1.03f + 0.5f } ?: overview.depth
            val span = maxOf(overview.horizontalSpan, hypot(width, depth))
            registeredFrame = overview.copy(
                z = (minZMm + maxZMm) / 2f,
                span = span, horizontalSpan = span, width = width, depth = depth,
            )
        }
    }

    internal val isWholePrint: Boolean get() = startLayer == 0 && endLayer == layerCount - 1

    private val localSequentialOrder: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        (1 until layerZValues.size).any { layerZValues[it] <= layerZValues[it - 1] }
    }
    internal val sequentialOrder: Boolean get() = navigation?.sequentialOrder ?: localSequentialOrder

    internal fun navigationHeight(layerIndex: Int): Float? =
        navigation?.heights?.getOrNull(layerIndex) ?: printZForLayer(layerIndex)

    private val visibleLayerZValues: FloatArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val values = HashSet<Float>((endLayer - startLayer + 1).coerceAtLeast(0))
        var offset = 0
        while (offset < segments.size) {
            values += segments[offset + 4]
            offset += SEGMENT_STRIDE
        }
        values.toFloatArray().apply(FloatArray::sort)
    }

    fun printZForLayer(layerIndex: Int): Float? {
        if (layerIndex !in startLayer..endLayer) return null
        val localIndex = layerIndex - startLayer
        val authoritative = layerZValues.takeIf { it.size == endLayer - startLayer + 1 }
            ?: visibleLayerZValues
        return authoritative.takeIf { it.size == endLayer - startLayer + 1 }
            ?.getOrNull(localIndex)
    }

    private class ToolSummary {
        val counts = IntArray(MAX_TOOL_COUNT)
        val roles = IntArray(MAX_TOOL_COUNT)
    }

    private val toolSummary by lazy(LazyThreadSafetyMode.PUBLICATION) {
        ToolSummary().also { summary ->
            var offset = 0
            while (offset < segments.size) {
                val tool = segments[offset + TOOL_OFFSET].toInt()
                summary.counts[tool] += 1
                summary.roles[tool] = summary.roles[tool] or (1 shl segments[offset + 5].toInt())
                offset += SEGMENT_STRIDE
            }
        }
    }

    val toolSegmentCounts: IntArray get() = toolSummary.counts

    internal fun showsCombination(roles: Set<Int>, tool: Int?): Boolean {
        if (tool == null) return hasVisiblePaths(roles)
        if (tool !in 0 until MAX_TOOL_COUNT) return false
        val bits = toolSummary.roles[tool] or (surface?.rolesForTool(tool) ?: 0)
        return roles.any { it in 0 until ROLE_COUNT && bits and (1 shl it) != 0 }
    }

    internal fun hasVisiblePaths(roles: Set<Int>, includeSurface: Boolean = true): Boolean =
        roles.any { role ->
            (roleSegmentCounts.getOrNull(role) ?: 0) > 0 || (includeSurface && surface?.hasRole(role) == true)
        }

    internal fun hasTool(tool: Int): Boolean =
        (toolSegmentCounts.getOrNull(tool) ?: 0) > 0 || surface?.hasTool(tool) == true

    /** Select complete paths and matching surface points with one bounded copy,
     * preserving breaks between moves that happen to share an endpoint. The
     * original preview stays intact for legend, export and other filters. */
    internal fun filteredByTool(tool: Int?): GcodeLayerPreview {
        if (tool == null) return this
        require(tool in 0 until MAX_TOOL_COUNT)
        val selectedCount = toolSegmentCounts[tool]
        val selectedSurface = surface?.filteredByTool(tool)
        if (selectedCount * SEGMENT_STRIDE == segments.size && selectedSurface === surface) return this
        val selected = FloatArray(selectedCount * SEGMENT_STRIDE)
        val counts = IntArray(ROLE_COUNT)
        val index = if (selectedCount == 0) {
            ContinuousPathIndex.EMPTY
        } else {
            val paths = buildPathIndex(derivedCacheGeneration)
            val builder = PrimitivePathBuilder(selectedCount)
            var written = 0
            for (i in paths.starts.indices) {
                val sourceOffset = paths.starts[i] * SEGMENT_STRIDE
                if (segments[sourceOffset + TOOL_OFFSET].toInt() != tool) continue
                val size = paths.size(i)
                val role = paths.roles[i]
                segments.copyInto(selected, written * SEGMENT_STRIDE, sourceOffset, paths.endsExclusive[i] * SEGMENT_STRIDE)
                builder.add(written, written + size, role)
                counts[role] += size
                written += size
            }
            check(written == selectedCount)
            builder.finish()
        }
        return copy(segments = selected, roleSegmentCounts = counts).also {
            it.motionSource = motionSource
            it.surface = selectedSurface
            storeExactPathIndex(it, index)
            it.registeredFrame = frame
            it.navigation = navigation
        }
    }

    // Explicit travel breaks and continuous Z ramps cannot be reconstructed
    // reliably from endpoint coordinates. Retain one bit per segment (at most
    // 15 KB) even when Android asks us to drop the derived render indices.
    private var exactPathStarts: BitSet? = null

    @Volatile
    private var cachedPathIndex: ContinuousPathIndex? = null
    @Volatile
    private var derivedCacheGeneration = 0L
    private val cachedRenderPlans = LinkedHashMap<RenderPlanKey, PreviewRenderPlan>(
        MAX_RENDER_PLAN_CACHE_ENTRIES,
        0.75f,
        true,
    )

    internal fun prepareRenderIndex(): GcodeLayerPreview {
        buildPathIndex(derivedCacheGeneration)
        return this
    }

    /** Drops only data that can be rebuilt from [segments] after Android memory pressure. */
    internal fun releaseDerivedMemoryForMemoryPressure() {
        synchronized(this) {
            derivedCacheGeneration += 1L
            cachedPathIndex = null
        }
        synchronized(cachedRenderPlans) {
            cachedRenderPlans.clear()
        }
    }

    internal fun derivedCacheStateForTest(): PreviewDerivedCacheState {
        val indexedPathCount = synchronized(this) { cachedPathIndex?.pathCount ?: 0 }
        val renderPlanCount = synchronized(cachedRenderPlans) { cachedRenderPlans.size }
        return PreviewDerivedCacheState(indexedPathCount, renderPlanCount)
    }

    internal fun buildRenderPlan(
        segmentBudget: Int,
        visibleRoles: Set<Int>? = null,
        window: PreviewInspectionWindow? = null,
    ): PreviewRenderPlan {
        val totalSegments = segments.size / SEGMENT_STRIDE
        if (totalSegments == 0) return PreviewRenderPlan.NONE

        val expectedCacheGeneration = derivedCacheGeneration
        val safeBudget = segmentBudget.coerceIn(1, totalSegments)
        val cacheKey = RenderPlanKey(safeBudget, visibleRoleMask(visibleRoles), window)
        synchronized(cachedRenderPlans) {
            cachedRenderPlans[cacheKey]?.let { return it }
        }
        val index = buildPathIndex(expectedCacheGeneration)
        val allPaths = if (window == null) index else pathsInWindow(index, window, cacheKey.visibleRoleMask)
        val pathsByRole = allPaths.pathsByRole
        val presentRoles = ROLE_PRIORITY.filter { role ->
            (visibleRoles == null || role in visibleRoles) &&
                pathsByRole[role].pathOrdinals.isNotEmpty()
        }
        val visibleSegmentCount = presentRoles.sumOf { role -> pathsByRole[role].segmentCount }
        if (visibleSegmentCount == 0) return PreviewRenderPlan.NONE
        if (visibleSegmentCount <= safeBudget) {
            return cacheRenderPlan(
                cacheKey,
                if (window != null || visibleSegmentCount == totalSegments) {
                    PreviewRenderPlan(allPaths.starts, allPaths.endsExclusive, visibleSegmentCount)
                } else {
                    planForPaths(allPaths, checkNotNull(visibleRoles))
                },
                expectedCacheGeneration,
            )
        }

        // Path identity is a bounded primitive ordinal. This avoids per-path objects, boxed
        // role lists, and a segment-sized bitmap while keeping source-order path ranges exact.
        val selectedPaths = BooleanArray(allPaths.pathCount)
        val selectedPathCounts = IntArray(ROLE_COUNT)
        val selectedSegmentCounts = IntArray(ROLE_COUNT)
        val reservedPerRole = (safeBudget / (presentRoles.size * 4)).coerceAtLeast(1)
        var used = 0
        presentRoles.forEach { role ->
            val selection = chooseWholePaths(
                index = pathsByRole[role],
                paths = allPaths,
                budget = reservedPerRole,
                selectedPaths = selectedPaths,
                selectedPathCount = selectedPathCounts[role],
                selectedSegmentCount = selectedSegmentCounts[role],
            )
            selectedPathCounts[role] += selection.pathCount
            selectedSegmentCounts[role] += selection.segmentCount
            used += selection.segmentCount
        }

        var remaining = (safeBudget - used).coerceAtLeast(0)
        presentRoles.forEach { role ->
            if (remaining <= 0) return@forEach
            val selection = chooseWholePaths(
                index = pathsByRole[role],
                paths = allPaths,
                budget = remaining,
                selectedPaths = selectedPaths,
                selectedPathCount = selectedPathCounts[role],
                selectedSegmentCount = selectedSegmentCounts[role],
            )
            selectedPathCounts[role] += selection.pathCount
            selectedSegmentCounts[role] += selection.segmentCount
            used += selection.segmentCount
            remaining = (remaining - selection.segmentCount).coerceAtLeast(0)
        }
        return cacheRenderPlan(
            cacheKey,
            planForSelectedPaths(
                paths = allPaths,
                selectedPaths = selectedPaths,
                selectedSegmentCount = used,
                selectedPathCount = selectedPathCounts.sum(),
            ),
            expectedCacheGeneration,
        )
    }

    private fun cacheRenderPlan(
        key: RenderPlanKey,
        plan: PreviewRenderPlan,
        expectedCacheGeneration: Long,
    ): PreviewRenderPlan =
        synchronized(cachedRenderPlans) {
            if (derivedCacheGeneration != expectedCacheGeneration) return@synchronized plan
            cachedRenderPlans[key]?.let { return@synchronized it }
            cachedRenderPlans[key] = plan
            while (cachedRenderPlans.size > MAX_RENDER_PLAN_CACHE_ENTRIES) {
                val eldest = cachedRenderPlans.entries.iterator()
                if (eldest.hasNext()) {
                    eldest.next()
                    eldest.remove()
                }
            }
            plan
        }

    private fun visibleRoleMask(visibleRoles: Set<Int>?): Int {
        if (visibleRoles == null) return ALL_ROLES_MASK
        return visibleRoles.fold(0) { mask, role ->
            if (role in 0 until ROLE_COUNT) mask or (1 shl role) else mask
        }
    }

    private fun buildPathIndex(expectedCacheGeneration: Long): ContinuousPathIndex {
        cachedPathIndex?.let { return it }
        val built = computePathIndex()
        return synchronized(this) {
            if (derivedCacheGeneration != expectedCacheGeneration) {
                built
            } else {
                cachedPathIndex ?: built.also { cachedPathIndex = it }
            }
        }
    }

    private fun computePathIndex(): ContinuousPathIndex {
        val totalSegments = segments.size / SEGMENT_STRIDE
        if (totalSegments == 0) return ContinuousPathIndex.EMPTY
        exactPathStarts?.let { starts ->
            val paths = PrimitivePathBuilder(totalSegments, starts.cardinality())
            var start = 0
            while (start < totalSegments) {
                val next = starts.nextSetBit(start + 1)
                val end = if (next < 0) totalSegments else next
                paths.add(start, end, segments[start * SEGMENT_STRIDE + 5].toInt())
                start = end
            }
            return paths.finish()
        }
        val paths = PrimitivePathBuilder(totalSegments)
        var pathStart = 0
        var pathRole = segments[5].toInt()
        var segmentIndex = 1
        while (segmentIndex < totalSegments) {
            val previousOffset = (segmentIndex - 1) * SEGMENT_STRIDE
            val currentOffset = segmentIndex * SEGMENT_STRIDE
            if (!segmentsConnect(previousOffset, currentOffset)) {
                paths.add(pathStart, segmentIndex, pathRole)
                pathStart = segmentIndex
                pathRole = segments[currentOffset + 5].toInt()
            }
            segmentIndex += 1
        }
        paths.add(pathStart, totalSegments, pathRole)
        return paths.finish()
    }

    /**
     * Cull before budgeting. At high magnification every retained path in the
     * viewport may fit even when the complete layer would swamp the GPU. Use
     * exact source ranges so the new runs never bridge an off-screen excursion.
     * This pass runs on the geometry worker once a gesture has settled.
     */
    private fun pathsInWindow(
        paths: ContinuousPathIndex,
        window: PreviewInspectionWindow,
        roleMask: Int,
    ): ContinuousPathIndex {
        val builder = PrimitivePathBuilder(segments.size / SEGMENT_STRIDE)
        for (path in paths.starts.indices) {
            val role = paths.roles[path]
            if (roleMask and (1 shl role) == 0) continue
            val end = paths.endsExclusive[path]
            var start = -1
            for (segment in paths.starts[path] until end) {
                if (window.intersects(segments, segment * SEGMENT_STRIDE)) {
                    if (start < 0) start = segment
                } else if (start >= 0) {
                    builder.add(start, segment, role)
                    start = -1
                }
            }
            if (start >= 0) builder.add(start, end, role)
        }
        return builder.finish()
    }

    private fun chooseWholePaths(
        index: RolePathIndex,
        paths: ContinuousPathIndex,
        budget: Int,
        selectedPaths: BooleanArray,
        selectedPathCount: Int,
        selectedSegmentCount: Int,
    ): PathSelection {
        val eligibleCount = index.pathOrdinals.size - selectedPathCount
        val totalSize = index.segmentCount - selectedSegmentCount
        if (eligibleCount == 0) return PathSelection.NONE
        if (totalSize <= budget) {
            var chosen = 0
            index.pathOrdinals.forEach { pathOrdinal ->
                if (!selectedPaths[pathOrdinal]) {
                    selectedPaths[pathOrdinal] = true
                    chosen += 1
                }
            }
            return PathSelection(totalSize, chosen)
        }

        val averageSize = totalSize.toFloat() / eligibleCount
        val targetCount = (budget / averageSize).toInt().coerceIn(1, eligibleCount)
        // targetCount <= eligibleCount, so rounded targets strictly increase.
        // Compute them as we walk the index instead of allocating another array.
        val intervals = (targetCount - 1).toLong()
        var nextTarget = if (targetCount == 1) eligibleCount - 1 else 0
        var used = 0
        var chosen = 0
        var eligibleOrdinal = 0
        var targetIndex = 0
        index.pathOrdinals.forEach { pathOrdinal ->
            if (selectedPaths[pathOrdinal]) return@forEach
            val pathSize = paths.size(pathOrdinal)
            if (eligibleOrdinal == nextTarget) {
                if (chosen == 0 || used + pathSize <= budget) {
                    selectedPaths[pathOrdinal] = true
                    used += pathSize
                    chosen += 1
                }
                targetIndex += 1
                if (targetIndex < targetCount) {
                    nextTarget = ((targetIndex.toLong() * (eligibleCount - 1) + intervals / 2) / intervals).toInt()
                }
            }
            eligibleOrdinal += 1
        }
        index.pathOrdinals.forEach { pathOrdinal ->
            val pathSize = paths.size(pathOrdinal)
            if (!selectedPaths[pathOrdinal] && used + pathSize <= budget) {
                selectedPaths[pathOrdinal] = true
                used += pathSize
                chosen += 1
            }
        }
        return PathSelection(used, chosen)
    }

    private fun planForPaths(
        paths: ContinuousPathIndex,
        visibleRoles: Set<Int>,
    ): PreviewRenderPlan {
        val selectedPathCount = paths.roles.count { role -> role in visibleRoles }
        val starts = IntArray(selectedPathCount)
        val ends = IntArray(selectedPathCount)
        var segmentCount = 0
        var writeIndex = 0
        var pathOrdinal = 0
        while (pathOrdinal < paths.pathCount) {
            if (paths.roles[pathOrdinal] in visibleRoles) {
                starts[writeIndex] = paths.starts[pathOrdinal]
                ends[writeIndex] = paths.endsExclusive[pathOrdinal]
                segmentCount += paths.size(pathOrdinal)
                writeIndex += 1
            }
            pathOrdinal += 1
        }
        check(writeIndex == selectedPathCount) { "Preview visible path count changed" }
        return PreviewRenderPlan(starts, ends, segmentCount)
    }

    private fun planForSelectedPaths(
        paths: ContinuousPathIndex,
        selectedPaths: BooleanArray,
        selectedSegmentCount: Int,
        selectedPathCount: Int,
    ): PreviewRenderPlan {
        val starts = IntArray(selectedPathCount)
        val ends = IntArray(selectedPathCount)
        var writeIndex = 0
        var verifiedSegmentCount = 0
        var pathOrdinal = 0
        while (pathOrdinal < paths.pathCount) {
            if (selectedPaths[pathOrdinal]) {
                starts[writeIndex] = paths.starts[pathOrdinal]
                ends[writeIndex] = paths.endsExclusive[pathOrdinal]
                verifiedSegmentCount += paths.size(pathOrdinal)
                writeIndex += 1
            }
            pathOrdinal += 1
        }
        check(writeIndex == selectedPathCount) { "Preview path selection count changed" }
        check(verifiedSegmentCount == selectedSegmentCount) { "Preview path selection size changed" }
        return PreviewRenderPlan(starts, ends, selectedSegmentCount)
    }

    private fun segmentsConnect(previous: Int, current: Int): Boolean =
        segments[previous + 5].toInt() == segments[current + 5].toInt() &&
            segments[previous + TOOL_OFFSET].toInt() == segments[current + TOOL_OFFSET].toInt() &&
            abs(segments[previous + 2] - segments[current]) < Z_EPSILON &&
            abs(segments[previous + 3] - segments[current + 1]) < Z_EPSILON &&
            abs(segments[previous + 4] - segments[current + 4]) < Z_EPSILON

    private data class RolePathIndex(
        val pathOrdinals: IntArray,
        val segmentCount: Int,
    )

    private class ContinuousPathIndex(
        val starts: IntArray,
        val endsExclusive: IntArray,
        val roles: IntArray,
        val pathsByRole: Array<RolePathIndex>,
    ) {
        val pathCount: Int get() = starts.size

        fun size(pathOrdinal: Int): Int = endsExclusive[pathOrdinal] - starts[pathOrdinal]

        companion object {
            val EMPTY = ContinuousPathIndex(
                IntArray(0),
                IntArray(0),
                IntArray(0),
                Array(ROLE_COUNT) { RolePathIndex(IntArray(0), 0) },
            )
        }
    }

    private class PrimitivePathBuilder(
        private val maximumPathCount: Int,
        initialCapacity: Int = INITIAL_PATH_CAPACITY,
    ) {
        private var starts = IntArray(minOf(maximumPathCount, initialCapacity).coerceAtLeast(1))
        private var endsExclusive = IntArray(starts.size)
        private var roles = IntArray(starts.size)
        private val rolePathCounts = IntArray(ROLE_COUNT)
        private val roleSegmentCounts = IntArray(ROLE_COUNT)
        private var pathCount = 0

        fun add(start: Int, endExclusive: Int, role: Int) {
            require(start in 0 until endExclusive && endExclusive <= maximumPathCount)
            ensureCapacity()
            starts[pathCount] = start
            endsExclusive[pathCount] = endExclusive
            roles[pathCount] = role
            if (role in 0 until ROLE_COUNT) {
                rolePathCounts[role] += 1
                roleSegmentCounts[role] += endExclusive - start
            }
            pathCount += 1
        }

        fun finish(): ContinuousPathIndex {
            val finalStarts = if (starts.size == pathCount) starts else starts.copyOf(pathCount)
            val finalEnds = if (endsExclusive.size == pathCount) endsExclusive else endsExclusive.copyOf(pathCount)
            val finalRoles = if (roles.size == pathCount) roles else roles.copyOf(pathCount)
            val roleOrdinals = Array(ROLE_COUNT) { role -> IntArray(rolePathCounts[role]) }
            val writeIndices = IntArray(ROLE_COUNT)
            var pathOrdinal = 0
            while (pathOrdinal < pathCount) {
                val role = finalRoles[pathOrdinal]
                if (role in 0 until ROLE_COUNT) {
                    roleOrdinals[role][writeIndices[role]++] = pathOrdinal
                }
                pathOrdinal += 1
            }
            return ContinuousPathIndex(
                finalStarts,
                finalEnds,
                finalRoles,
                Array(ROLE_COUNT) { role ->
                    RolePathIndex(roleOrdinals[role], roleSegmentCounts[role])
                },
            )
        }

        private fun ensureCapacity() {
            if (pathCount < starts.size) return
            val nextCapacity = minOf(maximumPathCount, maxOf(pathCount + 1, starts.size * 2))
            check(nextCapacity > starts.size) { "Preview path index exceeded its segment bound" }
            starts = starts.copyOf(nextCapacity)
            endsExclusive = endsExclusive.copyOf(nextCapacity)
            roles = roles.copyOf(nextCapacity)
        }
    }

    private data class PathSelection(val segmentCount: Int, val pathCount: Int) {
        companion object {
            val NONE = PathSelection(0, 0)
        }
    }

    private data class RenderPlanKey(
        val segmentBudget: Int,
        val visibleRoleMask: Int,
        val window: PreviewInspectionWindow?,
    )

    companion object {
        const val SEGMENT_STRIDE = 7
        internal const val ROLE_COUNT = 10
        internal const val MAX_TOOL_COUNT = 16
        internal const val TOOL_OFFSET = 6
        private const val Z_EPSILON = 0.001f
        private const val MAX_RENDER_PLAN_CACHE_ENTRIES = 6
        private const val ALL_ROLES_MASK = (1 shl ROLE_COUNT) - 1
        private const val INITIAL_PATH_CAPACITY = 1_024
        private val ROLE_PRIORITY = intArrayOf(0, 3, 9, 1, 4, 6, 7, 5, 2, 8)

        private fun storeExactPathIndex(preview: GcodeLayerPreview, pathIndex: ContinuousPathIndex) {
            preview.exactPathStarts = BitSet(preview.segments.size / SEGMENT_STRIDE).apply {
                for (start in pathIndex.starts) set(start)
            }
            preview.cachedPathIndex = pathIndex
        }

        fun fromNative(raw: FloatArray?): GcodeLayerPreview = decodeNativePayload(
            raw = raw,
            validateCoordinates = true,
        )

        internal fun fromTrustedNative(raw: FloatArray?): GcodeLayerPreview = decodeNativePayload(
            raw = raw,
            validateCoordinates = false,
        )

        internal fun fromTrustedNative(
            raw: ByteBuffer?,
            usedFloats: Int,
            allowSequentialOrder: Boolean = false,
        ): GcodeLayerPreview = decodeTrustedNativeBuffer(raw, usedFloats, allowSequentialOrder)

        private fun decodeTrustedNativeBuffer(
            raw: ByteBuffer?,
            usedFloats: Int,
            allowSequentialOrder: Boolean,
        ): GcodeLayerPreview {
            checkNotNull(raw) { "preview_invalid" }
            check(raw.isDirect && raw.order() == ByteOrder.nativeOrder()) {
                "preview_buffer_invalid"
            }
            check(usedFloats in HEADER_FLOATS..MAX_PAYLOAD_FLOATS) {
                "preview_size_invalid"
            }
            val usedBytes = usedFloats.toLong() * Float.SIZE_BYTES
            check(usedBytes <= raw.capacity().toLong()) { "preview_size_invalid" }
            val floats = raw.duplicate()
                .order(ByteOrder.nativeOrder())
                .apply {
                    clear()
                    limit(usedBytes.toInt())
                }
                .asFloatBuffer()
            check(floats[0] == PAYLOAD_MAGIC && floats[1] == PAYLOAD_VERSION) {
                "preview_format_invalid"
            }
            val startLayer = floats.exactInt(2, MAX_LAYER_COUNT)
            val endLayer = floats.exactInt(3, MAX_LAYER_COUNT)
            val layerCount = floats.exactInt(4, MAX_LAYER_COUNT)
            check(startLayer <= endLayer) { "preview_range_invalid" }
            check(
                (layerCount == 0 && startLayer == 0 && endLayer == 0) ||
                    (layerCount > 0 && endLayer < layerCount),
            ) { "preview_layer_count_invalid" }
            val minZMm = floats[5]
            val maxZMm = floats[6]
            check(minZMm.isFinite() && maxZMm.isFinite() && minZMm <= maxZMm) {
                "preview_height_invalid"
            }
            val totalSegments = floats.exactInt(7, MAX_SEGMENTS)
            val pathCount = floats.exactInt(8, MAX_SEGMENTS)
            check(pathCount <= totalSegments) { "preview_path_count_invalid" }
            val layerZCount = floats.exactInt(9, MAX_LAYER_COUNT)
            check(layerZCount == endLayer - startLayer + 1) { "preview_layer_height_count_invalid" }
            val roleSegmentCounts = IntArray(ROLE_COUNT) { role ->
                floats.exactInt(ROLE_COUNTS_OFFSET + role, MAX_SEGMENTS)
            }
            check(roleSegmentCounts.sum() == totalSegments) { "preview_role_count_invalid" }
            val segmentStart = HEADER_FLOATS + layerZCount
            val segmentEnd = segmentStart + totalSegments * SEGMENT_STRIDE
            val expectedPayloadFloats = segmentEnd + pathCount * PATH_STRIDE
            val surface = PreviewSurface.read(floats, expectedPayloadFloats, usedFloats - expectedPayloadFloats)
            val segments = FloatArray(totalSegments * SEGMENT_STRIDE)
            val layerZValues = FloatArray(layerZCount)
            floats.position(HEADER_FLOATS)
            floats.get(layerZValues)
            checkValidLayerZValues(layerZValues, minZMm, maxZMm, allowSequentialOrder)
            floats.position(segmentStart)
            floats.get(segments)

            val pathBuilder = if (pathCount == 0) null else PrimitivePathBuilder(totalSegments, pathCount)
            var previousEnd = 0
            var pathOffset = segmentEnd
            repeat(pathCount) {
                val pathStart = previousEnd
                val pathEnd = floats.exactInt(pathOffset, totalSegments)
                check(pathStart < pathEnd) { "preview_path_range_invalid" }
                val roleValue = segments[pathStart * SEGMENT_STRIDE + 5]
                check(roleValue.isFinite() && roleValue % 1f == 0f) {
                    "preview_path_role_invalid"
                }
                val pathRole = roleValue.toInt()
                check(pathRole in 0 until ROLE_COUNT) { "preview_path_role_invalid" }
                val pathTool = floats.exactInt(
                    segmentStart + pathStart * SEGMENT_STRIDE + TOOL_OFFSET,
                    MAX_TOOL_COUNT - 1,
                )
                var segmentIndex = pathStart
                while (segmentIndex < pathEnd) {
                    val offset = segmentIndex * SEGMENT_STRIDE
                    check(segments[offset + 5].toInt() == pathRole) {
                        "preview_path_role_invalid"
                    }
                    check(segments[offset + TOOL_OFFSET].exactTool() == pathTool) {
                        "preview_path_tool_invalid"
                    }
                    segmentIndex += 1
                }
                checkNotNull(pathBuilder).add(pathStart, pathEnd, pathRole)
                previousEnd = pathEnd
                pathOffset += PATH_STRIDE
            }
            check(previousEnd == totalSegments) { "preview_path_coverage_invalid" }
            val pathIndex = pathBuilder?.finish() ?: ContinuousPathIndex.EMPTY
            pathIndex.pathsByRole.indices.forEach { role ->
                check(pathIndex.pathsByRole[role].segmentCount == roleSegmentCounts[role]) {
                    "preview_path_role_count_invalid"
                }
            }
            return GcodeLayerPreview(
                startLayer = startLayer,
                endLayer = endLayer,
                layerCount = layerCount,
                minZMm = minZMm,
                maxZMm = maxZMm,
                segments = segments,
                roleSegmentCounts = roleSegmentCounts,
                layerZValues = layerZValues,
            ).also { preview ->
                storeExactPathIndex(preview, pathIndex)
                preview.surface = surface
                preview.frame // Compute bounds on the preview worker before the first camera frame.
            }
        }

        private fun decodeNativePayload(
            raw: FloatArray?,
            validateCoordinates: Boolean,
        ): GcodeLayerPreview {
            checkNotNull(raw) { "preview_invalid" }
            check(raw.size >= HEADER_FLOATS) { "preview_header_invalid" }
            check(raw[0] == PAYLOAD_MAGIC && raw[1] == PAYLOAD_VERSION) {
                "preview_format_invalid"
            }
            val startLayer = raw.exactInt(2, MAX_LAYER_COUNT)
            val endLayer = raw.exactInt(3, MAX_LAYER_COUNT)
            val layerCount = raw.exactInt(4, MAX_LAYER_COUNT)
            check(startLayer <= endLayer) { "preview_range_invalid" }
            check(
                (layerCount == 0 && startLayer == 0 && endLayer == 0) ||
                    (layerCount > 0 && endLayer < layerCount),
            ) { "preview_layer_count_invalid" }
            val minZMm = raw[5]
            val maxZMm = raw[6]
            check(minZMm.isFinite() && maxZMm.isFinite() && minZMm <= maxZMm) {
                "preview_height_invalid"
            }
            val totalSegments = raw.exactInt(7, MAX_SEGMENTS)
            val pathCount = raw.exactInt(8, MAX_SEGMENTS)
            check(pathCount <= totalSegments) { "preview_path_count_invalid" }
            val layerZCount = raw.exactInt(9, MAX_LAYER_COUNT)
            check(layerZCount == endLayer - startLayer + 1) { "preview_layer_height_count_invalid" }
            val roleSegmentCounts = IntArray(ROLE_COUNT) { role ->
                raw.exactInt(ROLE_COUNTS_OFFSET + role, MAX_SEGMENTS)
            }
            check(roleSegmentCounts.sum() == totalSegments) { "preview_role_count_invalid" }
            val segmentStart = HEADER_FLOATS + layerZCount
            val segmentEnd = segmentStart + totalSegments * SEGMENT_STRIDE
            val expectedPayloadFloats = segmentEnd + pathCount * PATH_STRIDE
            check(raw.size <= MAX_PAYLOAD_FLOATS) { "preview_size_invalid" }
            val surface = PreviewSurface.read(FloatBuffer.wrap(raw), expectedPayloadFloats, raw.size - expectedPayloadFloats)
            val layerZValues = raw.copyOfRange(HEADER_FLOATS, segmentStart)
            checkValidLayerZValues(layerZValues, minZMm, maxZMm)
            val segments = raw.copyOfRange(segmentStart, segmentEnd)
            if (validateCoordinates) {
                val verifiedRoleCounts = IntArray(ROLE_COUNT)
                var offset = 0
                while (offset < segments.size) {
                    var axis = 0
                    while (axis < 5) {
                        check(
                            segments[offset + axis].isFinite() &&
                                kotlin.math.abs(segments[offset + axis]) <= MAX_COORDINATE_ABS_MM,
                        ) { "preview_coordinate_invalid" }
                        axis += 1
                    }
                    val roleValue = segments[offset + 5]
                    check(roleValue.isFinite() && roleValue % 1f == 0f) {
                        "preview_role_invalid"
                    }
                    val role = roleValue.toInt()
                    check(role in 0 until ROLE_COUNT) { "preview_role_invalid" }
                    segments[offset + TOOL_OFFSET].exactTool()
                    verifiedRoleCounts[role] += 1
                    offset += SEGMENT_STRIDE
                }
                check(verifiedRoleCounts.contentEquals(roleSegmentCounts)) {
                    "preview_role_count_invalid"
                }
            }
            val pathBuilder = if (pathCount == 0) null else PrimitivePathBuilder(totalSegments, pathCount)
            var previousEnd = 0
            var pathOffset = segmentEnd
            repeat(pathCount) {
                val pathStart = previousEnd
                val pathEnd = raw.exactInt(pathOffset, totalSegments)
                check(pathStart < pathEnd) {
                    "preview_path_range_invalid"
                }
                val roleValue = segments[pathStart * SEGMENT_STRIDE + 5]
                check(roleValue.isFinite() && roleValue % 1f == 0f) {
                    "preview_path_role_invalid"
                }
                val pathRole = roleValue.toInt()
                check(pathRole in 0 until ROLE_COUNT) { "preview_path_role_invalid" }
                val pathTool = segments[pathStart * SEGMENT_STRIDE + TOOL_OFFSET].exactTool()
                var segmentIndex = pathStart
                while (segmentIndex < pathEnd) {
                    val offset = segmentIndex * SEGMENT_STRIDE
                    check(segments[offset + 5].toInt() == pathRole) {
                        "preview_path_role_invalid"
                    }
                    check(segments[offset + TOOL_OFFSET].exactTool() == pathTool) {
                        "preview_path_tool_invalid"
                    }
                    segmentIndex += 1
                }
                checkNotNull(pathBuilder).add(pathStart, pathEnd, pathRole)
                previousEnd = pathEnd
                pathOffset += PATH_STRIDE
            }
            check(previousEnd == totalSegments) { "preview_path_coverage_invalid" }
            val pathIndex = pathBuilder?.finish() ?: ContinuousPathIndex.EMPTY
            pathIndex.pathsByRole.indices.forEach { role ->
                check(pathIndex.pathsByRole[role].segmentCount == roleSegmentCounts[role]) {
                    "preview_path_role_count_invalid"
                }
            }
            return GcodeLayerPreview(
                startLayer = startLayer,
                endLayer = endLayer,
                layerCount = layerCount,
                minZMm = minZMm,
                maxZMm = maxZMm,
                segments = segments,
                roleSegmentCounts = roleSegmentCounts,
                layerZValues = layerZValues,
            ).also { preview ->
                storeExactPathIndex(preview, pathIndex)
                preview.surface = surface
                preview.frame // Compute bounds on the preview worker before the first camera frame.
            }
        }

        internal const val MAX_SEGMENTS = 120_000
        private fun checkValidLayerZValues(
            values: FloatArray,
            minZ: Float,
            maxZ: Float,
            allowSequentialOrder: Boolean = false,
        ) {
            check(values.all { it.isFinite() && it in minZ..maxZ && abs(it) <= MAX_COORDINATE_ABS_MM }) {
                "preview_layer_height_invalid"
            }
            // Only the file reader can verify object-boundary evidence. For
            // stand-alone payloads keep the stricter ascending-layer contract.
            if (allowSequentialOrder) return
            var index = 1
            while (index < values.size) {
                check(values[index - 1] < values[index]) { "preview_layer_height_order_invalid" }
                index += 1
            }
        }

        private const val HEADER_FLOATS = 10 + ROLE_COUNT
        private const val ROLE_COUNTS_OFFSET = 10
        private const val PATH_STRIDE = 1
        private const val MAX_LAYER_COUNT = 1_000_000
        internal const val MAX_PAYLOAD_FLOATS = HEADER_FLOATS +
            MAX_LAYER_COUNT +
            MAX_SEGMENTS * (SEGMENT_STRIDE + PATH_STRIDE) + PreviewSurface.MAX_FLOATS
        internal const val MAX_PAYLOAD_BYTES = MAX_PAYLOAD_FLOATS * Float.SIZE_BYTES
        private const val PAYLOAD_MAGIC = 17_491f
        private const val PAYLOAD_VERSION = 4f
        private const val MAX_COORDINATE_ABS_MM = 1_000_000f
    }
}

internal data class PreviewDerivedCacheState(
    val indexedPathCount: Int,
    val renderPlanCount: Int,
)

private fun FloatArray.exactInt(index: Int, maximum: Int): Int {
    val value = this[index]
    check(value.isFinite() && value % 1f == 0f && value in 0f..maximum.toFloat()) {
        "preview_integer_invalid"
    }
    return value.toInt()
}

private fun Float.exactTool(): Int {
    check(isFinite() && this % 1f == 0f) { "preview_tool_invalid" }
    val tool = toInt()
    check(tool in 0 until GcodeLayerPreview.MAX_TOOL_COUNT) { "preview_tool_invalid" }
    return tool
}

private fun FloatBuffer.exactInt(index: Int, maximum: Int): Int {
    val value = this[index]
    check(value.isFinite() && value % 1f == 0f && value in 0f..maximum.toFloat()) {
        "preview_integer_invalid"
    }
    return value.toInt()
}
