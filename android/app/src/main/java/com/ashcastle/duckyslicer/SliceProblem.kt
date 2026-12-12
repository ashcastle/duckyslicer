package com.ashcastle.duckyslicer

import android.content.res.Resources
import org.json.JSONObject

/** The transform streams every printable vertex, including those omitted from the display mesh. */
internal fun checkPrintBounds(bounds: JSONObject, options: SliceOptions, index: Int) {
    val min = bounds.getJSONArray("min")
    val max = bounds.getJSONArray("max")
    val margin = 0.001
    val left = options.bedOriginX.toDouble()
    val bottom = options.bedOriginY.toDouble()
    if (max.getDouble(2) <= 0.0) {
        throw PlacementFailure(index, R.string.slice_below_bed)
    }
    if (max.getDouble(2) > options.maxPrintHeight + margin) {
        throw PlacementFailure(index, R.string.slice_too_high)
    }
    if (min.getDouble(0) < left - margin || min.getDouble(1) < bottom - margin ||
        max.getDouble(0) > left + options.bedSizeX + margin ||
        max.getDouble(1) > bottom + options.bedSizeY + margin
    ) {
        throw PlacementFailure(index, R.string.slice_outside_bed)
    }
}

private class PlacementFailure(val index: Int, val reason: Int) : IllegalArgumentException()

/** Keep worker messages, file paths and user-supplied G-code out of the UI. */
internal data class SliceProblem(val reason: Int, val objectIndex: Int? = null) {
    fun describe(resources: Resources, plateNumber: Int?, options: SliceOptions?): String {
        val message = when {
            objectIndex != null -> resources.getString(reason, objectIndex + 1)
            reason == R.string.slice_layer_limit && options != null ->
                resources.getString(reason, options.printerProfile.minLayerHeight, options.printerProfile.maxLayerHeight)
            reason == R.string.slice_layer_limit -> resources.getString(R.string.slice_error)
            else -> resources.getString(reason)
        }
        return if (plateNumber == null) message else
            resources.getString(R.string.slice_plate_error, plateNumber, message)
    }

    companion object {
        fun from(failure: Exception): SliceProblem {
            if (failure is PlacementFailure) return SliceProblem(failure.reason, failure.index)
            val message = failure.message.orEmpty()
            return SliceProblem(
                when {
                    message.contains("height is unavailable for this nozzle") -> R.string.slice_layer_limit
                    message.startsWith("Spiral vase") -> R.string.slice_vase_conflict
                    message.startsWith("Layer filament change") ||
                        message == "Volume filament assignment is unavailable" ||
                        message == "Height range filament is unavailable" -> R.string.slice_filament_conflict
                    message == "Model file is unavailable" || message == "Model transform failed" ->
                        R.string.slice_source_unavailable
                    message.startsWith("Not enough free space") || "ENOSPC" in message ||
                        "No space left on device" in message -> R.string.slice_storage_error
                    message.contains("timed out") -> R.string.slice_timeout
                    message == "Slicer returned an invalid layer count" ||
                        message == "Slicer could not produce output" ||
                        message == "Slicer returned no output" ||
                        message == "G-code output size is invalid" -> R.string.slice_no_paths
                    else -> R.string.slice_error
                },
            )
        }
    }
}
