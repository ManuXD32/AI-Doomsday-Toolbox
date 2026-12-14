package com.example.llamadroid.screenshots.render

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.example.llamadroid.R
import com.example.llamadroid.screenshots.fixtures.HarnessShotFixtures
import com.example.llamadroid.screenshots.harness.FakeEnvironment
import com.example.llamadroid.screenshots.harness.ShotHarness
import com.example.llamadroid.screenshots.harness.ShotLocale
import com.example.llamadroid.screenshots.harness.ShotOutput
import com.example.llamadroid.screenshots.harness.ShotRunOptions
import com.example.llamadroid.screenshots.harness.ShotSpec
import com.example.llamadroid.harness.HarnessTerminalScreen
import com.example.llamadroid.service.WorkspaceTerminalUiState
import com.example.llamadroid.ui.agent.harness.HarnessDetailsContent
import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentPickerContent
import com.example.llamadroid.ui.agent.harness.HarnessRuntimeInstallationsHost
import com.example.llamadroid.ui.agent.harness.HarnessRuntimeInstallationsUiState
import com.example.llamadroid.ui.agent.harness.HarnessModelPickerContent
import com.example.llamadroid.ui.agent.harness.HarnessModelsAddPage
import com.example.llamadroid.ui.agent.harness.HarnessModelsProviderPage
import com.example.llamadroid.ui.agent.harness.HarnessSettingsNavigator
import com.example.llamadroid.ui.agent.harness.HarnessSubagentControl
import com.example.llamadroid.ui.agent.harness.NativeHarnessUiState
import com.example.llamadroid.ui.agent.harness.NativeHarnessScreen
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Native Harness UI baseline renders (opt-in, `-Pscreenshots=true`). Renders the stateless
 * `NativeHarnessScreen` from `HarnessShotFixtures` (add states there). Widths 360x800 and 411x914 dp,
 * en/es, light/dark (`-Padt.shots.theme`). Output `<out>/<light|dark>/<nn>-<state>-<locale>-<width>.png`.
 * Filters: `-Padt.shots.locale`, `-Padt.shots.keys` (state keys, e.g. chat-empty), and
 * `-Padt.shots.profile=w360|w411` (any other value, such as `phone`, renders both widths).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class HarnessShotTest(
    private val case: HarnessShotFixtures.HarnessShotCase,
    private val widthDp: Int,
    private val locale: ShotLocale,
) {
    @get:Rule val compose = createEmptyComposeRule()
    private val environment = FakeEnvironment()
    private lateinit var harness: ShotHarness

    @Before fun setUp() { harness = ShotHarness(compose, environment) }

    @After fun tearDown() { harness.close() }

    @Test fun render() {
        val widthFilter = System.getProperty("adt.shots.profile")?.takeIf { it.startsWith("w") }
        assumeTrue("width not requested", widthFilter == null || widthFilter == "w$widthDp")
        assumeTrue("locale not requested", (ShotRunOptions.localeFilter ?: locale) == locale)
        assumeTrue("key ${case.key} not requested", ShotRunOptions.keyFilter?.contains(case.key) != false)
        val dark = ShotRunOptions.dark
        val now = System.currentTimeMillis()
        val projects = case.projects ?: HarnessShotFixtures.projects()
        val spec = ShotSpec(
            key = case.key,
            route = "harness:${case.key}",
            profile = HarnessShotFixtures.profile(widthDp, dark),
            locale = locale,
            taps = case.taps,
            substitute = true,
            content = {
                if (case.modelPicker) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        HarnessModelPickerContent(
                            state = case.state(now),
                            onAction = {},
                            onDismiss = {},
                            onOpenProviderSettings = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else if (case.modelsShot != null) {
                    ModelsShot(case.modelsShot, case.state(now))
                } else if (case.environmentPicker) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        HarnessEnvironmentPickerContent(
                            rows = case.installations?.rows.orEmpty(),
                            selectedId = case.installations?.selectedRuntimeId,
                            enabled = true,
                            onSelect = {},
                            onDismiss = {},
                        )
                    }
                } else if (case.environmentsPage) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            HarnessRuntimeInstallationsHost(
                                state = case.installations ?: HarnessRuntimeInstallationsUiState(),
                                onAction = {},
                            )
                        }
                    }
                } else if (case.subagentsSheet) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(stringResource(R.string.harness_r31d_subagents_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.harness_r31d_subagents_description),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            HarnessSubagentControl(config = case.state(now).subagents, onChange = { _, _ -> })
                        }
                    }
                } else if (case.detailsSheet) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        HarnessDetailsContent(
                            state = case.state(now),
                            onAction = {},
                            onNavigate = {},
                            onClientCommand = {},
                            onDismiss = {},
                            onOpenModelPicker = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    NativeHarnessScreen(
                        state = case.state(now),
                        onAction = {},
                        projects = projects,
                        projectNavigationEnabled = true,
                        initialProjectId = case.initialProjectId,
                        terminalContent = when {
                            case.terminalScreen != null -> ({ TerminalScreenShot(case.terminalScreen) })
                            case.terminal -> ({ FakeTerminal() })
                            else -> null
                        },
                        filesContent = if (case.files) ({ FakeFiles() }) else null,
                        initialTab = case.savedTab,
                        initialAttentionTab = case.initialTab,
                        installations = case.installations,
                        drawerGroupedByProject = case.groupedDrawer,
                    )
                }
            },
        )
        val result = harness.shoot(spec)
        val dir = File(ShotHarness.outRoot(), if (dark) "dark" else "light").apply { mkdirs() }
        val file = File(dir, "${case.fileStem}-${locale.tag}-$widthDp.png")
        file.writeBytes(ShotOutput.pngBytes(result.bitmap))
        println("HARNESS saved ${file.absolutePath} settled=${result.settled} ${result.millis} ms")
        assertTrue("${case.key} settled before deadline (image saved anyway)", result.settled)
    }

    /** Models page renders: the real settings navigator, or one page composed directly. */
    @androidx.compose.runtime.Composable
    private fun ModelsShot(kind: String, state: NativeHarnessUiState) {
        Surface(color = MaterialTheme.colorScheme.background) {
            when (kind) {
                "navigator" -> HarnessSettingsNavigator(
                    state = state,
                    onAction = {},
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    openModelToken = 1,
                )
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                ) {
                    if (kind == "add-failed") {
                        HarnessModelsAddPage(
                            provider = state.provider,
                            onAction = {},
                            onOpenProvider = {},
                            initialUrl = "192.168.1.20:8080",
                            treatInitialResultAsStale = false,
                        )
                    } else {
                        HarnessModelsProviderPage(
                            provider = state.provider,
                            providerId = "home-swap",
                            selectedSessionId = "s1",
                            onAction = {},
                            onBack = {},
                        )
                    }
                }
            }
        }
    }

    /** Real `HarnessTerminalScreen` with a fake state; "closed" drops the state after the first frames. */
    @androidx.compose.runtime.Composable
    private fun TerminalScreenShot(kind: String) {
        val live = WorkspaceTerminalUiState(
            workspaceRoot = "/root/projects/todo-api", displayName = "Terminal 1",
            isConnected = true, isConnecting = false,
        )
        var state by remember { mutableStateOf<WorkspaceTerminalUiState?>(live) }
        if (kind == "closed") {
            LaunchedEffect(Unit) {
                withFrameNanos { }
                withFrameNanos { }
                state = null
            }
        }
        HarnessTerminalScreen(
            workspaceRoot = "/root/projects/todo-api",
            state = state,
            onSend = {}, onInterrupt = {}, onReconnect = {}, onClear = {}, onStop = {},
            managementContent = {
                // The native PTY surface does not render on the JVM: a monospace stand-in above the viewport.
                if (kind == "live") Box(Modifier.height(300.dp)) { FakeTerminal() }
            },
        )
    }

    /** Stand-in for the embedded project file browser (the real one needs the Debian runtime). */
    @androidx.compose.runtime.Composable
    private fun FakeFiles() {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            listOf("src/", "package.json", "README.md", "tsconfig.json").forEach {
                Text(it, modifier = Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    /** The real PTY WebView does not render on the JVM: a monospace stand-in marks the terminal viewport. */
    @androidx.compose.runtime.Composable
    private fun FakeTerminal() {
        Box(Modifier.fillMaxSize()) {
            Text(
                "root@adt:~/projects/todo-api# npm test\n\n> todo-api@1.0.0 test\n> vitest run\n\n" +
                    " PASS  src/routes/todos.test.ts (14 tests)\n\nTests  14 passed (14)\nroot@adt:~/projects/todo-api# ",
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(8.dp),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{2}-{1}")
        fun cases(): List<Array<Any>> = HarnessShotFixtures.cases.flatMap { case ->
            HarnessShotFixtures.widthsDp.flatMap { width ->
                ShotLocale.entries.map { locale -> arrayOf<Any>(case, width, locale) }
            }
        }
    }
}
