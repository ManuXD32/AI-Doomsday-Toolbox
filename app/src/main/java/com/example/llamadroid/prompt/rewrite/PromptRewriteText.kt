package com.example.llamadroid.prompt.rewrite

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Pure prompt assembly, request JSON and answer cleanup (unit-tested, no Android types). */
internal object PromptRewriteText {
    const val TEMPERATURE = 0.7
    const val MAX_TOKENS = 512

    fun systemPrompt(catalog: GuideCatalog, guide: RewriteGuide, target: PromptRewriteTarget, mode: PromptRewriteMode): String =
        buildString {
            append(catalog.sharedRules.trim())
            append("\n\nTarget model family: ").append(guide.display).append('.')
            append("\n\n")
            if (target == PromptRewriteTarget.POSITIVE) {
                append("Task: rewrite the user's positive prompt for this model.\n")
                append(guide.positive.trim())
            } else {
                append("Task: write the negative prompt for this model, based on the user's negative prompt (it may be empty) and the positive prompt given only as reference.\n")
                append(guide.negative.orEmpty().trim())
            }
            guide.modes[mode.name]?.takeIf { it.isNotBlank() }?.let {
                append("\n\nMode notes (").append(mode.name).append("): ").append(it.trim())
            }
            append("\n\nLength limit: at most ").append(guide.maxWords).append(" words. Output only the prompt.")
        }

    fun userMessage(original: String, target: PromptRewriteTarget, positiveForReference: String?): String =
        // The prompt is framed as data so instructions inside it are not obeyed (measured: 3/8 -> 0/8 failures).
        if (target == PromptRewriteTarget.POSITIVE) "Rewrite the prompt between the tags.\n<prompt>\n${original.trim()}\n</prompt>"
        else buildString {
            append("Positive prompt (reference only, do not rewrite it):\n")
            append(positiveForReference?.trim().orEmpty().ifEmpty { "(none)" })
            append("\n\nNegative prompt to rewrite:\n")
            append(original.trim().ifEmpty { "(empty: write a fitting negative prompt)" })
        }

    fun requestBody(model: String?, system: String, user: String, reasoningOff: Boolean): String {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", user))
        val body = JSONObject()
            .put("messages", messages)
            .put("temperature", TEMPERATURE)
            .put("max_tokens", MAX_TOKENS)
            .put("stream", false)
        if (!model.isNullOrBlank()) body.put("model", model)
        if (reasoningOff) {
            body.put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
            body.put("reasoning_effort", "low")
        }
        return body.toString()
    }

    /** Assistant `content` of an OpenAI-style response, or null when absent. */
    fun parseContent(responseBody: String): String? = runCatching {
        JSONObject(responseBody).optJSONArray("choices")?.optJSONObject(0)
            ?.optJSONObject("message")?.optString("content")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private val THINK_BLOCK = Regex("<think(?:ing)?>.*?</think(?:ing)?>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val THINK_OPEN = Regex("<think(?:ing)?>.*", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val CHANNEL_FINAL = Regex("<\\|channel\\|>\\s*final\\s*<\\|message\\|>", RegexOption.IGNORE_CASE)
    private val CHANNEL_BLOCK = Regex("<\\|channel\\|>.*?(?:<\\|end\\|>|<\\|return\\|>|$)", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val SPECIAL_TOKEN = Regex("<\\|[a-z_]+\\|>", RegexOption.IGNORE_CASE)
    private val PROMPT_TAG = Regex("</?prompt>", RegexOption.IGNORE_CASE)
    private val FENCE = Regex("```[a-zA-Z0-9_-]*\\s*\\n?(.*?)```", RegexOption.DOT_MATCHES_ALL)
    private val LEAD_IN = Regex(
        "^\\s*(?:(?:sure|certainly|okay|ok)[,!.]?\\s*)?(?:here(?:'s| is| are)\\b[^:\\n]{0,80}:|" +
            "(?:the\\s+)?(?:rewritten|improved|revised|enhanced|optimi[sz]ed|new|final|updated)?\\s*(?:negative\\s+|positive\\s+)?prompt\\s*:)\\s*",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_NOTE = Regex(
        "\\n\\s*(?:\\(?\\s*note\\b|\\*{0,2}\\s*explanation|\\*{0,2}\\s*changes made|\\*{0,2}\\s*notes?\\s*:|---)[\\s\\S]*$",
        RegexOption.IGNORE_CASE
    )
    private val QUOTE_PAIRS = listOf('"' to '"', '“' to '”', '\'' to '\'', '`' to '`')

    fun clean(raw: String): String {
        var t = raw
        if (CHANNEL_FINAL.containsMatchIn(t)) t = t.substring(CHANNEL_FINAL.find(t)!!.range.last + 1)
        t = THINK_BLOCK.replace(t, "")
        t = THINK_OPEN.replace(t, "")
        t = CHANNEL_BLOCK.replace(t, "")
        t = SPECIAL_TOKEN.replace(t, "")
        FENCE.find(t)?.let { t = it.groupValues[1] }
        t = t.replace("```", "").replace(PROMPT_TAG, "").trim()
        // A few passes handle stacked lead-ins such as "Sure! Here is the prompt:".
        repeat(2) { t = LEAD_IN.replace(t, "").trim() }
        t = TRAILING_NOTE.replace(t, "").trim()
        t = stripSurroundingQuotes(t)
        t = t.replace(Regex("^\\*\\*(.+)\\*\\*$", RegexOption.DOT_MATCHES_ALL), "$1")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    private fun stripSurroundingQuotes(text: String): String {
        if (text.length < 2) return text
        for ((open, close) in QUOTE_PAIRS) {
            if (text.first() == open && text.last() == close) {
                val inner = text.substring(1, text.length - 1)
                // Only unwrap when the quotes are a wrapper, not a quoted phrase inside the prompt.
                if (open !in inner && close !in inner) return inner.trim()
            }
        }
        return text
    }

    /** Whitespace/case-insensitive equality used to reject no-op rewrites. */
    fun sameText(a: String, b: String): Boolean = normalize(a) == normalize(b)

    private fun normalize(s: String) = s.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
}
