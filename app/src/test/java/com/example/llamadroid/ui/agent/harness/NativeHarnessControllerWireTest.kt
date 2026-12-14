package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessAuthResult
import com.example.llamadroid.harness.client.HarnessCallPolicy
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessConnectionState
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.harness.client.HarnessRpcError
import com.example.llamadroid.harness.client.HarnessStreamPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class NativeHarnessControllerWireTest {
    private fun providerRouteFailure(code: String): HarnessRpcResult =
        HarnessRpcResult.Failure(HarnessRpcError(code, "private backend detail"))

    @Test
    fun sessionChangeClearsCatalogsEvenWhenTheNewReadsFail(): Unit = runBlocking {
        val client = RecordingHarnessClient().apply {
            sessionItems = listOf("session-1", "session-2")
            serveReferenceCatalogs = true
        }
        val controller = controller(client)
        try {
            waitUntil { controller.state.value.commands.isNotEmpty() && controller.state.value.extensions.skills.isNotEmpty() }
            val reads = client.calls.count { it.namespace == "commands" && it.method == "list" }
            client.failReferenceCatalogs = true
            controller.dispatch(NativeHarnessUiAction.SelectSession("session-2"))
            waitUntil { controller.state.value.selectedSessionId == "session-2" &&
                client.calls.count { it.namespace == "commands" && it.method == "list" } > reads }
            assertTrue(controller.state.value.commands.isEmpty())
            assertTrue(controller.state.value.extensions.skills.isEmpty())
        } finally { controller.close() }
    }

    @Test
    fun selectingUngroupedSessionClearsPreviousWorkspaceAccess(): Unit = runBlocking {
        val client = RecordingHarnessClient().apply { sessionItems = listOf("session-1", "session-2") }
        val controller = NativeHarnessController(
            parentScope = CoroutineScope(Dispatchers.Unconfined + Job()),
            clientProvider = { client },
            runtime = runtimeCallbacks(),
            workspace = NativeHarnessWorkspaceHooks(resolveSession = { id, _, _, _ ->
                if (id == "session-1") HarnessWorkspaceUiState(
                    projectFolder = "demo",
                    backendLabel = "Local",
                    rootLabel = "/workspace/projects/demo",
                    previewAvailable = true,
                ) else null
            }),
        )
        try {
            waitUntil { controller.state.value.selectedSessionId == "session-1" &&
                controller.state.value.workspace.previewAvailable }
            controller.dispatch(NativeHarnessUiAction.SelectSession("session-2"))
            waitUntil { controller.state.value.selectedSessionId == "session-2" }
            assertNull(controller.state.value.workspace.rootLabel)
            assertFalse(controller.state.value.workspace.previewAvailable)
        } finally { controller.close() }
    }

    @Test
    fun workspaceFollowStartsOnAttachAndReplacesItsSingleSubscriptionOnRefresh() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            waitUntil { client.activeWorkspaceFollows.get() == 1 }
            assertEquals(1, client.workspaceFollowCalls())

            controller.refreshAfterWebView()
            waitUntil { client.workspaceFollowCalls() >= 2 && client.activeWorkspaceFollows.get() == 1 }

            controller.dispatch(NativeHarnessUiAction.RefreshWorkspaces)
            waitUntil { client.workspaceFollowCalls() >= 3 && client.activeWorkspaceFollows.get() == 1 }
        } finally {
            controller.close()
        }
        waitUntil { client.activeWorkspaceFollows.get() == 0 }
    }

    @Test
    fun transcriptLinksCaptureTheirSessionAndIgnoreStaleRows(): Unit = runBlocking {
        val client = RecordingHarnessClient().apply { sessionItems = listOf("session-1", "session-2") }
        val delivered = mutableListOf<NativeHarnessUiAction.OpenTranscriptLink>()
        val controller = controller(client) { if (it is NativeHarnessUiAction.OpenTranscriptLink) delivered += it }
        try {
            waitUntil { controller.state.value.selectedSessionId == "session-1" }
            controller.dispatch(NativeHarnessUiAction.OpenTranscriptLink("session-1",
                HarnessInlineTarget.File("first.txt", 12), workspaceSessionId = "unrelated"))
            waitUntil { delivered.size == 1 }
            assertEquals("session-1", delivered.single().workspaceSessionId)
            controller.dispatch(NativeHarnessUiAction.SelectSession("session-2"))
            waitUntil { controller.state.value.selectedSessionId == "session-2" }
            controller.dispatch(NativeHarnessUiAction.OpenTranscriptLink("session-1", HarnessInlineTarget.File("stale.txt")))
            controller.dispatch(NativeHarnessUiAction.OpenTranscriptLink("session-2", HarnessInlineTarget.Skill("review")))
            waitUntil { delivered.size == 2 }
            assertEquals(listOf("session-1", "session-2"), delivered.map { it.sessionId })
            assertEquals(HarnessInlineTarget.Skill("review"), delivered.last().target)
        } finally { controller.close() }
    }

    @Test
    fun pauseAndResumeKeepTheTranscriptAndReopenTheFollowStream(): Unit = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            client.followReady.await()
            client.followFrames.emit(buildJsonObject {
                put("type", "snapshot")
                put("cursor", 5)
                putJsonArray("records") {
                    add(controllerEvent(5, "user/message") {
                        putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "kept-line") }) }
                    })
                }
            })
            waitUntil { controller.state.value.transcript.isNotEmpty() }
            val before = controller.state.value.transcript
            val followsBefore = client.followCalls

            controller.pauseStreams()
            assertEquals(before, controller.state.value.transcript)
            assertEquals(followsBefore, client.followCalls)

            controller.resumeStreams()
            waitUntil { client.followCalls > followsBefore }
            // The transcript stays visible while the new follow snapshot is on its way.
            assertEquals(before, controller.state.value.transcript)
            assertEquals("session-1", controller.state.value.selectedSessionId)
            // Idempotent: a second resume without a pause opens nothing.
            val followsAfter = client.followCalls
            controller.resumeStreams()
            assertEquals(followsAfter, client.followCalls)
        } finally {
            controller.close()
        }
    }

    private fun pathOf(call: RecordingHarnessClient.Call) =
        call.args["ops"]?.jsonArray?.single()?.jsonObject?.get("path")?.jsonArray?.map { it.toString().trim('"') }

    private fun customBinding(apiKeyReference: String?) = NativeHarnessProviderBinding(
        providerId = "qa-route",
        displayName = "QA route",
        settingsNamespace = NATIVE_CUSTOM_PROVIDER_SETTINGS_NAMESPACE,
        settingsPath = listOf("providers", "qa-route"),
        revision = 7,
        value = null,
        apiKeyReference = apiKeyReference,
        credentialReferenceDerived = apiKeyReference == null,
        writable = true,
    )

    @Test
    fun customProviderCreationWritesProfileThenStoresKeyThroughOfficialServices() = runBlocking {
        val client = RecordingHarnessClient().also { it.customProviderSettings = true }
        val controller = controller(client)
        try {
            controller.dispatch(NativeHarnessUiAction.LoadManagement(HarnessManagementArea.SETTINGS))
            waitUntil { controller.state.value.provider.canCreateProvider }
            controller.dispatch(
                NativeHarnessUiAction.CreateCustomProvider(
                    NativeHarnessCustomProviderRequest(
                        route = "qa-route",
                        displayName = "QA route",
                        api = "openai-completions",
                        baseUrl = "http://127.0.0.1:9/v1",
                        apiKey = "qa-secret",
                        models = listOf(NativeHarnessCustomProviderModel("qa-model", maxTokens = 256))
                    )
                )
            )
            waitUntil { client.calls.any { it.namespace == "credentials" && it.method == "set" } }
            assertTrue(client.calls.none { it.namespace == "adt" })
            val mutate = client.calls.single { it.namespace == "settings" && it.method == "mutate" && it.args["ns"]?.toString()?.trim('"') != "subagent" }
            assertEquals("llm-pi-ai", mutate.args["ns"]?.toString()?.trim('"'))
            assertEquals("3", mutate.args["expectedRevision"]?.toString())
            assertEquals(listOf("providers", "qa-route"), pathOf(mutate))
            val profile = mutate.args["ops"]?.jsonArray?.single()?.jsonObject?.get("value")?.jsonObject
                ?: error("profile missing")
            assertEquals("openai-completions", profile["api"]?.toString()?.trim('"'))
            assertEquals("QA_ROUTE_API_KEY", profile["apiKeyEnv"]?.toString()?.trim('"'))
            assertFalse(profile.toString().contains("qa-secret"))
            assertEquals("qa-model", profile["models"]?.jsonArray?.single()?.jsonObject
                ?.get("id")?.toString()?.trim('"'))
            val credential = client.calls.single { it.namespace == "credentials" && it.method == "set" }
            assertEquals("QA_ROUTE_API_KEY", credential.args["ref"]?.toString()?.trim('"'))
            assertEquals("qa-secret", credential.args["value"]?.toString()?.trim('"'))
            assertTrue(client.calls.indexOf(mutate) < client.calls.indexOf(credential))
        } finally {
            controller.close()
        }
    }

    @Test
    fun keylessCustomProviderCreationAllowsEmptyModelCatalog() = runBlocking {
        val client = RecordingHarnessClient().also { it.customProviderSettings = true }
        val controller = controller(client)
        try {
            controller.dispatch(NativeHarnessUiAction.LoadManagement(HarnessManagementArea.SETTINGS))
            waitUntil { controller.state.value.provider.canCreateProvider }
            controller.dispatch(
                NativeHarnessUiAction.CreateCustomProvider(
                    NativeHarnessCustomProviderRequest(
                        route = "local-route",
                        api = "openai-completions",
                        baseUrl = "http://127.0.0.1:8080/v1",
                        apiKey = "",
                        models = emptyList(),
                    )
                )
            )
            waitUntil { client.calls.any { it.namespace == "settings" && it.method == "mutate" && it.args["ns"]?.toString()?.trim('"') != "subagent" } }
            val mutate = client.calls.single { it.namespace == "settings" && it.method == "mutate" && it.args["ns"]?.toString()?.trim('"') != "subagent" }
            val profile = mutate.args["ops"]?.jsonArray?.single()?.jsonObject?.get("value")?.jsonObject
            assertEquals("[]", profile?.get("models")?.toString())
            assertTrue(profile?.containsKey("apiKeyEnv") == false)
            assertTrue(client.calls.none { it.namespace == "credentials" })
        } finally {
            controller.close()
        }
    }

    @Test
    fun derivedCredentialStoresSecretThenBindsApiKeyEnv() = runBlocking {
        val client = RecordingHarnessClient().also { it.existingCustomRoute = "qa-route" }
        val failures = mutableListOf<String>()
        val binding = customBinding(apiKeyReference = null)
        val actions = NativeHarnessProviderCredentialActions(
            clientProvider = { client },
            bindingProvider = { if (it == binding.providerId) binding else null },
            refresh = {},
            reportFailure = { code, _ -> failures += code }
        )

        actions.set("qa-route", "qa-secret")

        assertTrue(failures.isEmpty())
        assertTrue(client.calls.none { it.namespace == "adt" })
        val credential = client.calls.single { it.namespace == "credentials" && it.method == "set" }
        assertEquals("QA_ROUTE_API_KEY", credential.args["ref"]?.toString()?.trim('"'))
        assertEquals("qa-secret", credential.args["value"]?.toString()?.trim('"'))
        val mutate = client.calls.single { it.namespace == "settings" && it.method == "mutate" && it.args["ns"]?.toString()?.trim('"') != "subagent" }
        assertEquals("3", mutate.args["expectedRevision"]?.toString())
        assertEquals(listOf("providers", "qa-route", "apiKeyEnv"), pathOf(mutate))
        assertEquals(
            "QA_ROUTE_API_KEY",
            mutate.args["ops"]?.jsonArray?.single()?.jsonObject?.get("value")?.toString()?.trim('"'),
        )
        assertTrue(client.calls.indexOf(credential) < client.calls.indexOf(mutate))
    }

    @Test
    fun failedApiKeyEnvWriteRemovesTheSecretStoredMomentsEarlier() = runBlocking {
        val client = RecordingHarnessClient().apply {
            existingCustomRoute = "qa-route"
            settingsMutateResult = providerRouteFailure("settings/conflict")
        }
        val binding = customBinding(apiKeyReference = null)
        val failures = mutableListOf<String>()
        val actions = NativeHarnessProviderCredentialActions(
            clientProvider = { client },
            bindingProvider = { if (it == binding.providerId) binding else null },
            refresh = {},
            reportFailure = { code, _ -> failures += code },
        )

        actions.set("qa-route", "qa-secret")

        // One conflict retry, then the secret is removed because no key was configured before.
        assertEquals(2, client.calls.count { it.namespace == "settings" && it.method == "mutate" && it.args["ns"]?.toString()?.trim('"') != "subagent" })
        assertTrue(failures.contains("settings/conflict"))
        assertEquals(1, client.calls.count { it.namespace == "credentials" && it.method == "unset" })
    }

    @Test
    fun unsettingCustomCredentialClearsApiKeyEnvThenRemovesTheSecret() = runBlocking {
        val client = RecordingHarnessClient().apply {
            existingCustomRoute = "qa-route"
            existingCustomRouteKey = "QA_ROUTE_API_KEY"
        }
        val binding = customBinding(apiKeyReference = "QA_ROUTE_API_KEY")
        val failures = mutableListOf<String>()
        val actions = NativeHarnessProviderCredentialActions(
            clientProvider = { client },
            bindingProvider = { if (it == binding.providerId) binding else null },
            refresh = {},
            reportFailure = { code, _ -> failures += code },
        )

        actions.unset("qa-route")

        assertTrue(failures.isEmpty())
        val mutate = client.calls.single { it.namespace == "settings" && it.method == "mutate" && it.args["ns"]?.toString()?.trim('"') != "subagent" }
        assertEquals("unset", mutate.args["ops"]?.jsonArray?.single()?.jsonObject?.get("op")?.toString()?.trim('"'))
        assertEquals(listOf("providers", "qa-route", "apiKeyEnv"), pathOf(mutate))
        val credential = client.calls.single { it.namespace == "credentials" && it.method == "unset" }
        assertEquals("QA_ROUTE_API_KEY", credential.args["ref"]?.toString()?.trim('"'))
        assertTrue(client.calls.indexOf(mutate) < client.calls.indexOf(credential))
    }

    @Test
    fun controllerUsesAgentScopedGoalsEnvelope() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            controller.dispatch(NativeHarnessUiAction.CreateGoal("ship the app", 5))
            waitUntil { client.calls.any { it.namespace == "goals" && it.method == "create" } }
            val create = client.calls.first { it.namespace == "goals" && it.method == "create" }
            assertEquals("session-1", create.args["agentId"]?.toString()?.trim('"'))
            assertEquals("ship the app", create.args["request"]?.jsonObject?.get("objective")?.toString()?.trim('"'))
            assertEquals(5, create.args["request"]?.jsonObject?.get("maxGoalRounds")?.toString()?.toInt())
        } finally {
            controller.close()
        }
    }

    @Test
    fun cancellingInstallUsesTheRequestIdCreatedByController(): Unit = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            waitForPluginManager(controller)
            controller.dispatch(NativeHarnessUiAction.InstallPlugin("official-tools"))
            val requestId = client.installRequest.await()
            controller.dispatch(NativeHarnessUiAction.CancelPluginInstall(requestId))
            waitUntil { client.calls.any { it.namespace == "pluginManager" && it.method == "cancelInstall" } }
            val cancel = client.calls.first { it.method == "cancelInstall" }
            assertEquals(requestId, cancel.args["requestId"]?.toString()?.trim('"'))
            client.releaseInstall.complete(Unit)
        } finally {
            if (!client.releaseInstall.isCompleted) client.releaseInstall.complete(Unit)
            controller.close()
        }
    }

    @Test(timeout = 10_000)
    fun cancellingDeferredPluginInspectionDoesNotStartInstaller(): Unit = runBlocking {
        val client = RecordingHarnessClient().also { it.deferInspect = true }
        val controller = controller(client)
        try {
            waitForPluginManager(controller)
            controller.dispatch(NativeHarnessUiAction.InstallPlugin("official-tools"))
            client.inspectStarted.await()
            val requestId = controller.state.value.extensions.pluginInstall.requestId
            assertTrue("inspection must publish a request id", !requestId.isNullOrBlank())

            controller.dispatch(NativeHarnessUiAction.CancelPluginInstall(requestId!!))
            waitUntil { controller.state.value.extensions.pluginInstall.phase == "cancelled" }
            controller.dispatch(NativeHarnessUiAction.CancelPluginInstall(requestId))
            client.releaseInspect.complete(Unit)
            repeat(20) { Thread.yield() }

            assertEquals(0, client.installCalls)
            assertTrue(client.calls.none {
                it.namespace == "pluginManager" && it.method == "cancelInstall"
            })
        } finally {
            if (!client.releaseInspect.isCompleted) client.releaseInspect.complete(Unit)
            if (!client.releaseInstall.isCompleted) client.releaseInstall.complete(Unit)
            controller.close()
        }
    }

    @Test
    fun refusingPlainDependencyInspectionDoesNotStartInstaller(): Unit = runBlocking {
        val client = RecordingHarnessClient().also { it.inspectBundle = false }
        val controller = controller(client)
        try {
            waitForPluginManager(controller)
            controller.dispatch(NativeHarnessUiAction.InstallPlugin("plain-dependency"))
            waitUntil { controller.state.value.extensions.pluginInstall.phase == "failed" }
            assertEquals(0, client.installCalls)
            assertTrue(client.calls.none {
                it.namespace == "pluginManager" && it.method == "installBundle"
            })
        } finally {
            controller.close()
        }
    }

    @Test(timeout = 10_000)
    fun acceptedGitInspectionWithUnknownBundleFlagReachesInstaller(): Unit = runBlocking {
        val client = RecordingHarnessClient().also {
            it.inspectKind = "git"
            it.inspectBundle = null
        }
        val controller = controller(client)
        try {
            waitForPluginManager(controller)
            controller.dispatch(NativeHarnessUiAction.InstallPlugin("git+https://example.invalid/qa.git"))
            client.installRequest.await()
            assertEquals(1, client.installCalls)
            client.releaseInstall.complete(Unit)
        } finally {
            if (!client.releaseInstall.isCompleted) client.releaseInstall.complete(Unit)
            controller.close()
        }
    }

    @Test(timeout = 10_000)
    fun approvedBuildRetryReusesAcceptedInspectionSubject(): Unit = runBlocking {
        val client = RecordingHarnessClient().also {
            it.installResult = HarnessRpcResult.Success(buildJsonObject {
                put("application", "failed")
                putJsonArray("pendingBuilds") { add(JsonPrimitive("native-addon")) }
                putJsonObject("packageResult") {
                    put("kind", "build-blocked")
                    put("output", "scripts need approval")
                }
            })
        }
        val controller = controller(client)
        try {
            waitForPluginManager(controller)
            controller.dispatch(NativeHarnessUiAction.InstallPlugin("official-tools"))
            client.installRequest.await()
            client.releaseInstall.complete(Unit)
            waitUntil {
                controller.state.value.extensions.pluginInstall.phase == "failed" &&
                    controller.state.value.extensions.pluginInstall.pendingBuilds == listOf("native-addon")
            }
            assertEquals(1, client.inspectCalls)

            client.installResult = HarnessRpcResult.Success(buildJsonObject {
                put("application", "applied")
            })
            controller.dispatch(
                NativeHarnessUiAction.ApprovePluginBuilds(
                    packageSpec = "official-tools",
                    approvedBuilds = listOf("native-addon")
                )
            )
            waitUntil { client.installCalls == 2 }
            waitUntil { controller.state.value.extensions.pluginInstall.phase == "done" }
            assertEquals("approved-build retry must retain the accepted subject", 1, client.inspectCalls)
        } finally {
            if (!client.releaseInstall.isCompleted) client.releaseInstall.complete(Unit)
            controller.close()
        }
    }

    @Test(timeout = 10_000)
    fun cancellingWhileInstallTransitionPublishesCannotStartInstaller(): Unit = runBlocking {
        val client = RecordingHarnessClient()
        var uiState = NativeHarnessUiState(
            extensions = HarnessExtensionsUiState(pluginManagementAvailable = true)
        )
        val transitionStarted = CompletableDeferred<Unit>()
        val releaseTransition = CompletableDeferred<Unit>()
        val actions = NativeHarnessPluginActions(
            clientProvider = { client },
            stateProvider = { uiState },
            mutate = { transform ->
                val next = transform(uiState)
                if (next.extensions.pluginInstall.phase == "installing" &&
                    !transitionStarted.isCompleted
                ) {
                    transitionStarted.complete(Unit)
                    releaseTransition.await()
                }
                uiState = next
            },
            reportFailure = { _, _ -> }
        )
        val installJob = launch(start = CoroutineStart.UNDISPATCHED) {
            actions.install(NativeHarnessUiAction.InstallPlugin("official-tools"))
        }
        var cancelJob: Job? = null
        try {
            withTimeout(5_000) {
                transitionStarted.await()
                val requestId = uiState.extensions.pluginInstall.requestId
                assertTrue("transition must expose a request id", !requestId.isNullOrBlank())

                // Start undispatched so the cancellation intent is recorded before it
                // waits on the install transition's lock.
                cancelJob = launch(start = CoroutineStart.UNDISPATCHED) {
                    actions.cancel(requestId!!)
                }
                releaseTransition.complete(Unit)
                installJob.join()
                cancelJob?.join()

                assertEquals("cancelled", uiState.extensions.pluginInstall.phase)
                assertEquals(0, client.installCalls)
                assertTrue(client.calls.none {
                    it.namespace == "pluginManager" && it.method == "installBundle"
                })
            }
        } finally {
            releaseTransition.complete(Unit)
            if (!client.releaseInstall.isCompleted) client.releaseInstall.complete(Unit)
            installJob.cancelAndJoin()
            cancelJob?.cancelAndJoin()
        }
    }

    @Test
    fun pluginRowToggleRequiresLiveEntryId() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            waitForPluginManager(controller)
            controller.dispatch(NativeHarnessUiAction.SetPluginRowEnabled(null, enabled = true))
            repeat(10) { Thread.yield() }
            assertTrue(client.calls.none {
                it.namespace == "pluginManager" && it.method == "setPluginEnabled"
            })

            controller.dispatch(NativeHarnessUiAction.SetPluginEnabled("missing-entry", enabled = true))
            repeat(10) { Thread.yield() }
            assertTrue("unknown inventory ids must not cross the mutation boundary", client.calls.none {
                it.namespace == "pluginManager" && it.method == "setPluginEnabled"
                    && it.args["id"]?.toString()?.trim('"') == "missing-entry"
            })

            controller.dispatch(
                NativeHarnessUiAction.SetPluginRowEnabled("include:managed", enabled = false)
            )
            waitUntil {
                client.calls.any {
                    it.namespace == "pluginManager" && it.method == "setPluginEnabled"
                }
            }
            val toggle = client.calls.first { it.method == "setPluginEnabled" }
            assertEquals("include:managed", toggle.args["id"]?.toString()?.trim('"'))
            assertEquals("false", toggle.args["enabled"]?.toString())
        } finally {
            controller.close()
        }
    }

    @Test
    fun presetDefaultUsesOfficialSettingsArguments() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            controller.dispatch(NativeHarnessUiAction.SetAgentPresetDefault("standard"))
            waitUntil {
                client.calls.any { it.namespace == "settings" && it.method == "update" }
            }
            val update = client.calls.first { it.namespace == "settings" && it.method == "update" }
            assertEquals("agent-preset-registry", update.args["ns"]?.toString()?.trim('"'))
            assertEquals(
                "standard",
                update.args["patch"]?.jsonObject?.get("selectedDefault")?.toString()?.trim('"')
            )
        } finally {
            controller.close()
        }
    }

    @Test
    fun workspaceRenameUsesOfficialRequestEnvelope() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            controller.dispatch(NativeHarnessUiAction.RenameWorkspace("workspace-1", "Project files"))
            waitUntil {
                client.calls.any { it.namespace == "workspace" && it.method == "rename" }
            }
            val rename = client.calls.first { it.namespace == "workspace" && it.method == "rename" }
            assertEquals("workspace-1", rename.args["request"]?.jsonObject?.get("workspaceId")?.toString()?.trim('"'))
            assertEquals("Project files", rename.args["request"]?.jsonObject?.get("title")?.toString()?.trim('"'))
        } finally {
            controller.close()
        }
    }

    @Test
    fun cordisRunUsesOfficialPanelArguments() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            controller.dispatch(NativeHarnessUiAction.RunCordis("cordis-demo", "pkg-2"))
            waitUntil {
                client.calls.any { it.namespace == "dynamicCordisRunner" && it.method == "runHostHalf" }
            }
            val run = client.calls.first { it.namespace == "dynamicCordisRunner" && it.method == "runHostHalf" }
            assertEquals("session-1", run.args["agentId"]?.toString()?.trim('"'))
            assertEquals("cordis-demo", run.args["pluginId"]?.toString()?.trim('"'))
            assertEquals("pkg-2", run.args["packageId"]?.toString()?.trim('"'))
            assertEquals("run", run.args["mode"]?.toString()?.trim('"'))
            assertEquals("null", run.args["requestId"]?.toString())
        } finally {
            controller.close()
        }
    }

    @Test
    fun selectingAgentPresetUsesAgentIdWireName() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            controller.dispatch(NativeHarnessUiAction.SelectAgentPreset("session-1", "standard"))
            waitUntil {
                client.calls.any { it.namespace == "agentPresets" && it.method == "select" }
            }
            val select = client.calls.first { it.namespace == "agentPresets" && it.method == "select" }
            assertEquals("session-1", select.args["agentId"]?.toString()?.trim('"'))
            assertEquals("standard", select.args["agentPreset"]?.toString()?.trim('"'))
        } finally {
            controller.close()
        }
    }

    @Test
    fun sessionExportIsForwardedToAuthenticatedHost() = runBlocking {
        val client = RecordingHarnessClient()
        var forwarded: NativeHarnessUiAction? = null
        val controller = controller(client) { forwarded = it }
        try {
            controller.dispatch(NativeHarnessUiAction.ExportSessionLog("session-1"))
            waitUntil { forwarded is NativeHarnessUiAction.ExportSessionLog }
            assertEquals(
                "session-1",
                (forwarded as NativeHarnessUiAction.ExportSessionLog).sessionId
            )
        } finally {
            controller.close()
        }
    }

    @Test
    fun providerLoginActionsUseTheNativeAuthorizationBroker() = runBlocking {
        val client = RecordingHarnessClient()
        var loginProvider: String? = null
        var loginMethod: String? = null
        val controller = NativeHarnessController(
            parentScope = CoroutineScope(Dispatchers.Unconfined + Job()),
            clientProvider = { client },
            runtime = runtimeCallbacks(),
            providerAuth = NativeHarnessProviderAuthHooks(
                login = { provider, method ->
                    loginProvider = provider
                    loginMethod = method
                    HarnessRpcResult.Success(JsonNull)
                }
            )
        )
        try {
            controller.dispatch(NativeHarnessUiAction.StartProviderLogin("provider-1", "oauth"))
            waitUntil { loginProvider != null }
            assertEquals("provider-1", loginProvider)
            assertEquals("oauth", loginMethod)
        } finally {
            controller.close()
        }
    }

    @Test
    fun messageFeedbackUsesTheOfficialRequestEnvelope() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            waitUntil { controller.state.value.selectedSessionId == "session-1" }
            controller.dispatch(
                NativeHarnessUiAction.SubmitMessageFeedback(
                    messageId = "message-2",
                    rating = HarnessFeedbackRating.POSITIVE,
                    note = "Useful answer",
                    category = "task-result"
                )
            )
            waitUntil { client.calls.any { it.namespace == "messageFeedback" && it.method == "put" } }
            val put = client.calls.first { it.namespace == "messageFeedback" && it.method == "put" }
            val request = put.args["request"]?.jsonObject
            assertEquals("session-1", request?.get("sessionId")?.toString()?.trim('"'))
            assertEquals("message-2", request?.get("messageId")?.toString()?.trim('"'))
            assertEquals("positive", request?.get("rating")?.toString()?.trim('"'))
            assertEquals("Useful answer", request?.get("note")?.toString()?.trim('"'))
            assertEquals("task-result", request?.get("category")?.toString()?.trim('"'))
            assertEquals("null", request?.get("ifVersion")?.toString())
        } finally {
            controller.close()
        }
    }

    @Test
    fun stoppedRuntimeShowsPersistedSessionsWithoutStartingHarness() = runBlocking {
        var starts = 0
        val controller = NativeHarnessController(
            parentScope = CoroutineScope(Dispatchers.Unconfined + Job()),
            clientProvider = { null },
            runtime = NativeHarnessRuntimeCallbacks(
                current = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
                start = { starts += 1; HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
                stop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
                forceStop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) }
            ),
            workspace = NativeHarnessWorkspaceHooks(
                readOfflineSessions = {
                    listOf(NativeHarnessOfflineSession("saved-1", "Saved task", "/workspace/projects/demo"))
                },
                resolveSession = { _, _, _, _ ->
                    HarnessWorkspaceUiState(projectFolder = "demo", backendLabel = "Local")
                }
            )
        )
        try {
            waitUntil { controller.state.value.sessions.any { it.id == "saved-1" } }
            assertEquals("saved-1", controller.state.value.selectedSessionId)
            assertEquals("demo", controller.state.value.workspace.projectFolder)
            controller.dispatch(NativeHarnessUiAction.SelectSession("saved-1"))
            assertEquals(0, starts)
        } finally {
            controller.close()
        }
    }

    @Test
    fun continueReopensSelectedSessionAndControlStreams() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            waitUntil { client.followCalls > 0 && client.controlCalls > 0 }
            val previousFollow = client.followCalls
            val previousControl = client.controlCalls
            controller.dispatch(NativeHarnessUiAction.Continue)
            waitUntil { client.followCalls > previousFollow && client.controlCalls > previousControl }
        } finally {
            controller.close()
        }
    }

    @Test
    fun controllerPublishesStructuredBaselineAndLoadsBoundedDetail() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            client.followReady.await()
            client.followFrames.emit(buildJsonObject {
                put("type", "snapshot")
                putJsonArray("records") {
                    add(controllerEvent(30, "tool/call") {
                        put("callId", "call-controller")
                        put("name", "shell")
                        put("arguments", "{\"command\":\"pwd\"}")
                    })
                    (31L..35L).forEach { sequence ->
                        add(controllerEvent(sequence, "user/message") {
                            putJsonArray("content") {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", "intervening-$sequence")
                                })
                            }
                        })
                    }
                    add(controllerEvent(36, "tool/result") {
                        putJsonObject("message") {
                            putJsonObject("source") { put("callId", "call-controller") }
                            putJsonArray("content") {
                                add(buildJsonObject {
                                    put("type", "tool-result")
                                    put("toolCallId", "call-controller")
                                    putJsonArray("content") {
                                        add(buildJsonObject { put("type", "text"); put("text", "done") })
                                    }
                                })
                            }
                        }
                    })
                }
            })
            waitUntil {
                controller.state.value.structuredTranscript.any { it.id == "structured-tool-call-controller" }
            }
            val row = controller.state.value.structuredTranscript.first { it.id == "structured-tool-call-controller" }
            val tool = row.parts.single() as NativeHarnessStructuredTranscriptPart.Tool
            assertEquals(NativeHarnessStructuredToolStatus.COMPLETED, tool.status)
            assertEquals(listOf(30L, 36L), (row.detailRef as NativeHarnessTranscriptDetailRef.SessionEvents).sequences)

            client.pageResultsByThroughSeq = mapOf(
                30L to HarnessRpcResult.Success(buildJsonObject {
                    putJsonArray("records") {
                        add(controllerEvent(30, "tool/call") {
                            put("callId", "call-controller")
                            put("name", "shell")
                            put("arguments", "{\"command\":\"pwd\"}")
                        })
                    }
                }),
                36L to HarnessRpcResult.Success(buildJsonObject {
                    putJsonArray("records") {
                        add(controllerEvent(36, "tool/result") {
                            putJsonObject("message") {
                                putJsonObject("source") { put("callId", "call-controller") }
                                putJsonArray("content") {
                                    add(buildJsonObject {
                                        put("type", "tool-result")
                                        put("toolCallId", "call-controller")
                                        putJsonArray("content") {
                                            add(buildJsonObject { put("type", "text"); put("text", "done") })
                                        }
                                    })
                                }
                            }
                        })
                    }
                }),
            )
            controller.dispatch(NativeHarnessUiAction.LoadTranscriptDetail(row.id, 0))
            waitUntil { controller.state.value.structuredDetail.page != null }
            assertTrue(controller.state.value.structuredDetail.page!!.lines.any { it.text == "done" })
            val pageCalls = client.calls.filter { it.namespace == "session" && it.method == "page" }
            assertEquals(2, pageCalls.size)
            assertEquals(
                setOf(30L, 36L),
                pageCalls.map { it.args["request"]!!.jsonObject["throughSeq"]!!.toString().toLong() }.toSet(),
            )
            pageCalls.forEach { call ->
                val request = call.args["request"]!!.jsonObject
                val throughSeq = request["throughSeq"]!!.toString().toLong()
                assertEquals(1, request["maxMessages"]?.toString()?.toInt())
                assertEquals(throughSeq + 1L, request["beforeSeq"]?.toString()?.toLong())
            }
        } finally {
            controller.close()
        }
    }

    @Test
    fun commandHistoryFollowsSessionEventsAndLoadsOlderPages() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            client.followReady.await()
            client.followFrames.emit(buildJsonObject {
                put("type", "snapshot")
                put("cursor", 20)
                put("hasMore", true)
                putJsonArray("records") {
                    add(controllerEvent(18, "tool/call") {
                        put("time", 1_000)
                        put("callId", "command-current")
                        put("name", "shell")
                        put("arguments", "{\"command\":\"pwd\"}")
                    })
                    add(controllerEvent(19, "tool/result") {
                        put("time", 1_350)
                        putJsonObject("message") {
                            putJsonObject("source") { put("callId", "command-current") }
                            putJsonArray("content") {
                                add(buildJsonObject {
                                    put("type", "tool-result")
                                    put("toolCallId", "command-current")
                                    putJsonArray("content") {
                                        add(buildJsonObject { put("type", "text"); put("text", "/workspace") })
                                    }
                                })
                            }
                        }
                    })
                }
            })
            waitUntil { controller.state.value.commandHistory.hasSnapshot }
            val current = controller.state.value.commandHistory.runs.single()
            assertEquals("pwd", current.command)
            assertEquals("/workspace", current.output)
            assertEquals(HarnessCommandRunStatus.COMPLETED, current.status)
            assertEquals(350L, current.durationMs)

            client.pageResultsByThroughSeq = mapOf(20L to HarnessRpcResult.Success(buildJsonObject {
                put("hasMore", false)
                putJsonArray("records") {
                    add(controllerEvent(2, "tool/call") {
                        put("time", 500)
                        put("callId", "command-older")
                        put("name", "bash")
                        put("arguments", "{\"command\":\"echo older\"}")
                    })
                    add(controllerEvent(3, "tool/result") {
                        put("time", 550)
                        putJsonObject("message") {
                            putJsonObject("source") { put("callId", "command-older") }
                            putJsonArray("content") {
                                add(buildJsonObject {
                                    put("type", "tool-result")
                                    put("toolCallId", "command-older")
                                    putJsonArray("content") {
                                        add(buildJsonObject { put("type", "text"); put("text", "older") })
                                    }
                                })
                            }
                        }
                    })
                }
            }))
            controller.dispatch(NativeHarnessUiAction.LoadOlderCommandHistory)
            waitUntil { controller.state.value.commandHistory.runs.size == 2 }
            assertEquals(listOf("command-older", "command-current"),
                controller.state.value.commandHistory.runs.map { it.id })
            assertFalse(controller.state.value.commandHistory.canLoadOlder)

            client.followFrames.emit(buildJsonObject {
                put("type", "event")
                putJsonObject("event") {
                    put("seq", 21)
                    put("time", 1_500)
                    put("type", "tool/call")
                    putJsonObject("data") {
                        put("callId", "command-live")
                        put("name", "shell")
                        put("arguments", "{\"command\":\"echo live\"}")
                    }
                }
            })
            waitUntil { controller.state.value.commandHistory.runs.lastOrNull()?.id == "command-live" }
            assertEquals(HarnessCommandRunStatus.RUNNING, controller.state.value.commandHistory.runs.last().status)
        } finally {
            controller.close()
        }
    }

    @Test
    fun backgroundCommandShowsDetachedStatusWithoutFollowingOrConsumingJob() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            client.followReady.await()
            client.followFrames.emit(buildJsonObject {
                put("type", "snapshot")
                put("cursor", 20)
                putJsonArray("records") {
                    add(controllerEvent(18, "tool/call") {
                        put("time", 100)
                        put("callId", "background-command")
                        put("name", "bash")
                        put("arguments", "{\"command\":\"sleep 1\"}")
                    })
                    add(controllerEvent(19, "tool/result") {
                        put("time", 110)
                        putJsonObject("message") {
                            putJsonObject("source") { put("callId", "background-command") }
                            putJsonArray("content") {
                                add(buildJsonObject {
                                    put("type", "tool-result")
                                    put("toolCallId", "background-command")
                                    putJsonArray("content") {
                                        add(buildJsonObject {
                                            put("type", "text")
                                            put("text", "started background job job-1")
                                        })
                                    }
                                })
                            }
                        }
                    })
                }
            })
            waitUntil {
                controller.state.value.commandHistory.runs.singleOrNull()?.let { run ->
                    run.status == HarnessCommandRunStatus.BACKGROUND &&
                        run.jobId == "job-1" && run.output == "started background job job-1"
                } == true
            }
            assertFalse(client.streamCalls.any { it.namespace == "job" && it.method == "follow" })
            assertFalse(client.streamCalls.any { it.method == "job_output" })
            assertFalse(client.calls.any { it.method == "job_output" })
        } finally {
            controller.close()
        }
    }

    @Test
    fun controllerMergesLiveToolResultWithoutRetainingRawEvents() = runBlocking {
        val client = RecordingHarnessClient()
        val controller = controller(client)
        try {
            client.followReady.await()
            client.followFrames.emit(buildJsonObject {
                put("type", "event")
                put("event", controllerEvent(50, "tool/call") {
                    put("callId", "live-call")
                    put("name", "list")
                    put("arguments", "{}")
                })
            })
            waitUntil {
                controller.state.value.structuredTranscript.singleOrNull()
                    ?.parts?.filterIsInstance<NativeHarnessStructuredTranscriptPart.Tool>()
                    ?.singleOrNull()?.status == NativeHarnessStructuredToolStatus.RUNNING
            }
            client.followFrames.emit(buildJsonObject {
                put("type", "event")
                put("event", controllerEvent(51, "tool/result") {
                    putJsonObject("message") {
                        putJsonObject("source") { put("callId", "live-call") }
                        putJsonArray("content") {
                            add(buildJsonObject {
                                put("type", "tool-result")
                                put("toolCallId", "live-call")
                                putJsonArray("content") {
                                    add(buildJsonObject { put("type", "text"); put("text", "ok") })
                                }
                            })
                        }
                    }
                })
            })
            waitUntil {
                controller.state.value.structuredTranscript.singleOrNull()
                    ?.parts?.filterIsInstance<NativeHarnessStructuredTranscriptPart.Tool>()
                    ?.singleOrNull()?.status == NativeHarnessStructuredToolStatus.COMPLETED
            }
            assertEquals(
                listOf(50L, 51L),
                (controller.state.value.structuredTranscript.single().detailRef
                    as NativeHarnessTranscriptDetailRef.SessionEvents).sequences,
            )
        } finally {
            controller.close()
        }
    }

    @Test
    fun detailReplyIsDiscardedAfterSessionSelectionChanges() = runBlocking {
        val client = RecordingHarnessClient().also {
            it.sessionItems = listOf("session-1", "session-2")
            it.pageGate = CompletableDeferred()
        }
        val controller = controller(client)
        try {
            client.followReady.await()
            client.followFrames.emit(buildJsonObject {
                put("type", "snapshot")
                putJsonArray("records") {
                    add(controllerEvent(40, "tool/call") {
                        put("callId", "guard-call")
                        put("name", "shell")
                        put("arguments", "{}")
                    })
                }
            })
            waitUntil { controller.state.value.structuredTranscript.isNotEmpty() }
            val itemId = controller.state.value.structuredTranscript.single().id
            controller.dispatch(NativeHarnessUiAction.LoadTranscriptDetail(itemId, 0))
            waitUntil { client.calls.any { it.namespace == "session" && it.method == "page" } }
            controller.dispatch(NativeHarnessUiAction.SelectSession("session-2"))
            waitUntil { controller.state.value.selectedSessionId == "session-2" }
            client.pageGate!!.complete(Unit)
            Thread.sleep(20)
            assertTrue(controller.state.value.structuredTranscript.isEmpty())
            assertNull(controller.state.value.structuredDetail.itemId)
            assertNull(controller.state.value.structuredDetail.page)
        } finally {
            client.pageGate?.complete(Unit)
            controller.close()
        }
    }

    @Test
    fun managedPreparationDoesNotCommitAfterTheSelectedSessionIsReplaced() = runBlocking {
        val client = RecordingHarnessClient().apply {
            sessionItems = listOf("session-1", "session-2")
            modelCatalogResult = HarnessRpcResult.Success(buildJsonObject { putJsonArray("groups") {} })
        }
        val localCatalog = Json.parseToJsonElement(
            """{"data":[
                {"id":"llama:8","owned_by":"adt-llama-server","name":"old.gguf"},
                {"id":"llama:7","owned_by":"adt-llama-server","name":"new.gguf"}
            ]}"""
        ).jsonObject
        val prepareStarted = CompletableDeferred<Unit>()
        val releasePrepare = CompletableDeferred<Unit>()
        val controller = controller(
            client,
            localModelCatalog = { localCatalog },
            prepareLocalModel = {
                prepareStarted.complete(Unit)
                releasePrepare.await()
                Json.parseToJsonElement(
                    """{"id":"llama:7","owned_by":"adt-llama-server","status":"running","available":true,"context_length":32768}"""
                ).jsonObject
            },
        )
        try {
            waitUntil {
                controller.state.value.selectedSessionId == "session-1" &&
                    controller.state.value.provider.selectedModel == "llama:8"
            }
            controller.dispatch(NativeHarnessUiAction.SelectModel("llama:7"))
            prepareStarted.await()

            client.sessionItems = listOf("session-2")
            controller.refreshAfterWebView()
            assertEquals("session-2", controller.state.value.selectedSessionId)

            releasePrepare.complete(Unit)
            waitUntil { !controller.state.value.provider.isPreparingModel }
            assertEquals("llama:8", controller.state.value.provider.selectedModel)
            assertTrue(client.calls.none { call ->
                call.namespace == "session" && call.method == "selectModel" &&
                    call.args["request"]?.jsonObject?.get("model")?.jsonPrimitive?.content == "llama:7"
            })
        } finally {
            releasePrepare.complete(Unit)
            controller.close()
        }
    }

    private fun controller(
        client: RecordingHarnessClient,
        localModelCatalog: suspend () -> JsonObject? = { null },
        prepareLocalModel: suspend (String) -> JsonObject? = { null },
        externalAction: suspend (NativeHarnessUiAction) -> Unit = {},
    ): NativeHarnessController = NativeHarnessController(
        parentScope = CoroutineScope(Dispatchers.Unconfined + Job()),
        clientProvider = { client },
        runtime = NativeHarnessRuntimeCallbacks(
            current = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
            start = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
            stop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
            forceStop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) }
        ),
        localModelCatalog = localModelCatalog,
        prepareLocalModel = prepareLocalModel,
        handleExternalAction = externalAction
    )

    private fun runtimeCallbacks(): NativeHarnessRuntimeCallbacks = NativeHarnessRuntimeCallbacks(
        current = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
        start = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
        stop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
        forceStop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) }
    )

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 2_000_000_000L
        while (System.nanoTime() < deadline) {
            if (condition()) return
            Thread.sleep(1)
        }
        assertTrue("Harness action was not sent", condition())
    }

    private fun waitForPluginManager(controller: NativeHarnessController) {
        controller.dispatch(NativeHarnessUiAction.LoadManagement(HarnessManagementArea.EXTENSIONS))
        waitUntil { controller.state.value.extensions.pluginManagementAvailable == true }
    }

    private fun controllerEvent(
        sequence: Long,
        type: String,
        data: JsonObjectBuilder.() -> Unit,
    ): JsonObject = buildJsonObject {
        put("seq", sequence)
        put("type", type)
        if (type in setOf("assistant/message", "user/message", "tool/result")) {
            put("surfaceOp", "append")
        }
        put("data", buildJsonObject(data))
    }

    private class RecordingHarnessClient : HarnessClient {
        data class Call(val namespace: String, val method: String, val args: JsonObject)
        data class RouteCall(val path: String, val body: JsonObject?)
        data class StreamCall(val namespace: String, val method: String, val args: JsonObject)

        val calls = CopyOnWriteArrayList<Call>()
        val routeCalls = CopyOnWriteArrayList<RouteCall>()
        val streamCalls = CopyOnWriteArrayList<StreamCall>()
        val followFrames = MutableSharedFlow<JsonElement>(extraBufferCapacity = 16)
        val followReady = CompletableDeferred<Unit>()
        val activeWorkspaceFollows = AtomicInteger()
        var sessionItems: List<String> = listOf("session-1")
        var serveReferenceCatalogs = false
        var failReferenceCatalogs = false
        var pageResult: HarnessRpcResult = HarnessRpcResult.Success(buildJsonObject {
            putJsonArray("records") {}
        })
        var pageResultsByThroughSeq: Map<Long, HarnessRpcResult> = emptyMap()
        var pageGate: CompletableDeferred<Unit>? = null
        @Volatile var followCalls = 0
        @Volatile var controlCalls = 0
        var customProviderSettings = false
        /** When set, `settings/describe` also reports this user-owned route (with [existingCustomRouteKey] as its apiKeyEnv). */
        var existingCustomRoute: String? = null
        var existingCustomRouteKey: String? = null
        var modelCatalogResult: HarnessRpcResult = HarnessRpcResult.Success(JsonNull)
        var settingsMutateResult: HarnessRpcResult = HarnessRpcResult.Success(JsonNull)
        var credentialsSetResult: HarnessRpcResult = HarnessRpcResult.Success(JsonNull)
        var credentialsUnsetResult: HarnessRpcResult = HarnessRpcResult.Success(JsonNull)
        var providerRouteResult: HarnessRpcResult = HarnessRpcResult.Success(
            buildJsonObject { put("saved", true) }
        )
        val installRequest = CompletableDeferred<String>()
        val releaseInstall = CompletableDeferred<Unit>()
        var deferInspect = false
        var inspectBundle: Boolean? = true
        var inspectKind = "registry"
        val inspectStarted = CompletableDeferred<Unit>()
        val releaseInspect = CompletableDeferred<Unit>()
        var installCalls = 0
        var inspectCalls = 0
        var installResult: HarnessRpcResult = HarnessRpcResult.Success(JsonNull)
        override val state = MutableStateFlow(HarnessConnectionState.READY)

        override suspend fun call(
            namespace: String,
            method: String,
            args: JsonObject,
            policy: HarnessCallPolicy,
            requestId: String
        ): HarnessRpcResult {
            calls += Call(namespace, method, args)
            return when (namespace to method) {
                "skills" to "list", "commands" to "list" -> when {
                    failReferenceCatalogs -> HarnessRpcResult.Failure(HarnessRpcError("CATALOG_UNAVAILABLE", "Unavailable"))
                    !serveReferenceCatalogs -> HarnessRpcResult.Success(JsonNull)
                    namespace == "skills" -> HarnessRpcResult.Success(buildJsonObject {
                        putJsonArray("skills") { add(buildJsonObject { put("name", "old-skill") }) }
                    })
                    else -> HarnessRpcResult.Success(kotlinx.serialization.json.buildJsonArray {
                        add(buildJsonObject { put("name", "old-command") })
                    })
                }
                "session" to "list" -> HarnessRpcResult.Success(buildJsonObject {
                    putJsonArray("items") {
                        sessionItems.forEach { sessionId ->
                            add(buildJsonObject {
                                put("sessionId", sessionId)
                                put("cwd", "/workspace/projects/demo")
                            })
                        }
                    }
                })
                "session" to "page" -> {
                    pageGate?.await()
                    val throughSeq = args["request"]?.jsonObject
                        ?.get("throughSeq")?.toString()?.toLongOrNull()
                    throughSeq?.let { pageResultsByThroughSeq[it] } ?: pageResult
                }
                "session" to "modelCatalog" -> modelCatalogResult
                "session" to "selectModel" -> HarnessRpcResult.Success(JsonNull)
                "settings" to "describe" -> HarnessRpcResult.Success(buildJsonObject {
                    put("writable", true)
                    put("hasDocument", true)
                    putJsonArray("namespaces") {
                        if (customProviderSettings || existingCustomRoute != null) {
                            val routeProfile = buildJsonObject {
                                put("api", "openai-completions")
                                put("baseURL", "http://127.0.0.1:9/v1")
                                existingCustomRouteKey?.let { put("apiKeyEnv", it) }
                            }
                            fun providers() = buildJsonObject {
                                existingCustomRoute?.let {
                                    putJsonObject("providers") { put(it, routeProfile) }
                                }
                            }
                            add(buildJsonObject {
                                put("ns", "llm-pi-ai")
                                put("revision", 3)
                                putJsonObject("schema") {}
                                put("value", providers())
                                put("user", providers())
                            })
                        }
                    }
                })
            "settings" to "mutate" -> settingsMutateResult
            "credentials" to "set" -> credentialsSetResult
            "credentials" to "unset" -> credentialsUnsetResult
            "adt" to "providerCreate",
            "adt" to "providerUpdate",
            "adt" to "providerDelete" -> {
                routeCalls += RouteCall(
                    "/api/adt/$method",
                    buildJsonObject { put("args", args) },
                )
                providerRouteResult
            }
            "pluginInventory" to "list" -> HarnessRpcResult.Success(buildJsonObject {
                    put("managementAvailable", true)
                    putJsonArray("entries") {
                        add(buildJsonObject {
                            put("entryId", "include:managed")
                            put("moduleName", "managed")
                            put("enabled", true)
                        })
                    }
                })
                "pluginManager" to "inspect" -> {
                    inspectCalls += 1
                    inspectStarted.complete(Unit)
                    if (deferInspect) releaseInspect.await()
                    HarnessRpcResult.Success(buildJsonObject {
                        put("status", "accepted")
                        put("kind", inspectKind)
                        put("name", "@adt/official-tools")
                        put("version", "0.0.1")
                        put("bundle", inspectBundle)
                    })
                }
                "pluginManager" to "installBundle" -> {
                    installCalls += 1
                    val id = args["options"]?.jsonObject?.get("requestId")?.toString()?.trim('"')
                        ?: error("controller did not send an install request id")
                    installRequest.complete(id)
                    releaseInstall.await()
                    installResult
                }
                "pluginManager" to "cancelInstall" -> HarnessRpcResult.Success(buildJsonObject {
                    put("status", "cancelled")
                })
                else -> HarnessRpcResult.Success(JsonNull)
            }
        }

        override fun stream(
            namespace: String,
            method: String,
            args: JsonObject,
            policy: HarnessStreamPolicy
        ): Flow<JsonElement> {
            streamCalls += StreamCall(namespace, method, args)
            if (namespace == "session" && method == "follow") followCalls++
            if (namespace == "session" && method == "control") controlCalls++
            if (namespace == "session" && method == "follow") {
                return flow {
                    emitAll(followFrames.onSubscription { followReady.complete(Unit) })
                }
            }
            if (namespace == "workspace" && method == "follow") {
                return flow {
                    activeWorkspaceFollows.incrementAndGet()
                    try {
                        emitAll(followFrames)
                    } finally {
                        activeWorkspaceFollows.decrementAndGet()
                    }
                }
            }
            return emptyFlow()
        }

        fun workspaceFollowCalls(): Int = streamCalls.count {
            it.namespace == "workspace" && it.method == "follow"
        }

        override suspend fun fetchJson(
            path: String,
            query: Map<String, String>,
            body: JsonObject?,
            requestId: String,
        ): HarnessRpcResult {
            routeCalls += RouteCall(path, body)
            return providerRouteResult
        }

        override suspend fun authenticate(launchUrl: String): HarnessAuthResult =
            HarnessAuthResult.Success("http://127.0.0.1")

        override fun adoptAuthenticatedEndpoint(origin: String, cookieHeader: String): HarnessAuthResult =
            HarnessAuthResult.Success(origin)

        override fun close() = Unit
    }
}
