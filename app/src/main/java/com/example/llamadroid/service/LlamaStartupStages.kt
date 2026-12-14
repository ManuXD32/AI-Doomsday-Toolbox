package com.example.llamadroid.service

/** Records the first time each llama-server startup stage line appears and renders one summary line. */
class LlamaStartupStages(private val startMs: Long) {
    enum class Stage(val label: String) {
        LOADING_MODEL("loading model"),
        WEIGHTS_LOADED("weights loaded"),
        CONTEXT_READY("context ready"),
        LISTENING("listening")
    }

    private val times = LinkedHashMap<Stage, Long>()

    fun observe(line: String, nowMs: Long) {
        val stage = stageOf(line) ?: return
        if (!times.containsKey(stage)) times[stage] = nowMs - startMs
    }

    fun summary(): String? {
        if (times.isEmpty()) return null
        return "Startup stages: " + Stage.values().filter { times.containsKey(it) }.joinToString(", ") {
            "${it.label} +${LlamaServerExitClassifier.formatElapsed(times.getValue(it))}"
        }
    }

    companion object {
        fun stageOf(line: String): Stage? {
            val l = line.lowercase()
            return when {
                l.contains("listening on http://") || l.contains("server is listening") ||
                    l.contains("server listening") -> Stage.LISTENING
                l.contains("loading model") -> Stage.LOADING_MODEL
                l.contains("load_tensors: offloaded") || l.contains("llm_load_tensors: offloaded") ||
                    l.contains("model loaded") -> Stage.WEIGHTS_LOADED
                l.contains("llama_context: n_ctx") || l.contains("llama_init_from_model: n_ctx") ||
                    l.contains("initializing slots") -> Stage.CONTEXT_READY
                else -> null
            }
        }
    }
}
