package com.example.llamadroid.media

import org.json.JSONObject
import java.io.File

/**
 * Details of a processed video (upscale, interpolation, generated) stored next to the output as
 * `<name>.adtmeta.json` so the gallery "Media details" can show them. Absent fields are hidden.
 */
data class VideoProcessingMetadata(
    val operation: String,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double? = null,
    val frames: Int? = null,
    val durationMs: Long? = null,
    val sizeBytes: Long? = null,
    val modelName: String? = null,
    val backend: String? = null,
    /** Non-blank when the run fell back to the CPU engine; holds the short reason. */
    val fallbackReason: String? = null,
    val processingTimeMs: Long? = null,
    val sourceName: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("operation", operation)
        put("width", width)
        put("height", height)
        put("fps", fps)
        put("frames", frames)
        put("durationMs", durationMs)
        put("sizeBytes", sizeBytes)
        put("modelName", modelName)
        put("backend", backend)
        put("fallbackReason", fallbackReason)
        put("processingTimeMs", processingTimeMs)
        put("sourceName", sourceName)
        put("createdAt", createdAt)
    }

    companion object {
        const val SIDECAR_SUFFIX = ".adtmeta.json"

        fun sidecarFor(video: File): File =
            File(video.parentFile ?: video.absoluteFile.parentFile ?: File("."), video.nameWithoutExtension + SIDECAR_SUFFIX)

        /** Writes the sidecar for [video]; fills the size from the file when not given. Never throws. */
        fun write(video: File, metadata: VideoProcessingMetadata) {
            runCatching {
                val full = if (metadata.sizeBytes == null && video.isFile) metadata.copy(sizeBytes = video.length()) else metadata
                sidecarFor(video).writeText(full.toJson().toString(2))
            }
        }

        fun read(video: File): VideoProcessingMetadata? {
            val file = sidecarFor(video)
            if (!file.isFile) return null
            return runCatching { fromJson(JSONObject(file.readText())) }.getOrNull()
        }

        fun fromJson(json: JSONObject): VideoProcessingMetadata = VideoProcessingMetadata(
            operation = json.optString("operation"),
            width = json.optInt("width", 0),
            height = json.optInt("height", 0),
            fps = if (json.isNull("fps") || !json.has("fps")) null else json.optDouble("fps"),
            frames = json.optInt("frames", -1).takeIf { it >= 0 },
            durationMs = json.optLong("durationMs", -1L).takeIf { it >= 0L },
            sizeBytes = json.optLong("sizeBytes", -1L).takeIf { it >= 0L },
            modelName = json.optString("modelName").ifBlank { null },
            backend = json.optString("backend").ifBlank { null },
            fallbackReason = json.optString("fallbackReason").ifBlank { null },
            processingTimeMs = json.optLong("processingTimeMs", -1L).takeIf { it >= 0L },
            sourceName = json.optString("sourceName").ifBlank { null },
            createdAt = json.optLong("createdAt", 0L)
        )
    }
}

/** Plain label/value lines for a processed video; label ids are resolved by the caller. */
internal fun VideoProcessingMetadata.resolutionText(): String? =
    if (width > 0 && height > 0) "$width x $height" else null
