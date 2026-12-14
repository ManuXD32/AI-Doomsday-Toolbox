package com.example.llamadroid.sd.dgl

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Golden tests for every DGL script variant.
 *
 * Regenerate after an intentional template change with `SD_DGL_REGENERATE=1` in the test environment; the
 * run rewrites `app/src/test/resources/sd/dgl/golden/` and `.tmp/sd-dgl-goldens/` (inputs of the host
 * `sd-cli -M dgl --check` run) and still fails once so the diff is reviewed.
 */
class SdDglScriptBuilderTest {
    private val goldenDir = File("src/test/resources/sd/dgl/golden")
    private val hostCheckDir = File("../.tmp/sd-dgl-goldens")

    @Test
    fun `every script variant matches its golden file`() {
        val scripts = SdDglFixtures.scripts()
        if (System.getenv("SD_DGL_REGENERATE") == "1") {
            listOf(goldenDir, hostCheckDir).forEach { dir ->
                dir.mkdirs()
                scripts.forEach { (name, script) -> File(dir, "$name.dgl").writeText(script, Charsets.UTF_8) }
            }
            throw AssertionError("Regenerated ${scripts.size} DGL goldens; review the diff and rerun without SD_DGL_REGENERATE")
        }
        scripts.forEach { (name, script) ->
            val stream = javaClass.getResourceAsStream("/sd/dgl/golden/$name.dgl")
            assertNotNull("missing golden $name.dgl (run with SD_DGL_REGENERATE=1)", stream)
            val expected = stream!!.use { it.readBytes().toString(Charsets.UTF_8) }.replace("\r\n", "\n")
            assertEquals("golden $name", expected, script)
        }
        val stale = goldenDir.listFiles { f -> f.extension == "dgl" }.orEmpty()
            .map { it.nameWithoutExtension }.filterNot { it in scripts.keys }
        assertTrue("stale goldens: $stale", stale.isEmpty())
    }

    @Test
    fun `every script has one entry point balanced braces and no unresolved values`() {
        SdDglFixtures.scripts().forEach { (name, script) ->
            assertTrue(name, script.startsWith("# version: 0.0.0\n"))
            assertEquals("$name: fn main count", 1, Regex("(?m)^fn main\\(\\) \\{$").findAll(script).count())
            assertEquals("$name: braces", 0, braceBalanceOutsideStrings(script))
            assertFalse("$name: leaked Kotlin null", script.contains("null"))
            assertFalse("$name: NaN/Infinity", script.contains("NaN") || script.contains("Infinity"))
            assertFalse("$name: unresolved template", script.contains("\${"))
            assertFalse("$name: comma decimal", Regex("\\d,\\d+\\)").containsMatchIn(script.replace(Regex("\"(\\\\.|[^\"\\\\])*\""), "\"\"")))
            val names = Regex("(?m)^    ([a-z][a-z0-9_]*) = ", RegexOption.MULTILINE).findAll(script.substringAfter("var {\n").substringBefore("\n}\n"))
                .map { it.groupValues[1] }.toList()
            assertEquals("$name: duplicate var", names.size, names.toSet().size)
        }
    }

    @Test
    fun `string literals escape quotes backslashes newlines control characters and keep unicode`() {
        assertEquals("\"a\\\"b\"", dglString("a\"b"))
        assertEquals("\"c:\\\\dir\\\\f\"", dglString("c:\\dir\\f"))
        assertEquals("\"l1\\nl2\\r\\t\"", dglString("l1\nl2\r\t"))
        assertEquals("\"\\u0001\"", dglString("\u0001"))
        assertEquals("\"\\u2028\"", dglString("\u2028"))
        assertEquals("\"caf\u00e9 \u4e2d\u6587 \ud83d\ude00\"", dglString("caf\u00e9 \u4e2d\u6587 \ud83d\ude00"))
        // The literal is valid JSON and round-trips to the original text.
        listOf(SdDglFixtures.NASTY_PROMPT, "\"\"\"", "\\\\\\", "{ } [ ] # // var", "").forEach { text ->
            assertEquals(text, JSONObject("{\"v\":${dglString(text)}}").getString("v"))
        }
    }

    @Test
    fun `hostile prompts cannot add variables functions or statements`() {
        val script = SdDglFixtures.scripts().getValue("escaping_nasty_prompt_and_paths")
        assertEquals(1, Regex("(?m)^fn main\\(\\)").findAll(script).count())
        assertEquals(1, Regex("(?m)^var \\{").findAll(script).count())
        val promptLine = script.lines().single { it.startsWith("    prompt = ") }
        assertFalse(promptLine.contains('\n'))
        val prompt = JSONObject("{\"v\":${promptLine.removePrefix("    prompt = ")}}").getString("v")
        assertEquals(SdDglFixtures.NASTY_PROMPT, prompt)
        val evil = "x\"\n}\nfn main() { }\nvar { y = 1 "
        val injected = SdDglScriptBuilder.slgImage(
            SdDglSlgImageRequest(
                SdDglImageBase(
                    files = SdDglCheckpointFiles(weights = evil),
                    prompt = evil,
                    negativePrompt = evil,
                    width = 512,
                    height = 512,
                    sampling = SdDglSampling(1, 5, 7.0, "euler", "karras"),
                    outputPath = evil
                ),
                SdDglSlg(1.0, listOf(1))
            )
        )
        assertEquals(1, Regex("(?m)^fn main\\(\\)").findAll(injected).count())
        assertEquals(0, braceBalanceOutsideStrings(injected))
    }

    @Test
    fun `numbers are locale independent and never use exponent notation`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("7.5", dglNumber(7.5))
            assertEquals("7.0", dglNumber(7.0))
            assertEquals("0.0001", dglNumber(1.0E-4))
            assertEquals("10000000.0", dglNumber(1.0E7))
            assertEquals("0.8", dglNumber(0.8f))
            assertEquals(0.8, 0.8f.asDecimal(), 0.0)
            assertEquals("42", dglInt(42))
            val script = SdDglFixtures.scripts().getValue("slg_image_sd15")
            assertTrue(script.contains("cfg_scale = 7.0"))
            assertFalse(script.contains("7,0"))
        } finally {
            Locale.setDefault(previous)
        }
        assertThrows(IllegalArgumentException::class.java) { dglNumber(Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { dglNumber(Float.POSITIVE_INFINITY) }
    }

    @Test
    fun `photomaker v1 and a missing embedding are typed unsupported errors`() {
        val base = SdDglImageBase(
            files = SdDglCheckpointFiles("/m/sdxl.safetensors"),
            prompt = "p", negativePrompt = "", width = 1024, height = 1024,
            sampling = SdDglSampling(1, 5, 5.0, "euler", "discrete"), outputPath = "/o.png"
        )
        val v1 = assertThrows(SdDglUnsupportedException::class.java) {
            SdDglScriptBuilder.photoMaker(SdDglPhotoMakerRequest(base, SdDglPhotoMakerVersion.V1, "/m/pm1.bin", "/ids", "/ids/e.npy"))
        }
        assertEquals(SdDglUnsupportedReason.PHOTOMAKER_V1, v1.reason)
        val missing = assertThrows(SdDglUnsupportedException::class.java) {
            SdDglScriptBuilder.photoMaker(SdDglPhotoMakerRequest(base, SdDglPhotoMakerVersion.V2, "/m/pm2.bin", "/ids", null))
        }
        assertEquals(SdDglUnsupportedReason.PHOTOMAKER_EMBEDDING_REQUIRED, missing.reason)
        val noImages = assertThrows(SdDglUnsupportedException::class.java) {
            SdDglScriptBuilder.photoMaker(SdDglPhotoMakerRequest(base, SdDglPhotoMakerVersion.V2, "/m/pm2.bin", " ", "/ids/e.npy"))
        }
        assertEquals(SdDglUnsupportedReason.PHOTOMAKER_ID_IMAGES_REQUIRED, noImages.reason)
    }

    @Test
    fun `placement strings map to per module loader options`() {
        val placement = SdDglPlacement(
            backendSpec = "te=cpu,diffusion=cuda0&cuda1,vae=cpu",
            paramsBackendSpec = "disk",
            splitModeSpec = "layer",
            explicitAcceleration = true,
            diffusionFlashAttn = true
        )
        assertEquals(
            ", backend = \"cuda0&cuda1\", params_backend = \"disk\", split_mode = \"layer\", " +
                "flash_attn_mode = \"on\", conv_direct_mode = \"off\"",
            placement.loaderOptions(SdDglModule.DIFFUSION)
        )
        assertEquals(", backend = \"cpu\", params_backend = \"disk\", split_mode = \"layer\", flash_attn_mode = \"off\", conv_direct_mode = \"off\"", placement.loaderOptions(SdDglModule.TEXT_ENCODER))
        assertEquals(", params_backend = \"disk\"", placement.loaderOptions(SdDglModule.OTHER))
        assertEquals(", params_backend = \"disk\"", placement.loaderOptions(SdDglModule.DETECTOR, backendOnly = true))
        assertEquals("", SdDglPlacement().loaderOptions(SdDglModule.DIFFUSION))
    }

    /** Net `{`/`}` count ignoring braces inside JSON string literals. */
    private fun braceBalanceOutsideStrings(text: String): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (ch in text) {
            when {
                inString && escaped -> escaped = false
                inString && ch == '\\' -> escaped = true
                inString && ch == '"' -> inString = false
                inString -> Unit
                ch == '"' -> inString = true
                ch == '{' -> depth++
                ch == '}' -> depth--
            }
        }
        return depth
    }
}
