package com.example.llamadroid.ui.settings

import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog

import android.os.Build
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.ui.theme.sprites.PixelVariantSpritePreview
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.AppThemeMode
import com.example.llamadroid.data.AppVisualStyle
import com.example.llamadroid.data.backup.NativeChatNotesBackupManager
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.DatabaseBackupManager
import com.example.llamadroid.data.db.RestoreCoordinator
import com.example.llamadroid.service.AgentService
import com.example.llamadroid.service.DownloadService
import com.example.llamadroid.service.GenerationQueueService
import com.example.llamadroid.service.LlamaService
import com.example.llamadroid.service.StableDiffusionService
import com.example.llamadroid.service.VideoGenerationService
import com.example.llamadroid.quadtrix.QuadtrixWorkspaceManager
import com.example.llamadroid.ui.components.AppScreenScaffold
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.walkthrough.LocalWalkthroughTargets
import com.example.llamadroid.ui.walkthrough.walkthroughTarget
import com.example.llamadroid.util.CustomBinaryFamily
import com.example.llamadroid.util.CustomBinaryPackage
import com.example.llamadroid.util.CustomBinaryPackageManager
import com.example.llamadroid.util.NativeFeatureModuleManager
import com.example.llamadroid.util.NativeModuleDelivery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * General Settings - Output folder, Theme, Language
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeneralSettingsScreen(navController: NavController) {
    val context = LocalContext.current
    val walkthroughTargets = LocalWalkthroughTargets.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val settingsRepo = remember { SettingsRepository(context) }
    val nativeModuleManager = remember { NativeFeatureModuleManager(context) }
    val nativeModuleStates by nativeModuleManager.states.collectAsState()
    val customBinaryManager = remember { CustomBinaryPackageManager(context) }
    var customBinaryPackages by remember { mutableStateOf(customBinaryManager.listPackages()) }
    var showBinaryCatalog by remember { mutableStateOf(false) }
    DisposableEffect(nativeModuleManager) { onDispose { nativeModuleManager.close() } }
    
    val outputFolderUri by settingsRepo.outputFolderUri.collectAsState()
    val quadtrixWorkspaceUri by settingsRepo.quadtrixWorkspaceUri.collectAsState()
    val quadtrixWorkspacePath by settingsRepo.quadtrixWorkspacePath.collectAsState()
    
    // Folder picker
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            context.contentResolver.takePersistableUriPermission(
                it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            settingsRepo.setOutputFolderUri(it.toString())
        }
    }

    val quadtrixWorkspacePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                QuadtrixWorkspaceManager.configureWorkspace(context, uri)
            }
            result.onSuccess { selection ->
                settingsRepo.setQuadtrixWorkspace(selection.uri, selection.directPath)
                Toast.makeText(context, resources.getString(R.string.quadtrix_workspace_ready), Toast.LENGTH_LONG).show()
            }.onFailure { error ->
                Toast.makeText(
                    context,
                    resources.getString(R.string.quadtrix_workspace_setup_failed, error.message ?: resources.getString(R.string.error_generic)),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val customBinaryZipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            customBinaryManager.importZip(uri)
                .onSuccess { imported ->
                    customBinaryPackages = customBinaryManager.listPackages()
                    Toast.makeText(
                        context,
                        resources.getString(R.string.binary_catalog_custom_imported, imported.name),
                        Toast.LENGTH_LONG
                    ).show()
                }
                .onFailure { error ->
                    Toast.makeText(
                        context,
                        resources.getString(
                            R.string.binary_catalog_custom_import_failed,
                            error.message ?: resources.getString(R.string.error_generic)
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                }
        }
    }
    
    AppScreenScaffold(
        title = stringResource(R.string.general_settings_title),
        subtitle = stringResource(R.string.settings_subtitle),
        onBack = { navController.popBackStack() }
    ) { _ ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .walkthroughTarget("settings.settings_general"),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Output Folder
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("📂", style = MaterialTheme.typography.headlineSmall)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                stringResource(R.string.general_output_folder),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            outputFolderUri ?: stringResource(R.string.general_output_default),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { folderPicker.launchSafely(context, null) }) {
                                Text(stringResource(R.string.action_change))
                            }
                            if (outputFolderUri != null) {
                                TextButton(onClick = { settingsRepo.setOutputFolderUri(null) }) {
                                    Text(stringResource(R.string.action_reset))
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.general_output_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            item { EngineCompatibilitySection() }

            // Chat-related preferences (prompt caches, web search, helper models) live in Chat settings.
            item {
                OutlinedButton(
                    onClick = { navController.navigate(com.example.llamadroid.ui.settings.chat.ChatSettingsSection.route()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.general_chat_settings_link), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🧠", style = MaterialTheme.typography.headlineSmall)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.general_quadtrix_workspace_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    stringResource(R.string.general_quadtrix_workspace_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            quadtrixWorkspacePath ?: quadtrixWorkspaceUri ?: stringResource(R.string.quadtrix_workspace_not_set),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { quadtrixWorkspacePicker.launchSafely(context, null) }) {
                                Text(stringResource(if (quadtrixWorkspaceUri == null) R.string.quadtrix_workspace_choose else R.string.quadtrix_workspace_change))
                            }
                            if (quadtrixWorkspaceUri != null || quadtrixWorkspacePath != null) {
                                TextButton(onClick = { settingsRepo.setQuadtrixWorkspace(null, null) }) {
                                    Text(stringResource(R.string.action_reset))
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.general_quadtrix_workspace_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
            }
            
            // Easy mode switch (the same app-wide flow the top-bar toggle uses)
            item {
                val easySettings = remember { com.example.llamadroid.data.easy.EasyModeSettings(context) }
                val easyEnabled by easySettings.enabledFlow.collectAsState()
                com.example.llamadroid.ui.components.SettingSwitchCard(
                    label = stringResource(R.string.easy_mode_shell_setting_title),
                    description = stringResource(R.string.easy_mode_shell_setting_desc),
                    checked = easyEnabled,
                    onCheckedChange = { easySettings.enabled = it }
                )
            }

            // Soft Studio appearance
            item {
                val themeMode by settingsRepo.themeMode.collectAsState()
                val dynamicColor by settingsRepo.dynamicColor.collectAsState()
                val visualStyle by settingsRepo.visualStyle.collectAsState()
                val pixelVariant by settingsRepo.pixelVariant.collectAsState()
                val pixelFont by settingsRepo.pixelFontEnabled.collectAsState()
                val pixelActive = visualStyle == AppVisualStyle.PIXEL
                var themeMenuExpanded by remember { mutableStateOf(false) }
                val themeOptions = listOf(
                    AppThemeMode.SYSTEM to stringResource(R.string.soft_studio_theme_system),
                    AppThemeMode.LIGHT to stringResource(R.string.soft_studio_theme_light),
                    AppThemeMode.DARK to stringResource(R.string.soft_studio_theme_dark)
                )
                val selectedThemeLabel = themeOptions
                    .firstOrNull { it.first == themeMode }
                    ?.second
                    ?: stringResource(R.string.soft_studio_theme_system)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = AppChromeDefaults.CardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = stringResource(R.string.soft_studio_appearance_icon_desc),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.soft_studio_appearance_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    stringResource(R.string.soft_studio_appearance_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Box {
                            OutlinedButton(
                                onClick = {
                                    walkthroughTargets?.recordEvent("settings.appearance")
                                    themeMenuExpanded = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = selectedThemeLabel,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null
                                )
                            }
                            DropdownMenu(
                                expanded = themeMenuExpanded,
                                onDismissRequest = { themeMenuExpanded = false }
                            ) {
                                themeOptions.forEach { (mode, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        onClick = {
                                            walkthroughTargets?.recordEvent("settings.appearance")
                                            settingsRepo.setThemeMode(mode)
                                            themeMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        AppearanceStyleSection(
                            visualStyle = visualStyle,
                            pixelVariant = pixelVariant,
                            onVisualStyleChange = settingsRepo::setVisualStyle,
                            onPixelVariantChange = settingsRepo::setPixelVariant,
                            pixelFontEnabled = pixelFont,
                            onPixelFontChange = settingsRepo::setPixelFontEnabled,
                            onInteraction = { walkthroughTargets?.recordEvent("settings.appearance") },
                            variantPreview = { variant, previewModifier ->
                                PixelVariantSpritePreview(variant, previewModifier)
                            }
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.soft_studio_dynamic_color_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(
                                        if (pixelActive) R.string.pixel_theme_dynamic_color_disabled
                                        else R.string.soft_studio_dynamic_color_desc
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = dynamicColor && !pixelActive,
                                onCheckedChange = settingsRepo::setDynamicColor,
                                enabled = !pixelActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                            )
                        }
                    }
                }
            }
            
            // Language Selection
            item {
                val selectedLanguage by settingsRepo.selectedLanguage.collectAsState()
                var expanded by remember { mutableStateOf(false) }
                
                val languages = listOf(
                    "system" to stringResource(R.string.general_language_system),
                    "en" to stringResource(R.string.general_language_en),
                    "es" to stringResource(R.string.general_language_es)
                )
                val currentLanguageName = languages.find { it.first == selectedLanguage }?.second ?: stringResource(R.string.general_language_system)
                
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🌐", style = MaterialTheme.typography.headlineSmall)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                stringResource(R.string.general_language),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        
                        Box {
                            OutlinedButton(
                                onClick = {
                                    walkthroughTargets?.recordEvent("settings.language")
                                    expanded = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(currentLanguageName)
                                Spacer(modifier = Modifier.weight(1f))
                                Text("▼")
                            }
                            
                            DropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false }
                            ) {
                                languages.forEach { (code, name) ->
                                    DropdownMenuItem(
                                        text = { Text(name) },
                                        onClick = {
                                            walkthroughTargets?.recordEvent("settings.language")
                                            settingsRepo.setSelectedLanguage(code)
                                            expanded = false
                                            // Restart the app to apply the new locale
                                            val activity = context as? android.app.Activity
                                            if (activity != null) {
                                                val intent = activity.packageManager.getLaunchIntentForPackage(activity.packageName)
                                                intent?.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                                activity.finishAffinity()
                                                activity.startActivity(intent)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.general_language_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
            }
            
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("⚙", style = MaterialTheme.typography.headlineSmall)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.general_acceleration_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    stringResource(R.string.general_acceleration_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        LlmEnginePicker(
                            context = context,
                            settingsRepo = settingsRepo,
                            customPackages = customBinaryPackages,
                            onModulesChanged = { nativeModuleManager.refresh() }
                        )
                        Text(
                            stringResource(R.string.general_acceleration_server_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )

                        SdEngineSelectorBlock(
                            context = context,
                            settingsRepo = settingsRepo,
                            customPackages = customBinaryPackages
                        )
                        Text(
                            stringResource(R.string.general_acceleration_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showBinaryCatalog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                        Text(stringResource(R.string.binary_catalog_title), fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(
                                R.string.binary_catalog_summary,
                                nativeModuleStates.count {
                                    it.lifecycle == com.example.llamadroid.util.NativeModuleLifecycle.INSTALLED
                                },
                                nativeModuleStates.count { it.compatible }
                            ),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
            }

            // Battery Optimization
            item {
                val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                val packageName = context.packageName
                var isIgnoringBatteryOptimizations by remember { 
                    mutableStateOf(powerManager.isIgnoringBatteryOptimizations(packageName)) 
                }
                val keepScreenAwakeDuringGeneration by settingsRepo.keepScreenAwakeDuringGeneration.collectAsState()
                
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isIgnoringBatteryOptimizations) 
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                        else 
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🔋", style = MaterialTheme.typography.headlineSmall)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                stringResource(R.string.general_battery),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            if (isIgnoringBatteryOptimizations) 
                                stringResource(R.string.general_battery_unrestricted)
                            else 
                                stringResource(R.string.general_battery_restricted),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        if (!isIgnoringBatteryOptimizations) {
                            Button(
                                onClick = {
                                    SafeSettingsIntents.openBatterySettings(context)
                                    // Re-check after a delay (user might grant immediately)
                                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                        isIgnoringBatteryOptimizations = powerManager.isIgnoringBatteryOptimizations(packageName)
                                    }, 1000)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.general_battery_allow))
                            }
                            Text(
                                stringResource(R.string.general_battery_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        } else {
                            Text(
                                stringResource(R.string.general_battery_ok),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.general_battery_keep_screen_awake_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.general_battery_keep_screen_awake_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                                )
                            }
                            Switch(
                                checked = keepScreenAwakeDuringGeneration,
                                onCheckedChange = settingsRepo::setKeepScreenAwakeDuringGeneration
                            )
                        }
                        
                        // Always show device-specific help
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.general_battery_warning),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        TextButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://dontkillmyapp.com"))
                                context.startActivity(intent)
                            },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text(
                                stringResource(R.string.general_battery_fix_link),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            // Backups
            item {
                val database = remember { AppDatabase.getDatabase(context) }
                var isBackingUp by remember { mutableStateOf(false) }
                var isRestoring by remember { mutableStateOf(false) }
                var isNativeBackupBusy by remember { mutableStateOf(false) }
                var showRestoreConfirm by remember { mutableStateOf(false) }
                var pendingRestoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
                var showNativeImportConfirm by remember { mutableStateOf(false) }
                var pendingNativeImportUri by remember { mutableStateOf<android.net.Uri?>(null) }

                // SAF file creator for backup
                val backupFilePicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/zip")
                ) { uri ->
                    uri?.let {
                        isBackingUp = true
                        scope.launch {
                            val result = DatabaseBackupManager.createBackup(context, it)
                            isBackingUp = false
                            result.onSuccess {
                                Toast.makeText(context, resources.getString(R.string.backup_success), Toast.LENGTH_LONG).show()
                            }.onFailure { e ->
                                Toast.makeText(context, resources.getString(R.string.backup_error, e.message), Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }

                // SAF file picker for restore
                val restoreFilePicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    uri?.let {
                        pendingRestoreUri = it
                        showRestoreConfirm = true
                    }
                }

                val nativeBackupExportPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/zip")
                ) { uri ->
                    uri?.let {
                        isNativeBackupBusy = true
                        scope.launch {
                            val result = NativeChatNotesBackupManager.exportToZip(context, database, it)
                            isNativeBackupBusy = false
                            result.onSuccess { stats ->
                                Toast.makeText(
                                    context,
                                    resources.getString(
                                        R.string.llama_backup_export_success,
                                        stats.chats,
                                        stats.notes,
                                        stats.organizerEvents,
                                        stats.organizerAlarms,
                                        stats.mediaFiles
                                    ),
                                    Toast.LENGTH_LONG
                                ).show()
                            }.onFailure { error ->
                                Toast.makeText(
                                    context,
                                    resources.getString(
                                        R.string.llama_backup_export_failed,
                                        error.message ?: resources.getString(R.string.error_generic)
                                    ),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }

                val nativeBackupImportPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    uri?.let {
                        pendingNativeImportUri = it
                        showNativeImportConfirm = true
                    }
                }

                // Restore confirmation dialog
                if (showRestoreConfirm && pendingRestoreUri != null) {
                    AlertDialog(
                        onDismissRequest = { showRestoreConfirm = false; pendingRestoreUri = null },
                        title = { Text(stringResource(R.string.backup_restore_confirm_title)) },
                        text = { Text(stringResource(R.string.backup_restore_confirm_msg)) },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showRestoreConfirm = false
                                    val uri = pendingRestoreUri ?: return@Button
                                    pendingRestoreUri = null
                                    isRestoring = true
                                    scope.launch {
                                        val result = DatabaseBackupManager.restoreBackup(context, uri)
                                        isRestoring = false
                                        result.onSuccess {
                                            Toast.makeText(context, resources.getString(R.string.backup_restore_success), Toast.LENGTH_LONG).show()
                                            RestoreCoordinator.scheduleProcessRestart(context)
                                        }.onFailure {
                                            Toast.makeText(context, R.string.backup_restore_prepare_failed, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text(stringResource(R.string.backup_restore_confirm_btn))
                            }
                        },
                        dismissButton = {
                            OutlinedButton(onClick = { showRestoreConfirm = false; pendingRestoreUri = null }) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    )
                }

                if (showNativeImportConfirm && pendingNativeImportUri != null) {
                    AlertDialog(
                        onDismissRequest = {
                            showNativeImportConfirm = false
                            pendingNativeImportUri = null
                        },
                        title = { Text(stringResource(R.string.llama_backup_import_confirm_title)) },
                        text = { Text(stringResource(R.string.llama_backup_import_confirm_message)) },
                        confirmButton = {
                            Button(
                                onClick = {
                                    val uri = pendingNativeImportUri ?: return@Button
                                    showNativeImportConfirm = false
                                    pendingNativeImportUri = null
                                    isNativeBackupBusy = true
                                    scope.launch {
                                        val result = NativeChatNotesBackupManager.importFromZip(context, database, uri)
                                        isNativeBackupBusy = false
                                        result.onSuccess { stats ->
                                            Toast.makeText(
                                                context,
                                                resources.getString(
                                                    R.string.llama_backup_import_success,
                                                    stats.chats,
                                                    stats.notes,
                                                    stats.organizerEvents,
                                                    stats.organizerAlarms,
                                                    stats.mediaFiles
                                                ),
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }.onFailure { error ->
                                            Toast.makeText(
                                                context,
                                                resources.getString(
                                                    R.string.llama_backup_import_failed,
                                                    error.message ?: resources.getString(R.string.error_generic)
                                                ),
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                            ) {
                                Text(stringResource(R.string.action_import))
                            }
                        },
                        dismissButton = {
                            OutlinedButton(
                                onClick = {
                                    showNativeImportConfirm = false
                                    pendingNativeImportUri = null
                                }
                            ) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    )
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("💾", style = MaterialTheme.typography.headlineSmall)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    stringResource(R.string.backup_section_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    stringResource(R.string.backup_section_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.backup_database_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            stringResource(R.string.backup_database_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    walkthroughTargets?.recordEvent("settings.backups")
                                    backupFilePicker.launchSafely(context, DatabaseBackupManager.generateBackupFilename())
                                },
                                modifier = Modifier.weight(1f),
                                enabled = !isBackingUp && !isRestoring
                            ) {
                                if (isBackingUp) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(if (isBackingUp) stringResource(R.string.backup_creating) else stringResource(R.string.backup_create_btn))
                            }
                            OutlinedButton(
                                onClick = {
                                    walkthroughTargets?.recordEvent("settings.backups")
                                    restoreFilePicker.launchSafely(context, arrayOf("application/zip"))
                                },
                                modifier = Modifier.weight(1f),
                                enabled = !isBackingUp && !isRestoring
                            ) {
                                if (isRestoring) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(if (isRestoring) stringResource(R.string.backup_restoring) else stringResource(R.string.backup_restore_btn))
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.backup_native_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            stringResource(R.string.backup_native_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    walkthroughTargets?.recordEvent("settings.backups")
                                    nativeBackupExportPicker.launchSafely(context, NativeChatNotesBackupManager.generateBackupFilename())
                                },
                                modifier = Modifier.weight(1f),
                                enabled = !isNativeBackupBusy
                            ) {
                                if (isNativeBackupBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(stringResource(R.string.backup_native_export_btn))
                            }
                            OutlinedButton(
                                onClick = {
                                    walkthroughTargets?.recordEvent("settings.backups")
                                    nativeBackupImportPicker.launchSafely(context, 
                                        arrayOf(
                                            "application/zip",
                                            "application/octet-stream",
                                            "application/x-zip-compressed"
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                enabled = !isNativeBackupBusy
                            ) {
                                Text(stringResource(R.string.backup_native_import_btn))
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.backup_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
            }
            
        }
    }
    if (showBinaryCatalog) {
        NativeBinaryCatalogSheet(
            states = nativeModuleStates,
            customPackages = customBinaryPackages,
            onDismiss = { showBinaryCatalog = false },
            onInstall = nativeModuleManager::requestInstall,
            onRemove = nativeModuleManager::requestRemoval,
            onImportCustom = {
                customBinaryZipPicker.launchSafely(context, 
                    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
                )
            },
            onRemoveCustom = { binaryPackage ->
                scope.launch {
                    customBinaryManager.remove(binaryPackage.id).onSuccess {
                        if (SettingsRepository.normalizeLlmNativeBinarySelection(settingsRepo.llmNativeBinarySelection.value) ==
                            binaryPackage.selectionValue
                        ) {
                            settingsRepo.setLlmNativeBinarySelection(SettingsRepository.NATIVE_BINARY_AUTO)
                        }
                        if (SettingsRepository.normalizeStableDiffusionNativeBinarySelection(
                                settingsRepo.stableDiffusionNativeBinarySelection.value
                            ) == binaryPackage.selectionValue
                        ) {
                            settingsRepo.setStableDiffusionNativeBinarySelection(SettingsRepository.NATIVE_BINARY_AUTO)
                        }
                        customBinaryPackages = customBinaryManager.listPackages()
                    }
                }
            }
        )
    }
}

@Composable
private fun nativeModuleDisplayName(moduleName: String): String = when (moduleName) {
    "feature_media_i8mm" -> stringResource(R.string.title_feature_media_i8mm)
    "feature_media_snapdragon_opencl" -> stringResource(R.string.title_feature_media_snapdragon_opencl)
    else -> moduleName.removePrefix("feature_").replace('_', ' ')
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NativeBinaryCatalogSheet(
    states: List<com.example.llamadroid.util.NativeModuleState>,
    customPackages: List<CustomBinaryPackage>,
    onDismiss: () -> Unit,
    onInstall: (String) -> Unit,
    onRemove: (String) -> Unit,
    onImportCustom: () -> Unit,
    onRemoveCustom: (CustomBinaryPackage) -> Unit
) {
    var pendingRemoval by remember { mutableStateOf<String?>(null) }
    var pendingCustomRemoval by remember { mutableStateOf<CustomBinaryPackage?>(null) }
    var showCustomPackageHelp by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(
                stringResource(R.string.binary_catalog_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                stringResource(R.string.native_modules_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    Text(
                        stringResource(R.string.binary_catalog_llm_section),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                val llmStates = states.filter { it.definition.family == com.example.llamadroid.util.NativeEngineFamily.LLM }
                items(llmStates.size, key = { llmStates[it].definition.moduleName }) { index ->
                    val state = llmStates[index]
                    val module = state.definition.moduleName
                    val title = nativeModuleDisplayName(module)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        state.delivery != NativeModuleDelivery.PLAY_MANAGED &&
                                            state.lifecycle == com.example.llamadroid.util.NativeModuleLifecycle.INSTALLED ->
                                            stringResource(R.string.native_modules_included)
                                        state.lifecycle == com.example.llamadroid.util.NativeModuleLifecycle.INSTALLED ->
                                            stringResource(R.string.native_modules_installed)
                                        !state.compatible -> stringResource(R.string.native_modules_incompatible)
                                        else -> stringResource(R.string.native_modules_not_installed)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (state.delivery == NativeModuleDelivery.PLAY_MANAGED && state.compatible) {
                                TextButton(
                                    onClick = {
                                        if (state.lifecycle == com.example.llamadroid.util.NativeModuleLifecycle.INSTALLED) {
                                            pendingRemoval = module
                                        } else {
                                            onInstall(module)
                                        }
                                    }
                                ) {
                                    Text(
                                        stringResource(
                                            if (state.lifecycle == com.example.llamadroid.util.NativeModuleLifecycle.INSTALLED)
                                                R.string.native_modules_remove
                                            else R.string.native_modules_download
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.binary_catalog_sd_section),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                val mediaStates = states.filter { it.definition.family == com.example.llamadroid.util.NativeEngineFamily.MEDIA }
                items(mediaStates.size, key = { mediaStates[it].definition.moduleName }) { index ->
                    val state = mediaStates[index]
                    val module = state.definition.moduleName
                    val title = nativeModuleDisplayName(module)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        state.delivery != NativeModuleDelivery.PLAY_MANAGED &&
                                            state.lifecycle == com.example.llamadroid.util.NativeModuleLifecycle.INSTALLED ->
                                            stringResource(R.string.native_modules_included)
                                        state.lifecycle == com.example.llamadroid.util.NativeModuleLifecycle.INSTALLED ->
                                            stringResource(R.string.native_modules_installed)
                                        !state.compatible -> stringResource(R.string.native_modules_incompatible)
                                        else -> stringResource(R.string.native_modules_not_installed)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (state.delivery == NativeModuleDelivery.PLAY_MANAGED && state.compatible) {
                                TextButton(onClick = {
                                    if (state.lifecycle == com.example.llamadroid.util.NativeModuleLifecycle.INSTALLED) {
                                        pendingRemoval = module
                                    } else {
                                        onInstall(module)
                                    }
                                }) {
                                    Text(
                                        stringResource(
                                            if (state.lifecycle == com.example.llamadroid.util.NativeModuleLifecycle.INSTALLED)
                                                R.string.native_modules_remove
                                            else R.string.native_modules_download
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.binary_catalog_custom_section),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { showCustomPackageHelp = true }) {
                            Icon(Icons.Default.Settings, stringResource(R.string.binary_catalog_custom_info))
                        }
                    }
                }
                if (customPackages.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.binary_catalog_custom_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(customPackages.size, key = { customPackages[it].id }) { index ->
                        val binaryPackage = customPackages[index]
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(binaryPackage.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        stringResource(
                                            if (binaryPackage.family == CustomBinaryFamily.LLM_SERVER)
                                                R.string.binary_catalog_custom_llm
                                            else R.string.binary_catalog_custom_sd,
                                            binaryPackage.version,
                                            binaryPackage.installedBytes / (1024L * 1024L)
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { pendingCustomRemoval = binaryPackage }) {
                                    Text(stringResource(R.string.native_modules_remove))
                                }
                            }
                        }
                    }
                }
                item {
                    OutlinedButton(onClick = onImportCustom, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.binary_catalog_custom_import))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    pendingRemoval?.let { module ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text(stringResource(R.string.binary_catalog_remove_title)) },
            text = { Text(stringResource(R.string.binary_catalog_remove_message, nativeModuleDisplayName(module))) },
            confirmButton = {
                TextButton(onClick = {
                    onRemove(module)
                    pendingRemoval = null
                }) { Text(stringResource(R.string.native_modules_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
    pendingCustomRemoval?.let { binaryPackage ->
        AlertDialog(
            onDismissRequest = { pendingCustomRemoval = null },
            title = { Text(stringResource(R.string.binary_catalog_remove_title)) },
            text = { Text(stringResource(R.string.binary_catalog_remove_message, binaryPackage.name)) },
            confirmButton = {
                TextButton(onClick = {
                    onRemoveCustom(binaryPackage)
                    pendingCustomRemoval = null
                }) { Text(stringResource(R.string.native_modules_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingCustomRemoval = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
    if (showCustomPackageHelp) {
        AlertDialog(
            onDismissRequest = { showCustomPackageHelp = false },
            title = { Text(stringResource(R.string.binary_catalog_custom_info_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(stringResource(R.string.binary_catalog_custom_info_body))
                    SelectionContainer {
                        Text(
                            stringResource(R.string.binary_catalog_custom_example),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCustomPackageHelp = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}
