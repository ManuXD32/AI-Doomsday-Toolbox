package com.example.llamadroid.onnx.qnn

import com.example.llamadroid.data.model.currentLiteRtDeviceTargetInfo
import com.example.llamadroid.onnx.ONNX_ASSET_KIND_QNN_SD15_BUNDLE
import com.example.llamadroid.onnx.ONNX_PIPELINE_FAMILY_QNN_SD15
import com.example.llamadroid.onnx.ONNX_PIPELINE_FAMILY_QNN_SD21
import com.example.llamadroid.onnx.OnnxCatalogEntry
import com.example.llamadroid.onnx.OnnxCatalogProvider
import com.example.llamadroid.util.DeviceAcceleration

/** Model families the NPU runner can know about; [pipelineFamily] is stored on the installed ModelEntity. */
enum class QnnFamily(
    val pipelineFamily: String,
    /** Width of the text-encoder output (768 for CLIP-L, 1024 for OpenCLIP-H). */
    val textEmbeddingDim: Int
) {
    SD15(ONNX_PIPELINE_FAMILY_QNN_SD15, 768),
    SD21(ONNX_PIPELINE_FAMILY_QNN_SD21, 1024);

    companion object {
        fun fromPipelineFamily(value: String?): QnnFamily? = entries.firstOrNull { it.pipelineFamily == value }
        fun fromEmbeddingDim(dim: Int): QnnFamily? = entries.firstOrNull { it.textEmbeddingDim == dim }
    }
}

const val QNN_RUNNER_SUPPORTS_SD21 = true

/**
 * What the bundled `feature_media_snapdragon_qnn` runner can execute. The root flips these constants
 * once the runner (QN2) ships SD2.1 support or additional HTP skel/stub libraries.
 */
object QnnRunnerCapabilities {
    /** SD2.1: the runner reads the embedding width and picks v-prediction plus the "!" pad itself. */
    val supportedFamilies: Set<QnnFamily> = if (QNN_RUNNER_SUPPORTS_SD21) setOf(QnnFamily.SD15, QnnFamily.SD21) else setOf(QnnFamily.SD15)
    /** v75 is verified on device; v69/v79/v81 libraries are packaged by the runner module but untested on hardware. */
    val supportedArches: Set<String> = setOf("v69", "v75", "v79", "v81")

    fun supports(family: QnnFamily): Boolean = family in supportedFamilies
    fun supportsArch(arch: String?): Boolean = arch != null && arch in supportedArches
}

/** One Qualcomm AI Hub precompiled download (w8a16 context binaries, no login needed). */
data class QnnCatalogEntry(
    val bundleId: String,
    val family: QnnFamily,
    val displayName: String,
    val chipSlug: String,
    val chipLabel: String,
    val htpArch: String,
    val qairt: String,
    val url: String,
    val sizeBytes: Long,
    /** False when [sizeBytes] is an estimate (the archive size was not measured). */
    val sizeExact: Boolean,
    val sha256: String?,
    val licenseName: String,
    val licenseUrl: String
) {
    val stableId: String get() = com.example.llamadroid.onnx.buildOnnxCatalogStableId(OnnxCatalogProvider.SDAI, bundleId)
    val assetName: String get() = url.substringAfterLast('/')
}

object QnnModelCatalog {
    private const val BASE = "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models"
    private const val RELEASE = "v0.68.0"
    private const val QAIRT_8GEN3 = "2.50.0.260828221209"
    private const val QAIRT_OTHER = "2.51.0.260929181845"
    private const val LICENSE_NAME = "CreativeML OpenRAIL-M"

    private data class Chip(val slug: String, val idSuffix: String, val label: String, val arch: String, val qairt: String)

    private val chips = listOf(
        Chip("snapdragon_8gen1", "8gen1", "Snapdragon 8 Gen 1", "v69", QAIRT_OTHER),
        Chip("snapdragon_8gen3", "8gen3", "Snapdragon 8 Gen 3", "v75", QAIRT_8GEN3),
        Chip("snapdragon_8_elite_for_galaxy", "8elite", "Snapdragon 8 Elite", "v79", QAIRT_OTHER),
        Chip("snapdragon_8_elite_gen5_for_galaxy", "8elitegen5", "Snapdragon 8 Elite Gen 5", "v81", QAIRT_OTHER)
    )

    /** Measured archive sizes (q0 research, HEAD requests); missing combinations use the estimate below. */
    private val measuredSizes = mapOf(
        "stable_diffusion_v1_5/snapdragon_8gen3" to 709_724_514L,
        "stable_diffusion_v1_5/snapdragon_8_elite_for_galaxy" to 710_882_932L,
        "stable_diffusion_v1_5/snapdragon_8_elite_gen5_for_galaxy" to 712_447_661L,
        "stable_diffusion_v2_1/snapdragon_8gen3" to 873_054_071L,
        "stable_diffusion_v2_1/snapdragon_8_elite_for_galaxy" to 874_635_699L
    )
    private val estimatedSizes = mapOf("stable_diffusion_v1_5" to 711_000_000L, "stable_diffusion_v2_1" to 875_000_000L)

    private fun entry(family: QnnFamily, chip: Chip): QnnCatalogEntry {
        val modelId = if (family == QnnFamily.SD15) "stable_diffusion_v1_5" else "stable_diffusion_v2_1"
        val measured = measuredSizes["$modelId/${chip.slug}"]
        val legacy = family == QnnFamily.SD15 && chip.slug == "snapdragon_8gen3"
        return QnnCatalogEntry(
            bundleId = if (legacy) QNN_SD15_BUNDLE_ID else "qnn_${family.name.lowercase()}_${chip.idSuffix}",
            family = family,
            displayName = (if (family == QnnFamily.SD15) "Stable Diffusion 1.5" else "Stable Diffusion 2.1") + " (${chip.label})",
            chipSlug = chip.slug,
            chipLabel = chip.label,
            htpArch = chip.arch,
            qairt = chip.qairt,
            url = "$BASE/$modelId/releases/$RELEASE/$modelId-qnn_context_binary-w8a16-qualcomm_${chip.slug}.zip",
            sizeBytes = measured ?: estimatedSizes.getValue(modelId),
            sizeExact = measured != null,
            sha256 = if (legacy) QNN_SD15_ARCHIVE_SHA256 else null,
            licenseName = LICENSE_NAME,
            licenseUrl = QNN_SD15_LICENSE_URL
        )
    }

    val all: List<QnnCatalogEntry> = QnnFamily.entries.flatMap { family -> chips.map { entry(family, it) } }

    fun forArch(arch: String?): List<QnnCatalogEntry> = if (arch == null) emptyList() else all.filter { it.htpArch == arch }

    fun forDevice(): List<QnnCatalogEntry> = forArch(QnnDeviceArch.current())

    fun findByBundleId(bundleId: String?): QnnCatalogEntry? = all.firstOrNull { it.bundleId == bundleId }

    fun isQnnBundleId(bundleId: String?): Boolean = findByBundleId(bundleId) != null

    /** SD1.5 entry for this phone, used by Easy mode; falls back to the legacy 8 Gen 3 id off-device. */
    fun easyBundleId(arch: String? = QnnDeviceArch.current()): String =
        forArch(arch).firstOrNull { it.family == QnnFamily.SD15 }?.bundleId ?: QNN_SD15_BUNDLE_ID

    /** Registers the entry with the shared ONNX download path (same archive pipeline as every ONNX bundle). */
    fun toOnnxEntry(entry: QnnCatalogEntry): OnnxCatalogEntry = OnnxCatalogEntry(
        provider = OnnxCatalogProvider.SDAI,
        bundleId = entry.bundleId,
        title = entry.displayName,
        assetName = entry.assetName,
        releaseTag = RELEASE,
        sourceLabel = "qualcomm/" + if (entry.family == QnnFamily.SD15) "Stable-Diffusion-v1.5" else "Stable-Diffusion-v2.1",
        summary = "Qualcomm AI Hub ${entry.displayName} on the Hexagon NPU (512x512, text to image only). " +
            "${entry.licenseName} use restrictions apply.",
        archiveSizeBytes = entry.sizeBytes,
        assetKind = ONNX_ASSET_KIND_QNN_SD15_BUNDLE,
        pipelineFamily = entry.family.pipelineFamily,
        directDownloadUrl = entry.url,
        archiveSha256 = entry.sha256
    )
}

/** HTP architecture detection for the AI Hub catalog (adds v69, which the Hexagon llama/sd engines do not use). */
object QnnDeviceArch {
    fun current(): String? =
        fromTargets(runCatching { currentLiteRtDeviceTargetInfo().normalizedTargets }.getOrDefault(emptySet()))

    fun fromTargets(targets: Set<String>): String? = when {
        "sm8450" in targets || "sm8475" in targets -> "v69"
        else -> DeviceAcceleration.hexagonHtpArch(targets)
    }

    /** True when the device has catalog entries and the runner packages that architecture. */
    fun runnerSupported(targets: Set<String>? = null): Boolean =
        QnnRunnerCapabilities.supportsArch(if (targets == null) current() else fromTargets(targets))
}
