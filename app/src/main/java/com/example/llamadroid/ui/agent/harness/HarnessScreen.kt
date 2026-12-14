package com.example.llamadroid.ui.agent.harness
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppAdvancedSection
import com.example.llamadroid.ui.components.AppPageHeader
import com.example.llamadroid.ui.components.AppScreenScaffold
import com.example.llamadroid.ui.components.AppSectionCard
import com.example.llamadroid.ui.components.AppTaskActionFooter
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
/** Native Harness surface; route-owned slots keep Web UI, files, and terminal separate. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NativeHarnessScreen(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    /** Opened from a native chat/viewer: Back at conversation level calls [onBack] instead of climbing to the project picker. */
    returnToCallerOnBack: Boolean = false,
    originalWebUiContent: (@Composable () -> Unit)? = null,
    onLeavingOriginalWebUi: (() -> Unit)? = null,
    /** Optional route-owned slot for the authenticated Changes transport. */
    projectReviewContent: (@Composable () -> Unit)? = null,
    /** Stable workspace identity supplied by the project owner. */
    workspaceId: String? = null,
    projects: List<HarnessProjectUi> = emptyList(),
    projectNavigationEnabled: Boolean = false,
    /** False while the owning Room query is still producing its first snapshot. */
    projectsLoaded: Boolean = true,
    initialProjectId: String? = null,
    /** Optional notification deep-link destination, applied once after the project is selected. */
    initialAttentionTab: String? = null,
    /** Tab to reopen when the screen is entered again (session-owned); ignored for a deep link. */
    initialTab: String? = null,
    onTabChanged: (String) -> Unit = {},
    onOpenProject: (String) -> Unit = {},
    onCloseProject: () -> Unit = {},
    onCreateProject: () -> Unit = {},
    onRenameProject: (HarnessProjectUi) -> Unit = {},
    onRemoveProject: (HarnessProjectUi) -> Unit = {},
    canBatchRemove: Boolean = false,
    onBatchRemove: (List<HarnessProjectUi>) -> Unit = {},
    /** Embedded project file browser for the Files tab, given the project's workspace id. */
    filesContent: (@Composable (String) -> Unit)? = null,
    /** Session-filtered file/session references from the canonical resolver. */
    referenceCatalog: List<HarnessComposerReferenceUi> = emptyList(),
    /** Called with the active @ query, excluding the trigger; null closes the resolver. */
    onReferenceQuery: (String?) -> Unit = {},
    /** Handles client-only slash commands that have no DSH `commands/execute` wire call. */
    onClientCommand: (String) -> Unit = {},
    terminalContent: (@Composable (String?) -> Unit)? = null,
    runtimeDiagnosticsContent: (@Composable () -> Unit)? = null,
    onOpenRecoveryTerminal: (() -> Unit)? = null,
    onOpenRecoveryFileServer: (() -> Unit)? = null,
    onOpenAppToolsSettings: (() -> Unit)? = null,
    installations: HarnessRuntimeInstallationsUiState? = null,
    onInstallationAction: (HarnessRuntimeInstallationAction) -> Unit = {},
    /** Opens the canonical runtime transfer UI with the current project/session context selected. */
    onOpenRuntimeTransfer: ((HarnessRuntimeTransferSelectionUi) -> Unit)? = null,
    /** Opens the drawer's project-grouped session list by default (screenshots and tests). */
    drawerGroupedByProject: Boolean = false,
) {
    // The navigation stack belongs to this Harness entry, not to a mutable
    // workspace label that changes as projects and sessions are selected.
    val navigationStateKey = workspaceId ?: "harness-navigation-root"
    var selectedProjectId by rememberSaveable(navigationStateKey) { mutableStateOf(initialProjectId) }
    var navigationKeys by rememberSaveable(navigationStateKey) {
        mutableStateOf(
            listOf(
                harnessNavigationLocationKey(
                    HarnessNavigationLocation(initialProjectId, HarnessSurfaceTab.CONVERSATION)
                )
            )
        )
    }
    var routeNavigationPending by remember(navigationStateKey) { mutableStateOf(false) }
    var pendingRouteProjectId by remember(navigationStateKey) { mutableStateOf<String?>(null) }
    val selectedProject = projects.firstOrNull { it.id == selectedProjectId }
    // Room can briefly restore a deleted project's id while the project list is loading.  Never
    // let that stale selection fall through to the unfiltered controller session list: the
    // project picker is the only valid owner for a project-scoped conversation.
    val projectSelectionValid = isHarnessProjectSelectionValid(selectedProjectId, projects)
    // While the Harness runtime is not running only the start screen is shown (Chat tab only; other
    // destinations such as Runtime stay reachable so logs and environments can be managed).
    val startScreenEligible = projectNavigationEnabled && state.runtime.status != HarnessRuntimeStatus.RUNNING
    val visibleSessions = remember(state.sessions, selectedProject, projectNavigationEnabled) {
        when {
            selectedProject != null -> state.sessions.filter(selectedProject::containsThread)
            // A project-scoped route with no matching canonical project is a transient loading
            // or deletion state. Never expose the controller's global session list here: doing so
            // makes a newly recreated same-name project briefly display the previous chat.
            projectNavigationEnabled -> emptyList()
            else -> state.sessions
        }
    }
    val visibleSessionIds = remember(visibleSessions) { visibleSessions.mapTo(mutableSetOf()) { it.id } }
    // A drawer pick in another project switches project first; the selection must not be overridden
    // by the "open the first session of this project" fallback below.
    var pendingSessionId by remember(navigationStateKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(state.selectedSessionId, pendingSessionId) {
        if (pendingSessionId != null && state.selectedSessionId == pendingSessionId) pendingSessionId = null
    }
    LaunchedEffect(selectedProjectId, visibleSessionIds, state.selectedSessionId) {
        if (selectedProjectId != null && state.selectedSessionId !in visibleSessionIds &&
            (pendingSessionId == null || pendingSessionId !in visibleSessionIds)
        ) {
            visibleSessions.firstOrNull()?.let { onAction(NativeHarnessUiAction.SelectSession(it.id)) }
        }
    }
    val projectWorkspace = selectedProject?.let { project ->
        state.workspace.copy(
            projectFolder = project.projectFolder,
            backendLabel = project.backendLabel,
        )
    } ?: state.workspace
    val projectState = projectScopedHarnessState(
        state = state,
        visibleSessions = visibleSessions,
        visibleSessionIds = visibleSessionIds,
        projectWorkspace = projectWorkspace,
        projectNavigationEnabled = projectNavigationEnabled,
        selectedProjectPresent = selectedProject != null,
    )
    val workspaceKey = selectedProject?.id ?: workspaceId ?: state.workspace.projectFolder
    var selectedTabName by rememberSaveable(navigationStateKey) {
        mutableStateOf(harnessRestorableTabName(initialTab, initialAttentionTab, initialProjectId))
    }
    val latestTabChanged by rememberUpdatedState(onTabChanged)
    LaunchedEffect(selectedTabName) { latestTabChanged(selectedTabName) }
    // Tokens let shortcuts (composer model menu, overflow Environments) ask a destination to
    // open a specific section once it is composed.
    // Set by "New chat"; the composer focuses itself (and the keyboard) once and clears it.
    var composerFocusRequested by remember(navigationStateKey) { mutableStateOf(false) }
    var modelSettingsToken by rememberSaveable(navigationStateKey) { mutableIntStateOf(0) }
    var environmentsScrollToken by rememberSaveable(navigationStateKey) { mutableIntStateOf(0) }
    val selectedSessionTitle = visibleSessions.firstOrNull { it.isSelected }?.title
    val activeEnvironmentName = installations?.let { inst ->
        inst.rows.firstOrNull { it.id == inst.selectedRuntimeId }?.name
    }
    var initialAttentionApplied by rememberSaveable(navigationStateKey, initialAttentionTab) {
        mutableStateOf(false)
    }
    LaunchedEffect(initialProjectId) {
        val currentProjectId = navigationKeys.lastOrNull()
            ?.let(::harnessNavigationLocationFromKey)
            ?.projectId
        if (routeNavigationPending && pendingRouteProjectId == initialProjectId) {
            routeNavigationPending = false
            pendingRouteProjectId = null
        } else {
            routeNavigationPending = false
            pendingRouteProjectId = null
            if (currentProjectId != initialProjectId) {
                selectedProjectId = initialProjectId
                selectedTabName = HarnessSurfaceTab.CONVERSATION.name
                navigationKeys = harnessNavigationPush(
                    navigationKeys,
                    HarnessNavigationLocation(initialProjectId, HarnessSurfaceTab.CONVERSATION),
                )
            } else {
                selectedProjectId = initialProjectId
            }
        }
    }
    val requestedTab = runCatching { HarnessSurfaceTab.valueOf(selectedTabName) }
        .getOrDefault(HarnessSurfaceTab.CONVERSATION)
    val selectedTab = requestedTab
    val currentNavigationLocation = HarnessNavigationLocation(selectedProjectId, selectedTab)

    LaunchedEffect(projectNavigationEnabled, projectsLoaded, selectedProjectId, projects.map { it.id }) {
        // An empty list is also the initial value of the Room flow. Keep a deep-linked project
        // selected until that first snapshot arrives; otherwise the transient empty list turns a
        // project conversation into the global landing route and loses its intended destination.
        if (projectNavigationEnabled && projectsLoaded && !projectSelectionValid) {
            selectedProjectId = null
            // Installation-wide pages (Settings, Runtime, Projects) legitimately have no project.
            if (selectedTabName in setOf(
                    HarnessSurfaceTab.SETTINGS.name,
                    HarnessSurfaceTab.RUNTIME.name,
                    HarnessSurfaceTab.PROJECTS.name,
                )
            ) return@LaunchedEffect
            selectedTabName = HarnessSurfaceTab.CONVERSATION.name
            navigationKeys = listOf(
                harnessNavigationLocationKey(
                    HarnessNavigationLocation(null, HarnessSurfaceTab.CONVERSATION),
                ),
            )
        }
    }

    fun applyNavigationLocation(destination: HarnessNavigationLocation) {
        val projectChanged = selectedProjectId != destination.projectId
        if (projectChanged) {
            routeNavigationPending = true
            pendingRouteProjectId = destination.projectId
            if (destination.projectId == null) onCloseProject()
            else onOpenProject(destination.projectId)
        }
        if (selectedTab == HarnessSurfaceTab.WEB && destination.tab != HarnessSurfaceTab.WEB) {
            onLeavingOriginalWebUi?.invoke()
        }
        selectedProjectId = destination.projectId
        selectedTabName = destination.tab.name
    }

    fun navigateTo(destination: HarnessNavigationLocation) {
        if (destination == currentNavigationLocation) return
        val destinationKey = harnessNavigationLocationKey(destination)
        // A tab/project location is a logical destination, so selecting it again
        // should not make Back walk through stale copies of the same screen.
        navigationKeys = navigationKeys.filterNot { it == destinationKey } + destinationKey
        applyNavigationLocation(destination)
    }

    // Maintenance temporarily replaces this screen. On return, keep a failed or
    // cancelled installation visible beside its Retry and runtime stop controls.
    val installationResult = installations?.operation
    LaunchedEffect(installationResult?.runtimeId, installationResult?.kind,
        installationResult?.canRetry, installationResult?.errorCode) {
        if (!(startScreenEligible && selectedTab == HarnessSurfaceTab.CONVERSATION) &&
            installationResult?.busy == false &&
            (installationResult.canRetry || installationResult.errorCode != null)) {
            navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.RUNTIME))
        }
    }

    LaunchedEffect(initialAttentionTab, initialProjectId, projects.map { it.id }) {
        val requestedAttentionTab = harnessInitialSurface(initialAttentionTab)
        if (initialAttentionApplied || requestedAttentionTab == null) return@LaunchedEffect
        if (projectNavigationEnabled && initialProjectId == null &&
            requestedAttentionTab !in setOf(
                HarnessSurfaceTab.CONVERSATION,
                HarnessSurfaceTab.SETTINGS,
                HarnessSurfaceTab.RUNTIME,
                HarnessSurfaceTab.PROJECTS,
            )) {
            // The route may still be resolving the notification's project. Keep the deep link
            // pending until the owner supplies that project instead of marking it handled on the
            // landing screen.
            return@LaunchedEffect
        }
        if (projectNavigationEnabled && initialProjectId != null && projects.none { it.id == initialProjectId }) {
            return@LaunchedEffect
        }
        initialAttentionApplied = true
        if (requestedAttentionTab != HarnessSurfaceTab.CONVERSATION) {
            navigateTo(HarnessNavigationLocation(initialProjectId, requestedAttentionTab))
        }
    }

    fun navigateBack() {
        // Opened from the native chat: leave straight back to it once no secondary panel is open.
        if (returnToCallerOnBack && onBack != null && currentNavigationLocation.tab == HarnessSurfaceTab.CONVERSATION) {
            onBack.invoke()
            return
        }
        // Keep Back hierarchical: a secondary panel returns to the active
        // conversation, then the project picker, then the owning dashboard.
        // Replace the small history rather than appending another route so a
        // deep link cannot create a loop of duplicate entries.
        val destination = harnessNavigationParent(currentNavigationLocation, projectNavigationEnabled)
        if (destination != null) {
            navigationKeys = listOf(harnessNavigationLocationKey(destination))
            applyNavigationLocation(destination)
            return
        }
        if (onBack == null) {
            val result = harnessNavigationBack(navigationKeys)
            val previousDestination = result.destination
            if (previousDestination != null) {
                navigationKeys = result.history
                applyNavigationLocation(previousDestination)
                return
            }
        }
        if (onBack == null) {
            // There is no external route to pop and no prior native location.
            return
        } else {
            onBack.invoke()
        }
    }

    fun navigateToProjects() {
        navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.PROJECTS))
    }

    LaunchedEffect(projectNavigationEnabled, projectsLoaded, initialProjectId, projects.map { it.id }) {
        // A newly created workspace can reach the route before the Room list emission.
        // Keep that destination until its project row arrives instead of popping it away.
        if (!projectNavigationEnabled || !projectsLoaded ||
            (initialProjectId != null && projects.none { it.id == initialProjectId })) {
            return@LaunchedEffect
        }
        val prunedHistory = harnessNavigationPruneProjects(
            history = navigationKeys,
            projectIds = projects.mapTo(mutableSetOf()) { it.id },
        )
        if (prunedHistory != navigationKeys) {
            navigationKeys = prunedHistory
            val destination = prunedHistory.lastOrNull()?.let(::harnessNavigationLocationFromKey)
                ?: HarnessNavigationLocation(null, HarnessSurfaceTab.CONVERSATION)
            applyNavigationLocation(destination)
        } else if (selectedProjectId != null && projects.none { it.id == selectedProjectId }) {
            selectedProjectId = null
        }
    }

    val showStartScreen = startScreenEligible && selectedTab == HarnessSurfaceTab.CONVERSATION
    val showHarnessBack = selectedTab != HarnessSurfaceTab.CONVERSATION || onBack != null
    // Once the runtime runs, open a project: the one owning the selected session, else the most
    // recently used one (first of the sorted list). No separate project picker page.
    var lastProjectId by rememberSaveable(navigationStateKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedProjectId) { if (selectedProjectId != null) lastProjectId = selectedProjectId }
    LaunchedEffect(
        projectNavigationEnabled, projectsLoaded, state.runtime.status, selectedProjectId,
        selectedTab, projects.map { it.id }, state.selectedSessionId,
    ) {
        if (projectNavigationEnabled && projectsLoaded && state.runtime.status == HarnessRuntimeStatus.RUNNING &&
            selectedProjectId == null && selectedTab == HarnessSurfaceTab.CONVERSATION && projects.isNotEmpty()
        ) {
            val target = projects.firstOrNull { project -> state.selectedSessionId?.let { it in project.threadIds } == true }
                ?: projects.firstOrNull { it.id == lastProjectId }
                ?: projects.first()
            navigateTo(HarnessNavigationLocation(target.id, HarnessSurfaceTab.CONVERSATION))
        }
    }
    BackHandler(enabled = showHarnessBack) { navigateBack() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    var showDetails by rememberSaveable(navigationStateKey) { mutableStateOf(false) }
    var showModelPicker by rememberSaveable(navigationStateKey) { mutableStateOf(false) }
    // Registered after the navigation handler so it wins while the drawer is open.
    BackHandler(enabled = drawerState.isOpen) { drawerScope.launch { drawerState.close() } }
    LaunchedEffect(selectedTab) { if (drawerState.isOpen) drawerState.close() }
    val selectedManagementLoad = when (selectedTab) {
        HarnessSurfaceTab.SETTINGS -> projectState.managementLoads[HarnessManagementArea.SETTINGS]
        HarnessSurfaceTab.EXTENSIONS -> projectState.managementLoads[HarnessManagementArea.EXTENSIONS]
        HarnessSurfaceTab.SESSIONS -> projectState.managementLoads[HarnessManagementArea.SESSIONS]
        else -> null
    }
    LaunchedEffect(
        selectedTab,
        projectState.originalWebUi.available,
        selectedManagementLoad?.isLoading,
        selectedManagementLoad?.loaded,
        selectedManagementLoad?.errorCode,
    ) {
        when (selectedTab) {
            HarnessSurfaceTab.SETTINGS -> if (selectedManagementLoad?.isLoading != true &&
                selectedManagementLoad?.loaded != true && selectedManagementLoad?.errorCode == null
            ) onAction(NativeHarnessUiAction.LoadManagement(HarnessManagementArea.SETTINGS))
            HarnessSurfaceTab.EXTENSIONS -> if (selectedManagementLoad?.isLoading != true &&
                selectedManagementLoad?.loaded != true && selectedManagementLoad?.errorCode == null
            ) onAction(NativeHarnessUiAction.LoadManagement(HarnessManagementArea.EXTENSIONS))
            HarnessSurfaceTab.SESSIONS -> if (selectedManagementLoad?.isLoading != true &&
                selectedManagementLoad?.loaded != true && selectedManagementLoad?.errorCode == null
            ) onAction(NativeHarnessUiAction.LoadManagement(HarnessManagementArea.SESSIONS))
            else -> Unit
        }
    }
    val imeVisible = selectedTab == HarnessSurfaceTab.CONVERSATION &&
        WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val topContextVisible = selectedTab !in setOf(
            HarnessSurfaceTab.RUNTIME,
            HarnessSurfaceTab.SETTINGS,
            HarnessSurfaceTab.SESSIONS,
            HarnessSurfaceTab.PROJECTS,
        ) && !imeVisible

    // The project terminal owns the whole Harness work surface. Keeping it inside the normal
    // body leaves the session strip and work tabs above the PTY, and makes the terminal compete
    // with those rows when the IME resizes the window. AppScreenScaffold is the single inset
    // owner here; HarnessTerminalScreen deliberately receives an already inset viewport.
    if (showStartScreen) {
        HarnessStartScreen(
            runtime = state.runtime,
            installations = installations,
            onStart = { onAction(NativeHarnessUiAction.StartRuntime) },
            onRetry = { onAction(NativeHarnessUiAction.StartRuntime) },
            onViewLog = { onAction(NativeHarnessUiAction.OpenRuntimeJournal) },
            onInstallationAction = onInstallationAction,
            onManageEnvironments = {
                environmentsScrollToken++
                navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.RUNTIME))
            },
            onBack = if (onBack != null) ::navigateBack else null,
            modifier = modifier.fillMaxSize().testTag("harness_start_screen"),
        )
        return
    }
    if (selectedTab == HarnessSurfaceTab.TERMINAL) {
        AppScreenScaffold(
            title = stringResource(R.string.harness_tab_terminal),
            subtitle = stringResource(
                R.string.harness_surface_subtitle,
                selectedProject?.title ?: projectState.workspace.projectFolder
            ),
            onBack = ::navigateBack,
            modifier = modifier.fillMaxSize().testTag("harness_terminal_fullscreen"),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("harness_terminal_fullscreen_viewport")
            ) {
                terminalContent?.invoke(projectState.selectedSessionId)
                    ?: AppStatePanel(
                        kind = AppStateKind.Empty,
                        title = stringResource(R.string.harness_terminal_unavailable_title),
                        message = stringResource(R.string.harness_terminal_unavailable_description),
                    )
            }
        }
        return
    }

    val secondaryMenu: @Composable () -> Unit = {
                val canExport = onOpenRuntimeTransfer != null &&
                    selectedTab != HarnessSurfaceTab.RUNTIME &&
                    (selectedProject != null || projectState.selectedSessionId != null)
                HarnessSecondaryDestinationMenu(
                    onSelected = { navigateTo(HarnessNavigationLocation(selectedProjectId, it)) },
                    onProjects = if (projectNavigationEnabled) ::navigateToProjects else null,
                    onModels = {
                        modelSettingsToken++
                        navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.SETTINGS))
                    },
                    onRecoveryTerminal = onOpenRecoveryTerminal,
                    onRecoveryFileServer = onOpenRecoveryFileServer,
                    onExport = if (canExport) {
                        {
                            val selection = HarnessRuntimeTransferSelectionUi(
                                projectIds = selectedProject?.id?.let { setOf(it) }.orEmpty(),
                                sessionIds = projectState.selectedSessionId?.let { setOf(it) }.orEmpty(),
                            )
                            navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.RUNTIME))
                            onOpenRuntimeTransfer?.invoke(selection)
                        }
                    } else null,
                    // One page for runtime and environments; scrolls to the environments list.
                    onRuntime = {
                        if (installations != null) environmentsScrollToken++
                        navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.RUNTIME))
                    },
                    onAppTools = onOpenAppToolsSettings,
                    onOpenInBrowser = rememberHarnessOpenInBrowser(),
                    webEnabled = projectState.originalWebUi.available,
                )
    }
    val screenActions: @Composable RowScope.() -> Unit = { secondaryMenu() }
    val screenBottomBar: @Composable () -> Unit = {
                if (selectedTab == HarnessSurfaceTab.CONVERSATION) {
                    HarnessComposerSlot(
                        state = projectState,
                        onAction = onAction,
                        references = referenceCatalog,
                        onReferenceQuery = onReferenceQuery,
                        // Client commands are executed by the selected Harness session.  In
                        // particular, `/plan` is a session command that produces a plan-review
                        // event in Conversation; the Plan tab is only a browser for persisted
                        // plan artifacts and must not steal the command route.
                        onClientCommand = onClientCommand,
                        onOpenModelSettings = {
                            modelSettingsToken++
                            navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.SETTINGS))
                        },
                        onOpenDetails = { showDetails = true },
                        onOpenModelPicker = { showModelPicker = true },
                        focusRequested = composerFocusRequested,
                        onFocusHandled = { composerFocusRequested = false },
                    )
                }
            
    }
    val screenBody: @Composable (PaddingValues) -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = AppChromeDefaults.ScreenPadding)
                    .testTag("harness_body")
            ) {
                if (topContextVisible && harnessRuntimeNeedsAttention(projectState.runtime)) {
                    HarnessRuntimeShortcut(
                        runtime = projectState.runtime,
                        onOpenRuntime = {
                            navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.RUNTIME))
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (selectedTab in setOf(
                        HarnessSurfaceTab.CONVERSATION,
                        HarnessSurfaceTab.FILES,
                        HarnessSurfaceTab.TERMINAL,
                        HarnessSurfaceTab.JOBS,
                    )
                ) {
                    HarnessWorkTabs(
                        selectedTab = selectedTab,
                        onSelected = { navigateTo(HarnessNavigationLocation(selectedProjectId, it)) },
                        attachmentCount = projectState.attachments.size,
                        runningJobCount = projectState.extensions.jobs.count { it.isRunning() },
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                when (selectedTab) {
                HarnessSurfaceTab.PROJECTS -> HarnessProjectsLanding(
                    projects = projects,
                    onOpenProject = { projectId ->
                        navigateTo(HarnessNavigationLocation(projectId, HarnessSurfaceTab.CONVERSATION))
                    },
                    onCreateProject = onCreateProject,
                    onRenameProject = onRenameProject,
                    onRemoveProject = onRemoveProject,
                    canBatchRemove = canBatchRemove,
                    onBatchRemove = onBatchRemove,
                    modifier = Modifier.weight(1f),
                )
                HarnessSurfaceTab.CONVERSATION -> HarnessChatTab(
                    state = projectState,
                    onAction = { action ->
                        // The empty-chat "New chat" button also focuses the composer.
                        if (action is NativeHarnessUiAction.CreateSessionIn) composerFocusRequested = true
                        onAction(action)
                    },
                    newChatProjectId = selectedProjectId,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                HarnessSurfaceTab.PLAN -> HarnessPlanTab(
                    state = projectState,
                    onAction = onAction,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                HarnessSurfaceTab.REQUESTS -> HarnessRequestsTab(
                    state = projectState,
                    onAction = onAction,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                HarnessSurfaceTab.CHANGES -> if (projectReviewContent != null) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) { projectReviewContent.invoke() }
                } else {
                    HarnessChangesFallback(projectState, Modifier.weight(1f).fillMaxWidth())
                }
                HarnessSurfaceTab.TOOLS -> HarnessToolsTab(
                    state = projectState,
                    onAction = onAction,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                HarnessSurfaceTab.FILES -> HarnessFilesTab(
                    state = projectState,
                    workspaceId = workspaceKey,
                    onAction = onAction,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    filesContent = filesContent,
                )
                HarnessSurfaceTab.JOBS -> HarnessJobsTab(
                    state = projectState,
                    onAction = onAction,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                HarnessSurfaceTab.COMMANDS -> HarnessCommandsTab(
                    history = projectState.commandHistory,
                    hasSession = projectState.selectedSessionId != null,
                    onAction = onAction,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                // TERMINAL never reaches this body: it returns earlier through the full-screen branch.
                HarnessSurfaceTab.TERMINAL -> Unit
                HarnessSurfaceTab.RUNTIME -> if (runtimeDiagnosticsContent != null) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) { runtimeDiagnosticsContent.invoke() }
                } else {
                    HarnessRuntimeTab(
                        runtime = projectState.runtime,
                        onAction = onAction,
                        installations = installations,
                        onInstallationAction = onInstallationAction,
                        scrollToEnvironmentsToken = environmentsScrollToken,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
                HarnessSurfaceTab.SESSIONS -> HarnessSessionsTab(
                    state = projectState,
                    onAction = onAction,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                HarnessSurfaceTab.SETTINGS -> HarnessSettingsTab(
                    state = projectState,
                    onAction = onAction,
                    openModelToken = modelSettingsToken,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                HarnessSurfaceTab.EXTENSIONS -> HarnessExtensionsTab(
                    state = projectState,
                    onAction = onAction,
                    onOpenJobs = { navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.JOBS)) },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                HarnessSurfaceTab.WEB -> HarnessWebUiTab(
                    state = projectState,
                    onAction = onAction,
                    originalWebUiContent = originalWebUiContent,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                }
                }
    }
    val chatChrome = selectedTab == HarnessSurfaceTab.CONVERSATION
    val openModelSettings: () -> Unit = {
        modelSettingsToken++
        navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.SETTINGS))
    }
    // OpenModelManager (picker "manage models") flips this flag in the controller; turn it into
    // navigation to the Models page and clear it so it behaves as a one-shot event.
    LaunchedEffect(state.provider.modelEditorOpen) {
        if (state.provider.modelEditorOpen) {
            openModelSettings()
            onAction(NativeHarnessUiAction.CloseModelManager)
        }
    }
    // Drawer rows span every project: picking or starting in another project switches it first.
    val drawerAction: (NativeHarnessUiAction) -> Unit = { action ->
        when (action) {
            is NativeHarnessUiAction.SelectSession -> {
                val owner = projects.firstOrNull { action.sessionId in it.threadIds }
                if (owner != null && owner.id != selectedProjectId) {
                    pendingSessionId = action.sessionId
                    navigateTo(HarnessNavigationLocation(owner.id, HarnessSurfaceTab.CONVERSATION))
                }
                onAction(action)
            }
            is NativeHarnessUiAction.StartTask, is NativeHarnessUiAction.CreateSessionIn -> {
                if (action is NativeHarnessUiAction.CreateSessionIn) composerFocusRequested = true
                val target = (action as? NativeHarnessUiAction.StartTask)?.projectId
                    ?: (action as? NativeHarnessUiAction.CreateSessionIn)?.projectId
                if (target != null && target != selectedProjectId && projects.any { it.id == target }) {
                    navigateTo(HarnessNavigationLocation(target, HarnessSurfaceTab.CONVERSATION))
                } else if (target == null || target == selectedProjectId) {
                    navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.CONVERSATION))
                }
                onAction(action)
            }
            NativeHarnessUiAction.CreateSession -> {
                composerFocusRequested = true
                navigateTo(HarnessNavigationLocation(selectedProjectId, HarnessSurfaceTab.CONVERSATION))
                onAction(action)
            }
            else -> onAction(action)
        }
    }
    // Top-bar inputs are small values and remembered lambdas so streaming updates skip the bar.
    val topBarTitle = projectState.sessions.firstOrNull { it.id == projectState.selectedSessionId }?.title
    val topBarPlanCount = projectState.plans.size
    val topBarStatus = harnessSelectedStatus(projectState)
    val latestNavigate = rememberUpdatedState { tab: HarnessSurfaceTab ->
        navigateTo(HarnessNavigationLocation(selectedProjectId, tab))
    }
    val openDrawer = remember(drawerState, drawerScope) { { drawerScope.launch { drawerState.open() }; Unit } }
    val openPlan = remember(latestNavigate) { { latestNavigate.value(HarnessSurfaceTab.PLAN) } }
    val openDetails = remember(navigationStateKey) { { showDetails = true } }
    val openModelPicker = remember(navigationStateKey) { { showModelPicker = true } }
    val topBarModelPill = remember(projectState.provider, openModelPicker) {
        // Keyed on the provider slice only, so the slot lambda is stable across stream updates.
        val provider = projectState.provider
        val slot: @Composable () -> Unit = { HarnessModelPill(provider = provider, onOpenModelPicker = openModelPicker) }
        slot
    }
    val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val drawerWidth = minOf(320.dp, windowWidthDp * 0.88f)
    val drawerWidthPx = with(LocalDensity.current) { drawerWidth.toPx() }
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen || (chatChrome && !imeVisible),
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(drawerWidth)) {
                // Composed only while open, opening/closing, or being dragged: a closed drawer costs 0.
                val drawerVisible = drawerState.currentValue == DrawerValue.Open ||
                    drawerState.targetValue == DrawerValue.Open ||
                    drawerState.isAnimationRunning ||
                    drawerState.currentOffset.let { !it.isNaN() && it > -drawerWidthPx * 0.999f }
                if (drawerVisible) HarnessSessionDrawerContent(
                    state = state,
                    projects = projects,
                    selectedProjectId = selectedProjectId,
                    initialGroupByProject = drawerGroupedByProject,
                    onAction = drawerAction,
                    onNavigate = { tab -> navigateTo(HarnessNavigationLocation(selectedProjectId, tab)) },
                    onCreateProject = onCreateProject,
                    secondaryMenu = secondaryMenu,
                    onClose = { drawerScope.launch { drawerState.close() } },
                )
            }
        },
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            if (chatChrome) {
                AppScreenScaffold(
                    topBar = {
                        HarnessChatTopBar(
                            sessionTitle = topBarTitle,
                            planCount = topBarPlanCount,
                            status = topBarStatus,
                            onOpenDrawer = openDrawer,
                            onOpenPlan = openPlan,
                            onOpenDetails = openDetails,
                            modelPill = topBarModelPill,
                        )
                    },
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = screenBottomBar,
                    content = screenBody,
                )
            } else {
                AppScreenScaffold(
                    title = if (selectedTab == HarnessSurfaceTab.PROJECTS) {
                        stringResource(R.string.harness_projects_title)
                    } else {
                        selectedProject?.title?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.harness_header_fallback_title)
                    },
                    subtitle = if (selectedTab == HarnessSurfaceTab.PROJECTS) {
                        null
                    } else {
                        harnessHeaderSubtitle(
                            sessionTitle = selectedSessionTitle,
                            environmentName = activeEnvironmentName,
                        )
                    },
                    onBack = if (showHarnessBack) ::navigateBack else null,
                    modifier = Modifier.fillMaxSize(),
                    actions = screenActions,
                    bottomBar = screenBottomBar,
                    content = screenBody,
                )
            }
            if (showDetails && chatChrome) {
                HarnessDetailsSheet(
                    state = projectState,
                    onAction = onAction,
                    onNavigate = { tab -> navigateTo(HarnessNavigationLocation(selectedProjectId, tab)) },
                    onClientCommand = onClientCommand,
                    onOpenModelPicker = { showModelPicker = true },
                    onDismiss = { showDetails = false },
                )
            }
            if (showModelPicker && chatChrome) {
                HarnessModelPickerSheet(
                    state = projectState,
                    onAction = onAction,
                    onDismiss = { showModelPicker = false },
                    onOpenProviderSettings = { showModelPicker = false; openModelSettings() },
                )
            }
        }
    }
}
@Composable
private fun HarnessSettingsTab(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
    openModelToken: Int = 0,
) {
    state.settingsDocument?.let { document ->
        HarnessSettingsDocumentDialog(document = document, onAction = onAction)
    }
    HarnessSettingsNavigator(
        state = state,
        onAction = onAction,
        modifier = modifier,
        openModelToken = openModelToken,
    )
}

/**
 * Tab to open when the screen is entered again. A notification deep link wins, the in-app Web UI is
 * never reopened by itself, and project tabs need a project to show.
 */
internal fun harnessRestorableTabName(savedTab: String?, deepLinkTab: String?, projectId: String?): String {
    val default = HarnessSurfaceTab.CONVERSATION.name
    if (deepLinkTab != null) return default
    val tab = savedTab?.let { runCatching { HarnessSurfaceTab.valueOf(it) }.getOrNull() } ?: return default
    if (tab == HarnessSurfaceTab.WEB) return default
    val installationWide = tab in setOf(HarnessSurfaceTab.SETTINGS, HarnessSurfaceTab.RUNTIME, HarnessSurfaceTab.PROJECTS)
    return if (installationWide || projectId != null) tab.name else default
}
