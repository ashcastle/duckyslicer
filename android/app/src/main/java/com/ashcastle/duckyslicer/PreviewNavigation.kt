package com.ashcastle.duckyslicer

import android.os.Build
import android.system.Os
import java.lang.ref.SoftReference
import java.lang.ref.WeakReference

/** Small immutable metadata shared by all inspected ranges of one file version.
 * Do not keep the full toolpath alive solely to show a Z label on the slider. */
internal class PreviewNavigation(
    val heights: FloatArray?,
    val overviewFrame: PreviewFrame?,
    preview: GcodeLayerPreview,
    val activity: LayerActivity? = null,
) {
    // A shortcut should point at a layer that really contains the selected
    // feature. Pick a long retained stroke per tool rather than guessing by
    // layer number. The full job's path array is not retained here.
    val sequentialOrder = preview.sequentialOrder
    val tools = activity?.tools ?: (0 until GcodeLayerPreview.MAX_TOOL_COUNT).filter(preview::hasTool)
    private val guides = IntArray(GcodeLayerPreview.MAX_TOOL_COUNT * GcodeLayerPreview.ROLE_COUNT) { -1 }
    private val guideLengths = FloatArray(guides.size)

    init {
        if (activity == null && heights != null && !sequentialOrder) {
            val segments = preview.segments
            for (i in segments.indices step GcodeLayerPreview.SEGMENT_STRIDE) {
                val role = segments[i + 5].toInt()
                if (role != SUPPORT && role != BRIDGE && role != INFILL) continue
                val tool = segments[i + GcodeLayerPreview.TOOL_OFFSET].toInt()
                val slot = role * GcodeLayerPreview.MAX_TOOL_COUNT + tool
                val dx = segments[i + 2] - segments[i]
                val dy = segments[i + 3] - segments[i + 1]
                val lengthSquared = dx * dx + dy * dy
                if (lengthSquared <= guideLengths[slot]) continue
                val layer = heights.binarySearch(segments[i + 4])
                if (layer < 0) continue
                guideLengths[slot] = lengthSquared
                guides[slot] = layer
            }
        }
    }

    fun guideLayer(role: Int, tool: Int?): Int? {
        if (role !in 0 until GcodeLayerPreview.ROLE_COUNT) return null
        if (activity != null) return activity.firstUse(role, tool)
        val base = role * GcodeLayerPreview.MAX_TOOL_COUNT
        val slot = if (tool != null) {
            if (tool !in 0 until GcodeLayerPreview.MAX_TOOL_COUNT) return null
            base + tool
        } else {
            (base until base + GcodeLayerPreview.MAX_TOOL_COUNT).maxBy { guideLengths[it] }
        }
        return guides[slot].takeIf { it >= 0 }
    }

    fun nearestLayer(height: Float): Int? {
        if (sequentialOrder) return null
        val z = heights?.takeIf { it.isNotEmpty() } ?: return null
        if (!height.isFinite() || height !in z.first()..z.last()) return null
        val result = z.binarySearch(height)
        if (result >= 0) return result
        val hi = -result - 1
        if (hi == 0) return 0
        if (hi == z.size) return z.lastIndex
        return if (height - z[hi - 1] <= z[hi] - height) hi - 1 else hi
    }

    companion object {
        const val INFILL = 2
        const val SUPPORT = 5
        const val BRIDGE = 6
    }
}

/** App-owned slices and imports are immutable files. Match their exact identity
 * on every read; a new slice at the same path must not reuse stale geometry. */
internal data class PreviewFileStamp(
    private val device: Long,
    private val inode: Long,
    private val size: Long,
    private val mtime: Long,
    private val mtimeNanos: Long,
    private val ctime: Long,
    private val ctimeNanos: Long,
) {
    fun identity(): String = "$device/$inode/$size/$mtime/$mtimeNanos/$ctime/$ctimeNanos"

    companion object {
        fun read(path: String): PreviewFileStamp? {
            // Android 8.0 only exposes seconds here. Keep native indexed seeks
            // on that version but skip the extra Kotlin overview cache.
            if (Build.VERSION.SDK_INT < 27) return null
            val stat = Os.stat(path)
            return PreviewFileStamp(
                stat.st_dev, stat.st_ino, stat.st_size,
                stat.st_mtim.tv_sec, stat.st_mtim.tv_nsec,
                stat.st_ctim.tv_sec, stat.st_ctim.tv_nsec,
            )
        }
    }
}

/** One disposable 3D overview, plus bounded height and extrusion summaries.
 * Ranges themselves are not cached. Native reads seek to a nearby boundary. */
internal object PreviewOverviewCache {
    private const val MAX_NAVIGATION_LAYERS = 65_536
    private var stamp: PreviewFileStamp? = null
    private var overview: SoftReference<GcodeLayerPreview>? = null
    private var navigation: WeakReference<PreviewNavigation>? = null
    private var generation = 0L

    data class Read(
        val stamp: PreviewFileStamp?,
        val generation: Long,
        val cached: GcodeLayerPreview?,
        val navigation: PreviewNavigation?,
    )

    fun begin(path: String, start: Int, end: Int): Read {
        val id = PreviewFileStamp.read(path)
        return synchronized(this) {
            val hit = if (id != null && id == stamp && minOf(start, end) == 0) {
                overview?.get()?.takeIf { maxOf(start, end) >= it.layerCount - 1 }
            } else {
                null
            }
            Read(id, generation, hit, if (id != null && id == stamp) navigation?.get() else null)
        }
    }

    fun finish(
        read: Read,
        path: String,
        preview: GcodeLayerPreview,
        activity: LayerActivity? = null,
    ): GcodeLayerPreview {
        // Build the legend off the UI thread, even for the first multicolor view.
        preview.toolSegmentCounts
        val id = read.stamp
        if (id != null) check(id == PreviewFileStamp.read(path)) { "preview_source_changed" }
        // Scanning for representative features can visit 120k strokes. Keep
        // that work outside the lock also used for main-thread memory trims.
        val document = read.navigation ?: if (preview.isWholePrint) navigationFor(preview, activity) else null
        preview.motionSource = MotionSource(path, id)
        document?.let(preview::attachNavigation)
        if (id != null && preview.isWholePrint && document != null) synchronized(this) {
            if (generation == read.generation) {
                stamp = id
                overview = SoftReference(preview)
                navigation = WeakReference(document)
            }
        }
        return preview
    }

    private fun navigationFor(preview: GcodeLayerPreview, activity: LayerActivity?): PreviewNavigation {
        val z = preview.layerZValues.takeIf {
            it.isNotEmpty() && it.size == preview.layerCount && it.size <= MAX_NAVIGATION_LAYERS
        }
        return PreviewNavigation(z, preview.frame, preview, activity)
    }

    @Synchronized
    fun clear() {
        generation++
        overview?.clear()
        overview = null
        // A retained screen may still own the small navigation table. Keep
        // only a weak reference so rotating it does not lose its Z controls.
    }
}
