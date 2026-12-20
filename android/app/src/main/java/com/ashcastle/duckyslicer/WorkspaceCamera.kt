package com.ashcastle.duckyslicer

internal enum class WorkspaceCameraPreset {
    ISOMETRIC,
    TOP,
    FRONT,
    RIGHT,
}

internal data class WorkspaceCameraRequest(
    val id: Long,
    val preset: WorkspaceCameraPreset,
)

internal data class WorkspaceCameraPose(
    val yawDegrees: Float,
    val elevationDegrees: Float,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
)

internal fun cameraPoseForPreset(preset: WorkspaceCameraPreset): WorkspaceCameraPose =
    when (preset) {
        WorkspaceCameraPreset.ISOMETRIC -> WorkspaceCameraPose(
            yawDegrees = -45f,
            elevationDegrees = 55f,
        )
        WorkspaceCameraPreset.TOP -> WorkspaceCameraPose(
            yawDegrees = -90f,
            elevationDegrees = 86f,
        )
        WorkspaceCameraPreset.FRONT -> WorkspaceCameraPose(
            yawDegrees = 0f,
            elevationDegrees = 18f,
        )
        WorkspaceCameraPreset.RIGHT -> WorkspaceCameraPose(
            yawDegrees = 90f,
            elevationDegrees = 18f,
        )
    }

/** Fit the projected bounds, including height. An off-center part should orbit
 * around itself while measuring, painting, rotating or editing dimensions. */
internal fun focusedModelPose(
    t: ModelTransform,
    extents: PrintExtents,
    width: Float,
    height: Float,
    bedWidth: Float,
    bedHeight: Float,
    yaw: Float,
    elevation: Float,
    preferredZoom: Float? = null,
): WorkspaceCameraPose? {
    if (width <= 0f || height <= 0f || bedWidth <= 0f || bedHeight <= 0f) return null
    val a = Math.toRadians(yaw.toDouble())
    val b = Math.toRadians(elevation.toDouble())
    val cosYaw = kotlin.math.cos(a).toFloat()
    val sinYaw = kotlin.math.sin(a).toFloat()
    val cosPitch = kotlin.math.cos(b).toFloat()
    val sinPitch = kotlin.math.sin(b).toFloat()
    val box = extents.xy
    val projectedWidth = kotlin.math.abs(box.width * cosYaw) + kotlin.math.abs(box.depth * sinYaw)
    val projectedHeight = (kotlin.math.abs(box.width * sinYaw) + kotlin.math.abs(box.depth * cosYaw)) *
        sinPitch + extents.height * cosPitch
    val scale = minOf(width * 0.64f, height * 0.72f) / maxOf(bedWidth, bedHeight)
    val fit = minOf(
        width * 0.62f / projectedWidth.coerceAtLeast(0.001f),
        height * 0.60f / projectedHeight.coerceAtLeast(0.001f),
    ) / scale
    // Let the user see size changes before zooming out to avoid clipping.
    val zoom = (preferredZoom?.coerceAtMost(fit * 1.32f) ?: fit).coerceIn(0.45f, 12f)
    val x = box.centerX + t.offsetXmm
    val y = box.centerY + t.offsetYmm
    val z = extents.height / 2f + t.offsetZmm
    return WorkspaceCameraPose(
        yaw, elevation, zoom,
        -(x * cosYaw - y * sinYaw) * scale * zoom,
        -((x * sinYaw + y * cosYaw) * sinPitch - z * cosPitch) * scale * zoom,
    )
}
