package com.example.llamadroid.prompt.rewrite

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/** One family guide parsed from `assets/prompt_rewrite/guides.json`. */
internal data class RewriteGuide(
    val id: String,
    val display: String,
    /** Entries like "CHECKPOINT:sd1" (family + variant) or "FLUX_1" (family only). */
    val families: List<String>,
    val nameHints: List<String>,
    val positive: String,
    val negative: String?,
    val modes: Map<String, String>,
    val maxWords: Int,
    val negativeSupported: Boolean,
)

internal class GuideCatalog(
    val sharedRules: String,
    val guides: List<RewriteGuide>,
    val fallbackId: String,
) {
    fun byId(id: String): RewriteGuide? = guides.firstOrNull { it.id == id }

    val fallback: RewriteGuide get() = byId(fallbackId) ?: BUILT_IN_FALLBACK

    fun resolve(ctx: PromptRewriteContext): RewriteGuide {
        val variant = effectiveVariant(ctx)
        val familyKey = ctx.family?.name ?: (if (variant != null) "CHECKPOINT" else null) ?: return fallback
        val exactKey = variant?.let { "$familyKey:$it" }
        val name = ctx.modelName?.lowercase(Locale.ROOT)
        val keys = listOfNotNull(exactKey, familyKey)

        if (name != null) {
            guides.firstOrNull { g ->
                g.nameHints.isNotEmpty() && g.families.any { it in keys } &&
                    g.nameHints.any { name.contains(it.lowercase(Locale.ROOT)) }
            }?.let { return it }
        }
        if (exactKey != null) {
            val exact = guides.filter { exactKey in it.families }
            (exact.firstOrNull { it.nameHints.isEmpty() } ?: exact.firstOrNull())?.let { return it }
        }
        val family = guides.filter { familyKey in it.families }
        return (family.firstOrNull { it.nameHints.isEmpty() } ?: family.firstOrNull()) ?: fallback
    }

    fun negativeSupported(ctx: PromptRewriteContext): Boolean {
        val guide = resolve(ctx)
        if (!guide.negativeSupported || guide.negative == null) return false
        if ((ctx.cfgScale ?: Float.MAX_VALUE) <= 1.0f) return false
        val name = ctx.modelName?.lowercase(Locale.ROOT).orEmpty()
        return NO_NEGATIVE_HINTS.none { name.contains(it) }
    }

    companion object {
        val NO_NEGATIVE_HINTS = listOf("lcm", "turbo", "lightning", "schnell", "sdxs")

        /** Used when the asset is missing or malformed so the feature keeps working. */
        val BUILT_IN_FALLBACK = RewriteGuide(
            id = "generic",
            display = "Generic",
            families = emptyList(),
            nameHints = emptyList(),
            positive = "Write one clear, descriptive prompt: subject first, then setting, style, lighting and composition.",
            negative = "A short comma-separated list of unwanted traits such as blurry, low quality, deformed, watermark.",
            modes = emptyMap(),
            maxWords = 80,
            negativeSupported = true,
        )

        fun builtIn(): GuideCatalog = GuideCatalog(
            sharedRules = DEFAULT_SHARED_RULES,
            guides = listOf(BUILT_IN_FALLBACK),
            fallbackId = BUILT_IN_FALLBACK.id,
        )

        const val DEFAULT_SHARED_RULES =
            "You rewrite prompts for generative image and video models. Always answer in English. " +
                "Keep the subject, intent, named entities and any \"quoted text\" exactly as given. " +
                "Never add sexual, NSFW or violent content and never change the content rating. " +
                "Give no explanations, notes, titles or alternatives. Output only the prompt text."

        /** Variant for CHECKPOINT models: explicit value first, then a conservative name guess. */
        fun effectiveVariant(ctx: PromptRewriteContext): String? {
            ctx.variant?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }?.let { return it }
            if (ctx.family != com.example.llamadroid.sd.SdModelFamily.CHECKPOINT) return null
            val name = ctx.modelName?.lowercase(Locale.ROOT) ?: return null
            return when {
                name.contains("xl") || name.contains("pony") || name.contains("illustrious") || name.contains("noob") -> "sdxl"
                name.contains("sd2") || name.contains("2.1") || name.contains("768-v") -> "sd2"
                else -> "sd1"
            }
        }

        fun parse(json: String): GuideCatalog {
            val root = JSONObject(json)
            val arr = root.getJSONArray("guides")
            val guides = (0 until arr.length()).map { i ->
                val g = arr.getJSONObject(i)
                RewriteGuide(
                    id = g.getString("id"),
                    display = g.optString("display", g.getString("id")),
                    families = g.optJSONArray("families").strings(),
                    nameHints = g.optJSONArray("name_hints").strings(),
                    positive = g.optString("positive"),
                    negative = if (g.isNull("negative")) null else g.optString("negative").takeIf { it.isNotBlank() },
                    modes = g.optJSONObject("modes")?.let { m -> m.keys().asSequence().associateWith { m.optString(it) } }.orEmpty(),
                    maxWords = g.optInt("max_words", 80).coerceIn(10, 400),
                    negativeSupported = g.optBoolean("negative_supported", true),
                )
            }
            return GuideCatalog(
                sharedRules = root.optString("shared_rules").ifBlank { DEFAULT_SHARED_RULES },
                guides = guides,
                fallbackId = root.optString("fallback", "generic"),
            )
        }

        private fun org.json.JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).map { getString(it) }
    }
}

object PromptRewriteGuides {
    private const val ASSET = "prompt_rewrite/guides.json"

    @Volatile private var cached: GuideCatalog? = null

    /** Test seam: replaces the asset loader. */
    internal var loader: (Context) -> String = { ctx ->
        ctx.applicationContext.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    internal fun catalog(context: Context): GuideCatalog = cached ?: synchronized(this) {
        cached ?: (runCatching { GuideCatalog.parse(loader(context)) }.getOrNull() ?: GuideCatalog.builtIn())
            .also { cached = it }
    }

    internal fun resetForTest() { cached = null }

    fun guideFor(context: Context, ctx: PromptRewriteContext): PromptRewriteGuideInfo {
        val catalog = catalog(context)
        val guide = catalog.resolve(ctx)
        return PromptRewriteGuideInfo(guide.id, guide.display, catalog.negativeSupported(ctx))
    }

    fun negativeSupported(context: Context, ctx: PromptRewriteContext): Boolean =
        catalog(context).negativeSupported(ctx)
}
