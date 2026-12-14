package com.example.llamadroid.onnx.qnn

import com.example.llamadroid.R
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.onnx.ONNX_PIPELINE_FAMILY_QNN_SD15
import java.io.File
import java.security.MessageDigest

/** Catalog identity of the Qualcomm AI Hub SD1.5 NPU bundle (SM8650, Hexagon v75, w8a16). */
const val QNN_SD15_BUNDLE_ID = "qnn_sd15_8gen3"
const val QNN_SD15_DOWNLOAD_URL =
    "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/stable_diffusion_v1_5/" +
        "releases/v0.68.0/stable_diffusion_v1_5-qnn_context_binary-w8a16-qualcomm_snapdragon_8gen3.zip"
const val QNN_SD15_ARCHIVE_BYTES = 709_724_514L
const val QNN_SD15_ARCHIVE_SHA256 = "0e9299c8b3344ddb6463eefcc9ab7dad232312dff42990badba5a5b379b153f8"
const val QNN_SD15_LICENSE_URL = "https://huggingface.co/spaces/CompVis/stable-diffusion-license"

/** One pinned file of the NPU bundle. */
data class QnnPinnedFile(
    val relativePath: String,
    val sizeBytes: Long,
    val sha256: String? = null,
    val url: String? = null
)

object QnnSd15Bundle {
    private const val CLIP_REVISION = "32bd64288804d66eefd0ccbe215aa642df71cc41"

    /** Context binaries inside the archive (exact sizes; the archive itself is pinned above). */
    val modelFiles: List<QnnPinnedFile> = listOf(
        QnnPinnedFile("text_encoder.bin", 163_029_904L),
        QnnPinnedFile("unet.bin", 880_394_032L),
        QnnPinnedFile("vae.bin", 60_133_216L)
    )

    /** CLIP tokenizer files, fetched on first use from openai/clip-vit-large-patch14 at a pinned revision. */
    val tokenizerFiles: List<QnnPinnedFile> = listOf(
        QnnPinnedFile(
            "tokenizer/vocab.json", 961_143L,
            "3f0c4f7d2086b61b38487075278ea9ed04edb53a03cbb045b86c27190fa8fb69",
            "https://huggingface.co/openai/clip-vit-large-patch14/resolve/$CLIP_REVISION/vocab.json"
        ),
        QnnPinnedFile(
            "tokenizer/merges.txt", 524_619L,
            "9fd691f7c8039210e0fced15865466c65820d09b63988b0174bfe25de299051a",
            "https://huggingface.co/openai/clip-vit-large-patch14/resolve/$CLIP_REVISION/merges.txt"
        )
    )
}

data class QnnBundleValidation(val isValid: Boolean, val missingPaths: List<String>)

object QnnBundleValidator {
    /** Smallest plausible context binary; guards empty or truncated files of bundles whose exact sizes are not pinned. */
    const val MIN_BIN_BYTES = 1L shl 20

    /**
     * The three context binaries must exist. Every bundle (SD1.5 8 Gen 3 pin, other AI Hub chips, SD2.1, imports) only needs a plausible size (downloads are checked by archive size/SHA-256 instead).
     */
    fun validateModels(root: File): QnnBundleValidation {
        val bad = QnnSd15Bundle.modelFiles.filterNot {
            val f = File(root, it.relativePath)
            f.isFile && (f.length() == it.sizeBytes || f.length() >= MIN_BIN_BYTES)
        }.map { it.relativePath }
        return QnnBundleValidation(bad.isEmpty(), bad)
    }

    /** Tokenizer files present with the pinned size (hash is checked when they are downloaded). */
    fun tokenizerReady(root: File): Boolean = QnnSd15Bundle.tokenizerFiles.all {
        val f = File(root, it.relativePath)
        f.isFile && f.length() == it.sizeBytes
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** True for the installed NPU bundle row (pipeline family set by the catalog download). */
fun ModelEntity.isQnnSd15Bundle(): Boolean =
    type == ModelType.ONNX_IMAGE_GEN && onnxPipelineFamily == ONNX_PIPELINE_FAMILY_QNN_SD15

/** True for any installed QNN row (SD1.5 or SD2.1 family). */
fun ModelEntity.isQnnBundle(): Boolean =
    type == ModelType.ONNX_IMAGE_GEN && QnnFamily.fromPipelineFamily(onnxPipelineFamily) != null

fun ModelEntity.qnnFamily(): QnnFamily? = QnnFamily.fromPipelineFamily(onnxPipelineFamily)

/** Short display name of the installed NPU model's family (result label, "bundle ready" text). */
fun ModelEntity.qnnModelNameRes(): Int =
    if (qnnFamily() == QnnFamily.SD21) R.string.onnx_qnn_model_name_sd21 else R.string.onnx_qnn_model_name

fun ModelEntity.isInstalledQnnBundle(): Boolean =
    isQnnBundle() && QnnBundleValidator.validateModels(File(path)).isValid

/** True when the row is the NPU bundle and its context binaries are intact on disk. */
fun ModelEntity.isInstalledQnnSd15Bundle(): Boolean =
    isQnnSd15Bundle() && QnnBundleValidator.validateModels(File(path)).isValid

enum class QnnSampler(val cliValue: String) {
    EULER("euler"),
    EULER_A("euler_a"),
    DPMPP_2M("dpmpp_2m")
}

/** User options for one NPU run; size is fixed at 512x512 by the package. */
data class QnnSdOptions(
    val prompt: String,
    val negativePrompt: String = "",
    val steps: Int = 20,
    val cfgScale: Float = 7.5f,
    val seed: Long = -1L,
    val sampler: QnnSampler = QnnSampler.DPMPP_2M
) {
    companion object {
        const val SIZE = 512
        const val MIN_STEPS = 1
        const val MAX_STEPS = 50
        const val MAX_CFG = 30f
    }
}
