package com.example.llamadroid.onnx.qnn

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Parsed subset of the AI Hub `metadata.json` that ships beside the context binaries. */
data class QnnModelMetadata(
    val runtime: String?,
    val precision: String?,
    val htpArch: String?,
    val qairt: String?,
    val textEmbeddingDim: Int?,
    val hasControlNet: Boolean
)

enum class QnnImportProblem { MISSING_FILES, NOT_QNN_CONTEXT, WRONG_PRECISION, ARCH_MISMATCH, QAIRT_TOO_NEW, FAMILY_UNKNOWN, CONTROLNET }

/** [problems] empty = importable. [verified] is false when there was no metadata.json (user picks the family). */
data class QnnImportCheck(
    val problems: List<QnnImportProblem>,
    val verified: Boolean,
    val family: QnnFamily?,
    val htpArch: String?,
    val qairt: String?,
    val missingFiles: List<String> = emptyList()
) {
    val ok: Boolean get() = problems.isEmpty()
}

object QnnModelInspector {
    const val BUNDLED_QAIRT = "2.52"
    val requiredFiles = listOf("text_encoder.bin", "unet.bin", "vae.bin")

    /** Normalizes `v75`, `V75`, `75`, `HTP v75` to `v75`; null if no number is present. */
    fun normalizeArch(raw: String?): String? =
        raw?.let { Regex("(\\d{2})").find(it)?.groupValues?.get(1) }?.let { "v$it" }

    fun parseMetadata(json: String): QnnModelMetadata? = runCatching {
        val root = JSONObject(json)
        val chip = root.optJSONObject("chipset_attributes")
        val tools = root.optJSONObject("tool_versions")
        val htp = chip?.opt("htp_version")?.toString() ?: root.optString("htp_version").ifBlank { null }
        QnnModelMetadata(
            runtime = root.optString("runtime").ifBlank { null },
            precision = root.optString("precision").ifBlank { null },
            htpArch = normalizeArch(htp),
            qairt = (tools?.opt("qairt")?.toString() ?: root.optString("qairt")).ifBlank { null },
            textEmbeddingDim = findEmbeddingDim(root),
            hasControlNet = containsKey(root, "controlnet")
        )
    }.getOrNull()

    /** Looks for any `[1, 77, N]` integer array (the text-encoder output) anywhere in the document. */
    private fun findEmbeddingDim(node: Any?): Int? = when (node) {
        is JSONObject -> node.keys().asSequence().firstNotNullOfOrNull { findEmbeddingDim(node.opt(it)) }
        is JSONArray -> {
            if (node.length() == 3 && (0 until 3).all { node.optInt(it, -1) >= 0 && node.opt(it) is Number } &&
                node.optInt(0) == 1 && node.optInt(1) == 77
            ) node.optInt(2)
            else (0 until node.length()).firstNotNullOfOrNull { findEmbeddingDim(node.opt(it)) }
        }
        else -> null
    }

    private fun containsKey(node: Any?, needle: String): Boolean = when (node) {
        is JSONObject -> node.keys().asSequence().any { it.contains(needle, ignoreCase = true) || containsKey(node.opt(it), needle) }
        is JSONArray -> (0 until node.length()).any { containsKey(node.opt(it), needle) }
        else -> false
    }

    /** `major.minor` comparison; a QAIRT string like `v2.50.0.2608...` or `2.51.0.2609...` is accepted. */
    fun qairtWithinBundle(qairt: String?, bundled: String = BUNDLED_QAIRT): Boolean {
        val have = Regex("(\\d+)\\.(\\d+)").find(qairt ?: return true) ?: return true
        val limit = Regex("(\\d+)\\.(\\d+)").find(bundled) ?: return true
        val h = have.groupValues[1].toInt() * 1000 + have.groupValues[2].toInt()
        val l = limit.groupValues[1].toInt() * 1000 + limit.groupValues[2].toInt()
        return h <= l
    }

    fun readMetadata(dir: File): QnnModelMetadata? =
        File(dir, "metadata.json").takeIf { it.isFile && it.length() < 4_000_000 }?.let { parseMetadata(it.readText()) }

    /** HTP architecture recorded in the bundle, null when unknown (legacy installs have no metadata). */
    fun htpArchOf(dir: File): String? = readMetadata(dir)?.htpArch

    /**
     * Import rules: the three binaries must exist; with metadata the runtime/precision/arch/QAIRT/family
     * must fit this phone and runner; without metadata the bundle is accepted as "unverified" and the user
     * supplies the family ([userFamily]).
     */
    fun check(dir: File, deviceArch: String?, userFamily: QnnFamily? = null, bundledQairt: String = BUNDLED_QAIRT): QnnImportCheck {
        val missing = requiredFiles.filterNot { File(dir, it).let { f -> f.isFile && f.length() > 0 } }
        val meta = readMetadata(dir)
        val problems = mutableListOf<QnnImportProblem>()
        if (missing.isNotEmpty()) problems += QnnImportProblem.MISSING_FILES
        if (meta == null) {
            if (userFamily == null) problems += QnnImportProblem.FAMILY_UNKNOWN
            return QnnImportCheck(problems, false, userFamily, null, null, missing)
        }
        if (meta.runtime != null && !meta.runtime.contains("qnn_context_binary", ignoreCase = true)) problems += QnnImportProblem.NOT_QNN_CONTEXT
        if (meta.precision != null && !meta.precision.equals("w8a16", ignoreCase = true)) problems += QnnImportProblem.WRONG_PRECISION
        if (meta.htpArch != null && deviceArch != null && meta.htpArch != deviceArch) problems += QnnImportProblem.ARCH_MISMATCH
        if (!qairtWithinBundle(meta.qairt, bundledQairt)) problems += QnnImportProblem.QAIRT_TOO_NEW
        if (meta.hasControlNet || File(dir, "controlnet.bin").isFile) problems += QnnImportProblem.CONTROLNET
        val family = meta.textEmbeddingDim?.let(QnnFamily::fromEmbeddingDim) ?: userFamily
        if (family == null) problems += QnnImportProblem.FAMILY_UNKNOWN
        return QnnImportCheck(problems.distinct(), true, family, meta.htpArch, meta.qairt, missing)
    }
}
