package com.example.llamadroid.screenshots.fixtures

import com.example.llamadroid.screenshots.harness.ShotProfile
import com.example.llamadroid.screenshots.harness.ShotTap
import com.example.llamadroid.harness.HarnessGenerationActivity
import com.example.llamadroid.harness.HarnessSubagentConfig
import com.example.llamadroid.harness.HarnessToolsMode
import com.example.llamadroid.ui.agent.harness.HarnessAgentPresetUiState
import com.example.llamadroid.ui.agent.harness.HarnessApprovalUi
import com.example.llamadroid.ui.agent.harness.HarnessAttachmentUi
import com.example.llamadroid.ui.agent.harness.HarnessExtensionsUiState
import com.example.llamadroid.ui.agent.harness.HarnessJobOutputUi
import com.example.llamadroid.ui.agent.harness.HarnessJobUi
import com.example.llamadroid.ui.agent.harness.HarnessPlanModeUiState
import com.example.llamadroid.ui.agent.harness.HarnessPluginUi
import com.example.llamadroid.ui.agent.harness.HarnessSkillUi
import com.example.llamadroid.ui.agent.harness.HarnessContextBreakdownUi
import com.example.llamadroid.ui.agent.harness.HarnessPermissionOptionUi
import com.example.llamadroid.ui.agent.harness.HarnessPermissionUiState
import com.example.llamadroid.ui.agent.harness.HarnessSessionStatsUi
import com.example.llamadroid.ui.agent.harness.HarnessTokenUsageUi
import com.example.llamadroid.ui.agent.harness.HarnessContextPressureUi
import com.example.llamadroid.ui.agent.harness.HarnessProjectUi
import com.example.llamadroid.ui.agent.harness.HarnessProviderConfigUi
import com.example.llamadroid.ui.agent.harness.HarnessProviderConnectUi
import com.example.llamadroid.ui.agent.harness.HarnessProviderDiscoveryUi
import com.example.llamadroid.ui.agent.harness.HarnessProviderOption
import com.example.llamadroid.ui.agent.harness.HarnessSchemaField
import com.example.llamadroid.ui.agent.harness.HarnessSchemaFieldType
import com.example.llamadroid.ui.agent.harness.HarnessProviderUiState
import com.example.llamadroid.ui.agent.harness.HarnessQuestionUi
import com.example.llamadroid.ui.agent.harness.HarnessRecentModelUi
import com.example.llamadroid.ui.agent.harness.HarnessReasoningEffortUi
import com.example.llamadroid.ui.agent.harness.HarnessRuntimeInstallationOperationKind
import com.example.llamadroid.ui.agent.harness.HarnessRuntimeInstallationOperationUi
import com.example.llamadroid.ui.agent.harness.HarnessRuntimeInstallationUi
import com.example.llamadroid.ui.agent.harness.HarnessRuntimeInstallationsUiState
import com.example.llamadroid.ui.agent.harness.HarnessRuntimeStatus
import com.example.llamadroid.ui.agent.harness.HarnessRuntimeUiState
import com.example.llamadroid.ui.agent.harness.HarnessSessionAttentionUi
import com.example.llamadroid.ui.agent.harness.HarnessSessionUiState
import com.example.llamadroid.ui.agent.harness.HarnessTranscriptItem
import com.example.llamadroid.ui.agent.harness.HarnessTranscriptRole
import com.example.llamadroid.ui.agent.harness.NativeHarnessStructuredToolStatus
import com.example.llamadroid.ui.agent.harness.NativeHarnessStructuredTranscriptItem
import com.example.llamadroid.ui.agent.harness.NativeHarnessStructuredTranscriptPart
import com.example.llamadroid.ui.agent.harness.NativeHarnessUiState

/**
 * Fake `NativeHarnessUiState` + project fixtures for `HarnessShotTest`. To add a state, append one
 * [HarnessShotCase] to [cases] (the next free number); the test enumerates the list. States whose UI
 * lives in a separate window (model pill menu, Details sheet) are NOT capturable by PixelCopy and
 * are deliberately absent until a work package makes them composable inline.
 */
object HarnessShotFixtures {
    const val PROJECT_ID = "todo-api"
    const val EMPTY_PROJECT_ID = "scratch-pad"
    private const val MODEL_ID = "deepseek-v4.1-flash"
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR

    /** 360x800 and 411x914 dp at 420 dpi (density 2.625). */
    val widthsDp = listOf(360, 411)
    private fun heightDp(widthDp: Int) = if (widthDp == 360) 800 else 914

    fun profile(widthDp: Int, dark: Boolean): ShotProfile {
        val height = heightDp(widthDp)
        return ShotProfile(
            key = "w$widthDp",
            qualifiers = "w${widthDp}dp-h${height}dp-port-${if (dark) "night" else "notnight"}-420dpi",
            widthPx = Math.round(widthDp * 2.625f),
            heightPx = Math.round(height * 2.625f),
            guideLongSide = 1280,
        )
    }

    class HarnessShotCase(
        val order: Int,
        val key: String,
        /** Project id passed as `initialProjectId`. */
        val initialProjectId: String? = PROJECT_ID,
        val taps: List<ShotTap> = emptyList(),
        val terminal: Boolean = false,
        /** Deep-link tab for `initialAttentionTab` (for example "projects"). */
        val initialTab: String? = null,
        /** Drawer opens grouped by project instead of by date. */
        val groupedDrawer: Boolean = false,
        val installations: HarnessRuntimeInstallationsUiState? = null,
        /** Renders the model picker sheet body inline (ModalBottomSheet is a separate window). */
        val modelPicker: Boolean = false,
        /** Renders the Details sheet body inline. */
        val detailsSheet: Boolean = false,
        /** Models page render: "navigator" (real settings navigator), "add-failed" or "provider-keyed". */
        val modelsShot: String? = null,
        /** Overrides [projects] for this case (for example to add an empty project). */
        val projects: List<HarnessProjectUi>? = null,
        /** `initialTab` (a `HarnessSurfaceTab` name) for tabs without a deep link, such as EXTENSIONS. */
        val savedTab: String? = null,
        /** Injects a stand-in project file browser into the Files tab. */
        val files: Boolean = false,
        /** Real `HarnessTerminalScreen` with a fake state: "live" or "closed" (shows "Open a terminal"). */
        val terminalScreen: String? = null,
        /** Renders the subagent sheet body (title, description, `HarnessSubagentControl`) inline. */
        val subagentsSheet: Boolean = false,
        /** Renders the Environments page (the installations panel in a scroll column) inline. */
        val environmentsPage: Boolean = false,
        /** Renders the shared environment picker sheet body inline. */
        val environmentPicker: Boolean = false,
        val state: (Long) -> NativeHarnessUiState,
    ) {
        val fileStem: String get() = "%02d-%s".format(order, key)
    }

    val cases: List<HarnessShotCase> = listOf(
        HarnessShotCase(1, "start-stopped", installations = installations()) { now ->
            base(now).copy(runtime = stoppedRuntime(), transcript = emptyList())
        },
        HarnessShotCase(2, "chat-empty") { now -> base(now).copy(transcript = emptyList()) },
        HarnessShotCase(3, "chat-streaming") { now -> streaming(now) },
        HarnessShotCase(4, "tool-group") { now -> toolGroup(now) },
        HarnessShotCase(5, "approval") { now -> approval(now) },
        HarnessShotCase(6, "question") { now -> question(now) },
        HarnessShotCase(7, "drawer", taps = listOf(ShotTap.Tag("harness_drawer_button"))) { now -> toolGroup(now) },
        HarnessShotCase(8, "terminal", taps = listOf(ShotTap.Tag("harness_work_tab_terminal")), terminal = true) { now -> toolGroup(now) },
        HarnessShotCase(9, "projects-page", initialTab = "projects") { now -> base(now) },
        HarnessShotCase(10, "start-booting", installations = installations()) { now ->
            base(now).copy(
                runtime = stoppedRuntime().copy(
                    status = HarnessRuntimeStatus.STARTING,
                    canStart = false,
                    phaseLabel = "Starting the Debian environment…",
                ),
                transcript = emptyList(),
            )
        },
        HarnessShotCase(11, "start-error", installations = installations()) { now ->
            base(now).copy(
                runtime = stoppedRuntime().copy(
                    status = HarnessRuntimeStatus.ERROR,
                    detail = "Harness did not complete authentication in time. Review the startup events, then retry Start.",
                    errorCode = "HARNESS_NOT_READY",
                ),
                transcript = emptyList(),
            )
        },
        HarnessShotCase(
            12, "start-update-available",
            installations = installations(needsUpdate = true, installedVersion = "2026.11.15-1"),
        ) { now -> base(now).copy(runtime = stoppedRuntime(), transcript = emptyList()) },
        HarnessShotCase(13, "drawer-grouped", taps = listOf(ShotTap.Tag("harness_drawer_button")), groupedDrawer = true) { now ->
            toolGroup(now).copy(sessionAttention = mapOf("s2" to HarnessSessionAttentionUi(approvals = 1, previewTitle = "Run bash command")))
        },
        HarnessShotCase(
            14, "start-updating",
            installations = installations(needsUpdate = true, installedVersion = "2026.11.15-1").let {
                it.copy(
                    operation = HarnessRuntimeInstallationOperationUi(
                        kind = HarnessRuntimeInstallationOperationKind.UPDATE,
                        runtimeId = "default",
                        phaseLabel = "Backing up sessions…",
                        progressPercent = 35,
                    ),
                )
            },
        ) { now -> base(now).copy(runtime = stoppedRuntime(), transcript = emptyList()) },
        HarnessShotCase(15, "model-picker", modelPicker = true) { now -> modelPicker(now) },
        HarnessShotCase(16, "chat-long", taps = listOf(ShotTap.SwipeDown("harness_chat_timeline"))) { now -> longChat(now) },
        HarnessShotCase(17, "models-list", modelsShot = "navigator") { now -> modelsState(now) },
        HarnessShotCase(
            18, "models-add", modelsShot = "navigator",
            taps = listOf(ShotTap.Tag("harness_models_add_provider")),
        ) { now -> modelsState(now) },
        HarnessShotCase(19, "models-add-failed", modelsShot = "add-failed") { now ->
            modelsState(now).let {
                it.copy(provider = it.provider.copy(
                    connect = HarnessProviderConnectUi(
                        HarnessProviderConnectUi.Phase.FAILED, errorCode = "PROVIDER_DISCOVERY_NETWORK",
                    ),
                ))
            }
        },
        HarnessShotCase(
            20, "models-provider", modelsShot = "navigator",
            taps = listOf(ShotTap.Tag("harness_models_row_home-swap")),
        ) { now -> modelsState(now) },
        HarnessShotCase(21, "models-provider-key", modelsShot = "provider-keyed") { now ->
            modelsState(now).let { state ->
                state.copy(provider = state.provider.copy(
                    configs = state.provider.configs.map {
                        if (it.id == "home-swap") it.copy(
                            credentialConfigured = true,
                            discovery = HarnessProviderDiscoveryUi(hasRun = true, errorCode = "PROVIDER_DISCOVERY_KEY_NEEDED"),
                        ) else it
                    },
                ))
            }
        },
        HarnessShotCase(
            22, "drawer-empty-project", taps = listOf(ShotTap.Tag("harness_drawer_button")),
            groupedDrawer = true, projects = projectsWithEmpty(),
        ) { now -> toolGroup(now).copy(sessions = sessions(now).filter { it.id == "s1" || it.id == "s5" }) },
        HarnessShotCase(
            23, "drawer-menu",
            taps = listOf(ShotTap.Tag("harness_drawer_button"), ShotTap.Tag("harness_secondary_menu")),
        ) { now -> toolGroup(now) },
        HarnessShotCase(
            24, "drawer-menu-advanced",
            taps = listOf(
                ShotTap.Tag("harness_drawer_button"), ShotTap.Tag("harness_secondary_menu"),
                ShotTap.Tag("harness_menu_advanced"),
            ),
        ) { now -> toolGroup(now) },
        HarnessShotCase(
            25, "project-empty", initialProjectId = EMPTY_PROJECT_ID, projects = projectsWithEmpty(),
        ) { now -> base(now).copy(selectedSessionId = null, transcript = emptyList()) },
        HarnessShotCase(26, "chat-compact-hint") { now ->
            val prov = provider()
            base(now).copy(
                provider = prov.copy(
                    providers = prov.providers.map { it.copy(modelContextWindows = mapOf(MODEL_ID to 16_384L)) },
                ),
            )
        },
        HarnessShotCase(
            27, "files-tab", taps = listOf(ShotTap.Tag("harness_work_tab_files")), files = true,
        ) { now ->
            base(now).copy(
                attachments = listOf(
                    HarnessAttachmentUi("att1", "requirements.pdf", "application/pdf"),
                    HarnessAttachmentUi("att2", "screenshot-of-the-failing-test-run.png", "image/png"),
                ),
            )
        },
        HarnessShotCase(
            28, "terminal-live", taps = listOf(ShotTap.Tag("harness_work_tab_terminal")), terminalScreen = "live",
        ) { now -> toolGroup(now) },
        HarnessShotCase(
            29, "terminal-closed", taps = listOf(ShotTap.Tag("harness_work_tab_terminal")), terminalScreen = "closed",
        ) { now -> toolGroup(now) },
        HarnessShotCase(30, "details-sheet", detailsSheet = true) { now -> detailsSheet(now) },
        HarnessShotCase(31, "settings-root", initialTab = "settings") { now -> base(now) },
        HarnessShotCase(32, "settings-models-tools", modelsShot = "navigator") { now ->
            modelsState(now).let {
                it.copy(agentPresets = HarnessAgentPresetUiState(toolsMode = HarnessToolsMode.COMPACT))
            }
        },
        HarnessShotCase(33, "extensions", savedTab = "EXTENSIONS") { now ->
            base(now).copy(
                extensions = HarnessExtensionsUiState(
                    plugins = listOf(
                        HarnessPluginUi("web-search", "Web search", "Search the web from the agent.", versionLabel = "1.2.0", installed = true, enabled = true),
                        HarnessPluginUi("git-tools", "Git tools", "Branches, diffs and commits.", versionLabel = "0.9.1", installed = true),
                    ),
                    skills = listOf(HarnessSkillUi("code-review", "Code review", "Review a diff and list risks.", enabled = true, canToggle = true)),
                ),
            )
        },
        HarnessShotCase(
            34, "jobs-empty", taps = listOf(ShotTap.Tag("harness_work_tab_jobs")),
        ) { now -> base(now) },
        HarnessShotCase(
            35, "jobs-running",
            taps = listOf(ShotTap.Tag("harness_work_tab_jobs"), ShotTap.Tag("harness_job_row")),
        ) { now -> jobsRunning(now) },
        HarnessShotCase(36, "composer-chips") { now ->
            toolGroup(now).copy(
                planMode = HarnessPlanModeUiState(active = true),
                subagents = HarnessSubagentConfig(enabled = true, limit = 2),
            )
        },
        HarnessShotCase(37, "system-note") { now -> systemNote(now) },
        HarnessShotCase(38, "stop-during-tool") { now -> stopDuringTool(now) },
        HarnessShotCase(39, "subagents-sheet", subagentsSheet = true) { now ->
            base(now).copy(subagents = HarnessSubagentConfig(enabled = true, limit = 2))
        },
        // R32 B1: one environment card everywhere.
        HarnessShotCase(40, "env-start-one", installations = installations().let { it.copy(rows = it.rows.take(1)) }) { now ->
            base(now).copy(runtime = stoppedRuntime(), transcript = emptyList())
        },
        HarnessShotCase(
            41, "env-start-three-update",
            installations = installations(needsUpdate = true, installedVersion = "2026.11.15-1", count = 3),
        ) { now -> base(now).copy(runtime = stoppedRuntime(), transcript = emptyList()) },
        HarnessShotCase(42, "env-page-three", installations = installations(count = 3, runningId = "sandbox"), environmentsPage = true) { now ->
            base(now)
        },
        HarnessShotCase(
            43, "env-create-empty",
            installations = HarnessRuntimeInstallationsUiState(),
        ) { now -> base(now).copy(runtime = stoppedRuntime(), transcript = emptyList()) },
        HarnessShotCase(
            44, "env-runtime-tab-running", initialTab = "runtime",
            installations = installations(count = 3, runningId = "default"),
        ) { now -> base(now) },
        HarnessShotCase(
            45, "env-picker", installations = installations(count = 3, runningId = "sandbox"), environmentPicker = true,
        ) { now -> base(now) },
    )

    /** Jobs tab: a running http.server (first, expanded with ~30 output lines) and a killed job with detail. */
    private fun jobsRunning(now: Long): NativeHarnessUiState {
        val lines = (1..30).joinToString("\n") { n ->
            "127.0.0.1 - - [06/Dec/2026 10:%02d:%02d] \"GET /todos?offset=%d HTTP/1.1\" 200 -".format(n / 60, n % 60, n * 20)
        }
        return base(now).copy(
            extensions = HarnessExtensionsUiState(
                jobs = listOf(
                    HarnessJobUi(
                        id = "job-1", title = "python3 -m http.server 8000", statusLabel = "running",
                        canKill = true, startedAtMillis = now - 12 * 60_000L,
                    ),
                    HarnessJobUi(
                        id = "job-2", title = "npm run dev -- --port 3000", statusLabel = "killed",
                        detail = "Killed by the user", startedAtMillis = now - 45 * 60_000L,
                        finishedAtMillis = now - 30 * 60_000L,
                    ),
                ),
                jobOutput = HarnessJobOutputUi(jobId = "job-1", text = lines, opened = true),
            ),
        )
    }

    /** A collapsed system reminder row (with its summary) between the user message and the assistant answer. */
    private fun systemNote(now: Long): NativeHarnessUiState = toolGroup(now).copy(
        structuredTranscript = listOf(
            NativeHarnessStructuredTranscriptItem(
                id = "structured-reminder-1",
                sequence = 2,
                role = HarnessTranscriptRole.USER,
                parts = listOf(
                    NativeHarnessStructuredTranscriptPart.Text(
                        "The todo list has 3 unfinished items. Keep working until each is completed or explicitly dropped.",
                    ),
                ),
                sourceKind = "reminder",
                sourceForm = "inline",
                sourceSummary = "Reminder: 3 unfinished todo items",
            ),
        ),
    )

    /** A turn running a tool that has not returned yet and no streamed text: Stop must be visible. */
    private fun stopDuringTool(now: Long): NativeHarnessUiState = base(now).copy(
        transcript = listOf(
            HarnessTranscriptItem("u-1", HarnessTranscriptRole.USER, "Run the whole test suite and fix whatever fails."),
        ),
        structuredTranscript = listOf(
            tool(2, "c1", "read", """{"path":"package.json"}""", "{ \"scripts\": { \"test\": \"vitest run\" } }"),
            tool(3, "c2", "bash", """{"command":"npm test"}""", "", running = true),
        ),
        canCancelTurn = true,
        sessions = sessions(now).mapIndexed { i, s -> if (i == 0) s.copy(isRunning = true) else s },
    )

    /** Models page: local models, one llama-swap server (one model without context), cloud accounts. */
    private fun modelsState(now: Long): NativeHarnessUiState {
        val prov = provider()
        val phone = HarnessProviderOption(
            id = "adt-llama-server", name = "ADT-llamacpp", models = listOf("llama:1", "llama:2"),
            modelNames = mapOf("llama:1" to "Qwen3-4B-Instruct", "llama:2" to "Gemma-3-12B"),
            detail = "Android-managed provider",
        )
        val swap = HarnessProviderOption(
            id = "home-swap", name = "llama-swap server · 192.168.1.20:8080",
            models = listOf("qwen3-coder-30b", "gemma-3-27b", "glm-4.6-air-long-model-name-for-wrapping-checks"),
            modelNames = mapOf("qwen3-coder-30b" to "Qwen3-Coder-30B", "gemma-3-27b" to "Gemma-3-27B"),
            modelContextWindows = mapOf("qwen3-coder-30b" to 131_072L, "gemma-3-27b" to 65_536L),
            modelCapabilitySources = mapOf("qwen3-coder-30b" to "explicit", "gemma-3-27b" to "explicit"),
            canDelete = true,
        )
        val openai = HarnessProviderOption(id = "openai", name = "OpenAI", configured = false)
        val rows = """[{"id":"qwen3-coder-30b","name":"Qwen3-Coder-30B","contextWindow":131072},""" +
            """{"id":"gemma-3-27b","name":"Gemma-3-27B","contextWindow":65536},""" +
            """{"id":"glm-4.6-air-long-model-name-for-wrapping-checks"}]"""
        fun field(key: String, label: String, value: String, type: HarnessSchemaFieldType = HarnessSchemaFieldType.TEXT) =
            HarnessSchemaField(
                key = "llm-pi-ai.providers.home-swap.$key", label = label, type = type, value = value,
                path = listOf("providers", "home-swap", key),
            )
        val swapConfig = HarnessProviderConfigUi(
            id = "home-swap", name = swap.name,
            fields = listOf(
                field("displayName", "Name", swap.name),
                field("baseURL", "URL", "http://192.168.1.20:8080/v1"),
                field("models", "Models", rows, HarnessSchemaFieldType.JSON),
                field("streamIdleTimeoutMs", "Stream idle timeout", "1800000", HarnessSchemaFieldType.INTEGER),
            ),
            credentialOptional = true, credentialWritable = true, canDelete = true,
        )
        val openaiConfig = HarnessProviderConfigUi(id = "openai", name = "OpenAI", credentialReference = "OPENAI_API_KEY")
        return base(now).copy(
            provider = prov.copy(
                providers = prov.providers + listOf(phone, swap, openai),
                configs = listOf(swapConfig, openaiConfig),
                canCreateProvider = true,
                customProviderProtocols = listOf("openai-completions", "openai-responses", "anthropic-messages"),
            ),
            managementLoads = mapOf(
                com.example.llamadroid.ui.agent.harness.HarnessManagementArea.SETTINGS to
                    com.example.llamadroid.ui.agent.harness.HarnessManagementLoadUi(loaded = true),
            ),
        )
    }

    /** Details sheet: usage breakdown, model/permission, goal/jobs/subagents rows. */
    private fun detailsSheet(now: Long): NativeHarnessUiState {
        val b = base(now)
        return b.copy(
            tokenUsage = HarnessTokenUsageUi(
                inputTokens = 100_300, outputTokens = 1_100, cacheReadTokens = 80_000, cacheMetricsKnown = true,
                contextPressure = HarnessContextPressureUi(contextWindow = 128_000L, projectedTokens = 3_900L),
                contextBreakdown = HarnessContextBreakdownUi(systemTokens = 1_500, toolsTokens = 1_100, messageTokens = 1_300),
                sessionStats = HarnessSessionStatsUi(turns = 4, steps = 9, llmMs = 445_000, toolMs = 2_800, ttftMs = 900, ttftSteps = 9, decodeMs = 400_000, decodeTokens = 1_100),
            ),
            permission = HarnessPermissionUiState(
                currentValue = "workspace",
                options = listOf(HarnessPermissionOptionUi("workspace", "Workspace write", "Edits inside the workspace. Commands ask first.")),
                available = true,
            ),
        )
    }

    /** Effort segments + recent + unknown-context and key-less providers, as the picker sheet shows them. */
    private fun modelPicker(now: Long): NativeHarnessUiState {
        val base = provider()
        val levels = listOf("low" to "Low", "medium" to "Medium", "high" to "High", "max" to "Max")
            .map { (id, name) -> HarnessReasoningEffortUi(id, name) }
        val deepseek = base.providers.single().copy(
            reasoningEfforts = mapOf(MODEL_ID to levels, "deepseek-v4.1-pro" to levels),
            modelContextWindows = mapOf(MODEL_ID to 128_000L, "deepseek-v4.1-pro" to 1_000_000L),
        )
        val gateway = HarnessProviderOption(
            id = "my-gateway", name = "My gateway", models = listOf("qwen3-coder-30b"),
            modelNames = mapOf("qwen3-coder-30b" to "Qwen3-Coder-30B"),
        )
        val openai = HarnessProviderOption(id = "openai", name = "OpenAI", configured = false)
        return base(now).copy(provider = base.copy(
            providers = listOf(deepseek, gateway, openai),
            recentModels = listOf(
                HarnessRecentModelUi("deepseek", "deepseek-v4.1-pro"),
                HarnessRecentModelUi("my-gateway", "qwen3-coder-30b"),
            ),
        ))
    }

    private fun installations(
        needsUpdate: Boolean = false,
        installedVersion: String = "0.2.2-rc.5",
        count: Int = 2,
        runningId: String? = null,
    ) = HarnessRuntimeInstallationsUiState(
        rows = (listOf(
            HarnessRuntimeInstallationUi(
                id = "default",
                name = "Built-in harness",
                status = HarnessRuntimeStatus.STOPPED,
                sizeLabel = "822 MB",
                projectCount = 3,
                sessionCount = 6,
                installedVersion = installedVersion,
                needsUpdate = needsUpdate,
                canUpdate = needsUpdate,
                canStart = true,
            ),
            HarnessRuntimeInstallationUi(
                id = "sandbox",
                name = "Work sandbox",
                status = HarnessRuntimeStatus.STOPPED,
                sizeLabel = "640 MB",
                installedVersion = "0.2.2-rc.5",
                canStart = true,
            ),
            HarnessRuntimeInstallationUi(
                id = "lab",
                name = "Experiments with a very long environment name",
                status = HarnessRuntimeStatus.STOPPED,
                sizeLabel = "710 MB",
                installedVersion = "0.2.2-rc.5",
                canStart = true,
            ),
        ).take(count)).map { row ->
            if (row.id == runningId) {
                row.copy(
                    status = HarnessRuntimeStatus.RUNNING,
                    port = 8765,
                    canStart = false,
                    canStop = true,
                    canForceStop = true,
                )
            } else {
                row
            }
        },
        selectedRuntimeId = runningId ?: "default",
    )

    fun projects(): List<HarnessProjectUi> = listOf(
        HarnessProjectUi(PROJECT_ID, "todo-api", "/root/projects/todo-api", "This phone", sessionIds()),
        HarnessProjectUi("notes-cli", "notes-cli", "/root/projects/notes-cli", "This phone", setOf("s5")),
        HarnessProjectUi("blog-site", "blog-site", "/root/projects/blog-site", "This phone", setOf("s6")),
    )

    /** The default projects plus one that owns no chat. */
    fun projectsWithEmpty(): List<HarnessProjectUi> = projects() +
        HarnessProjectUi(EMPTY_PROJECT_ID, "scratch-pad", "/root/projects/scratch-pad", "This phone", emptySet())

    private fun sessionIds() = (1..4).map { "s$it" }.toSet()

    private fun stoppedRuntime() = HarnessRuntimeUiState(
        status = HarnessRuntimeStatus.STOPPED,
        instanceLabel = "This phone",
        canStart = true,
        canStop = false,
    )

    private fun runningRuntime() = HarnessRuntimeUiState(
        status = HarnessRuntimeStatus.RUNNING,
        instanceLabel = "This phone",
        endpointLabel = "127.0.0.1:7421",
        canStart = false,
        canStop = true,
    )

    private fun provider() = HarnessProviderUiState(
        selectedProviderId = "deepseek",
        selectedModel = MODEL_ID,
        selectedReasoningEffort = "high",
        providers = listOf(
            HarnessProviderOption(
                id = "deepseek",
                name = "DeepSeek",
                models = listOf(MODEL_ID, "deepseek-v4.1-pro"),
                modelNames = mapOf(MODEL_ID to "DeepSeek-V4.1-Flash", "deepseek-v4.1-pro" to "DeepSeek-V4.1-Pro"),
                reasoningModels = setOf(MODEL_ID, "deepseek-v4.1-pro"),
                reasoningEfforts = mapOf(
                    MODEL_ID to listOf(HarnessReasoningEffortUi("high", "High"), HarnessReasoningEffortUi("low", "Low")),
                ),
                modelContextWindows = mapOf(MODEL_ID to 128_000L),
            ),
        ),
        supportsThinking = true,
        thinkingEnabled = true,
    )

    private fun sessions(now: Long, selected: String = "s1"): List<HarnessSessionUiState> {
        val titles = listOf(
            "Add pagination to GET /todos", "Fix flaky auth middleware test", "Dockerfile for the todo API",
            "Rate limiting with a token bucket", "Write OpenAPI spec", "Seed script for development data",
        )
        val ages = listOf(5 * 60_000L, 3 * HOUR, 26 * HOUR, 2 * DAY, 5 * DAY, 12 * DAY)
        return titles.mapIndexed { index, title ->
            HarnessSessionUiState(
                id = "s${index + 1}",
                title = title,
                projectFolder = when (index) {
                    4 -> "/root/projects/notes-cli"
                    5 -> "/root/projects/blog-site"
                    else -> "/root/projects/todo-api"
                },
                backendLabel = "This phone",
                updatedAtMs = now - ages[index],
                isSelected = "s${index + 1}" == selected,
                canArchive = true,
            )
        }
    }

    private fun base(now: Long) = NativeHarnessUiState(
        runtime = runningRuntime(),
        sessions = sessions(now),
        selectedSessionId = "s1",
        provider = provider(),
        permission = HarnessPermissionUiState(
            currentValue = "workspace",
            options = listOf(HarnessPermissionOptionUi("workspace", "Workspace write", "Edits inside the workspace. Commands ask first.")),
            available = true,
        ),
        contextPressure = HarnessContextPressureUi(pressureTokens = 31_400, contextWindow = 128_000),
        transcript = listOf(
            HarnessTranscriptItem("u-1", HarnessTranscriptRole.USER, "Add pagination to GET /todos with limit and offset query params."),
            HarnessTranscriptItem(
                "a-2", HarnessTranscriptRole.ASSISTANT,
                "Done. `GET /todos` now accepts `limit` (default 20, max 100) and `offset`, and returns a `total` count.",
                messageId = "m-2",
            ),
        ),
    )

    private val markdownAnswer = """
        I'll add pagination to the list endpoint. The plan:

        1. Parse and clamp `limit` / `offset` from the query string.
        2. Pass them to the repository.
        3. Return a `total` so clients can build pages.

        ```ts
        router.get("/todos", async (req, res) => {
          const limit = Math.min(Number(req.query.limit ?? 20), 100);
          const offset = Math.max(Number(req.query.offset ?? 0), 0);
          const [items, total] = await repo.list({ limit, offset });
          res.json({ items, total, limit, offset });
        });
        ```

        Next I'll update the tests in `todos.test.ts`
    """.trimIndent()

    private fun streaming(now: Long) = base(now).copy(
        transcript = listOf(
            HarnessTranscriptItem("u-1", HarnessTranscriptRole.USER, "Add pagination to GET /todos with limit and offset query params."),
            HarnessTranscriptItem("a-2", HarnessTranscriptRole.ASSISTANT, markdownAnswer, isStreaming = true),
        ),
        canCancelTurn = true,
        generationActivity = HarnessGenerationActivity(
            requestId = "r1", sessionId = "s1", attemptId = "a1", model = MODEL_ID, phase = "generating",
            startedAtMs = System.currentTimeMillis() - 42_000L, startedAtElapsedMs = 0L, updatedAtMs = System.currentTimeMillis(),
        ),
        tokenUsage = HarnessTokenUsageUi(
            inputTokens = 31_400, outputTokens = 600,
            sessionStats = HarnessSessionStatsUi(turns = 1, steps = 2, llmMs = 40_000, toolMs = 0, ttftMs = 900, ttftSteps = 1, decodeMs = 14_600, decodeTokens = 600),
        ),
        sessions = sessions(now).mapIndexed { i, s -> if (i == 0) s.copy(isRunning = true) else s },
    )

    private fun longChat(now: Long): NativeHarnessUiState {
        val items = (1..14).flatMap { n ->
            listOf(
                HarnessTranscriptItem("u-$n", HarnessTranscriptRole.USER, "Step $n: please also cover the edge case where offset is larger than the total number of todos."),
                HarnessTranscriptItem(
                    "a-$n", HarnessTranscriptRole.ASSISTANT,
                    "Handled. For offset beyond `total` the endpoint now returns an empty `items` array with the same `total`, and the tests in `todos.test.ts` assert it.",
                    messageId = "m-$n",
                ),
            )
        }
        return base(now).copy(transcript = items)
    }

    private fun tool(
        seq: Long, id: String, name: String, args: String, result: String,
        error: Boolean = false, running: Boolean = false,
    ) =
        NativeHarnessStructuredTranscriptItem(
            id = "structured-tool-$id",
            sequence = seq,
            role = HarnessTranscriptRole.TOOL,
            label = name,
            parts = listOf(
                NativeHarnessStructuredTranscriptPart.Tool(
                    callId = id,
                    name = name,
                    arguments = args,
                    status = when {
                        running -> NativeHarnessStructuredToolStatus.RUNNING
                        error -> NativeHarnessStructuredToolStatus.ERROR
                        else -> NativeHarnessStructuredToolStatus.COMPLETED
                    },
                    result = if (running) emptyList() else listOf(NativeHarnessStructuredTranscriptPart.Text(result)),
                ),
            ),
            timeMs = 420,
            isExpandable = true,
        )

    private fun toolGroup(now: Long) = base(now).copy(
        transcript = listOf(
            HarnessTranscriptItem("u-1", HarnessTranscriptRole.USER, "Add pagination to GET /todos with limit and offset query params."),
            HarnessTranscriptItem(
                "a-6", HarnessTranscriptRole.ASSISTANT,
                "Done. `GET /todos` now accepts `limit` (default 20, max 100) and `offset`, and returns a `total` count. All 14 tests pass.",
                messageId = "m-6",
            ),
        ),
        structuredTranscript = listOf(
            tool(2, "c1", "read", """{"path":"src/routes/todos.ts"}""", "export const router = Router(); ..."),
            tool(3, "c2", "edit", """{"path":"src/routes/todos.ts"}""", "Edited src/routes/todos.ts (+9 -2)"),
            tool(4, "c3", "bash", """{"command":"npm test"}""", "Tests: 14 passed, 14 total"),
            tool(5, "c4", "grep", """{"pattern":"repo.list"}""", "src/routes/todos.ts:12"),
        ),
    )

    private fun approval(now: Long) = toolGroup(now).copy(
        approvals = listOf(
            HarnessApprovalUi(
                id = "ap1",
                title = "Run bash command",
                summary = "The agent wants to run a shell command in todo-api.",
                riskLabel = "Medium",
                detail = "\$ npm test -- --coverage\ncwd: /root/projects/todo-api",
            ),
        ),
        sessionAttention = mapOf("s1" to HarnessSessionAttentionUi(approvals = 1, previewTitle = "Run bash command")),
    )

    private fun question(now: Long) = toolGroup(now).copy(
        questions = listOf(
            HarnessQuestionUi(
                id = "q1",
                title = "Choose a database",
                prompt = "Which database should the todo API use for persistence?",
                options = listOf("SQLite", "PostgreSQL", "In-memory"),
            ),
        ),
        sessionAttention = mapOf("s1" to HarnessSessionAttentionUi(questions = 1, previewTitle = "Choose a database")),
    )
}
