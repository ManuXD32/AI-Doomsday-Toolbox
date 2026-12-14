package com.example.llamadroid.harness

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

class HarnessProjectImportTest {
    private lateinit var root: Path
    private lateinit var projects: Path
    private val registered = mutableListOf<String>()
    private val unregistered = mutableListOf<String>()
    private val titles = mutableListOf<String>()
    private var gitArgs: List<String>? = null
    private var gitBehavior: (Path) -> Unit = { it.resolve("content").also(Files::createDirectories).resolve("README.md").toFile().writeText("hi") }

    @Before fun setUp() {
        root = Files.createTempDirectory("import-test")
        projects = Files.createDirectories(root.resolve("projects"))
    }

    @After fun tearDown() { HarnessProjectImportCopier.deleteQuietly(root) }

    private fun engine(limits: HarnessProjectImportLimits = HarnessProjectImportLimits(), failMove: Boolean = false) = HarnessProjectImportEngine(
        projectsRoot = projects,
        existingTitles = { titles },
        register = { title ->
            titles += title
            val id = "id-${registered.size}"
            registered += title
            val dir = Files.createDirectories(projects.resolve("p-$id"))
            HarnessProjectImportRegistration(id, if (failMove) dir.resolve("blocked").also { Files.createDirectories(it.resolve("x")) } else dir)
        },
        unregister = { unregistered += it },
        gitRunner = { stage, args -> gitArgs = args; gitBehavior(projects.resolve(HARNESS_IMPORT_STAGING).resolve(stage)) },
        limits = limits,
    )

    private fun zip(vararg entries: Pair<String, ByteArray?>, symlink: String? = null): File {
        val file = File(root.toFile(), "t${System.nanoTime()}.zip")
        ZipArchiveOutputStream(file).use { out ->
            entries.forEach { (name, data) ->
                val entry = ZipArchiveEntry(name)
                out.putArchiveEntry(entry)
                if (data != null) out.write(data)
                out.closeArchiveEntry()
            }
            symlink?.let {
                val entry = ZipArchiveEntry(it).apply { unixMode = 0b1010_000_111_111_111 }
                out.putArchiveEntry(entry); out.write("target".toByteArray()); out.closeArchiveEntry()
            }
        }
        return file
    }

    private fun extract(file: File, limits: HarnessProjectImportLimits = HarnessProjectImportLimits()): Path {
        val dest = root.resolve("out-${System.nanoTime()}")
        runBlocking { HarnessProjectImportCopier.extractZip(file, dest, HarnessProjectImportBudget(limits)) }
        return dest
    }

    private fun assertCode(code: String, block: () -> Unit) {
        try { block(); fail("expected $code") } catch (e: HarnessProjectImportException) { assertEquals(code, e.code) }
    }

    @Test fun zipTraversalAbsoluteAndBackslashRejected() {
        assertCode("IMPORT_PATH_UNSAFE") { extract(zip("../evil.txt" to "x".toByteArray())) }
        assertCode("IMPORT_PATH_UNSAFE") { extract(zip("a/../../evil.txt" to "x".toByteArray())) }
        assertCode("IMPORT_PATH_UNSAFE") { extract(zip("/etc/passwd" to "x".toByteArray())) }
        assertCode("IMPORT_PATH_UNSAFE") { extract(zip("C:/x.txt" to "x".toByteArray())) }
        assertCode("IMPORT_PATH_UNSAFE") { extract(zip("a\\..\\b.txt" to "x".toByteArray())) }
    }

    @Test fun zipSymlinkRejected() {
        assertCode("IMPORT_SYMLINK_FORBIDDEN") { extract(zip("ok.txt" to "x".toByteArray(), symlink = "link")) }
    }

    @Test fun zipExtractsNormalEntries() {
        val out = extract(zip("src/" to null, "src/a.txt" to "hello".toByteArray()))
        assertEquals("hello", out.resolve("src/a.txt").toFile().readText())
    }

    @Test fun zipLimitsEnforcedOnEntriesBytesAndFile() {
        val many = zip(*(1..5).map { "f$it.txt" to "x".toByteArray() }.toTypedArray())
        assertCode("IMPORT_TOO_MANY_ENTRIES") { extract(many, HarnessProjectImportLimits(maxEntries = 3)) }
        val big = zip("a.bin" to ByteArray(2048), "b.bin" to ByteArray(2048))
        assertCode("IMPORT_TOO_LARGE") { extract(big, HarnessProjectImportLimits(maxTotalBytes = 3000)) }
        assertCode("IMPORT_FILE_TOO_LARGE") { extract(big, HarnessProjectImportLimits(maxFileBytes = 1000)) }
        assertCode("IMPORT_TOO_DEEP") { extract(zip("a/b/c/d/e.txt" to "x".toByteArray()), HarnessProjectImportLimits(maxDepth = 3)) }
    }

    @Test fun zipDuplicateFileRejected() {
        assertCode("IMPORT_DUPLICATE_ENTRY") { extract(zip("a.txt" to "1".toByteArray(), "a.txt" to "2".toByteArray())) }
    }

    @Test fun flattenSingleRootPromotesOnlyDirectory() {
        val nested = extract(zip("proj/a.txt" to "x".toByteArray()))
        assertEquals("proj", HarnessProjectImportCopier.flattenSingleRoot(nested).fileName.toString())
        val flat = extract(zip("a.txt" to "x".toByteArray(), "b.txt" to "y".toByteArray()))
        assertEquals(flat, HarnessProjectImportCopier.flattenSingleRoot(flat))
    }

    @Test fun folderCopyRejectsSymlinkAndUnsafeNames() {
        val src = Files.createDirectories(root.resolve("src"))
        src.resolve("a.txt").toFile().writeText("a")
        Files.createSymbolicLink(src.resolve("link"), src.resolve("a.txt"))
        assertCode("IMPORT_SYMLINK_FORBIDDEN") {
            runBlocking { HarnessProjectImportCopier.copyTree(HarnessFileImportNode(src.toFile()), root.resolve("d1"), HarnessProjectImportBudget()) }
        }
        val bad = object : HarnessProjectImportNode {
            override val name = "root"; override val isDirectory = true; override val length = 0L
            override fun children() = listOf(object : HarnessProjectImportNode {
                override val name = ".."; override val isDirectory = false; override val length = 1L
                override fun children() = emptyList<HarnessProjectImportNode>()
                override fun open(): InputStream = ByteArrayInputStream(byteArrayOf(1))
            })
            override fun open(): InputStream = ByteArrayInputStream(ByteArray(0))
        }
        assertCode("IMPORT_PATH_UNSAFE") {
            runBlocking { HarnessProjectImportCopier.copyTree(bad, root.resolve("d2"), HarnessProjectImportBudget()) }
        }
    }

    @Test fun folderImportPublishesAndCleansStaging() = runBlocking {
        val src = Files.createDirectories(root.resolve("src2"))
        src.resolve("a.txt").toFile().writeText("a")
        val id = engine().importFolder("Demo", HarnessFileImportNode(src.toFile())) {}
        assertEquals("id-0", id)
        assertEquals("a", projects.resolve("p-id-0/a.txt").toFile().readText())
        assertFalse(Files.exists(projects.resolve(HARNESS_IMPORT_STAGING)))
        assertTrue(unregistered.isEmpty())
    }

    @Test fun nameCollisionGetsSuffixAndNeverOverwrites() = runBlocking {
        val src = Files.createDirectories(root.resolve("src3"))
        src.resolve("a.txt").toFile().writeText("a")
        titles += "Demo"
        engine().importFolder("Demo", HarnessFileImportNode(src.toFile())) {}
        assertEquals("Demo (2)", registered.single())
        assertEquals(HarnessProjectImportRules.uniqueTitle("x", listOf("X", "x (2)")), "x (3)")
    }

    @Test fun failedPublishUnregistersAndRemovesEverything() {
        val src = Files.createDirectories(root.resolve("src4"))
        src.resolve("a.txt").toFile().writeText("a")
        assertCode("IMPORT_TARGET_EXISTS") {
            runBlocking { engine(failMove = true).importFolder("Demo", HarnessFileImportNode(src.toFile())) {} }
        }
        assertEquals(listOf("id-0"), unregistered)
        assertFalse(Files.exists(projects.resolve(HARNESS_IMPORT_STAGING)))
        // A root found non-empty is never deleted by the failure path.
        assertTrue(Files.exists(projects.resolve("p-id-0/blocked/x")))
    }

    @Test fun staleStagingRemovedButOwnedByNobodyOnly() = runBlocking {
        val stale = Files.createDirectories(projects.resolve(HARNESS_IMPORT_STAGING).resolve("dead-uuid/content"))
        stale.resolve("junk").toFile().writeText("x")
        val src = Files.createDirectories(root.resolve("src6"))
        src.resolve("a.txt").toFile().writeText("a")
        engine().importFolder("D", HarnessFileImportNode(src.toFile())) {}
        assertFalse(Files.exists(projects.resolve(HARNESS_IMPORT_STAGING)))
        assertEquals(1, registered.size)
    }

    @Test fun cancelWhileGitRunsCleansUpAndRegistersNothing() {
        val started = java.util.concurrent.CountDownLatch(1)
        val engine = HarnessProjectImportEngine(projects, { titles },
            { error("not registered") }, { }, { stage, _ ->
                Files.createDirectories(projects.resolve(HARNESS_IMPORT_STAGING).resolve(stage).resolve("content"))
                started.countDown()
                kotlinx.coroutines.awaitCancellation()
            })
        runBlocking {
            val job = launch(kotlinx.coroutines.Dispatchers.IO) { engine.importGit("https://example.com/a/b", "") {} }
            assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS))
            job.cancel(); job.join()
            assertTrue(job.isCancelled)
        }
        assertFalse(Files.exists(projects.resolve(HARNESS_IMPORT_STAGING)))
    }

    @Test fun failedFillAndLimitLeaveNothingRegistered() {
        val src = Files.createDirectories(root.resolve("src5"))
        src.resolve("a.txt").toFile().writeText("abcdef")
        assertCode("IMPORT_TOO_LARGE") {
            runBlocking { engine(HarnessProjectImportLimits(maxTotalBytes = 2)).importFolder("D", HarnessFileImportNode(src.toFile())) {} }
        }
        assertTrue(registered.isEmpty())
        assertFalse(Files.exists(projects.resolve(HARNESS_IMPORT_STAGING)))
    }

    @Test fun cancelDuringCopyCleansStagingAndRegistersNothing() {
        lateinit var job: Job
        val node = object : HarnessProjectImportNode {
            override val name = "r"; override val isDirectory = true; override val length = 0L
            override fun children() = listOf(object : HarnessProjectImportNode {
                override val name = "big.bin"; override val isDirectory = false; override val length = 100_000L
                override fun children() = emptyList<HarnessProjectImportNode>()
                override fun open() = object : InputStream() {
                    override fun read(): Int = 1
                    override fun read(b: ByteArray, off: Int, len: Int): Int { job.cancel(); return len }
                }
            })
            override fun open(): InputStream = ByteArrayInputStream(ByteArray(0))
        }
        runBlocking {
            job = launch { engine().importFolder("D", node) {} }
            job.join()
            assertTrue(job.isCancelled)
        }
        assertTrue(registered.isEmpty())
        assertFalse(Files.exists(projects.resolve(HARNESS_IMPORT_STAGING)))
    }

    @Test fun cloneImportUsesArgumentListAndPublishes() = runBlocking {
        engine().importGit("https://example.com/org/repo.git", "main") {}
        val args = gitArgs!!
        assertEquals("/usr/bin/git", args.first())
        assertTrue(args.indexOf("--") > args.indexOf("clone"))
        assertEquals("https://example.com/org/repo.git", args[args.indexOf("--") + 1])
        assertEquals("main", args[args.indexOf("--branch") + 1])
        assertTrue("--no-recurse-submodules" in args && "--template=" in args && "core.hooksPath=/dev/null" in args)
        assertEquals("repo", registered.single())
        assertEquals("hi", projects.resolve("p-id-0/README.md").toFile().readText())
    }

    @Test fun cloneFailureCleansUp() {
        gitBehavior = { stage ->
            Files.createDirectories(stage.resolve("content")).resolve("partial").toFile().writeText("x")
            throw HarnessProjectImportException("IMPORT_GIT_NETWORK")
        }
        assertCode("IMPORT_GIT_NETWORK") { runBlocking { engine().importGit("https://example.com/a/b", "") {} } }
        assertTrue(registered.isEmpty())
        assertFalse(Files.exists(projects.resolve(HARNESS_IMPORT_STAGING)))
    }

    @Test fun cloneCancelCleansUp() {
        lateinit var job: Job
        gitBehavior = { stage ->
            Files.createDirectories(stage.resolve("content")).resolve("partial").toFile().writeText("x")
            job.cancel(); throw CancellationException("git")
        }
        runBlocking {
            job = launch { engine().importGit("https://example.com/a/b", "") {} }
            job.join()
        }
        assertTrue(registered.isEmpty())
        assertFalse(Files.exists(projects.resolve(HARNESS_IMPORT_STAGING)))
    }

    @Test fun gitUrlValidation() {
        assertEquals("https://github.com/a/b.git", HarnessProjectImportRules.validateGitUrl(" https://github.com/a/b.git "))
        assertCode("IMPORT_URL_SCHEME") { HarnessProjectImportRules.validateGitUrl("http://example.com/a") }
        assertCode("IMPORT_URL_SCHEME") { HarnessProjectImportRules.validateGitUrl("ssh://git@example.com/a") }
        assertCode("IMPORT_URL_SCHEME") { HarnessProjectImportRules.validateGitUrl("file:///etc") }
        assertCode("IMPORT_URL_CREDENTIALS") { HarnessProjectImportRules.validateGitUrl("https://user:tok@example.com/a") }
        assertCode("IMPORT_URL_CREDENTIALS") { HarnessProjectImportRules.validateGitUrl("https://tok@example.com/a") }
        assertCode("IMPORT_URL_INVALID") { HarnessProjectImportRules.validateGitUrl("--upload-pack=x") }
        assertCode("IMPORT_URL_INVALID") { HarnessProjectImportRules.validateGitUrl("https://exa mple.com/a") }
        assertCode("IMPORT_URL_INVALID") { HarnessProjectImportRules.validateGitUrl("") }
        assertCode("IMPORT_URL_INVALID") { HarnessProjectImportRules.validateGitUrl("https://example.com/a#frag") }
    }

    @Test fun gitBranchValidation() {
        assertEquals(null, HarnessProjectImportRules.validateBranch("  "))
        assertEquals("feature/x-1.2", HarnessProjectImportRules.validateBranch("feature/x-1.2"))
        listOf("-x", "--upload-pack=y", "a..b", "a b", "a;b", "a/", "x.lock", "a@{1}", "a\$(x)").forEach {
            assertCode("IMPORT_BRANCH_INVALID") { HarnessProjectImportRules.validateBranch(it) }
        }
    }

    @Test fun cloneArgumentsKeepUrlAfterDoubleDashAndBranchBefore() {
        val args = HarnessProjectImportRules.gitCloneArguments("https://example.com/a/b", "dev", "/workspace/projects/s/content")
        val dash = args.indexOf("--")
        assertEquals(listOf("--", "https://example.com/a/b", "/workspace/projects/s/content"), args.subList(dash, args.size))
        assertTrue(args.indexOf("--branch") < dash)
        assertTrue(args.none { it.contains(' ') && it.startsWith("/usr") })
    }

    @Test fun gitFailureClassificationNeverEchoesOutput() {
        assertEquals("IMPORT_GIT_AUTH", classifyGitFailure("fatal: could not read Username for 'https://x': terminal prompts disabled"))
        assertEquals("IMPORT_GIT_BRANCH", classifyGitFailure("warning: Remote branch nope not found in upstream origin"))
        assertEquals("IMPORT_GIT_NETWORK", classifyGitFailure("fatal: unable to access 'https://x': Could not resolve host"))
        assertEquals("IMPORT_GIT_FAILED", classifyGitFailure("weird"))
    }

    @Test fun deriveTitleStripsExtensions() {
        assertEquals("repo", HarnessProjectImportRules.deriveTitle("https://github.com/a/repo.git"))
        assertEquals("my app", HarnessProjectImportRules.deriveTitle("my app.zip"))
        assertEquals("Imported project", HarnessProjectImportRules.deriveTitle(""))
    }
}
