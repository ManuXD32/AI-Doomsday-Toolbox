package com.example.llamadroid.onnx.qnn

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.documentfile.provider.DocumentFile
import com.example.llamadroid.data.db.ONNX_CAPABILITY_TXT2IMG
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.model.ModelRepository
import com.example.llamadroid.data.model.library.ModelClassification
import com.example.llamadroid.data.model.library.ModelClassificationPolicy
import com.example.llamadroid.data.model.library.ModelClassificationSource
import com.example.llamadroid.data.model.library.ModelFamily
import com.example.llamadroid.onnx.OnnxImportSupport
import com.example.llamadroid.onnx.OnnxInstallSource
import com.example.llamadroid.onnx.OnnxStorage
import com.example.llamadroid.onnx.buildOnnxImageGenModelEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

/** Thrown when an imported folder/zip fails the QNN rules; [check] carries the typed reasons for the UI. */
class QnnImportException(val check: QnnImportCheck) : Exception("QNN import rejected: ${check.problems}")

/** Pure helpers for archive entries (zip-slip guard and single-root-folder stripping). */
object QnnZipPaths {
    /** Allowed relative member paths only: no absolute paths, no `..`, no backslashes. */
    fun safe(name: String): String? {
        if (name.isBlank() || name.startsWith("/") || name.endsWith("/") || name.contains('\\')) return null
        if (name.split('/').any { it == ".." || it == "." || it.isEmpty() }) return null
        return name
    }

    /** Strips the common top-level folder AI Hub zips use, when every entry lives under it. */
    fun stripCommonRoot(names: List<String>): (String) -> String {
        val roots = names.mapNotNull { it.substringBefore('/', "").takeIf { r -> r.isNotEmpty() && it.contains('/') } }.toSet()
        val strip = names.isNotEmpty() && roots.size == 1 && names.all { it.startsWith(roots.first() + "/") }
        return { if (strip) it.removePrefix(roots.first() + "/") else it }
    }
}

/** Which installed QNN model the Image Generation screen runs (one preference, shared with the QNN screen). */
object QnnModelSelectionPrefs {
    private const val PREFS = "qnn_sd15"
    private const val KEY = "selected_model"

    fun get(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)

    fun set(context: Context, filename: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY, filename) }
    }

    /** The stored choice if it is still installed and usable, else the first usable model. */
    fun resolve(models: List<ModelEntity>, stored: String?): ModelEntity? =
        models.firstOrNull { it.filename == stored } ?: models.firstOrNull()
}

object QnnModelImporter {
    /** Extracts a zip (single root folder stripped) into a fresh managed directory and registers it. */
    suspend fun importZip(
        context: Context, repository: ModelRepository, uri: Uri, displayName: String,
        existingIds: Set<String>, userFamily: QnnFamily?, onProgress: (Float) -> Unit
    ): ModelEntity = withContext(Dispatchers.IO) {
        val (id, dir) = prepareDir(context, displayName, existingIds)
        try {
            val total = DocumentFile.fromSingleUri(context, uri)?.length()?.takeIf { it > 0 } ?: -1L
            var read = 0L
            val stage = File(dir, ".extract").apply { mkdirs() }
            val names = mutableListOf<String>()
            context.contentResolver.openInputStream(uri)!!.use { raw ->
                ZipInputStream(raw.buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val rel = QnnZipPaths.safe(entry.name)
                        if (entry.isDirectory || rel == null) continue
                        val target = File(stage, rel)
                        target.parentFile?.mkdirs()
                        target.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = zip.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                read += n
                                if (total > 0) onProgress((read.toFloat() / (total * 1.3f)).coerceIn(0f, 0.95f))
                            }
                        }
                        names += rel
                    }
                }
            }
            val strip = QnnZipPaths.stripCommonRoot(names)
            names.forEach { rel ->
                val dest = File(dir, strip(rel))
                dest.parentFile?.mkdirs()
                check(File(stage, rel).renameTo(dest)) { "Could not move $rel" }
            }
            stage.deleteRecursively()
            finish(repository, id, dir, uri.toString(), userFamily)
        } catch (e: Throwable) {
            OnnxImportSupport.deleteRecursively(dir)
            throw e
        }
    }

    /** Copies a folder (or a folder containing the model folder) into a fresh managed directory and registers it. */
    suspend fun importTree(
        context: Context, repository: ModelRepository, treeUri: Uri, displayName: String,
        existingIds: Set<String>, userFamily: QnnFamily?, onProgress: (Float) -> Unit
    ): ModelEntity = withContext(Dispatchers.IO) {
        val source = DocumentFile.fromTreeUri(context, treeUri) ?: error("Invalid folder")
        val (id, dir) = prepareDir(context, displayName, existingIds)
        try {
            OnnxImportSupport.copyDocumentTreeToDirectory(context, source, dir) { onProgress(it * 0.95f) }
            val nested = dir.listFiles().orEmpty().singleOrNull { it.isDirectory }
            if (nested != null && !File(dir, "unet.bin").exists() && File(nested, "unet.bin").exists()) {
                nested.listFiles().orEmpty().forEach { check(it.renameTo(File(dir, it.name))) { "Could not move ${it.name}" } }
                nested.deleteRecursively()
            }
            finish(repository, id, dir, treeUri.toString(), userFamily)
        } catch (e: Throwable) {
            OnnxImportSupport.deleteRecursively(dir)
            throw e
        }
    }

    private fun prepareDir(context: Context, displayName: String, existingIds: Set<String>): Pair<String, File> {
        OnnxStorage.ensureManagedRootsReady(context)
        val base = "qnn_" + OnnxImportSupport.sanitizeBundleId(displayName).removePrefix("qnn_")
        val id = OnnxImportSupport.makeUniqueBundleId(base, existingIds)
        val dir = OnnxStorage.managedBundleDir(context, id)
        OnnxImportSupport.deleteRecursively(dir)
        dir.mkdirs()
        return id to dir
    }

    private suspend fun finish(repository: ModelRepository, id: String, dir: File, reference: String, userFamily: QnnFamily?): ModelEntity {
        val check = QnnModelInspector.check(dir, QnnDeviceArch.current(), userFamily)
        if (!check.ok) throw QnnImportException(check)
        val family = check.family ?: throw QnnImportException(check.copy(problems = listOf(QnnImportProblem.FAMILY_UNKNOWN)))
        val validation = QnnBundleValidator.validateModels(dir)
        if (!validation.isValid) throw QnnImportException(check.copy(problems = listOf(QnnImportProblem.MISSING_FILES), missingFiles = validation.missingPaths))
        val entity = buildOnnxImageGenModelEntity(
            filename = id,
            path = dir.absolutePath,
            sizeBytes = OnnxImportSupport.recursiveSize(dir),
            repoId = "custom-import/$id",
            installSource = OnnxInstallSource.CUSTOM_IMPORT,
            supportedCapabilities = setOf(ONNX_CAPABILITY_TXT2IMG),
            referenceUri = reference,
            referencePath = null
        ).copy(
            onnxPipelineFamily = family.pipelineFamily,
            classificationSource = ModelClassificationSource.AUTO.storedValue,
            detectedClassificationJson = ModelClassificationPolicy.evidenceJson(
                ModelClassification(
                    family = ModelFamily.ONNX,
                    type = com.example.llamadroid.data.db.ModelType.ONNX_IMAGE_GEN,
                    role = "image_gen",
                    capabilities = setOf(ONNX_CAPABILITY_TXT2IMG)
                )
            )
        )
        repository.insertModel(entity)
        return entity
    }
}
