package com.example.llamadroid.ui.models

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.llamadroid.R
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.data.model.DownloadProgressHolder
import com.example.llamadroid.data.model.ModelRepository
import com.example.llamadroid.data.model.library.ModelDeletionStatus
import com.example.llamadroid.onnx.OnnxCatalogProvider
import com.example.llamadroid.onnx.buildOnnxCatalogStableId
import com.example.llamadroid.onnx.parseOnnxCatalogBundleId
import com.example.llamadroid.onnx.qnn.QnnBundleValidator
import com.example.llamadroid.onnx.qnn.QnnDeviceArch
import com.example.llamadroid.onnx.qnn.QnnFamily
import com.example.llamadroid.onnx.qnn.QnnModelCatalog
import com.example.llamadroid.onnx.qnn.QnnModelImporter
import com.example.llamadroid.onnx.qnn.QnnModelInspector
import com.example.llamadroid.onnx.qnn.QnnModelSelectionPrefs
import com.example.llamadroid.onnx.qnn.QnnRunnerCapabilities
import com.example.llamadroid.onnx.qnn.isQnnBundle
import com.example.llamadroid.onnx.qnn.qnnFamily
import com.example.llamadroid.ui.ai.QnnLicenseDialog
import com.example.llamadroid.ui.ai.QnnLicensePrefs
import com.example.llamadroid.ui.components.AppScreenScaffold
import com.example.llamadroid.ui.components.AppScrollableTabRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Per-model check result computed off the main thread. */
private data class QnnRowState(val valid: Boolean, val verified: Boolean)

/**
 * Canonical management screen for Snapdragon NPU (QNN) image models: AI Hub downloads for this phone's
 * Hexagon version plus user imports. Downloads use the shared ONNX archive pipeline; the Image Generation
 * NPU section links here ("Manage QNN models").
 */
@Composable
fun QnnModelsScreen(navController: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.getDatabase(context) }
    val repository = remember { ModelRepository(context, db.modelDao()) }
    val allImageModels by db.modelDao().getModelsByTypes(listOf(ModelType.ONNX_IMAGE_GEN)).collectAsState(initial = emptyList())
    val models = remember(allImageModels) { allImageModels.filter { it.isQnnBundle() }.sortedBy { it.filename.lowercase() } }
    val progress by DownloadProgressHolder.progress.collectAsState()
    val deviceArch = remember { QnnDeviceArch.current() }
    val catalog = remember { QnnModelCatalog.forArch(deviceArch) }
    val installedIds = remember(models) { models.mapNotNull { parseOnnxCatalogBundleId(it.repoId) }.toSet() }
    var selectedName by remember { mutableStateOf(QnnModelSelectionPrefs.get(context)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val rows = remember { mutableStateMapOf<String, QnnRowState>() }
    var pendingDelete by remember { mutableStateOf<ModelEntity?>(null) }
    var pendingLicense by remember { mutableStateOf<com.example.llamadroid.onnx.qnn.QnnCatalogEntry?>(null) }
    var deleteError by remember { mutableStateOf(false) }

    var showImport by remember { mutableStateOf(false) }
    var importSource by remember { mutableStateOf<QnnImportSource?>(null) }
    var importName by rememberSaveable { mutableStateOf("") }
    var importFamily by rememberSaveable { mutableStateOf(QnnFamily.SD15) }
    var importing by remember { mutableStateOf(false) }
    var importProgress by remember { mutableFloatStateOf(0f) }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val label = androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri)?.name ?: uri.lastPathSegment.orEmpty()
        importSource = QnnImportSource(uri, true, label)
        if (importName.isBlank()) importName = label.substringBeforeLast('.')
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val label = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment.orEmpty()
        importSource = QnnImportSource(uri, false, label)
        if (importName.isBlank()) importName = label
    }

    LaunchedEffect(models) {
        withContext(Dispatchers.IO) {
            models.forEach { model ->
                val dir = File(model.path)
                rows[model.filename] = QnnRowState(
                    valid = QnnBundleValidator.validateModels(dir).isValid,
                    verified = QnnModelInspector.readMetadata(dir) != null
                )
            }
        }
    }

    fun startDownload(entry: com.example.llamadroid.onnx.qnn.QnnCatalogEntry) {
        repository.startOnnxCatalogDownload(QnnModelCatalog.toOnnxEntry(entry))
        Toast.makeText(context, resources.getString(R.string.qnn_models_download_started, entry.displayName), Toast.LENGTH_SHORT).show()
    }

    pendingLicense?.let { entry ->
        QnnLicenseDialog(
            onAccept = {
                QnnLicensePrefs.accept(context)
                pendingLicense = null
                startDownload(entry)
            },
            onDismiss = { pendingLicense = null }
        )
    }

    if (showImport) {
        QnnImportDialog(
            source = importSource,
            name = importName,
            family = importFamily,
            onName = { importName = it },
            onFamily = { importFamily = it },
            onPickZip = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
            onPickFolder = { folderPicker.launch(null) },
            onDismiss = { showImport = false },
            onConfirm = {
                val source = importSource ?: return@QnnImportDialog
                showImport = false
                importing = true
                importProgress = 0f
                scope.launch {
                    val existing = allImageModels.map { it.filename }.toSet()
                    val result = runCatching {
                        if (source.isZip) {
                            QnnModelImporter.importZip(context, repository, source.uri, importName, existing, importFamily) { importProgress = it }
                        } else {
                            QnnModelImporter.importTree(context, repository, source.uri, importName, existing, importFamily) { importProgress = it }
                        }
                    }
                    importing = false
                    importSource = null
                    importName = ""
                    Toast.makeText(
                        context,
                        result.fold(
                            onSuccess = { resources.getString(R.string.qnn_models_import_done, it.filename) },
                            onFailure = { qnnImportFailureText(context, it) }
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
    }

    pendingDelete?.let { model ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.qnn_models_delete_title)) },
            text = { Text(stringResource(R.string.qnn_models_delete_desc, model.filename)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val done = runCatching { repository.deleteModelWithResult(model) }.getOrNull()?.status == ModelDeletionStatus.COMPLETED
                        deleteError = !done
                        if (done) pendingDelete = null
                    }
                }) { Text(stringResource(R.string.qnn_models_delete)) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }

    AppScreenScaffold(
        title = stringResource(R.string.qnn_models_title),
        subtitle = stringResource(R.string.qnn_models_subtitle),
        onBack = { navController.popBackStack() }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ModelFamilyChipRow(navController, current = null, modifier = Modifier.padding(horizontal = 16.dp), qnnSelected = true)
            AppScrollableTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.qnn_models_tab_installed, models.size), maxLines = 1) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.qnn_models_tab_discover), maxLines = 1) })
            }
            FilledTonalButton(
                onClick = { showImport = true },
                enabled = !importing,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text(stringResource(R.string.qnn_models_import_action), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (importing) {
                LinearProgressIndicator(progress = { importProgress }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                Text(
                    stringResource(R.string.qnn_models_importing),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (deleteError) {
                Text(
                    stringResource(R.string.qnn_models_delete_failed),
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.error
                )
            }
            // The list owns the remaining height and scrolls; every row stays reachable on short phones.
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (tab == 0) {
                    if (models.isEmpty()) {
                        item { Text(stringResource(R.string.qnn_models_empty_installed), style = MaterialTheme.typography.bodyMedium) }
                    }
                    items(models, key = { it.filename }) { model ->
                        val state = rows[model.filename] ?: QnnRowState(valid = true, verified = false)
                        val family = model.qnnFamily()
                        val usable = family != null && QnnRunnerCapabilities.supports(family)
                        val chosen = QnnModelSelectionPrefs.resolve(models.filter { m -> m.qnnFamily()?.let(QnnRunnerCapabilities::supports) == true }, selectedName)
                        QnnInstalledCard(
                            name = model.filename,
                            family = family,
                            sizeBytes = model.sizeBytes,
                            valid = state.valid,
                            verified = state.verified,
                            selected = chosen?.filename == model.filename,
                            usable = usable,
                            onUse = {
                                QnnModelSelectionPrefs.set(context, model.filename)
                                selectedName = model.filename
                            },
                            onDelete = { deleteError = false; pendingDelete = model }
                        )
                    }
                } else {
                    item {
                        Text(
                            if (deviceArch != null) stringResource(R.string.qnn_models_device_arch, deviceArch) else stringResource(R.string.qnn_models_device_unsupported),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (deviceArch != null && catalog.isEmpty()) {
                        item { Text(stringResource(R.string.qnn_models_device_unsupported), style = MaterialTheme.typography.bodySmall) }
                    }
                    items(catalog, key = { it.bundleId }) { entry ->
                        val key = "onnx:" + buildOnnxCatalogStableId(OnnxCatalogProvider.SDAI, entry.bundleId)
                        val p = progress[key]
                        val downloading = p != null && (p == DownloadProgressHolder.INDETERMINATE || p in 0f..0.999f)
                        QnnCatalogCard(
                            entry = entry,
                            installed = entry.bundleId in installedIds,
                            progress = if (downloading) p!!.coerceAtLeast(0f) else -1f,
                            onDownload = {
                                if (QnnLicensePrefs.isAccepted(context)) startDownload(entry) else pendingLicense = entry
                            }
                        )
                    }
                }
            }
        }
    }
}
